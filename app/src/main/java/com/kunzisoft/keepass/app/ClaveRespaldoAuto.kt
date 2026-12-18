package com.kunzisoft.keepass.app

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.kunzisoft.keepass.utils.sendInternalBroadcast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * El respaldo automático: una copia al día, sin que haya que pedir nada.
 *
 * La llave con la que se cifra la copia se guarda envuelta por el chip de
 * seguridad del teléfono (ver [ClaveRespaldoLlave]), así que subir no necesita
 * la contraseña otra vez. La copia se sube al mismo cubo de siempre, cifrada
 * igual, y el servidor se queda con las últimas 20.
 *
 * Corre en segundo plano con WorkManager: una vez al día, solo con red, y con
 * reintento si falla. Si el teléfono está bloqueado, la llave no se puede usar
 * y el trabajo se reintenta más tarde; nunca se avisa al usuario por esto.
 */
object ClaveRespaldoAuto {

    private const val TRABAJO = "clave-respaldo-diario"
    private const val TRABAJO_RED = "clave-respaldo-cada-15"
    private const val TRABAJO_YA = "clave-respaldo-ahora"
    /** Segundos de espera tras un cambio antes de subir. */
    private const val ESPERA_TRAS_CAMBIO = 10L
    private const val PREFS = "clave_respaldo"
    private const val ACTIVO = "activo"
    private const val CANAL_AVISOS = "clave_respaldo_avisos"
    private const val ID_AVISO = 4101

    /** Lo que pasó al subir, para el registro y para la ventana del respaldo. */
    class Resultado(
        val ok: Boolean,
        val mensaje: String,
        val reintentar: Boolean,
        /** Cierto si no se subio nada porque se puso la copia del portal. */
        val aplicadaDelPortal: Boolean = false
    )

