package com.kunzisoft.keepass.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * La revisión de contraseñas filtradas, con la API de rangos de Have I Been Pwned.
 *
 * La contraseña no sale del teléfono. Se saca su SHA-1, se envían SOLO los cinco
 * primeros caracteres del hash y el resto se compara aquí con la respuesta: es el
 * modelo de k-anonimato del propio servicio. Lo que viaja sirve para miles de
 * contraseñas a la vez y no dice cuál se está mirando.
 *
 * Sin clave ni cuenta: la API gratuita de contraseñas no pide autorización (la que
 * pide clave es la de buscar por correo, que aquí no se usa).
 *
 * Cada prefijo se guarda en el teléfono 30 días, para no repetir la misma consulta
 * cada vez que se abre la pantalla.
 */
object ClaveFiltradas {

    private const val SERVIDOR = "https://api.pwnedpasswords.com/range/"
    private const val PREFS = "clave_filtradas"
    private const val DIAS_CACHE = 30L
    private const val DIA_MS = 24L * 3600L * 1000L

    /** Canal de los avisos de contraseñas filtradas. */
    private const val CANAL = "clave_filtradas_avisos"
    private const val CANAL_NOMBRE = "Contraseñas filtradas"
    /** Prefijo de las claves donde se apunta lo ya avisado, para no repetirlo. */
    private const val AVISADO = "avisado_"
    /** Los avisos que siguen sin verse, para poder reponerlos si se borran. */
    private const val PENDIENTES = "pendientes"

    /**
     * Una entrada de la bóveda. Lleva el usuario y el identificador para que el
     * aviso diga de qué cuenta habla y pueda abrir esa ficha al tocarlo.
     */
    data class Entrada(
        val nombre: String,
        val usuario: String,
        val contrasena: String,
        val id: String = ""
    )

    /**
     * Si ya hay una pasada en marcha. Al abrir la bóveda se llama dos veces
     * (al volver la pantalla y al terminar de leer), y sin esto se pedían los
     * mismos diez prefijos dos veces: el doble de datos para nada.
     */
    @Volatile
    private var enCurso = false

    /** El SHA-1 de la contraseña, en mayúsculas y en hexadecimal. */
    fun sha1(texto: String): String {
        val resumen = MessageDigest.getInstance("SHA-1")
            .digest(texto.toByteArray(Charsets.UTF_8))
        val texto16 = StringBuilder(resumen.size * 2)
        for (byte in resumen) {
            texto16.append(String.format(Locale.US, "%02X", byte))
        }
        return texto16.toString()
    }

    /**
     * Lo mismo, pero SIN salir a internet: null si ese prefijo no está guardado.
     * Es lo que se usa al abrir la pantalla, para no gastar datos sin permiso.
     */
    fun vecesDeCache(context: Context, sha: String): Int? {
        if (sha.length < 6) return 0
        val prefijo = sha.substring(0, 5)
        val sufijo = sha.substring(5)
        val guardada = leerCache(context, prefijo) ?: return null
        return guardada[sufijo] ?: 0
    }

    /**
     * Cuántas veces aparece esa contraseña en las filtraciones conocidas. 0 si no
     * aparece. Lanza IOException si no hay red y ese prefijo no estaba guardado.
     */
    fun veces(context: Context, sha: String): Int {
        if (sha.length < 6) return 0
        val prefijo = sha.substring(0, 5)
        val sufijo = sha.substring(5)
        return tablaDelPrefijo(context, prefijo)[sufijo] ?: 0
    }

