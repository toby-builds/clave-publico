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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class)
class ClaveUnlockRenderTest {

    private fun render(create: Boolean, file: String) {
        if (!create) {
            val vault = File(RuntimeEnvironment.getApplication().filesDir, "vault.kdbx")
            vault.parentFile?.mkdirs()
            vault.writeBytes(ByteArray(64) { 7 })
        }
        val intent = ClaveUnlockActivity.intent(RuntimeEnvironment.getApplication(), create)
        val activity = Robolectric.buildActivity(ClaveUnlockActivity::class.java, intent).setup().get()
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
        val out = File(file)
        FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.exists() && out.length() > 1000)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun creaEnOscuro() = render(create = true, file = "/tmp/clave-crear-oscuro.png")

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun desbloqueaEnOscuro() = render(create = false, file = "/tmp/clave-entrar-oscuro.png")

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun creaEnClaro() = render(create = true, file = "/tmp/clave-crear-claro.png")

    @Test
    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    fun desbloqueaEnClaro() = render(create = false, file = "/tmp/clave-entrar-claro.png")
}
