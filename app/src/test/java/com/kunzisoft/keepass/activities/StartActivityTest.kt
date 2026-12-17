package com.kunzisoft.keepass.activities

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Comprueba el arranque sin emulador: al abrir la app se va directo a la
 * pantalla de la clave, sin lista de archivos ni pantallas de KeePassDX.
 *
 * Tambien sirve de red: si algo de la ventana revienta al crear la pantalla
 * (fue el fallo de la 0.5.13), esta prueba se cae.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StartActivityTest {

    @Test
    fun arrancaEnLaPantallaDeLaClave() {
        val controller = Robolectric.buildActivity(StartActivity::class.java).setup()
        val activity = controller.get()

        val siguiente = shadowOf(activity).nextStartedActivity
        assertNotNull("al arrancar tiene que abrir otra pantalla", siguiente)
        assertEquals(
            "la pantalla que se abre es la de la clave",
            ClaveUnlockActivity::class.java.name,
            siguiente.component?.className
        )
    }
}
