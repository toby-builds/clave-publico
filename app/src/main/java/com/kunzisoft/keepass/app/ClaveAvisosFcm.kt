package com.kunzisoft.keepass.app

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * El servicio que despierta a Clave cuando el portal escribe.
 *
 * Son mensajes de datos, sin bloque de notificación: el aviso que suena lo pinta
 * la app cuando ya ha aplicado el cambio, para no avisar de algo que no está.
 */
class ClaveAvisosFcm : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        ClaveAvisos.guardarToken(this, token)
        ClaveAvisos.enviarTokenAlServidor(this)
        // Tema propio de Clave: el servidor manda ahi y no se mezcla con los
        // avisos de Recordatorios.
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance()
                .subscribeToTopic(ClaveAvisos.TEMA)
        } catch (e: Exception) {
            android.util.Log.w("ClaveAvisos", "no se pudo suscribir al tema", e)
        }
    }

    override fun onMessageReceived(mensaje: RemoteMessage) {
        // El contenido no importa: el aviso solo dice "hay copia nueva".
        android.util.Log.i(
            "ClaveAvisos",
            "aviso recibido: " + mensaje.data.keys.joinToString(",")
        )
        ClaveAvisos.alLlegarAviso(this)
    }
}
