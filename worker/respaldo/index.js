/**
 * Respaldo cifrado de la bóveda de Clave.
 *
 * El teléfono nunca lleva llaves del cubo. Este Worker las tiene y solo firma
 * lo que se hace dentro de la carpeta de un usuario: subir la copia, bajar la
 * última, borrar las que sobran, y decir qué versión hay ahora mismo. El
 * usuario se identifica con una clave derivada de la contraseña de la bóveda:
 * el Worker nunca ve la contraseña ni el contenido, porque el archivo ya va
 * cifrado con ella.
 *
 *   GET  /estado           -> { existe, etag, bytes, fecha, clave, actualizado }
 *   POST /subir            -> { url, clave, fecha, version }   firma la subida de hoy
 *   POST /subir?version=X  -> igual, pero solo si el objeto sigue teniendo la
 *                             versión X (si otro escribió antes, R2 la rechaza)
 *   POST /subir?nueva=1    -> igual, pero solo si el objeto no existe todavía
 *   GET  /ultimo           -> { url, clave, fecha }   firma la bajada de la última
 *   GET  /lista            -> { copias: [...] }       lo que hay, sin firmar nada
 *   POST /token            -> { ok, dispositivos }    apunta el identificador del
 *                             telefono para los avisos de Firebase
 *
 * La subida condicional es lo que hace falta para que dos teléfonos no se pisen:
 * la firma incluye la cabecera If-Match, así que el teléfono está obligado a
 * mandar exactamente la versión que se firmó. Si mientras tanto otro escribió,
 * R2 responde 412 y no se guarda nada: no se pierde ni lo de uno ni lo del otro.
 *
 * El cubo vive en la cuenta principal de Toby (boveda-respaldo), que él ya
 * autorizó el 3 de diciembre, con una carpeta propia para Clave. El Worker
 * corre en la cuenta del servidor tres: ahí no hay nada de él.
 *
 * Variables: R2_CUENTA, R2_CUBO, R2_PREFIJO, R2_ACCESS_KEY, R2_SECRET_KEY,
 * FCM_SERVICE_ACCOUNT (el JSON de la cuenta de servicio de Firebase) y
 * FCM_PROYECTO (por defecto calendario-toby).
 *
 * Avisos: cuando la copia se sube desde el portal (navegador), el Worker manda
 * un mensaje de datos de Firebase al tema "clave". El telefono lo recibe y hace
 * lo mismo que al abrirse: preguntar al servidor y ponerse al dia. El mensaje no
 * lleva nada de la boveda, solo dice que hay algo nuevo. El telefono no se avisa
 * a si mismo: manda la cabecera X-Clave-Origen: telefono y el Worker lo calla.
 */

const DIAS_QUE_SE_GUARDAN = 20;
/** Tema de Firebase al que se suscribe Clave. Uno propio, aparte de Recordatorios. */
const TEMA = 'clave';
/** El acceso a Firebase dura una hora: se guarda y se reusa. */
let accesoGuardado = { valor: '', hasta: 0 };
const REGION = 'auto';
const SERVICIO = 's3';

class ErrorListaR2 extends Error {
  constructor(status = 0) {
    super('No se pudo listar las copias de R2');
    this.name = 'ErrorListaR2';
    this.status = status;
  }
}

export default {
  async fetch(request, env, ctx) {
    try {
      return await atender(request, env, ctx);
    } catch (error) {
      if (error && error.name === 'ErrorListaR2') {
        return json(
          {
            error: 'No se pudo consultar la lista de respaldos en R2',
            upstream_status: error.status,
          },
          502
        );
      }
      throw error;
    }
  },
};