    /**
     * La pasada automática: mira las contraseñas que aún no están en la caché y
     * pregunta por como mucho 10 prefijos nuevos. Sin notificaciones y sin tocar
     * la pantalla; el resultado se ve la próxima vez que se abra Seguridad.
     *
     * Se llama al abrir la bóveda, porque para sacar los hashes hace falta la
     * bóveda abierta: guardar los hashes en el teléfono para poder ir por detrás
     * sería peor que no revisar nada.
     *
     * Cadencia: si queda trabajo pendiente, una pasada cada 6 horas como mucho,
     * así una bóveda de 100 se completa en dos o tres días; cuando ya está todo
     * revisado, una pasada cada 7 días para repasar lo que vaya venciendo.
     */
    fun revisarSiToca(context: Context, entradas: List<Entrada>) {
        if (!ClaveAjustes.filtradas(context)) return
        if (enCurso) return
        enCurso = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ultima = prefs.getLong("ultima_pasada", 0L)
        val horas = (System.currentTimeMillis() - ultima) / (3600L * 1000L)
        val contexto = context.applicationContext
        Thread {
            try {
                val vivas = entradas.filter { it.contrasena.isNotEmpty() }
                if (vivas.isEmpty()) return@Thread
                val entradasPorHash = HashMap<String, MutableList<Entrada>>()
                for (e in vivas) {
                    entradasPorHash.getOrPut(sha1(e.contrasena)) { mutableListOf() }.add(e)
                }
                val hashes = entradasPorHash.keys.toList()
                val pendientes = hashes.filter { vecesDeCache(contexto, it) == null }
                val espera = if (pendientes.isEmpty()) DIAS_CACHE * 24 else 6L
                if (ultima > 0L && horas < espera) return@Thread
                if (pendientes.isEmpty()) {
                    android.util.Log.i("ClaveFiltradas", "pasada: todo revisado, nada que hacer")
                    prefs.edit().putLong("ultima_pasada", System.currentTimeMillis()).apply()
                    return@Thread
                }
                val vistos = mutableSetOf<String>()
                val hallazgos = mutableListOf<Hallazgo>()
                var hechos = 0
                for (sha in pendientes) {
                    if (hechos >= 10) break
                    val prefijo = sha.substring(0, 5)
                    if (!vistos.add(prefijo)) continue
                    val cuantas = veces(contexto, sha)
                    hechos++
                    if (cuantas > 0 && !prefs.getBoolean(AVISADO + sha, false)) {
                        val primera = entradasPorHash[sha]?.firstOrNull()
                        hallazgos.add(
                            Hallazgo(
                                nombre = primera?.nombre?.takeIf { it.isNotEmpty() }
                                    ?: "Una contraseña",
                                usuario = primera?.usuario.orEmpty(),
                                id = primera?.id.orEmpty(),
                                veces = cuantas
                            )
                        )
                        prefs.edit().putBoolean(AVISADO + sha, true).apply()
                    }
                }
                if (hechos > 0) {
                    prefs.edit().putLong("ultima_pasada", System.currentTimeMillis()).apply()
                }
                android.util.Log.i(
                    "ClaveFiltradas",
                    "pasada: prefijos=" + hechos + " pendientes=" + pendientes.size +
                        " de " + hashes.size + " avisos=" + hallazgos.size
                )
                if (hallazgos.isNotEmpty()) avisar(contexto, hallazgos)
            } catch (e: Exception) {
                // Sin red, o el servidor no contestó: se queda para la próxima.
                android.util.Log.i("ClaveFiltradas", "pasada sin red: " + e.message)
            } finally {
                enCurso = false
            }
        }.start()
    }

    /** Lo guardado de un prefijo, si está fresco. Sin red. */
    /**
     * Lo que hay que avisar: el nombre, el usuario (para que se sepa de qué
     * cuenta es), el identificador (para abrir esa ficha) y cuántas veces.
     */
    data class Hallazgo(
        val nombre: String,
        val usuario: String = "",
        val id: String = "",
        val veces: Int = 0
    )

    /**
     * Un aviso por hallazgo NUEVO, con el nombre de la entrada. Si no hay nada
     * nuevo no se avisa de nada, y si el interruptor de Ajustes está apagado no
     * se avisa tampoco (la pasada ni siquiera llega aquí).
     *
     * Al tocarlo se abre la app en la pantalla Seguridad: hace falta la bóveda
     * abierta para poder enseñar la lista, así que si está cerrada primero se
     * pide la contraseña.
     */
    private fun avisar(context: Context, hallazgos: List<Hallazgo>) {
        // Se apuntan antes de pintarlos: si algo los borra (al cerrar la bóveda
        // se limpian todos los avisos de la app), se pueden volver a poner.
        guardarPendientes(context, hallazgos)
        pintar(context, hallazgos)
    }

