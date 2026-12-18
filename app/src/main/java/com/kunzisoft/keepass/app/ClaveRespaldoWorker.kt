package com.kunzisoft.keepass.app

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * El trabajo diario del respaldo. No muestra nada: si falla, se reintenta más
 * tarde y ya está. Lo único que deja es una línea en el registro, para poder
 * mirar qué pasó cuando haga falta.
 */
class ClaveRespaldoWorker(
    appContext: Context,
    parametros: WorkerParameters
) : Worker(appContext, parametros) {

    override fun doWork(): Result {
        val contexto = applicationContext
        if (!ClaveRespaldoAuto.activo(contexto)) {
            android.util.Log.i("ClaveRespaldoAuto", "trabajo: el respaldo automatico esta apagado")
            return Result.success()
        }
        // Solo se sube si la boveda cambio desde la ultima copia. Asi el trabajo
        // de cada 15 minutos no gasta red ni datos cuando no hay nada nuevo.
        val ruta = ClaveRespaldoLlave.archivoGuardado(contexto)
        val archivo = java.io.File(ruta)
        if (ruta.isEmpty() || !archivo.exists()) {
            android.util.Log.i("ClaveRespaldoAuto", "trabajo: no hay boveda que subir")
            return Result.success()
        }
        if (archivo.lastModified() <= ClaveRespaldoLlave.subidaMtime(contexto)) {
            android.util.Log.i("ClaveRespaldoAuto", "trabajo: la boveda no cambio, no se sube")
            return Result.success()
        }
        if (!ClaveRespaldoLlave.hayLlave(contexto)) {
            // Antes se iba en silencio. Ahora se apunta el intento y se
            // reintenta: lo mas normal es que el telefono este bloqueado y la
            // llave no se pueda abrir hasta que se desbloquee.
            val mensaje = "No se pudo subir: la llave del telefono no se pudo abrir (bloqueado)"
            ClaveRespaldoLlave.marcarIntento(contexto, hora(), mensaje)
            android.util.Log.i("ClaveRespaldoAuto", "trabajo: " + mensaje)
            return Result.retry()
        }
        val resultado = ClaveRespaldoAuto.subir(contexto)
        ClaveRespaldoLlave.marcarIntento(contexto, hora(), resultado.mensaje)
        android.util.Log.i("ClaveRespaldoAuto", "trabajo: " + resultado.mensaje)
        return when {
            resultado.ok -> Result.success()
            resultado.reintentar -> Result.retry()
            else -> Result.success()
        }
    }

    /** La hora local, para poder enseñar el ultimo intento en la ventana. */
    private fun hora(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
            .format(java.util.Date())
}