async function atender(request, env, ctx) {
    const url = new URL(request.url);
    const token = (request.headers.get('Authorization') || '').replace('Bearer ', '').trim();
    if (!token || token.length < 32) {
      return json({ error: 'falta el permiso' }, 401);
    }
    const id = await huella(token);
    const carpeta = `${env.R2_PREFIJO}${id}/`;

    if (url.pathname === '/estado' && request.method === 'GET') {
      const copias = await listar(env, carpeta);
      if (copias.length === 0) {
        return json({ existe: false });
      }
      const ultima = copias[copias.length - 1];
      const cabeza = await cabezaDe(env, ultima.clave);
      return json({
        existe: true,
        clave: ultima.clave,
        fecha: ultima.fecha,
        bytes: cabeza.bytes,
        etag: cabeza.etag,
        sha256: cabeza.sha256,
        actualizado: enIso(cabeza.actualizado),
        copias: copias.length,
      });
    }

    if (url.pathname === '/subir' && request.method === 'POST') {
      const fecha = new Date().toISOString().slice(0, 10);
      const clave = `${carpeta}clave-${fecha}.kdbx`;
      const sha256 = (url.searchParams.get('sha256') || '').trim().toLowerCase();
      if (sha256 && !/^[0-9a-f]{64}$/.test(sha256)) {
        return json({ error: 'huella no válida' }, 400);
      }
      const version = (url.searchParams.get('version') || '').trim();
      const nueva = url.searchParams.get('nueva') === '1';
      const cabeceras = {};
      if (sha256) cabeceras['x-amz-meta-clave-sha256'] = sha256;
      if (version) {
        // Solo si el objeto sigue teniendo esa versión.
        cabeceras['if-match'] = version;
      } else if (nueva) {
        // Solo si no hay nada todavía.
        cabeceras['if-none-match'] = '*';
      }
      const firmada = await presign(env, 'PUT', clave, 900, {}, cabeceras);
      // La limpieza se hará después, cuando el cliente confirme que el PUT quedó.
      // Si el que sube es el telefono, no hace falta avisarle a si mismo.
      const origen = (request.headers.get('X-Clave-Origen') || '').trim().toLowerCase();
      if (origen !== 'telefono') {
        ctx.waitUntil(avisar(env));
      }
      return json({
        url: firmada,
        clave,
        fecha,
        version: version || (nueva ? 'nueva' : ''),
        sha256,
        cabeceras,
      });
    }

    if (url.pathname === '/ultimo' && request.method === 'GET') {
      const copias = await listar(env, carpeta);
      if (copias.length === 0) return json({ error: 'no hay respaldo' }, 404);
      const ultima = copias[copias.length - 1];
      // La hora exacta de la copia: la fecha del nombre solo dice el dia.
      const cabeza = await cabezaDe(env, ultima.clave);
      const cabeceras = cabeza.etag ? { 'if-match': cabeza.etag } : {};
      const firmada = await presign(env, 'GET', ultima.clave, 300, {}, cabeceras);
      return json({
        url: firmada,
        clave: ultima.clave,
        fecha: ultima.fecha,
        actualizado: enIso(cabeza.actualizado),
        etag: cabeza.etag,
        sha256: cabeza.sha256,
      });
    }

    if (url.pathname === '/confirmar' && request.method === 'POST') {
      const clave = (url.searchParams.get('clave') || '').trim();
      const version = (url.searchParams.get('version') || '').trim();
      const sha256 = (url.searchParams.get('sha256') || '').trim().toLowerCase();
      if (!clave.startsWith(carpeta) || !clave.endsWith('.kdbx') ||
          !version || !/^[0-9a-f]{64}$/.test(sha256)) {
        return json({ error: 'confirmación no válida' }, 400);
      }
      const cabeza = await cabezaDe(env, clave);
      if (!cabeza.existe || cabeza.etag !== version || cabeza.sha256 !== sha256) {
        return json({ error: 'la copia cambió antes de confirmar' }, 412);
      }
      await limpiar(env, carpeta);
      return json({ ok: true, etag: cabeza.etag, sha256: cabeza.sha256 });
    }

    if (url.pathname === '/token' && request.method === 'POST') {
      const cuerpo = await request.json().catch(() => ({}));
      const delTelefono = String(cuerpo.token || '').trim();
      if (delTelefono.length < 20) return json({ error: 'falta el token' }, 400);
      const dispositivos = await apuntarDispositivo(env, carpeta, delTelefono);
      return json({ ok: true, dispositivos: dispositivos.length });
    }

    if (url.pathname === '/lista' && request.method === 'GET') {
      const copias = await listar(env, carpeta);
      return json({
        copias: copias.map((c) => ({ clave: c.clave, fecha: c.fecha, bytes: c.bytes })),
      });
    }

    return json({ error: 'no existe' }, 404);
}

