package com.kunzisoft.keepass.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.LruCache
import java.util.Locale

/**
 * Lo que se dibuja cuando no hay icono del sitio: la inicial de la entrada en
 * un circulo de color estable.
 *
 * Antes todas las entradas de inicio de sesion mostraban la misma silueta de
 * persona, asi que no se distinguian de un vistazo. El color sale del propio
 * nombre: la misma entrada tiene siempre el mismo color, tambien sin red y
 * tambien despues de reiniciar la app.
 */
object ClaveIconos {

    private val COLORES = intArrayOf(
        0xFF6D4AFF.toInt(),
        0xFF2F7D6B.toInt(),
        0xFFB4532A.toInt(),
        0xFF2C6BB3.toInt(),
        0xFF8A3E9E.toInt(),
        0xFF3F7A2E.toInt(),
        0xFFB03A5B.toInt(),
        0xFF3A5A8C.toInt()
    )

    private val cache = LruCache<String, Bitmap>(48)

    /**
     * Vacia lo dibujado. Se llama cuando se cambia un icono: las llaves de la
     * cache llevan el nombre de la entrada, asi que sin esto el icono nuevo de
     * una entrada salia con la imagen vieja que ya estaba dibujada.
     */
    fun limpiar() {
        cache.evictAll()
    }

    /** El color no cambia entre arranques: sale del propio texto. */
    fun color(semilla: String): Int {
        if (semilla.isEmpty()) return COLORES[0]
        return COLORES[(semilla.hashCode() and 0x7fffffff) % COLORES.size]
    }

    fun letra(texto: String): String {
        val limpio = texto.trim()
        return if (limpio.isEmpty()) "?" else limpio.substring(0, 1).uppercase(Locale.ENGLISH)
    }

    /**
     * El icono del sitio dentro del mismo circulo que la inicial: llena el
     * circulo y se recorta con el, para que todos pesen lo mismo a la vista.
     */
    fun iconoRedondo(origen: Bitmap, ladoPx: Int, relleno: Int, llave: String): Bitmap {
        val lado = if (ladoPx < 8) 8 else ladoPx
        val clave = "r|" + llave + "|" + lado
        cache.get(clave)?.let { return it }

        val salida = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(salida)
        val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        pincel.style = Paint.Style.FILL
        pincel.color = relleno
        lienzo.drawCircle(lado / 2f, lado / 2f, lado / 2f, pincel)

        val recorte = android.graphics.Path()
        recorte.addCircle(lado / 2f, lado / 2f, lado / 2f, android.graphics.Path.Direction.CW)
        lienzo.save()
        lienzo.clipPath(recorte)
        // El icono llena el circulo y se recorta con el: asi los sitios que
        // traen su propio fondo cuadrado (Dropbox, Xbox, DIAN) quedan redondos
        // como los que ya vienen con transparencia. Se deja un 8 % de margen
        // para no comerse el borde del dibujo.
        val caja = lado * 0.92f
        val mayor = if (origen.width > origen.height) origen.width else origen.height
        val escala = if (mayor > 0) caja / mayor else 1f
        val ancho = origen.width * escala
        val alto = origen.height * escala
        val izquierda = (lado - ancho) / 2f
        val arriba = (lado - alto) / 2f
        val destino = android.graphics.RectF(izquierda, arriba, izquierda + ancho, arriba + alto)
        lienzo.drawBitmap(origen, null, destino, Paint(Paint.FILTER_BITMAP_FLAG))
        lienzo.restore()

        cache.put(clave, salida)
        return salida
    }

    /** Circulo de color con la inicial, del tamaño pedido en pixeles. */
    /** Un circulo liso, para el fondo de los iconos del cajon. */
    fun circuloBitmap(ladoPx: Int, fondo: Int): Bitmap {
        val lado = if (ladoPx < 8) 8 else ladoPx
        val llave = "c|" + Integer.toHexString(fondo) + "|" + lado
        cache.get(llave)?.let { return it }
        val mapa = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(mapa)
        val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        pincel.color = fondo
        lienzo.drawCircle(lado / 2f, lado / 2f, lado / 2f, pincel)
        cache.put(llave, mapa)
        return mapa
    }

    /**
     * Si el icono del sitio es blanco, negro o gris no aporta nada de color y la
     * fila parece apagada: en ese caso se queda la inicial con color, como en la
     * lista de Proton. Los logos de verdad (con su color) se respetan.
     */
    fun sinColor(origen: Bitmap): Boolean {
        var muestras = 0
        var conColor = 0
        val paso = (minOf(origen.width, origen.height) / 12).coerceAtLeast(1)
        var y = 0
        while (y < origen.height) {
            var x = 0
            while (x < origen.width) {
                val pixel = try {
                    origen.getPixel(x, y)
                } catch (e: Exception) {
                    return false
                }
                if (Color.alpha(pixel) > 40) {
                    muestras++
                    val rojo = Color.red(pixel)
                    val verde = Color.green(pixel)
                    val azul = Color.blue(pixel)
                    val alto = maxOf(rojo, verde, azul)
                    val bajo = minOf(rojo, verde, azul)
                    if (alto - bajo > 40) conColor++
                }
                x += paso
            }
            y += paso
        }
        return muestras > 0 && conColor * 100 / muestras < 12
    }

    fun letraBitmap(texto: String, ladoPx: Int, fondo: Int): Bitmap {
        val lado = if (ladoPx < 8) 8 else ladoPx
        val llave = letra(texto) + "|" + Integer.toHexString(fondo) + "|" + lado
        cache.get(llave)?.let { return it }

        val mapa = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(mapa)
        val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        pincel.style = Paint.Style.FILL
        pincel.color = fondo
        lienzo.drawCircle(lado / 2f, lado / 2f, lado / 2f, pincel)

        pincel.color = Color.WHITE
        pincel.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        pincel.textSize = lado * 0.44f
        pincel.textAlign = Paint.Align.CENTER
        val metricas = pincel.fontMetrics
        val y = lado / 2f - (metricas.ascent + metricas.descent) / 2f
        lienzo.drawText(letra(texto), lado / 2f, y, pincel)

        cache.put(llave, mapa)
        return mapa
    }
}
