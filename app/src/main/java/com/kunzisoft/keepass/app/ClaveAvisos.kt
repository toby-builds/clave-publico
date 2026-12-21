package com.kunzisoft.keepass.app

import android.content.Context

/**
 * Los avisos del portal, por Firebase Cloud Messaging.
 *
 * El servidor no manda el contenido de la bóveda ni la contraseña: manda un
 * mensaje de datos que solo dice "hay copia nueva". La app, al recibirlo, hace
 * lo mismo que hace al abrirse: preguntar al servidor, bajarse la copia si es
 * más nueva y recargar la bóveda sin cerrar sesión.
 *
 * El identificador del teléfono (el token de FCM) se guarda aquí y se manda al
 * Worker del respaldo con el mismo permiso que se usa para subir. Si el permiso
 * todavía no está preparado (no se ha abierto la bóveda con la contraseña), se
 * queda guardado y se manda en el siguiente intento.
 */
object ClaveAvisos {

    private const val PREFS = "clave_avisos"
    private const val TOKEN = "token_fcm"
    private const val PAQUETE = "com.cesarronier.clave"
    /** Tema al que se suscribe la app. Uno propio, para no mezclar con Recordatorios. */
    const val TEMA = "clave"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun guardarToken(context: Context, token: String) {
        if (token.isEmpty()) return
        prefs(context).edit().putString(TOKEN, token).apply()
        android.util.Log.i("ClaveAvisos", "token guardado (" + token.length + " caracteres)")
    }

    fun token(context: Context): String =
        prefs(context).getString(TOKEN, "").orEmpty()

    /**
     * Se asegura de que el telefono esta suscrito y de que el servidor sabe su
     * identificador. Se llama al abrir la boveda: asi funciona tambien cuando
     * el identificador ya existia de antes y Firebase no vuelve a avisar.
     */
    fun asegurarSuscripcion(context: Context) {
        if (ClaveRespaldoAuto.sincronizacionPausada()) return
        try {
            val fb = com.google.firebase.messaging.FirebaseMessaging.getInstance()
            fb.subscribeToTopic(TEMA)
            fb.token.addOnSuccessListener { nuevo ->
                guardarToken(context, nuevo)
                enviarTokenAlServidor(context)
            }.addOnFailureListener { error ->
                android.util.Log.w("ClaveAvisos", "sin identificador de avisos", error)
            }
        } catch (e: Exception) {
            // Sin configuracion de Firebase no hay avisos: la app sigue igual.
            android.util.Log.i("ClaveAvisos", "sin Firebase: " + e.message)
        }
    }

    /** Manda el token al Worker del respaldo, en su hilo. */
    fun enviarTokenAlServidor(context: Context) {
        if (ClaveRespaldoAuto.sincronizacionPausada()) return
        val token = token(context)
        if (token.isEmpty()) return
        val contexto = context.applicationContext
        Thread {
            val guardada = ClaveRespaldoLlave.cargar(contexto)
            if (guardada == null) {
                android.util.Log.i("ClaveAvisos", "sin permiso todavia: el token espera")
                return@Thread
            }
            try {
                val ok = ClaveRespaldo.registrarDispositivo(guardada.permiso, token, PAQUETE)
                android.util.Log.i("ClaveAvisos", "token enviado al servidor=" + ok)
            } catch (e: Exception) {
                android.util.Log.w("ClaveAvisos", "no se pudo mandar el token", e)
            }
        }.start()
    }

    /**
     * Llega un aviso: se aplica en el acto. Baja la copia del portal si es más
     * nueva y avisa a la pantalla para que recargue la bóveda sin cerrarla.
     */
    fun alLlegarAviso(context: Context) {
        val contexto = context.applicationContext
        if (!ClaveRespaldoAuto.activo(contexto)) return
        Thread {
            try {
                // Mismo camino que el boton "Subir ahora": pregunta al servidor
                // y, si la copia del portal es mas nueva, la pone y recarga la
                // boveda sin cerrar la sesion.
                val resultado = ClaveRespaldoAuto.subir(contexto)
                android.util.Log.i("ClaveAvisos", "aviso aplicado: " + resultado.mensaje)
                if (!resultado.ok) {
                    // Con el telefono bloqueado la llave no se puede abrir; se
                    // deja pedido y el trabajo lo reintenta con su espera.
                    ClaveRespaldoAuto.preguntarAlServidor(contexto)
                }
            } catch (e: Exception) {
                android.util.Log.w("ClaveAvisos", "no se pudo aplicar el aviso", e)
                ClaveRespaldoAuto.preguntarAlServidor(contexto)
            }
        }.start()
    }
}