/** El nombre del usuario: la huella de su clave, nunca la clave. */
async function huella(texto) {
  const datos = new TextEncoder().encode(texto);
  const resumen = await crypto.subtle.digest('SHA-256', datos);
  return [...new Uint8Array(resumen)].map((b) => b.toString(16).padStart(2, '0')).join('').slice(0, 40);
}

/** Lo que hay en la carpeta del usuario, de la copia más vieja a la más nueva. */
async function listar(env, carpeta) {
  try {
    const respuesta = await firmada(env, 'GET', '', { 'list-type': '2', prefix: carpeta });
    if (!respuesta.ok) {
      console.log('lista fallo', respuesta.status);
      throw new ErrorListaR2(respuesta.status);
    }
    return leerLista(await respuesta.text());
  } catch (error) {
    if (error instanceof ErrorListaR2) throw error;
    console.log('lista fallo de red o lectura', error && error.name ? error.name : 'Error');
    throw new ErrorListaR2(0);
  }
}

/** Lee el XML de la lista de S3 y se queda con las copias, en orden de fecha. */
function leerLista(texto) {
  const copias = [];
  const bloques = texto.split('<Contents>').slice(1);
  for (const bloque of bloques) {
    const clave = entre(bloque, '<Key>', '</Key>');
    if (!clave || !clave.endsWith('.kdbx')) continue;
    const bytes = Number(entre(bloque, '<Size>', '</Size>') || '0');
    const nombre = clave.slice(clave.lastIndexOf('/') + 1);
    const fecha = nombre.replace('clave-', '').replace('.kdbx', '');
    copias.push({ clave, fecha, bytes });
  }
  copias.sort((a, b) => (a.fecha < b.fecha ? -1 : a.fecha > b.fecha ? 1 : 0));
  return copias;
}

function entre(texto, abre, cierra) {
  const desde = texto.indexOf(abre);
  if (desde < 0) return '';
  const hasta = texto.indexOf(cierra, desde + abre.length);
  if (hasta < 0) return '';
  return texto.slice(desde + abre.length, hasta);
}

/** Se queda con las últimas copias: borra las viejas por la fecha del nombre. */
async function limpiar(env, carpeta) {
  const copias = await listar(env, carpeta);
  const sobran = copias.slice(0, Math.max(0, copias.length - DIAS_QUE_SE_GUARDAN));
  for (const copia of sobran) {
    await firmada(env, 'DELETE', copia.clave, {});
  }
}

/** Pregunta a R2 por un objeto sin bajarlo: versión, tamaño y fecha. */
async function cabezaDe(env, clave) {
  const url = await presign(env, 'HEAD', clave, 120);
  const respuesta = await fetch(url, { method: 'HEAD' });
  return {
    existe: respuesta.ok,
    etag: respuesta.headers.get('etag') || '',
    bytes: Number(respuesta.headers.get('content-length') || '0'),
    actualizado: respuesta.headers.get('last-modified') || '',
    sha256: respuesta.headers.get('x-amz-meta-clave-sha256') || '',
  };
}

/** La fecha de la cabecera (Thu, 17 Dec 2026 01:55:03 GMT) en ISO, o vacio. */
function enIso(texto) {
  if (!texto) return '';
  const momento = new Date(texto);
  return isNaN(momento.getTime()) ? '' : momento.toISOString();
}

function json(cuerpo, estado = 200) {
  return new Response(JSON.stringify(cuerpo), {
    status: estado,
    headers: { 'content-type': 'application/json' },
  });
}

// ------------------------------------------------------------- avisos (FCM)

/** La lista de telefonos apuntados para los avisos. Vive en el cubo, en la
 * carpeta del usuario, y no lleva nada de la boveda: solo identificadores. */