    /**
     * Encendido de fabrica: una app de contrasenas que se instala sin hablar
     * con el servidor parece sana y no lo esta. El que lo quiera apagar, lo
     * apaga a mano y se respeta.
     */
    fun activo(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(ACTIVO, true)

    fun activar(context: Context, encendido: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(ACTIVO, encendido).apply()
        if (encendido) {
            programar(context)
            subirSiToca(context)
        } else {
            cancelar(context)
        }
        android.util.Log.i("ClaveRespaldoAuto", "automatico=" + encendido)
    }

    /**
     * Una linea corta que dice si la boveda se esta copiando, para enseñarla en
     * la lista. Vacia cuando todo va bien: no se molesta a nadie sin motivo.
     */
    fun estadoVisible(context: Context): String {
        if (!activo(context)) {
            return "Respaldo apagado: la bóveda no se copia al servidor. Se enciende en Respaldo."
        }
        val intento = ClaveRespaldoLlave.ultimoIntento(context)
        val resultado = ClaveRespaldoLlave.ultimoResultado(context)
        if (intento.isEmpty()) {
            return if (ClaveRespaldoLlave.hayLlave(context))
                "Todavía no hay copia en el servidor."
            else
                "Todavía no hay copia: se prepara al abrir la bóveda con la contraseña."
        }
        val copio = resultado.contains("Subida", ignoreCase = true) ||
            resultado.contains("aplicada", ignoreCase = true) ||
            resultado.contains("nada que subir", ignoreCase = true)
        if (!copio) {
            return "No se pudo copiar (" + intento + "): " + resultado
        }
        // Se copio, pero si hace mucho que no se sabe nada, conviene decirlo.
        val horas = horasDesde(intento)
        return if (horas >= 48) {
            "Sin copia nueva desde " + intento + "."
        } else {
            ""
        }
    }

    /** Horas pasadas desde "2026-12-17 20:05". -1 si no se entiende. */
    private fun horasDesde(texto: String): Long {
        return try {
            val lector = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            val momento = lector.parse(texto) ?: return -1
            (System.currentTimeMillis() - momento.time) / 3600000L
        } catch (e: Exception) {
            -1
        }
    }

    /** El día de hoy como lo nombra el servidor: 2026-12-16. */
    fun hoy(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun restricciones(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    /** Deja programada la copia diaria. Llamarlo dos veces no duplica nada. */
    fun programar(context: Context) {
        if (!activo(context)) return
        val peticion = PeriodicWorkRequestBuilder<ClaveRespaldoWorker>(1, TimeUnit.DAYS)
            .setConstraints(restricciones())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            TRABAJO, ExistingPeriodicWorkPolicy.KEEP, peticion
        )
        // Red de seguridad: cada 15 minutos se mira si la boveda cambio y solo
        // entonces se sube. Es lo que cubre los casos en que el telefono se
        // bloquea antes de poder encolar la subida del cambio.
        val cadaRato = PeriodicWorkRequestBuilder<ClaveRespaldoWorker>(
            15, TimeUnit.MINUTES
        )
            .setConstraints(restricciones())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            TRABAJO_RED, ExistingPeriodicWorkPolicy.KEEP, cadaRato
        )
        android.util.Log.i("ClaveRespaldoAuto", "copia diaria y red de 15 minutos programadas")
    }

    fun cancelar(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO)
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO_RED)
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO_YA)
    }

    /**
     * Si hoy todavía no hay copia, la sube ya en segundo plano. Se llama al
     * abrir la bóveda: así el primer día no hay que esperar a la hora que el
     * sistema elija para el trabajo diario.
     */
    fun subirSiToca(context: Context) {
        if (!activo(context)) return
        // Sin abrir la llave del Keystore: aqui solo se mira si el archivo
        // cambio. Abrir la llave puede fallar con el telefono bloqueado, y ese
        // fallo dejaba el aviso sin encolar en silencio. Lo que haga falta de
        // la llave lo resuelve el trabajo, en segundo plano, y si no puede,
        // reintenta.
        val ruta = ClaveRespaldoLlave.archivoGuardado(context)
        if (ruta.isEmpty()) return
        val archivo = java.io.File(ruta)
        if (!archivo.exists()) return
        if (archivo.lastModified() <= ClaveRespaldoLlave.subidaMtime(context)) return
        encolarSubida(context)
    }

    // ---------------------------------------------------------------- nota del portal

    /**
     * Cuando el respaldo pone la copia del portal en el archivo, la boveda que
     * esta abierta en la pantalla se queda con lo viejo. Esta nota dice "hay
     * copia nueva puesta, falta enseñarla": la lista la mira al volver y
     * recarga con la llave que ya tiene en memoria.
     */
    private fun prefsPortal(context: Context) =
        context.getSharedPreferences("clave_portal", Context.MODE_PRIVATE)

    /**
     * @param aparte ruta de la copia del telefono que se guardo aparte justo
     * antes de poner la del portal. Vacia si no hay ninguna (por ejemplo al
     * restaurar una copia a mano).
     */
    fun marcarPendienteDeRecargar(context: Context, aparte: String = "") {
        prefsPortal(context).edit().putString("pendiente", aparte).apply()
    }

    fun hayPendienteDeRecargar(context: Context): Boolean =
        prefsPortal(context).contains("pendiente")

    /** La copia del telefono que se aparto, para poder fusionarla. */
    fun apartePendiente(context: Context): String =
        prefsPortal(context).getString("pendiente", "").orEmpty()

    fun olvidarPendienteDeRecargar(context: Context) {
        prefsPortal(context).edit().remove("pendiente").apply()
    }

    /** La fecha del archivo la ultima vez que la app lo miro. */
    fun marcarBovedaVista(context: Context, cuando: Long) {
        if (cuando <= 0L) return
        prefsPortal(context).edit().putLong("visto", cuando).apply()
    }

    fun bovedaVista(context: Context): Long = prefsPortal(context).getLong("visto", 0L)

    /** El archivo de la boveda en el telefono, o vacio si no se sabe. */
    fun rutaDeLaBoveda(context: Context): String =
        ClaveRespaldoLlave.archivoGuardado(context)

    /**
     * Pide una subida en cuanto se guarda algo. Se llama desde el guardado de
     * la boveda: antes solo se pedia al entrar o salir de la lista, asi que
     * crear o editar una entrada no pedia nada y la copia esperaba al dia
     * siguiente.
     */
    fun pedirSubidaTrasCambio(context: Context) {
        if (!activo(context)) return
        encolarSubida(context)
    }

    /**
     * Pregunta al servidor aunque la boveda del telefono no haya cambiado. Es
     * lo que se hace al abrir la app: si lo ultimo se edito en el navegador, la
     * copia del portal es mas nueva y se pone en el telefono sin tocar nada.
     */
    fun preguntarAlServidor(context: Context) {
        if (!activo(context)) return
        encolarSubida(context)
    }

    /**
     * Encola la subida con los 10 segundos de freno. Con KEEP: si ya hay una
     * pedida, no se reinicia su espera. Con REPLACE, entrar y salir de la lista
     * reiniciaba la cuenta y el trabajo podia no llegar a correr nunca.
     */
    private fun encolarSubida(context: Context) {
        val peticion = OneTimeWorkRequestBuilder<ClaveRespaldoWorker>()
            .setConstraints(restricciones())
            .setInitialDelay(ESPERA_TRAS_CAMBIO, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            TRABAJO_YA, ExistingWorkPolicy.KEEP, peticion
        )
        android.util.Log.i("ClaveRespaldoAuto", "subida pedida")
    }

    /**
     * Sube la copia ahora mismo. Es lo que hacen el trabajo diario y el botón
     * "Subir ahora"; devuelve qué pasó, con números, sin tocar la pantalla.
     */
    fun subir(context: Context): Resultado {
        val guardada = ClaveRespaldoLlave.cargar(context)
            ?: return Resultado(false, "Falta la llave guardada en el teléfono", false)
        val archivo = File(guardada.archivo)
        if (!archivo.exists()) {
            return Resultado(false, "La bóveda no está en el teléfono", false)
        }
        return try {
            // Antes de subir, se mira que hay arriba: la copia del portal puede
            // ser mas nueva que el archivo del telefono, y entonces no se pisa.
            val delServidor = ClaveRespaldo.pedirUltima(guardada.permiso)
            val horaServidor = delServidor?.actualizado.orEmpty()
            val diaServidor = delServidor?.fecha.orEmpty()
            val horaUltima = ClaveRespaldoLlave.horaSubida(context)
            // Lo que de verdad dice quien cambio es la copia del servidor: si
            // no es la misma que el telefono tenia la ultima vez que se puso al
            // dia, la cambio el portal. En ese caso gana el portal y no se sube
            // nada. Comparar fechas de archivo no sirve: la app guarda la
            // boveda al abrir y cambia la fecha aunque no haya nada nuevo, y
            // asi el telefono se creyo mas nuevo y piso la copia del portal
            // (paso el 17 dic por la noche).
            val portalCambio = horaServidor.isNotEmpty() && horaUltima.isNotEmpty() &&
                horaServidor != horaUltima
            val decision = if (portalCambio) {
                ClaveRespaldoConflicto.Decision.APLICAR_DEL_PORTAL
            } else {
                ClaveRespaldoConflicto.decidir(
                    horaServidor = horaServidor,
                    mtimeArchivo = archivo.lastModified()
                )
            }

            if (decision == ClaveRespaldoConflicto.Decision.APLICAR_DEL_PORTAL) {
                val mensaje = aplicarDelPortal(context, archivo, guardada, delServidor!!)
                return Resultado(true, mensaje, false, aplicadaDelPortal = true)
            }

            // Si el telefono no cambio y el servidor no tiene nada mas nuevo,
            // no hay nada que hacer: asi el trabajo de cada 15 minutos puede
            // preguntar siempre sin volver a subir la misma boveda.
            if (decision == ClaveRespaldoConflicto.Decision.SUBIR &&
                archivo.lastModified() <= ClaveRespaldoLlave.subidaMtime(context)
            ) {
                return Resultado(true, "La boveda no cambio: no hay nada que subir", false)
            }

            // Nunca se pisa una copia del servidor que no sea la nuestra sin
            // dejar antes una copia aparte. Se cumple en los dos casos: cuando
            // no se puede decidir y cuando gana el telefono.
            val delServidorNoEsNuestra = delServidor != null &&
                horaServidor.isNotEmpty() && horaServidor != horaUltima
            if (delServidorNoEsNuestra) {
                // Si no se puede guardar, no se sube: mejor reintentar despues
                // que perder lo que escribio el portal.
                val aparte = guardarPortalAparte(context, guardada, delServidor)
                avisar(
                    context,
                    "Copia del portal guardada aparte",
                    "La copia del portal (" + diaServidor + ") no es la que subio el telefono. " +
                        "Se guardo como " + aparte + " y se sube la del telefono."
                )
            }

            val original = archivo.readBytes()
            val cifrado = ClaveRespaldo.cifrar(original, guardada.llave)
            val copia = ClaveRespaldo.pedirSubida(guardada.permiso)
            val codigo = ClaveRespaldo.subir(copia.url, cifrado)
            if (codigo !in 200..299) {
                return Resultado(false, "El servidor no aceptó la subida (" + codigo + ")", true)
            }
            // La respuesta de /subir no trae la hora exacta: se vuelve a
            // preguntar por la ultima copia para apuntarla. Si esa consulta
            // falla, se guarda sin hora y la proxima vez se compara por dia.
            val confirmada = try {
                ClaveRespaldo.pedirUltima(guardada.permiso)
            } catch (e: Exception) {
                android.util.Log.i("ClaveRespaldoAuto", "sin hora del servidor: " + e.message)
                null
            }
            ClaveRespaldoLlave.marcarSubida(
                context, copia.fecha, archivo.lastModified(), confirmada?.actualizado.orEmpty()
            )
            val hora = SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date())
            val mensaje = "Subida la copia del " + copia.fecha + " a las " + hora + ": " +
                cifrado.size + " bytes cifrados (la bóveda pesa " + original.size + ")"
            android.util.Log.i("ClaveRespaldoAuto", mensaje)
            Resultado(true, mensaje, false)
        } catch (e: ClaveRespaldo.SinPermiso) {
            // La contraseña de la bóveda cambió: la llave guardada ya no vale.
            // Se tira para que se vuelva a envolver en el próximo desbloqueo.
            ClaveRespaldoLlave.borrar(context)
            android.util.Log.w("ClaveRespaldoAuto", "permiso rechazado; se borra la llave", e)
            Resultado(false, "La contraseña de la bóveda cambió: hay que volver a preparar el respaldo", false)
        } catch (e: Exception) {
            android.util.Log.e("ClaveRespaldoAuto", "no se pudo subir", e)
            Resultado(false, "No se pudo: " + (e.message ?: "error"), true)
        }
    }

    /**
     * Pone en el teléfono la copia del portal. Solo se llama cuando el servidor
     * tiene algo mas nuevo y el archivo del telefono no cambio desde la ultima
     * subida, o sea, cuando no hay nada del telefono que se pueda perder.
     *
     * Antes de escribir, la boveda que hay en el telefono se guarda aparte: si
     * algo sale mal, esta ahi. Despues se escribe a un archivo temporal y se
     * cambia de nombre, para no dejar la boveda a medias.
     */
    private fun aplicarDelPortal(
        context: Context,
        archivo: File,
        guardada: ClaveRespaldoLlave.Guardada,
        copia: ClaveRespaldo.Copia
    ): String {
        val cifrado = ClaveRespaldo.bajar(copia.url)
        val claro = ClaveRespaldo.descifrar(cifrado, guardada.llave)
        if (!esBoveda(claro)) {
            throw IllegalStateException("lo que bajo del portal no es una boveda")
        }
        val aparte = guardarAparte(archivo, "clave-telefono-")
        val temporal = File(archivo.parentFile, archivo.name + ".nuevo")
        temporal.writeBytes(claro)
        if (!temporal.renameTo(archivo)) {
            temporal.delete()
            throw IllegalStateException("no se pudo poner la copia del portal")
        }
        // Lo que acaba de quedar en el telefono es la copia del servidor: se
        // apunta como subida para no volver a subirla en la siguiente pasada.
        ClaveRespaldoLlave.marcarSubida(
            context, copia.fecha, archivo.lastModified(), copia.actualizado
        )
        val mensaje = "Copia del portal aplicada (" + copia.fecha + "): " + claro.size +
            " bytes. La del telefono quedo en " + aparte.name + ". No se subio nada."
        // Queda anotado para que la pantalla recargue la boveda abierta en
        // cuanto pueda, sin pedir la contrasena otra vez. Se apunta tambien la
        // copia del telefono que se guardo aparte: con ella se fusionan las dos
        // en cuanto la boveda este abierta.
        marcarPendienteDeRecargar(context, aparte.absolutePath)
        android.util.Log.i("ClaveRespaldoAuto", mensaje)
        // Se avisa a la pantalla para que recargue la boveda sin cerrarla, si
        // esta abierta.
        try {
            context.sendInternalBroadcast(
                com.kunzisoft.keepass.utils.RESPALDO_APLICADO_ACTION
            )
        } catch (e: Exception) {
            android.util.Log.w("ClaveRespaldoAuto", "no se pudo avisar a la pantalla", e)
        }
        // Sin aviso en pantalla: cuando el cambio lo hace el sistema, la app lo
        // aplica y ya. Queda la senal interna de arriba para que la pantalla
        // recargue, y el registro, pero al usuario no se le enseña nada.
        return mensaje
    }

    /**
     * Guarda la copia del portal aparte, descifrada y con nombre por fecha, sin
     * pisar una que ya exista. Devuelve el nombre del archivo guardado.
     */
    private fun guardarPortalAparte(
        context: Context,
        guardada: ClaveRespaldoLlave.Guardada,
        copia: ClaveRespaldo.Copia?
    ): String {
        if (copia == null) return "sin copia en el portal"
        val archivo = File(guardada.archivo)
        val cifrado = ClaveRespaldo.bajar(copia.url)
        val claro = ClaveRespaldo.descifrar(cifrado, guardada.llave)
        if (!esBoveda(claro)) throw IllegalStateException("lo que bajo del portal no es una boveda")
        val dia = if (copia.fecha.isNotEmpty()) copia.fecha else hoy()
        var destino = File(archivo.parentFile, "clave-portal-" + dia + ".kdbx")
        var numero = 2
        while (destino.exists()) {
            destino = File(archivo.parentFile, "clave-portal-" + dia + "-" + numero + ".kdbx")
            numero++
        }
        destino.writeBytes(claro)
        android.util.Log.i("ClaveRespaldoAuto", "copia del portal guardada aparte: " + destino.name)
        return destino.name
    }

    /**
     * Guarda una copia del archivo de la boveda tal como esta, en la carpeta de
     * la app, antes de tocarlo. Devuelve el nombre, o vacio si no pudo.
     */
    fun guardarCopiaDelArchivo(context: Context, uri: android.net.Uri): String {
        return try {
            val marca = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(java.util.Date())
            var destino = File(context.filesDir, "clave-antes-de-arreglar-" + marca + ".kdbx")
            var numero = 2
            while (destino.exists()) {
                destino = File(context.filesDir, "clave-antes-de-arreglar-" + marca + "-" + numero + ".kdbx")
                numero++
            }
            val entrada = context.contentResolver.openInputStream(uri) ?: return ""
            entrada.use { desde ->
                destino.outputStream().use { hacia -> desde.copyTo(hacia) }
            }
            destino.name
        } catch (e: Exception) {
            android.util.Log.w("ClaveRespaldoAuto", "no se pudo copiar la boveda", e)
            ""
        }
    }

    /** Copia la boveda que hay ahora mismo, con fecha y hora en el nombre. */
    private fun guardarAparte(archivo: File, prefijo: String): File {
        val marca = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(java.util.Date())
        var destino = File(archivo.parentFile, prefijo + marca + ".kdbx")
        var numero = 2
        while (destino.exists()) {
            destino = File(archivo.parentFile, prefijo + marca + "-" + numero + ".kdbx")
            numero++
        }
        archivo.copyTo(destino, overwrite = false)
        return destino
    }

    /** KDBX empieza por 03 D9 A2 9A; KDB por 03 D9 A2 9B. */
    private fun esBoveda(datos: ByteArray): Boolean =
        datos.size > 4 &&
            datos[0] == 0x03.toByte() && datos[1] == 0xD9.toByte() &&
            datos[2] == 0xA2.toByte() &&
            (datos[3] == 0x9A.toByte() || datos[3] == 0x9B.toByte())

    /**
     * Un aviso en la barra. El respaldo no molesta nunca; esto solo sale cuando
     * hubo un choque de copias, para que no pase nada en silencio.
     */
    private fun avisar(context: Context, titulo: String, texto: String) {
        try {
            val gestor = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? android.app.NotificationManager ?: return
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val canal = android.app.NotificationChannel(
                    CANAL_AVISOS,
                    "Avisos del respaldo",
                    android.app.NotificationManager.IMPORTANCE_DEFAULT
                )
                gestor.createNotificationChannel(canal)
            }
            val constructor = androidx.core.app.NotificationCompat.Builder(context, CANAL_AVISOS)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(titulo)
                .setContentText(texto)
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(texto))
                .setAutoCancel(true)
            gestor.notify(ID_AVISO, constructor.build())
        } catch (e: Exception) {
            // Sin permiso de notificaciones (Android 13 o mas) se queda en el
            // registro; el mensaje del resultado ya lo cuenta igual.
            android.util.Log.w("ClaveRespaldoAuto", "no se pudo avisar", e)
        }
    }

    /**
     * Las copias que se guardaron aparte (las que perdieron un choque y las del
     * telefono que se sustituyeron). De la mas nueva a la mas vieja.
     */
    fun copiasAparte(context: Context): List<File> {
        // Sin abrir la llave del Keystore: esto se llama al pintar la ventana,
        // en el hilo principal, y la boveda vive siempre en filesDir.
        val directorio = context.filesDir
        val lista = directorio.listFiles()?.filter { archivo ->
            archivo.isFile &&
                (archivo.name.startsWith("clave-portal-") || archivo.name.startsWith("clave-telefono-")) &&
                archivo.name.endsWith(".kdbx")
        } ?: emptyList()
        return lista.sortedByDescending { it.lastModified() }
    }

    /**
     * Pone una copia aparte en el sitio de la boveda. Antes deja la boveda que
     * hay ahora guardada aparte: nunca se sustituye nada sin dejar copia.
     */
    fun restaurarAparte(context: Context, elegida: File): Resultado {
        if (!elegida.exists()) return Resultado(false, "Esa copia ya no esta", false)
        val guardada = ClaveRespaldoLlave.cargar(context)
        val archivo = if (guardada != null) File(guardada.archivo)
            else File(context.filesDir, "vault.kdbx")
        return try {
            if (archivo.exists()) guardarAparte(archivo, "clave-telefono-")
            val temporal = File(archivo.parentFile, archivo.name + ".nuevo")
            elegida.copyTo(temporal, overwrite = true)
            if (!temporal.renameTo(archivo)) {
                temporal.delete()
                return Resultado(false, "No se pudo poner la copia", false)
            }
            // Lo que hay ahora en el telefono es esa copia: se apunta como
            // subida para no subirla otra vez en la siguiente pasada.
            ClaveRespaldoLlave.marcarSubida(
                context,
                hoy(),
                archivo.lastModified(),
                ""
            )
            val mensaje = "Copia puesta: " + elegida.name
            android.util.Log.i("ClaveRespaldoAuto", mensaje)
            // La boveda abierta se recarga sola: no hay que cerrar y abrir.
            marcarPendienteDeRecargar(context)
            avisar(
                context,
                "Copia puesta en la boveda",
                "Se puso " + elegida.name + "."
            )
            Resultado(true, mensaje, false)
        } catch (e: Exception) {
            android.util.Log.e("ClaveRespaldoAuto", "no se pudo poner la copia", e)
            Resultado(false, "No se pudo: " + (e.message ?: "error"), true)
        }
    }

    /** Lo que hay en el servidor: la copia más reciente, si la hay. */
    fun ultimaCopia(context: Context): ClaveRespaldo.Copia? {
        val guardada = ClaveRespaldoLlave.cargar(context) ?: return null
        return ClaveRespaldo.pedirUltima(guardada.permiso)
    }

    /** Baja la última copia y la deja descifrada en la caché. Null si no hay. */
    fun bajarUltima(context: Context): Pair<File, String>? {
        val guardada = ClaveRespaldoLlave.cargar(context) ?: return null
        val copia = ClaveRespaldo.pedirUltima(guardada.permiso) ?: return null
        val cifrado = ClaveRespaldo.bajar(copia.url)
        val claro = ClaveRespaldo.descifrar(cifrado, guardada.llave)
        val destino = File(context.cacheDir, "restaurada-" + copia.fecha + ".kdbx")
        destino.writeBytes(claro)
        return destino to copia.fecha
    }
}
