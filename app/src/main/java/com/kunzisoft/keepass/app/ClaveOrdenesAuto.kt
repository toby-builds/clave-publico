package com.kunzisoft.keepass.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * La cola de ordenes de Instinct, con su propio trabajo de cada 15 minutos.
 *
 * Va aparte del respaldo a proposito: las ordenes se miran aunque Toby tenga el
 * respaldo automatico apagado. Lo unico que hace falta es que la app se haya
 * abierto una vez (para que el sistema programe el trabajo) y que el telefono
 * tenga red.
 */
object ClaveOrdenesAuto {

    private const val TRABAJO = "clave-ordenes-cada-15"

    private fun restricciones(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    /** Deja programada la revision de la cola. Llamarlo dos veces no duplica nada. */
    fun programar(context: Context) {
        val peticion = PeriodicWorkRequestBuilder<ClaveOrdenesWorker>(15, TimeUnit.MINUTES)
            .setConstraints(restricciones())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            TRABAJO, ExistingPeriodicWorkPolicy.KEEP, peticion
        )
        android.util.Log.i("ClaveOrdenes", "revision de la cola programada cada 15 minutos")
    }

    fun cancelar(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO)
    }
}
