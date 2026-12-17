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
        if (!ClaveRespaldoLlave.hayLlave(contexto)) {
            android.util.Log.i("ClaveRespaldoAuto", "trabajo: no hay llave guardada todavia")
            return Result.success()
        }
        val resultado = ClaveRespaldoAuto.subir(contexto)
        android.util.Log.i("ClaveRespaldoAuto", "trabajo: " + resultado.mensaje)
        return when {
            resultado.ok -> Result.success()
            resultado.reintentar -> Result.retry()
            else -> Result.success()
        }
    }
}
