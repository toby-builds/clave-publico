package com.kunzisoft.keepass.app

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * El trabajo de la cola de ordenes: cada 15 minutos mira si Instinct dejo algo
 * y lo escribe. No muestra nada y no depende del respaldo.
 */
class ClaveOrdenesWorker(
    appContext: Context,
    parametros: WorkerParameters
) : Worker(appContext, parametros) {

    override fun doWork(): Result {
        val contexto = applicationContext
        return try {
            val escritas = ClaveOrdenes.procesar(contexto)
            if (escritas > 0) {
                android.util.Log.i("ClaveOrdenes", "ordenes escritas: " + escritas)
            }
            Result.success()
        } catch (e: Exception) {
            android.util.Log.e("ClaveOrdenes", "el trabajo de la cola fallo", e)
            Result.retry()
        }
    }
}
