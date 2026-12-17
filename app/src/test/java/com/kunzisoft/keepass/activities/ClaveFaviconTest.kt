package com.kunzisoft.keepass.activities

import android.graphics.Bitmap
import android.graphics.Color
import com.kunzisoft.keepass.app.ClaveFavicon
import com.kunzisoft.keepass.app.ClaveIconos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/**
 * Los iconos: que un PNG se lea, que un .ico (el formato en el que casi todos
 * los sitios publican el suyo) tambien se lea, y que lo que no es una imagen
 * no rompa nada. La inicial de respaldo tiene que salir siempre.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class ClaveFaviconTest {

    @Test
    fun leeUnPngTalCual() {
        val mapa = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        mapa.eraseColor(Color.RED)
        val salida = ByteArrayOutputStream()
        mapa.compress(Bitmap.CompressFormat.PNG, 100, salida)
        val leido = ClaveFavicon.decodificarIcono(salida.toByteArray())
        assertNotNull(leido)
        assertEquals(4, leido!!.width)
    }

    @Test
    fun leeUnIcoConBmpDentro() {
        val leido = ClaveFavicon.decodificarIcono(icoDePrueba())
        assertNotNull(leido)
        assertEquals(2, leido!!.width)
        assertEquals(2, leido.height)
        assertEquals(Color.RED, leido.getPixel(0, 0))
    }

    @Test
    fun loQueNoEsImagenNoRompeNada() {
        assertNull(ClaveFavicon.decodificarIcono(ByteArray(0)))
        assertNull(ClaveFavicon.decodificarIcono("no soy un icono".toByteArray()))
        assertNull(ClaveFavicon.decodificarIcono(ByteArray(400) { 7 }))
    }

    @Test
    fun laInicialTieneColorEstableYSeDibuja() {
        val primero = ClaveIconos.color("github.com")
        val segundo = ClaveIconos.color("github.com")
        assertEquals(primero, segundo)
        assertTrue(primero != ClaveIconos.color("dropbox.com"))

        val mapa = ClaveIconos.letraBitmap("GitHub", 48, primero)
        assertEquals(48, mapa.width)
        assertEquals(48, mapa.height)
        // Dentro del circulo hay color, y la letra se pinta en blanco encima.
        assertTrue(Color.alpha(mapa.getPixel(24, 6)) > 0)
        var hayBlanco = false
        for (x in 0 until 48) {
            for (y in 0 until 48) {
                if (mapa.getPixel(x, y) == Color.WHITE) hayBlanco = true
            }
        }
        assertTrue(hayBlanco)
    }

    /** ICO de 2x2 con un BMP de 32 bits dentro, como los favicon.ico viejos. */
    private fun icoDePrueba(): ByteArray {
        val ancho = 2
        val alto = 2
        val fila = ancho * 4
        val dib = ByteArray(40 + fila * alto)
        escribirInt(dib, 0, 40)
        escribirInt(dib, 4, ancho)
        escribirInt(dib, 8, alto * 2)
        escribirShort(dib, 12, 1)
        escribirShort(dib, 14, 32)
        escribirInt(dib, 16, 0)
        for (y in 0 until alto) {
            val base = 40 + y * fila
            for (x in 0 until ancho) {
                val p = base + x * 4
                dib[p] = 0
                dib[p + 1] = 0
                dib[p + 2] = 0xFF.toByte()
                dib[p + 3] = 0xFF.toByte()
            }
        }
        val ico = ByteArray(6 + 16 + dib.size)
        ico[2] = 1
        escribirShort(ico, 4, 1)
        ico[6] = ancho.toByte()
        ico[7] = alto.toByte()
        escribirShort(ico, 10, 1)
        escribirShort(ico, 12, 32)
        escribirInt(ico, 14, dib.size)
        escribirInt(ico, 18, 22)
        System.arraycopy(dib, 0, ico, 22, dib.size)
        return ico
    }

    private fun escribirInt(destino: ByteArray, posicion: Int, valor: Int) {
        destino[posicion] = (valor and 0xFF).toByte()
        destino[posicion + 1] = ((valor shr 8) and 0xFF).toByte()
        destino[posicion + 2] = ((valor shr 16) and 0xFF).toByte()
        destino[posicion + 3] = ((valor shr 24) and 0xFF).toByte()
    }

    private fun escribirShort(destino: ByteArray, posicion: Int, valor: Int) {
        destino[posicion] = (valor and 0xFF).toByte()
        destino[posicion + 1] = ((valor shr 8) and 0xFF).toByte()
    }
}