async function leerDispositivos(env, carpeta) {
  try {
    const url = await presign(env, 'GET', `${carpeta}dispositivos.json`, 60);
    const respuesta = await fetch(url);
    if (!respuesta.ok) return [];
    const datos = await respuesta.json();
    return Array.isArray(datos) ? datos : [];
  } catch (e) {
    console.log('dispositivos ilegibles', e && e.message);
    return [];
  }
}

/** Apunta el telefono si no estaba ya. Devuelve la lista entera. */
async function apuntarDispositivo(env, carpeta, token) {
  const lista = await leerDispositivos(env, carpeta);
  const ya = lista.find((d) => d.token === token);
  const ahora = new Date().toISOString();
  if (ya) {
    ya.visto = ahora;
  } else {
    lista.push({ token, visto: ahora });
  }
  const url = await presign(env, 'PUT', `${carpeta}dispositivos.json`, 120);
  const respuesta = await fetch(url, {
    method: 'PUT',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(lista),
  });
  if (!respuesta.ok) console.log('no se pudo guardar el dispositivo', respuesta.status);
  return lista;
}

/**
 * Avisa al telefono de que hay copia nueva. Es un mensaje de datos, sin bloque
 * de notificacion: el aviso lo pinta la app cuando ya ha aplicado el cambio.
 */
async function avisar(env) {
  try {
    const acceso = await accesoFcm(env);
    if (!acceso) return;
    const proyecto = env.FCM_PROYECTO || 'calendario-toby';
    const respuesta = await fetch(
      `https://fcm.googleapis.com/v1/projects/${proyecto}/messages:send`,
      {
        method: 'POST',
        headers: { authorization: `Bearer ${acceso}`, 'content-type': 'application/json' },
        body: JSON.stringify({
          message: {
            topic: TEMA,
            data: { tipo: 'respaldo-nuevo', cuando: new Date().toISOString() },
            android: { priority: 'high' },
          },
        }),
      }
    );
    if (!respuesta.ok) {
      console.log('aviso fcm fallo', respuesta.status, (await respuesta.text()).slice(0, 300));
    }
  } catch (e) {
    console.log('aviso fcm error', e && e.message);
  }
}

/** El acceso de Firebase, firmando un JWT con la cuenta de servicio. */
async function accesoFcm(env) {
  if (!env.FCM_SERVICE_ACCOUNT) {
    console.log('sin FCM_SERVICE_ACCOUNT: no se avisa');
    return '';
  }
  const ahora = Math.floor(Date.now() / 1000);
  if (accesoGuardado.valor && accesoGuardado.hasta > ahora + 60) return accesoGuardado.valor;

  const cuenta = JSON.parse(env.FCM_SERVICE_ACCOUNT);
  const cabecera = b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const cuerpo = b64url(
    JSON.stringify({
      iss: cuenta.client_email,
      scope: 'https://www.googleapis.com/auth/firebase.messaging',
      aud: 'https://oauth2.googleapis.com/token',
      iat: ahora,
      exp: ahora + 3600,
    })
  );
  const llave = await crypto.subtle.importKey(
    'pkcs8',
    pemAbytes(cuenta.private_key),
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const firma = await crypto.subtle.sign(
    'RSASSA-PKCS1-v1_5',
    llave,
    new TextEncoder().encode(`${cabecera}.${cuerpo}`)
  );
  const jwt = `${cabecera}.${cuerpo}.${b64urlBytes(new Uint8Array(firma))}`;

  const respuesta = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: jwt,
    }),
  });
  if (!respuesta.ok) {
    console.log('acceso fcm fallo', respuesta.status, (await respuesta.text()).slice(0, 300));
    return '';
  }
  const datos = await respuesta.json();
  accesoGuardado = { valor: datos.access_token || '', hasta: ahora + 3000 };
  return accesoGuardado.valor;
}

/** La llave privada del JSON (texto PEM) en bytes. */
function pemAbytes(pem) {
  const limpio = String(pem)
    .replace(/-----BEGIN [^-]+-----/, '')
    .replace(/-----END [^-]+-----/, '')
    .replace(/\s+/g, '');
  const binario = atob(limpio);
  const bytes = new Uint8Array(binario.length);
  for (let i = 0; i < binario.length; i++) bytes[i] = binario.charCodeAt(i);
  return bytes;
}