    /** Vuelve a poner los avisos que siguen sin verse. Se llama al cerrar la bóveda. */
    fun reponerAvisos(context: Context) {
        val pendientes = leerPendientes(context)
        if (pendientes.isEmpty()) return
        pintar(context, pendientes)
    }

    /** El aviso ya se vio: se olvida para que no vuelva a salir al cerrar la bóveda. */
    fun olvidarPendientes(context: Context) {
        val pendientes = leerPendientes(context)
        val gestor = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        for (h in pendientes) {
            try {
                gestor?.cancel(idDe(h))
            } catch (e: Exception) {
                // nada que hacer
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(PENDIENTES).apply()
    }

    private fun idDe(h: Hallazgo): Int =
        ("clave-filtrada-" + h.nombre + "|" + h.usuario + "|" + h.id).hashCode()

    private fun guardarPendientes(context: Context, hallazgos: List<Hallazgo>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ya = leerPendientes(context).associateBy { it.nombre + "|" + it.usuario }.toMutableMap()
        for (h in hallazgos) ya[h.nombre + "|" + h.usuario] = h
        val texto = ya.values.take(20).joinToString("\n") {
            it.nombre + "\u0001" + it.usuario + "\u0001" + it.id + "\u0001" + it.veces
        }
        prefs.edit().putString(PENDIENTES, texto).apply()
    }

    private fun leerPendientes(context: Context): List<Hallazgo> {
        val texto = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PENDIENTES, null) ?: return emptyList()
        return texto.split("\n").mapNotNull { linea ->
            val partes = linea.split('\u0001')
            when {
                partes.size >= 4 -> Hallazgo(
                    nombre = partes[0],
                    usuario = partes[1],
                    id = partes[2],
                    veces = partes[3].toIntOrNull() ?: 0
                )
                // Formato viejo (solo nombre y veces): se sigue leyendo.
                partes.size == 2 -> Hallazgo(
                    nombre = partes[0],
                    veces = partes[1].toIntOrNull() ?: 0
                )
                else -> null
            }
        }
    }

    private fun pintar(context: Context, hallazgos: List<Hallazgo>) {
        if (!ClaveAjustes.filtradas(context)) return
        val gestor = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val canal = NotificationChannel(
                    CANAL, CANAL_NOMBRE, NotificationManager.IMPORTANCE_DEFAULT
                )
                canal.description =
                    "Avisa cuando una contraseña de la bóveda aparece en una filtración conocida."
                gestor.createNotificationChannel(canal)
            }
            for (h in hallazgos) {
                val cuantas = if (h.veces == 1) {
                    "aparece en una filtración conocida"
                } else {
                    "aparece " + h.veces + " veces en filtraciones conocidas"
                }
                // El usuario va en el aviso para saber de qué cuenta habla; la
                // contraseña no, que esto se lee en la pantalla de bloqueo.
                val texto = if (h.usuario.isNotEmpty()) {
                    h.usuario + " · " + cuantas
                } else {
                    cuantas.replaceFirstChar { it.uppercase() }
                }
                val abre = PendingIntent.getActivity(
                    context,
                    idDe(h),
                    Intent(context, com.kunzisoft.keepass.activities.StartActivity::class.java)
                        .putExtra(ABRIR_SEGURIDAD, true)
                        .putExtra(ABRIR_ENTRADA_ID, h.id)
                        .putExtra(ABRIR_ENTRADA_TITULO, h.nombre)
                        .putExtra(ABRIR_ENTRADA_USUARIO, h.usuario)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val aviso = NotificationCompat.Builder(context, CANAL)
                    .setSmallIcon(com.kunzisoft.keepass.R.drawable.notification_ic_clipboard_key_24dp)
                    .setContentTitle(h.nombre)
                    .setContentText(texto)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
                    .setContentIntent(abre)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                gestor.notify(idDe(h), aviso)
                android.util.Log.i("ClaveFiltradas", "aviso puesto: " + h.nombre + " x" + h.veces)
            }
        } catch (e: Exception) {
            // Sin permiso de avisos (Android 13) o sin canal: no se avisa y ya está.
            android.util.Log.i("ClaveFiltradas", "sin aviso: " + e.message)
        }
    }

