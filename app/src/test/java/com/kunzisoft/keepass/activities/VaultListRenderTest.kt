package com.kunzisoft.keepass.activities

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Dibuja la lista nueva a un PNG, a tamaño de teléfono, para poder revisarla
 * sin emulador. Con datos de ejemplo: es una revisión de diseño.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class VaultListRenderTest {

    @Test
    fun dibujaLaLista() {
        val activity = Robolectric.buildActivity(VaultListActivity::class.java).setup().get()
        val root: View = activity.window.decorView

        val w = 1080
        val h = 2400
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, w, h)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))

        val out = File("/tmp/vault-list.png")
        FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("el PNG tiene que existir", out.exists() && out.length() > 1000)
    }
}
