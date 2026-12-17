package com.kunzisoft.keepass.credentialprovider.activity

import android.content.Context
import android.content.Intent

/**
 * El encargo que quedó a medias porque había que abrir la bóveda.
 *
 * Cuando el autocompletado o una llave de acceso llegan con la bóveda cerrada,
 * se guarda aquí la petición, se abre la pantalla de Clave (huella o
 * contraseña) y al terminar se vuelve a la pantalla que la pidió con el mismo
 * encargo. Así no se pierde la petición ni se enseña la pantalla heredada.
 */
object ClaveVolverA {

    @Volatile
    private var pendiente: Intent? = null

    fun guardar(intent: Intent?) {
        pendiente = intent?.let { Intent(it) }
    }

    fun hay(): Boolean = pendiente != null

    /** El encargo guardado, ya copiado, o null si no había ninguno. */
    fun tomar(context: Context): Intent? {
        val guardado = pendiente ?: return null
        pendiente = null
        return Intent(guardado).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun olvidar() {
        pendiente = null
    }
}
