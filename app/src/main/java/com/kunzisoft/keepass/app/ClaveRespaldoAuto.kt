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
    private const val TRABAJO_YA = "clave-respaldo-ahora"
    /** Segundos de espera tras un cambio antes de subir. */
    private const val ESPERA_TRAS_CAMBIO = 10L
    private const val PREFS = "clave_respaldo"
    private const val ACTIVO = "activo"

    /** Lo que pasó al subir, para el registro y para la ventana del respaldo. */
    class Resultado(val ok: Boolean, val mensaje: String, val reintentar: Boolean)

    /**
     * Apagado de fábrica: la app no manda nada a ningun sitio por su cuenta
     * hasta que la subida este probada contra el servidor del usuario.
     */
    fun activo(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(ACTIVO, false)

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
        android.util.Log.i("ClaveRespaldoAuto", "copia diaria programada")
    }

    fun cancelar(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO)
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO_YA)
    }

    /**
     * Si hoy todavía no hay copia, la sube ya en segundo plano. Se llama al
     * abrir la bóveda: así el primer día no hay que esperar a la hora que el
     * sistema elija para el trabajo diario.
     */
    fun subirSiToca(context: Context) {
        if (!activo(context)) return
        val guardada = ClaveRespaldoLlave.cargar(context) ?: return
        val archivo = java.io.File(guardada.archivo)
        if (!archivo.exists()) return
        // Se sube cuando el archivo ha cambiado de verdad, no solo una vez al
        // día: si añade una contraseña después de la copia de hoy, sube esa
        // misma tarde. La fecha del archivo se apunta al subir, así no hay
        // forma de perder un cambio por comparar relojes.
        if (archivo.lastModified() <= ClaveRespaldoLlave.subidaMtime(context)) return
        val peticion = OneTimeWorkRequestBuilder<ClaveRespaldoWorker>()
            .setConstraints(restricciones())
            // Unos segundos de espera: si guarda cinco cosas seguidas, sube una
            // vez con todo, no cinco.
            .setInitialDelay(ESPERA_TRAS_CAMBIO, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            TRABAJO_YA, ExistingWorkPolicy.REPLACE, peticion
        )
        android.util.Log.i("ClaveRespaldoAuto", "copia de hoy pedida")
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
            val original = archivo.readBytes()
            val cifrado = ClaveRespaldo.cifrar(original, guardada.llave)
            val copia = ClaveRespaldo.pedirSubida(guardada.permiso)
            val codigo = ClaveRespaldo.subir(copia.url, cifrado)
            if (codigo !in 200..299) {
                return Resultado(false, "El servidor no aceptó la subida (" + codigo + ")", true)
            }
            ClaveRespaldoLlave.marcarSubida(context, copia.fecha, archivo.lastModified())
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
