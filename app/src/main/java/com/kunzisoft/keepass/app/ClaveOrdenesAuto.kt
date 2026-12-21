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
    // Este candidato no debe recibir ni aplicar ordenes remotas mientras las
    // dos copias de la bóveda sigan sin comparar.
    private const val PAUSADA = true

    private fun restricciones(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

    /** Deja programada la revision de la cola. Llamarlo dos veces no duplica nada. */
    fun programar(context: Context) {
        if (PAUSADA) {
            cancelar(context)
            return
        }
        val peticion = PeriodicWorkRequestBuilder<ClaveOrdenesWorker>(15, TimeUnit.MINUTES)
            .setConstraints(restricciones())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            TRABAJO, ExistingPeriodicWorkPolicy.KEEP, peticion
        )
        android.util.Log.i("ClaveOrdenes", "revision de la cola programada cada 15 minutos")
    }

    fun pausada(): Boolean = PAUSADA

    fun cancelar(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(TRABAJO)
    }

    /**
     * Revisa la cola ya, sin esperar al ciclo de 15 minutos: al abrir la app y
     * cuando se toca "Revisar ahora" en Ajustes. Devuelve cuantas entradas
     * escribio. Nunca lanza: si algo falla, la app sigue como estaba.
     *
     * Cuando escribe algo avisa con el mismo recado que usa el respaldo al
     * dejar la copia del portal, para que la lista abierta se relea sola y la
     * entrada aparezca sin cerrar sesion.
     */
    fun revisarAhora(contexto: Context): Int {
        if (PAUSADA) return 0
        val escritas = try {
            ClaveOrdenes.procesar(contexto)
        } catch (e: Exception) {
            android.util.Log.w("ClaveOrdenes", "la revision a mano fallo", e)
            0
        }
        if (escritas > 0) {
            try {
                contexto.sendBroadcast(
                    android.content.Intent(com.kunzisoft.keepass.utils.RESPALDO_APLICADO_ACTION)
                        .setPackage(contexto.packageName)
                )
            } catch (e: Exception) {
                android.util.Log.w("ClaveOrdenes", "no se pudo avisar de la entrada nueva", e)
            }
        }
        return escritas
    }
}
