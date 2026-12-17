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
 * Variables: R2_CUENTA, R2_CUBO, R2_PREFIJO, R2_ACCESS_KEY, R2_SECRET_KEY.
 */

const DIAS_QUE_SE_GUARDAN = 20;
const REGION = 'auto';
const SERVICIO = 's3';

export default {
  async fetch(request, env) {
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
        actualizado: enIso(cabeza.actualizado),
        copias: copias.length,
      });
    }

    if (url.pathname === '/subir' && request.method === 'POST') {
      const fecha = new Date().toISOString().slice(0, 10);
      const clave = `${carpeta}clave-${fecha}.kdbx`;
      const version = (url.searchParams.get('version') || '').trim();
      const nueva = url.searchParams.get('nueva') === '1';
      let cabeceras = {};
      if (version) {
        // Solo si el objeto sigue teniendo esa versión.
        cabeceras = { 'if-match': version };
      } else if (nueva) {
        // Solo si no hay nada todavía.
        cabeceras = { 'if-none-match': '*' };
      }
      const firmada = await presign(env, 'PUT', clave, 900, {}, cabeceras);
      await limpiar(env, carpeta);
      return json({
        url: firmada,
        clave,
        fecha,
        version: version || (nueva ? 'nueva' : ''),
        cabeceras,
      });
    }

    if (url.pathname === '/ultimo' && request.method === 'GET') {
      const copias = await listar(env, carpeta);
      if (copias.length === 0) return json({ error: 'no hay respaldo' }, 404);
      const ultima = copias[copias.length - 1];
      // La hora exacta de la copia: la fecha del nombre solo dice el dia.
      const cabeza = await cabezaDe(env, ultima.clave);
      const firmada = await presign(env, 'GET', ultima.clave, 300);
      return json({
        url: firmada,
        clave: ultima.clave,
        fecha: ultima.fecha,
        actualizado: enIso(cabeza.actualizado),
      });
    }

    if (url.pathname === '/lista' && request.method === 'GET') {
      const copias = await listar(env, carpeta);
      return json({
        copias: copias.map((c) => ({ clave: c.clave, fecha: c.fecha, bytes: c.bytes })),
      });
    }

    return json({ error: 'no existe' }, 404);
  },
};

/** El nombre del usuario: la huella de su clave, nunca la clave. */
async function huella(texto) {
  const datos = new TextEncoder().encode(texto);
  const resumen = await crypto.subtle.digest('SHA-256', datos);
  return [...new Uint8Array(resumen)].map((b) => b.toString(16).padStart(2, '0')).join('').slice(0, 40);
}

/** Lo que hay en la carpeta del usuario, de la copia más vieja a la más nueva. */
async function listar(env, carpeta) {
  const respuesta = await firmada(env, 'GET', '', { 'list-type': '2', prefix: carpeta });
  if (!respuesta.ok) {
    console.log('lista fallo', respuesta.status, (await respuesta.text()).slice(0, 400));
    return [];
  }
  return leerLista(await respuesta.text());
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