    /** La clave del extra con el que el aviso pide abrir la pantalla Seguridad. */
    const val ABRIR_SEGURIDAD = "abrir_seguridad"
    /** Los datos de la entrada del aviso, para abrir su ficha concreta. */
    const val ABRIR_ENTRADA_ID = "abrir_entrada_id"
    const val ABRIR_ENTRADA_TITULO = "abrir_entrada_titulo"
    const val ABRIR_ENTRADA_USUARIO = "abrir_entrada_usuario"

    /**
     * El aviso pide abrir Seguridad. Se pasa por aquí y no por un extra nuevo
     * para no montar una segunda lista de la bóveda encima de la que ya hay,
     * que dejaba a Seguridad abriéndose y cerrándose sola.
     */
    @Volatile
    private var pedidoSeguridad = false

    fun pedirAbrirSeguridad() {
        pedidoSeguridad = true
    }

    /** Qué ficha hay que abrir cuando llega un aviso con la app ya abierta. */
    data class Pedido(val id: String, val titulo: String, val usuario: String)

    @Volatile
    private var pedidoEntrada: Pedido? = null

    fun pedirAbrirEntrada(id: String, titulo: String, usuario: String) {
        pedidoEntrada = Pedido(id, titulo, usuario)
    }

    fun consumirPedidoDeEntrada(): Pedido? {
        val pedido = pedidoEntrada
        pedidoEntrada = null
        return pedido
    }

    fun consumirPedidoDeSeguridad(): Boolean {
        if (!pedidoSeguridad) return false
        pedidoSeguridad = false
        return true
    }

    private fun leerCache(context: Context, prefijo: String): Map<String, Int>? {
        val guardado = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(prefijo, null) ?: return null
        val corte = guardado.indexOf('|')
        if (corte <= 0) return null
        val cuando = guardado.substring(0, corte).toLongOrNull() ?: return null
        val dias = (System.currentTimeMillis() - cuando) / DIA_MS
        if (dias !in 0..DIAS_CACHE) return null
        return analizar(guardado.substring(corte + 1))
    }

    /** La tabla de sufijos de un prefijo: de la caché si está fresca, si no, se pide. */
    private fun tablaDelPrefijo(context: Context, prefijo: String): Map<String, Int> {
        leerCache(context, prefijo)?.let { return it }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val respuesta = pedir(prefijo)
        prefs.edit()
            .putString(prefijo, System.currentTimeMillis().toString() + "|" + respuesta)
            .apply()
        return analizar(respuesta)
    }

    /** Pregunta al servicio por un prefijo. Solo viajan esos cinco caracteres. */
    private fun pedir(prefijo: String): String {
        val conexion = URL(SERVIDOR + prefijo).openConnection() as HttpURLConnection
        conexion.connectTimeout = 8000
        conexion.readTimeout = 8000
        conexion.requestMethod = "GET"
        // El servicio pide identificarse; y el relleno añade entradas falsas para
        // que la respuesta no delate qué prefijo se buscó.
        conexion.setRequestProperty("User-Agent", "TobyContrasenas")
        conexion.setRequestProperty("Add-Padding", "true")
        try {
            val codigo = conexion.responseCode
            if (codigo != 200) throw IOException("el servidor contestó " + codigo)
            return conexion.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conexion.disconnect()
        }
    }

    /** "SUFIJO:veces" por línea, a una tabla. */
    private fun analizar(texto: String): Map<String, Int> {
        val tabla = HashMap<String, Int>()
        texto.lineSequence().forEach { linea ->
            val limpia = linea.trim()
            if (limpia.isEmpty()) return@forEach
            val corte = limpia.indexOf(':')
            if (corte <= 0) return@forEach
            val sufijo = limpia.substring(0, corte).trim().uppercase(Locale.US)
            val veces = limpia.substring(corte + 1).trim().toIntOrNull() ?: 0
            if (veces > 0) tabla[sufijo] = veces
        }
        return tabla
    }
}
