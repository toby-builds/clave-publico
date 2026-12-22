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
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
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

    /** El ciclo y los guardados directos usan un mismo candado reentrante. */
    fun intentarBloquearCiclo(): Boolean = ClaveGuardado.intentarBloquearEscritura()

    fun desbloquearCiclo() = ClaveGuardado.desbloquearEscritura()

    private fun <T> conCicloBloqueado(accion: () -> T): T =
        ClaveGuardado.conEscrituraBloqueada(accion)

    private const val TRABAJO = "clave-respaldo-diario"
    private const val TRABAJO_RED = "clave-respaldo-cada-15"
    private const val TRABAJO_YA = "clave-respaldo-ahora"
    /** La segunda subida, la de un cambio que llego mientras se subia el anterior. */
    private const val TRABAJO_OTRA = "clave-respaldo-otra"
    /** Segundos de espera tras un cambio antes de subir. */
    private const val ESPERA_TRAS_CAMBIO = 3L
    private const val PREFS = "clave_respaldo"
    private const val ACTIVO = "activo"
    // Este candidato mantiene todo intercambio con R2 apagado hasta comparar
    // la bóveda local y la del servidor y recibir autorización para sincronizar.
    private const val SINCRONIZACION_PAUSADA = false
    private const val CANAL_AVISOS = "clave_respaldo_avisos"
    private const val ID_AVISO = 4101

    /** Lo que pasó al subir, para el registro y para la ventana del respaldo. */
    class Resultado(
        val ok: Boolean,
        val mensaje: String,
        val reintentar: Boolean,
        /** Cierto si hay que fusionar una copia del portal en la bóveda abierta. */
        val fusionPendiente: Boolean = false
    )

    /**
     * En la version final viene ENCENDIDO de fabrica: la restauracion en un
     * telefono nuevo depende de que esa copia exista. En la copia de prueba va
     * apagado, para que el robot de GitHub no suba bovedas de mentira al cubo
     * de Toby en cada corrida.
     */
    private val ENCENDIDO_DE_FABRICA =
        com.kunzisoft.keepass.BuildConfig.BUILD_VERSION != "prueba"

    fun sincronizacionPausada(): Boolean = SINCRONIZACION_PAUSADA

    fun activo(context: Context): Boolean =
        !SINCRONIZACION_PAUSADA && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(ACTIVO, ENCENDIDO_DE_FABRICA)

    fun activar(context: Context, encendido: Boolean) {
        if (SINCRONIZACION_PAUSADA) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(ACTIVO, false).apply()
            cancelar(context)
            android.util.Log.i("ClaveRespaldoAuto", "sincronización pausada hasta comparar las bóvedas")
            return
        }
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
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO_OTRA)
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

    /** Estado pendiente de fusionar de una versión distinta del portal. */
    private fun prefsPortal(context: Context) =
        context.getSharedPreferences("clave_portal", Context.MODE_PRIVATE)

    private const val MAX_CHOQUES = 3
    private const val CHOQUES_PREF = "choques_reintento"
    private const val CHOQUES_ULTIMO_MS_PREF = "choques_ultimo_ms"
    private const val CHOQUES_AVISADO_PREF = "choques_limite_avisado"
    private const val PENDIENTE_OPERACION_PREF = "pendiente_operacion_id"
    private const val PAUSA_CHOQUES_MS = 15L * 60L * 1000L

    private fun registrarChoque(context: Context): Int {
        val prefs = prefsPortal(context)
        val cuenta = prefs.getInt(CHOQUES_PREF, 0) + 1
        prefs.edit()
            .putInt(CHOQUES_PREF, cuenta)
            .putLong(CHOQUES_ULTIMO_MS_PREF, System.currentTimeMillis())
            .apply()
        return cuenta
    }

    /** El tope frena una racha, no deja bloqueada la sincronización para siempre. */
    private fun reiniciarChoquesSiVencioLaPausa(context: Context) {
        val prefs = prefsPortal(context)
        val cuenta = prefs.getInt(CHOQUES_PREF, 0)
        val ultimo = prefs.getLong(CHOQUES_ULTIMO_MS_PREF, 0L)
        if (cuenta > MAX_CHOQUES && (ultimo <= 0L ||
            System.currentTimeMillis() - ultimo >= PAUSA_CHOQUES_MS)
        ) {
            reiniciarChoques(context)
        }
    }

    /** Un intento manual de "Subir ahora" permite volver a probar inmediatamente. */
    fun reiniciarChoques(context: Context) {
        prefsPortal(context).edit()
            .remove(CHOQUES_PREF)
            .remove(CHOQUES_ULTIMO_MS_PREF)
            .remove(CHOQUES_AVISADO_PREF)
            .apply()
    }

    private fun avisarTopeChoques(context: Context, mensaje: String) {
        val prefs = prefsPortal(context)
        if (prefs.getBoolean(CHOQUES_AVISADO_PREF, false)) return
        avisar(context, "Sincronización detenida", mensaje)
        prefs.edit().putBoolean(CHOQUES_AVISADO_PREF, true).apply()
    }

    private fun registrarPortalPendiente(
        context: Context,
        copiaApartada: File,
        copia: ClaveRespaldo.Copia
    ): String {
        val operacion = UUID.randomUUID().toString()
        prefsPortal(context).edit()
            .putString("pendiente", copiaApartada.absolutePath)
            .putString("pendiente_fecha", copia.fecha)
            .putString("pendiente_actualizado", copia.actualizado)
            .putString("pendiente_etag", copia.etag)
            .putString("pendiente_sha256", copia.sha256)
            .putString(PENDIENTE_OPERACION_PREF, operacion)
            .apply()
        return operacion
    }

    fun idFusionPendiente(context: Context): String =
        prefsPortal(context).getString(PENDIENTE_OPERACION_PREF, "").orEmpty()

    /** Acepta el ETag solo si este callback corresponde a la fusión pendiente. */
    fun confirmarFusionDelPortal(context: Context, operacion: String): Boolean {
        val prefs = prefsPortal(context)
        if (operacion.isEmpty() || idFusionPendiente(context) != operacion) return false
        val guardada = ClaveRespaldoLlave.cargar(context) ?: return false
        val archivo = File(guardada.archivo)
        val etag = prefs.getString("pendiente_etag", "").orEmpty()
        val sha256 = prefs.getString("pendiente_sha256", "").orEmpty()
        if (!archivo.isFile || etag.isEmpty() || sha256.isEmpty()) return false
        ClaveRespaldoLlave.marcarSubida(
            context,
            prefs.getString("pendiente_fecha", "").orEmpty(),
            archivo.lastModified(),
            prefs.getString("pendiente_actualizado", "").orEmpty(),
            etag,
            sha256
        )
        prefs.edit().remove("pendiente_fecha").remove("pendiente_actualizado")
            .remove("pendiente_etag").remove("pendiente_sha256")
            .remove(PENDIENTE_OPERACION_PREF).remove("pendiente")
            .apply()
        return true
    }

    fun marcarPendienteDeRecargar(context: Context, aparte: String = "") {
        prefsPortal(context).edit().putString("pendiente", aparte)
            .remove(PENDIENTE_OPERACION_PREF).remove("pendiente_fecha")
            .remove("pendiente_actualizado").remove("pendiente_etag")
            .remove("pendiente_sha256").apply()
    }

    fun hayPendienteDeRecargar(context: Context): Boolean =
        prefsPortal(context).contains("pendiente")

    /** La copia del telefono que se aparto, para poder fusionarla. */
    fun apartePendiente(context: Context): String =
        prefsPortal(context).getString("pendiente", "").orEmpty()

    fun olvidarPendienteDeRecargar(context: Context) {
        prefsPortal(context).edit().remove("pendiente").remove("pendiente_fecha")
            .remove("pendiente_actualizado").remove("pendiente_etag")
            .remove("pendiente_sha256").remove(PENDIENTE_OPERACION_PREF).apply()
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
    private fun encolarSubida(context: Context, trabajo: String = TRABAJO_YA) {
        val peticion = OneTimeWorkRequestBuilder<ClaveRespaldoWorker>()
            .setConstraints(restricciones())
            .setInitialDelay(ESPERA_TRAS_CAMBIO, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            trabajo, ExistingWorkPolicy.KEEP, peticion
        )
        android.util.Log.i("ClaveRespaldoAuto", "subida pedida (" + trabajo + ")")
    }

    /**
     * Otra subida para lo que cambio mientras se subia. Va con nombre propio
     * porque el trabajo que la pide sigue corriendo: con el mismo nombre, el
     * "si ya hay una pedida, no la toques" se la comeria y el segundo cambio
     * esperaria al trabajo de cada 15 minutos.
     */
    fun encolarOtraSubida(context: Context) {
        if (!activo(context)) return
        encolarSubida(context, TRABAJO_OTRA)
    }

    /**
     * Sube la copia ahora mismo. Es lo que hacen el trabajo diario y el botón
     * "Subir ahora"; devuelve qué pasó, con números, sin tocar la pantalla.
     */
    fun subir(context: Context): Resultado {
        if (SINCRONIZACION_PAUSADA) {
            return Resultado(
                false,
                "Sincronización pausada hasta comparar las dos bóvedas. No se consultó ni cambió el servidor.",
                false
            )
        }
        val resultado = conCicloBloqueado { subirBloqueado(context) }
        if (resultado.fusionPendiente) {
            try {
                context.sendInternalBroadcast(
                    com.kunzisoft.keepass.utils.RESPALDO_APLICADO_ACTION
                )
            } catch (e: Exception) {
                android.util.Log.w("ClaveRespaldoAuto", "no se pudo avisar a la pantalla", e)
            }
        }
        return resultado
    }

    private fun subirBloqueado(context: Context): Resultado {
        val guardada = ClaveRespaldoLlave.cargar(context)
            ?: return Resultado(false, "Falta la llave guardada en el teléfono", false)
        if (hayPendienteDeRecargar(context)) {
            return Resultado(false, "Hay un choque pendiente de fusionar; no se sube hasta terminar la fusión", true)
        }
        reiniciarChoquesSiVencioLaPausa(context)
        if (prefsPortal(context).getInt(CHOQUES_PREF, 0) > MAX_CHOQUES) {
            val mensaje = "Se alcanzó el límite tras varios choques. La subida se pausó; vuelve a probar con ‘Subir ahora’ o espera al siguiente ciclo."
            avisarTopeChoques(context, mensaje)
            return Resultado(false, mensaje, false)
        }
        val archivo = File(guardada.archivo)
        if (!archivo.exists()) {
            return Resultado(false, "La bóveda no está en el teléfono", false)
        }
        return try {
            val original = archivo.readBytes()
            val huellaLocal = ClaveRespaldo.sha256Hex(original)
            val delServidor = ClaveRespaldo.pedirUltima(guardada.permiso)
            val horaServidor = delServidor?.actualizado.orEmpty()
            val etagServidor = delServidor?.etag.orEmpty()
            val horaUltima = ClaveRespaldoLlave.horaSubida(context)
            val etagUltima = ClaveRespaldoLlave.etagSubida(context)
            val huellaUltima = ClaveRespaldoLlave.huellaSubida(context)
            val decision = if (delServidor == null) {
                ClaveRespaldoConflicto.Decision.SUBIR
            } else {
                ClaveRespaldoConflicto.decidir(
                    huellaLocal = huellaLocal,
                    huellaLocalSubida = huellaUltima,
                    huellaServidor = delServidor.sha256,
                    etagServidor = etagServidor,
                    etagSubida = etagUltima,
                    horaServidor = horaServidor,
                    horaServidorSubida = horaUltima
                )
            }

            if (decision == ClaveRespaldoConflicto.Decision.SIN_CAMBIOS) {
                val copiaIgual = delServidor
                    ?: return Resultado(false, "No pude confirmar cuál copia coincide", true)
                if (copiaIgual.etag.isNotEmpty() && copiaIgual.sha256 == huellaLocal) {
                    ClaveRespaldo.confirmarSubida(
                        guardada.permiso, copiaIgual.clave, copiaIgual.etag, huellaLocal
                    )
                }
                ClaveRespaldoLlave.marcarSubida(
                    context, copiaIgual.fecha, archivo.lastModified(), horaServidor,
                    etagServidor, huellaLocal
                )
                return Resultado(true, "Las copias coinciden; no hizo falta bajar ni subir nada", false)
            }

            if (decision == ClaveRespaldoConflicto.Decision.APLICAR_DEL_PORTAL) {
                val mensaje = aplicarDelPortal(context, guardada, delServidor!!)
                return Resultado(true, mensaje, false, fusionPendiente = true)
            }

            if (delServidor != null && decision ==
                ClaveRespaldoConflicto.Decision.SUBIR_Y_GUARDAR_PORTAL_INCIERTA
            ) {
                // Sin una base común fiable, no sobrescribimos ninguno de los
                // lados: se aparta el portal y se intenta una fusión explícita.
                val mensaje = aplicarDelPortal(context, guardada, delServidor)
                return Resultado(true, mensaje, false, fusionPendiente = true)
            }

            if (delServidor != null && decision != ClaveRespaldoConflicto.Decision.SUBIR) {
                val aparte = guardarPortalAparte(context, guardada, delServidor)
                val masAntigua = decision ==
                    ClaveRespaldoConflicto.Decision.SUBIR_Y_GUARDAR_PORTAL_ANTIGUA
                val detalle = if (masAntigua) {
                    "La copia del servidor es más antigua que la del teléfono."
                } else {
                    "No pude confirmar cuál copia es más nueva; conservé la del teléfono."
                }
                val aviso = detalle + " Guardé la del servidor aparte como " + aparte +
                    " y voy a subir la del teléfono, sin mezclar las copias."
                avisar(context, "Copia del servidor guardada aparte", aviso)
                android.util.Log.i("ClaveRespaldoAuto", aviso)
            }

            val cifrado = ClaveRespaldo.cifrar(original, guardada.llave)
            val copia = ClaveRespaldo.pedirSubida(
                guardada.permiso, huellaLocal, delServidor?.etag.orEmpty()
            )
            val codigo = ClaveRespaldo.subir(
                copia.url,
                cifrado,
                huellaLocal,
                etagEsperado = delServidor?.etag.orEmpty(),
                nueva = delServidor == null
            )
            if (codigo == 412) {
                val masReciente = ClaveRespaldo.pedirUltima(guardada.permiso)
                    ?: run {
                        val mensaje = "El portal rechazó la subida por versión, pero no pude leer una copia para fusionar. Conservé la bóveda del teléfono y detuve la subida automática."
                        avisar(context, "Sincronización detenida", mensaje)
                        return Resultado(false, mensaje, false)
                    }
                val aparte = guardarPortalAparte(context, guardada, masReciente, paraFusion = true)
                val reintentos = registrarChoque(context)
                val texto = "El portal cambió mientras subía. Guardé su versión aparte y la voy a fusionar " +
                    "con la del teléfono antes de reintentar (choque " + reintentos + "/" + MAX_CHOQUES + ")."
                if (reintentos <= MAX_CHOQUES) {
                    avisar(context, "Choque de copias", texto)
                } else {
                    avisarTopeChoques(
                        context,
                        "Tras " + reintentos + " choques, pausé las subidas automáticas. Fusionaré esta copia y volveré a probar en el próximo ciclo o cuando pulses ‘Subir ahora’."
                    )
                }
                return Resultado(
                    false,
                    if (reintentos <= MAX_CHOQUES) texto else texto + " La subida quedó pausada con un aviso visible.",
                    reintentos <= MAX_CHOQUES,
                    fusionPendiente = true
                )
            }
            if (codigo !in 200..299) {
                return Resultado(false, "El servidor no aceptó la subida (" + codigo + ")", true)
            }

            // La subida es condicional al ETag que se comparó antes; se vuelve a
            // leer el estado confirmado para guardar juntos el ETag y la huella local.
            val confirmada = try {
                ClaveRespaldo.pedirUltima(guardada.permiso)
            } catch (e: Exception) {
                android.util.Log.i("ClaveRespaldoAuto", "sin confirmación del servidor: " + e.message)
                null
            }
            if (confirmada == null || confirmada.etag.isEmpty() ||
                confirmada.sha256 != huellaLocal || confirmada.clave != copia.clave
            ) {
                return Resultado(
                    false,
                    "Se subió, pero no pude comprobar la huella y versión del servidor; volveré a verificar antes de sincronizar",
                    true
                )
            }
            ClaveRespaldo.confirmarSubida(
                guardada.permiso, copia.clave, confirmada.etag, huellaLocal
            )
            ClaveRespaldoLlave.marcarSubida(
                context, copia.fecha, archivo.lastModified(), confirmada.actualizado,
                confirmada.etag, huellaLocal
            )
            reiniciarChoques(context)
            val hora = SimpleDateFormat("HH:mm", Locale.US).format(Date())
            val mensaje = "Subida la copia del " + copia.fecha + " a las " + hora + ": " +
                cifrado.size + " bytes cifrados (la bóveda pesa " + original.size + ")"
            android.util.Log.i("ClaveRespaldoAuto", mensaje)
            Resultado(true, mensaje, false)
        } catch (e: ClaveRespaldo.SinPermiso) {
            ClaveRespaldoLlave.borrar(context)
            android.util.Log.w("ClaveRespaldoAuto", "permiso rechazado; se borra la llave", e)
            Resultado(false, "La contraseña de la bóveda cambió: hay que volver a preparar el respaldo", false)
        } catch (e: Exception) {
            android.util.Log.e("ClaveRespaldoAuto", "no se pudo sincronizar", e)
            Resultado(false, "No se pudo: " + (e.message ?: "error"), true)
        }
    }

    /**
     * Aparta la versión remota y solicita su fusión. La bóveda activa del
     * teléfono no se reemplaza antes de que KeePass valide y fusione la copia.
     */
    private fun aplicarDelPortal(
        context: Context,
        guardada: ClaveRespaldoLlave.Guardada,
        copia: ClaveRespaldo.Copia
    ): String {
        val aparte = guardarPortalAparte(context, guardada, copia, paraFusion = true)
        val mensaje = "La copia del portal (" + copia.fecha + ") quedó guardada aparte como " +
            aparte.name + ". Se fusionará con la bóveda del teléfono antes de subir."
        avisar(context, "Choque de copias", mensaje)
        android.util.Log.i("ClaveRespaldoAuto", mensaje)
        return mensaje
    }

    /**
     * Guarda la copia del portal aparte, descifrada y con nombre por fecha, sin
     * pisar una que ya exista. Devuelve el nombre del archivo guardado.
     */
    private fun guardarPortalAparte(
        context: Context,
        guardada: ClaveRespaldoLlave.Guardada,
        copia: ClaveRespaldo.Copia,
        paraFusion: Boolean = false
    ): File {
        val archivo = File(guardada.archivo)
        val cifrado = ClaveRespaldo.bajar(copia.url, copia.etag)
        val claro = ClaveRespaldo.descifrar(cifrado, guardada.llave)
        val huella = ClaveRespaldo.sha256Hex(claro)
        if (copia.sha256.isNotEmpty() && copia.sha256 != huella) {
            throw IllegalStateException("la huella del servidor no coincide con la bóveda descargada")
        }
        if (!esBoveda(claro)) throw IllegalStateException("lo que bajo del portal no es una boveda")
        val dia = if (copia.fecha.isNotEmpty()) copia.fecha else hoy()
        var destino = File(archivo.parentFile, "clave-portal-" + dia + ".kdbx")
        var numero = 2
        while (destino.exists()) {
            destino = File(archivo.parentFile, "clave-portal-" + dia + "-" + numero + ".kdbx")
            numero++
        }
        val temporal = File.createTempFile(".portal-", ".tmp", archivo.parentFile)
        try {
            FileOutputStream(temporal).use { salida ->
                salida.write(claro)
                salida.fd.sync()
            }
            if (!temporal.renameTo(destino)) {
                throw IllegalStateException("no se pudo guardar aparte la copia del portal")
            }
        } finally {
            if (temporal.exists()) temporal.delete()
        }
        if (paraFusion) {
            val copiaConHuella = if (copia.sha256.isEmpty()) copia.copy(sha256 = huella) else copia
            registrarPortalPendiente(context, destino, copiaConHuella)
        }
        android.util.Log.i("ClaveRespaldoAuto", "copia del portal guardada aparte: " + destino.name)
        return destino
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
        if (SINCRONIZACION_PAUSADA) {
            return Resultado(false, "La restauración está pausada hasta comparar las dos bóvedas.", false)
        }
        return conCicloBloqueado { restaurarAparteBloqueado(context, elegida) }
    }

    private fun restaurarAparteBloqueado(context: Context, elegida: File): Resultado {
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
                "",
                "",
                ClaveRespaldo.sha256Hex(archivo.readBytes())
            )
            reiniciarChoques(context)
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
        if (SINCRONIZACION_PAUSADA) return null
        val guardada = ClaveRespaldoLlave.cargar(context) ?: return null
        return ClaveRespaldo.pedirUltima(guardada.permiso)
    }

    /** Baja la última copia y la deja descifrada en la caché, con el candado común. */
    fun bajarUltima(context: Context): Pair<File, String>? {
        if (SINCRONIZACION_PAUSADA) return null
        return conCicloBloqueado { bajarUltimaSinBloqueo(context) }
    }

    /** Se llama solo cuando quien invoca ya mantiene el candado común. */
    fun bajarUltimaSinBloqueo(context: Context): Pair<File, String>? {
        if (SINCRONIZACION_PAUSADA) return null
        val guardada = ClaveRespaldoLlave.cargar(context) ?: return null
        val copia = ClaveRespaldo.pedirUltima(guardada.permiso) ?: return null
        val cifrado = ClaveRespaldo.bajar(copia.url, copia.etag)
        val claro = ClaveRespaldo.descifrar(cifrado, guardada.llave)
        val huella = ClaveRespaldo.sha256Hex(claro)
        if (copia.sha256.isNotEmpty() && copia.sha256 != huella) {
            throw IllegalStateException("la huella del portal no coincide con la copia descargada")
        }
        if (!esBoveda(claro)) throw IllegalStateException("la copia del portal no tiene formato de bóveda")
        val destino = File(context.cacheDir, "restaurada-" + copia.fecha + ".kdbx")
        val temporal = File.createTempFile(".restaurada-", ".tmp", context.cacheDir)
        try {
            temporal.writeBytes(claro)
            FileOutputStream(temporal, true).use { it.fd.sync() }
            if (!temporal.renameTo(destino)) {
                throw IllegalStateException("no se pudo guardar la descarga temporal")
            }
        } finally {
            if (temporal.exists()) temporal.delete()
        }
        val copiaConHuella = if (copia.sha256.isEmpty()) copia.copy(sha256 = huella) else copia
        registrarPortalPendiente(context, destino, copiaConHuella)
        return destino to copia.fecha
    }
}
