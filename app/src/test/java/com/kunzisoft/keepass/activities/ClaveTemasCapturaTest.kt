package com.kunzisoft.keepass.activities

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.kunzisoft.keepass.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Claro y oscuro, con las dos barras del sistema dentro de la captura.
 *
 * Comprueba las cuatro causas del borde, una por una:
 * 1. ningun tema pinta las barras: statusBarColor y navigationBarColor quedan
 *    transparentes (los pone asi WindowCompat.enableEdgeToEdge);
 * 2. hay edge-to-edge: el contenido se aparta con los insets reales;
 * 3. el contraste forzado del sistema esta apagado;
 * 4. la ventana entera esta pintada con el color de fondo.
 * Y al final mide los pixeles de arriba, del medio y de abajo: los tres iguales.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class)
class ClaveTemasCapturaTest {

    private fun captura(destino: String, informe: String) {
        val activity = Robolectric.buildActivity(VaultListActivity::class.java).setup().get()
        val fondo = activity.getColor(R.color.clave_bg)
        val raiz = activity.findViewById<View>(R.id.clave_root)

        // 1. ninguna barra con color propio
        assertEquals("statusBarColor", Color.TRANSPARENT, activity.window.statusBarColor)
        assertEquals("navigationBarColor", Color.TRANSPARENT, activity.window.navigationBarColor)
        // 3. contraste forzado apagado
        assertFalse("statusBarContrastEnforced", activity.window.isStatusBarContrastEnforced)
        assertFalse("navigationBarContrastEnforced", activity.window.isNavigationBarContrastEnforced)
        // 5. el acento y la superficie de los widgets son los de Clave, no los del tema padre
        val tv = android.util.TypedValue()
        activity.theme.resolveAttribute(com.google.android.material.R.attr.colorPrimary, tv, true)
        assertEquals("colorPrimary", activity.getColor(R.color.clave_accent), tv.data)
        activity.theme.resolveAttribute(com.google.android.material.R.attr.colorSurface, tv, true)
        assertEquals("colorSurface", activity.getColor(R.color.clave_surface), tv.data)
        activity.theme.resolveAttribute(com.google.android.material.R.attr.colorOnSurface, tv, true)
        assertEquals("colorOnSurface", activity.getColor(R.color.clave_text), tv.data)

        // 4. la ventana pintada con el fondo
        assertEquals(fondo, (activity.window.decorView.background as android.graphics.drawable.ColorDrawable).color)

        // 2. los insets apartan el contenido
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 63, 0, 126))
            .build()
        ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets)
        assertEquals("relleno de arriba", 63, raiz.paddingTop)
        assertEquals("relleno de abajo", 126, raiz.paddingBottom)

        val w = 1080
        val h = 2000
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, w, h)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(fondo)
        decor.draw(canvas)

        // Los iconos del sistema, del color que toca segun el fondo (solo decorativos).
        val controlador = ViewCompat.getWindowInsetsController(decor)
        val iconosOscuros = controlador?.isAppearanceLightStatusBars ?: false
        val tinta = if (iconosOscuros) 0xFF1B1B2A.toInt() else 0xFFFFFFFF.toInt()
        val pintura = Paint().apply { color = tinta }
        canvas.drawRect(24f, 22f, 120f, 40f, pintura)
        canvas.drawRect(w - 210f, 24f, w - 150f, 40f, pintura)
        canvas.drawRect(w - 130f, 20f, w - 40f, 44f, pintura)
        val centro = w / 2f
        canvas.drawRect(centro - 90f, h - 74f, centro - 40f, h - 52f, pintura)
        canvas.drawCircle(centro, h - 63f, 11f, pintura)
        canvas.drawRect(centro + 40f, h - 74f, centro + 62f, h - 52f, pintura)

        val salida = File(destino)
        FileOutputStream(salida).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(salida.exists() && salida.length() > 1000)

        // Medicion: los tres pixeles iguales al fondo.
        val arriba = bitmap.getPixel(540, 30)
        val medio = bitmap.getPixel(540, 1000)
        val abajo = bitmap.getPixel(540, h - 30)
        File(informe).writeText(
            "fondo=#%08X arriba=#%08X medio=#%08X abajo=#%08X iconosOscuros=%s"
                .format(fondo, arriba, medio, abajo, iconosOscuros.toString())
        )
        assertEquals("barra de estado", fondo, arriba)
        assertEquals("contenido", fondo, medio)
        assertEquals("barra de navegacion", fondo, abajo)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-notnight-xxhdpi")
    fun listaClaro() {
        captura("/tmp/captura-lista-claro.png", "/tmp/medicion-claro.txt")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun listaOscuro() {
        captura("/tmp/captura-lista-oscuro.png", "/tmp/medicion-oscuro.txt")
    }
}
