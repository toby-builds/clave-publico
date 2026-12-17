package com.kunzisoft.keepass.activities

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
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
 * Comprobación de que se puede dibujar la interfaz a un PNG sin emulador
 * (Robolectric con gráficos nativos). Si esto funciona, las pantallas nuevas
 * se pueden revisar a ojo antes de mandar un APK.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class RenderCapabilityTest {

    @Test
    fun dibujaUnaVistaAUnPng() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#191927"))
            setPadding(48, 96, 48, 48)
            addView(TextView(activity).apply {
                text = "Clave"
                setTextColor(Color.WHITE)
                textSize = 28f
            })
            addView(TextView(activity).apply {
                text = "Prueba de dibujo sin emulador"
                setTextColor(Color.parseColor("#A779FF"))
                textSize = 16f
            })
        }

        val w = 1080
        val h = 400
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, w, h)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))

        val out = File("/tmp/render-test.png")
        FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

        assertTrue("el PNG tiene que existir y pesar algo", out.exists() && out.length() > 1000)
        assertTrue("el fondo tiene que ser el azul oscuro", bitmap.getPixel(5, 5) == Color.parseColor("#191927"))
    }
}