function b64url(texto) {
  return b64urlBytes(new TextEncoder().encode(texto));
}

function b64urlBytes(bytes) {
  let binario = '';
  for (const b of bytes) binario += String.fromCharCode(b);
  return btoa(binario).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

// ---------------------------------------------------------------- firma S3

async function firmada(env, metodo, clave, consulta) {
  const url = await presign(env, metodo, clave, 300, consulta);
  return fetch(url, { method: metodo });
}

/**
 * URL firmada con SigV4 en la cadena de consulta, sin tocar el contenido.
 *
 * `cabeceras` son cabeceras que el cliente está obligado a mandar tal cual:
 * entran en la firma, así que si manda otra cosa (o ninguna) la petición no
 * vale. Es lo que hace que la subida condicional no se pueda saltar.
 */
async function presign(env, metodo, clave, segundos, consulta = {}, cabeceras = {}) {
  const host = `${env.R2_CUENTA}.r2.cloudflarestorage.com`;
  const camino = clave
    ? `/${env.R2_CUBO}/${clave.split('/').map(encodeURIComponent).join('/')}`
    : `/${env.R2_CUBO}`;
  const ahora = new Date().toISOString().replace(/[:-]|\.\d{3}/g, '');
  const dia = ahora.slice(0, 8);
  const alcance = `${dia}/${REGION}/${SERVICIO}/aws4_request`;

  const todas = { host, ...cabeceras };
  const firmadas = Object.keys(todas)
    .map((n) => n.toLowerCase())
    .sort()
    .join(';');
  const canonicas = Object.entries(todas)
    .map(([n, v]) => [n.toLowerCase(), String(v).trim()])
    .sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0))
    .map(([n, v]) => `${n}:${v}`)
    .join('\n') + '\n';

  const parametros = new URLSearchParams({
    'X-Amz-Algorithm': 'AWS4-HMAC-SHA256',
    'X-Amz-Credential': `${env.R2_ACCESS_KEY}/${alcance}`,
    'X-Amz-Date': ahora,
    'X-Amz-Expires': String(segundos),
    'X-Amz-SignedHeaders': firmadas,
  });
  for (const [nombre, valor] of Object.entries(consulta)) {
    parametros.set(nombre, valor);
  }
  const cadenaConsulta = [...parametros.entries()]
    .map(([n, v]) => [encodeURIComponent(n), encodeURIComponent(v)])
    .sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0))
    .map(([n, v]) => `${n}=${v}`)
    .join('&');

  const canonica = [metodo, camino, cadenaConsulta, canonicas, firmadas, 'UNSIGNED-PAYLOAD'].join('\n');
  const paraFirmar = ['AWS4-HMAC-SHA256', ahora, alcance, await sha256Hex(canonica)].join('\n');
  const llave = await llaveFirma(env.R2_SECRET_KEY, dia);
  const firma = hex(await hmac(llave, paraFirmar));

  return `https://${host}${camino}?${cadenaConsulta}&X-Amz-Signature=${firma}`;
}

async function llaveFirma(secreto, dia) {
  const inicial = await hmac(new TextEncoder().encode(`AWS4${secreto}`), dia);
  const region = await hmac(inicial, REGION);
  const servicio = await hmac(region, SERVICIO);
  return hmac(servicio, 'aws4_request');
}

async function sha256Hex(texto) {
  const resumen = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(texto));
  return hex(resumen);
}

async function hmac(llave, texto) {
  const material = llave instanceof Uint8Array ? llave : new Uint8Array(llave);
  const base = await crypto.subtle.importKey(
    'raw',
    material,
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  return new Uint8Array(await crypto.subtle.sign('HMAC', base, new TextEncoder().encode(texto)));
}

function hex(datos) {
  const bytes = datos instanceof Uint8Array ? datos : new Uint8Array(datos);
  return [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('');
}
