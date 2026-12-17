/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 *
 * This file is part of KeePassDX.
 *
 *  KeePassDX is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  KeePassDX is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with KeePassDX.  If not, see <http://www.gnu.org/licenses/>.
 *
 */
package com.kunzisoft.keepass.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors

/**
 * El icono del sitio, pedido al propio sitio y guardado en cache. No pasa por
 * ningun servicio de terceros: el nombre del sitio no sale del telefono mas
 * alla de la propia web.
 *
 * Por que antes no se veia ninguno:
 *  - al manifiesto le faltaba el permiso de INTERNET, asi que cualquier
 *    descarga fallaba en silencio;
 *  - Android no sabe leer .ico (el formato en el que casi todos los sitios
 *    publican su favicon), asi que la descarga llegaba pero no se decodificaba;
 *  - la vista aplicaba un tinte de un solo color, que convertia cualquier
 *    icono en una mancha.
 *
 * Ahora se prueban varias direcciones conocidas (apple-touch-icon, favicon.png,
 * favicon.ico y, si no hay, lo que anuncie el HTML del sitio), se decodifica
 * tambien el .ico y se guarda en cache de memoria y de disco. Si no hay red o
 * no hay icono, la fila dibuja la inicial de la entrada con color estable.
 */
object ClaveFavicon {

    private const val TAG = "ClaveFavicon"

    /**
     * Lado que se busca, en pixeles: 48 dp en una pantalla de 4x. Antes se
     * guardaba a 96 y los sitios que solo publican un favicon de 32 se veian
     * pixelados al crecer (PayPal, IMDb, Reddit). Ahora se busca el archivo mas
     * grande que publique el sitio y solo se reduce si pasa de 512.
     */
    private const val LADO = 192

    /** Lo mas grande que se guarda: mas no se nota a 48 dp y ocupa de balde. */
    private const val LADO_MAXIMO = 512

    /** Tope de bytes por descarga: un icono no pesa mas, y no se gasta datos de mas. */
    private const val MAXIMO = 400 * 1024
    private const val MAXIMO_HTML = 64 * 1024

    private const val TIEMPO = 4000

    private val ejecutor = Executors.newFixedThreadPool(3)
    private val memoria = LruCache<String, Bitmap>(64)

    /** Sitios ya intentados en esta sesion y que no dieron nada: no se repiten. */
    private val fallidos = Collections.synchronizedSet(mutableSetOf<String>())

    /** Sitios con una descarga en marcha, para no pedir el mismo dos veces. */
    private val ocupados = Collections.synchronizedSet(mutableSetOf<String>())

    fun cargar(contexto: Context, sitio: String, alTerminar: (Bitmap?) -> Unit) {
        val host = hostDe(sitio)
        if (host == null) {
            alTerminar(null)
            return
        }
        memoria.get(host)?.let {
            alTerminar(it)
            return
        }
        if (fallidos.contains(host) || ocupados.contains(host)) {
            alTerminar(null)
            return
        }
        val archivo = archivoDe(contexto, host)
        ocupados.add(host)
        ejecutor.execute {
            var mapa = leerDeDisco(archivo)
            if (mapa == null) {
                mapa = descargar(host)
                if (mapa != null) guardarEnDisco(archivo, mapa)
            }
            val resultado = mapa
            ocupados.remove(host)
            if (resultado != null) {
                memoria.put(host, resultado)
            } else {
                fallidos.add(host)
            }
            Handler(Looper.getMainLooper()).post { alTerminar(resultado) }
        }
    }

    /** Borra lo guardado en disco. Se usa cuando se apagan los iconos en Ajustes. */
    fun limpiarCache(contexto: Context) {
        memoria.evictAll()
        fallidos.clear()
        try {
            File(contexto.cacheDir, "favicons2").deleteRecursively()
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo borrar la cache de iconos", e)
        }
    }

    private fun archivoDe(contexto: Context, host: String): File {
        val carpeta = File(contexto.cacheDir, "favicons2")
        if (!carpeta.exists()) carpeta.mkdirs()
        return File(carpeta, host.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".png")
    }

    private fun leerDeDisco(archivo: File): Bitmap? {
        if (!archivo.exists() || archivo.length() <= 0L) return null
        return try {
            BitmapFactory.decodeFile(archivo.absolutePath)
        } catch (e: Exception) {
            null
        }
    }

    private fun guardarEnDisco(archivo: File, mapa: Bitmap) {
        try {
            FileOutputStream(archivo).use { salida ->
                mapa.compress(Bitmap.CompressFormat.PNG, 100, salida)
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo guardar el icono", e)
        }
    }

    private fun hostDe(sitio: String): String? {
        if (sitio.isBlank()) return null
        val conEsquema = if (sitio.startsWith("http")) sitio else "https://$sitio"
        return try {
            URL(conEsquema).host?.lowercase()?.ifEmpty { null }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Prueba las direcciones donde los sitios publican su icono, de la mejor a
     * la peor. Devuelve el primer mapa que se pueda decodificar.
     */
    private fun descargar(host: String): Bitmap? {
        val candidatas = mutableListOf(
            "https://$host/apple-touch-icon.png",
            "https://$host/apple-touch-icon-precomposed.png",
            "https://$host/android-chrome-512x512.png",
            "https://$host/android-chrome-192x192.png",
            "https://$host/apple-touch-icon-180x180.png",
            "https://$host/apple-touch-icon-152x152.png",
            "https://$host/favicon-192x192.png",
            "https://$host/favicon-256.png",
            "https://$host/favicon.png",
            "https://$host/favicon.ico"
        )
        // No se queda con el primero que llega: se prueban unos cuantos y gana el
        // mas grande, que es el que se ve nitido. Se corta en cuanto uno ya sirve.
        var mejor: Bitmap? = null
        var intentos = 0
        fun probar(lista: List<String>) {
            for (url in lista) {
                if (intentos >= 6) return
                val bytes = bajar(url) ?: continue
                val mapa = decodificarIcono(bytes) ?: continue
                intentos++
                val lado = minOf(mapa.width, mapa.height)
                val ladoMejor = mejor?.let { minOf(it.width, it.height) } ?: -1
                if (lado > ladoMejor) mejor = mapa
                if (lado >= LADO) return
            }
        }
        probar(candidatas)
        // Solo si lo de siempre no dio un icono grande se mira el HTML del sitio:
        // asi no se baja la pagina entera por cada entrada.
        val actual = mejor
        if (actual == null || minOf(actual.width, actual.height) < LADO) {
            probar(anunciadosEnHtml(host))
        }
        return mejor?.let { escalarIcono(it) }
    }

    private val ETIQUETA_LINK = Regex("<link[^>]+>", RegexOption.IGNORE_CASE)
    private val ATRIBUTO_REL = Regex("rel\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val ATRIBUTO_HREF = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    private val ATRIBUTO_SIZES = Regex("sizes\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)

    private fun anunciadosEnHtml(host: String): List<String> {
        val html = bajarTexto("https://$host/") ?: return emptyList()
        // Con el tamano que el sitio declara: se prueban primero los grandes.
        val salida = mutableListOf<Pair<Int, String>>()
        ETIQUETA_LINK.findAll(html).forEach { etiqueta ->
            val texto = etiqueta.value
            val rel = ATRIBUTO_REL.find(texto)?.groupValues?.get(1)?.lowercase().orEmpty()
            if (!rel.contains("icon")) return@forEach
            val href = ATRIBUTO_HREF.find(texto)?.groupValues?.get(1) ?: return@forEach
            // Un SVG no se puede dibujar sin una libreria extra: se salta.
            if (href.endsWith(".svg", true)) return@forEach
            val absoluta = absoluta(href.trim(), host) ?: return@forEach
            val declarado = ATRIBUTO_SIZES.find(texto)?.groupValues?.get(1).orEmpty()
            val lado = Regex("(\\d+)\\s*x").find(declarado)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (salida.none { it.second == absoluta }) salida.add(lado to absoluta)
        }
        return salida.sortedByDescending { it.first }.map { it.second }.take(6)
    }

    private fun absoluta(href: String, host: String): String? {
        if (href.isEmpty()) return null
        return when {
            href.startsWith("https://") || href.startsWith("http://") -> href
            href.startsWith("//") -> "https:$href"
            href.startsWith("/") -> "https://$host$href"
            else -> "https://$host/$href"
        }
    }

    private fun bajarTexto(url: String): String? {
        val bytes = bajar(url, MAXIMO_HTML) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    private fun bajar(url: String, maximo: Int = MAXIMO): ByteArray? {
        var conexion: HttpURLConnection? = null
        return try {
            conexion = URL(url).openConnection() as HttpURLConnection
            conexion.connectTimeout = TIEMPO
            conexion.readTimeout = TIEMPO
            conexion.instanceFollowRedirects = true
            conexion.setRequestProperty("User-Agent", "Mozilla/5.0 (Clave)")
            val codigo = conexion.responseCode
            if (codigo < 200 || codigo > 299) {
                null
            } else {
                conexion.inputStream.use { leer(it, maximo) }
            }
        } catch (e: Exception) {
            null
        } finally {
            try {
                conexion?.disconnect()
            } catch (e: Exception) {
                // nada
            }
        }
    }

    private fun leer(entrada: InputStream, maximo: Int): ByteArray {
        val salida = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (total < maximo) {
            val leidos = entrada.read(buffer)
            if (leidos <= 0) break
            val usar = if (leidos < maximo - total) leidos else maximo - total
            salida.write(buffer, 0, usar)
            total += usar
        }
        return salida.toByteArray()
    }

    /**
     * Android entiende PNG, JPEG, GIF, WebP y BMP, pero no ICO. Aqui se abre el
     * contenedor .ico y se saca la imagen de dentro, que casi siempre es un PNG
     * o un BMP pequeño.
     */
    internal fun decodificarIcono(datos: ByteArray): Bitmap? {
        if (datos.size < 8) return null
        if (esIco(datos)) return decodificarIco(datos)
        return try {
            BitmapFactory.decodeByteArray(datos, 0, datos.size)
        } catch (e: Exception) {
            null
        }
    }

    private fun esIco(datos: ByteArray): Boolean =
        datos.size > 6 &&
                datos[0].toInt() == 0 && datos[1].toInt() == 0 &&
                datos[2].toInt() == 1 && datos[3].toInt() == 0

    private fun esPng(datos: ByteArray): Boolean =
        datos.size > 8 &&
                (datos[0].toInt() and 0xFF) == 0x89 &&
                (datos[1].toInt() and 0xFF) == 0x50 &&
                (datos[2].toInt() and 0xFF) == 0x4E &&
                (datos[3].toInt() and 0xFF) == 0x47

    private fun decodificarIco(datos: ByteArray): Bitmap? {
        val cantidad = leerShort(datos, 4)
        if (cantidad <= 0) return null
        var mejorAncho = -1
        var mejorOffset = -1
        var mejorTamano = -1
        for (i in 0 until cantidad) {
            val base = 6 + i * 16
            if (base + 16 > datos.size) break
            val ancho = if (datos[base].toInt() == 0) 256 else datos[base].toInt() and 0xFF
            val tamano = leerInt(datos, base + 8)
            val offset = leerInt(datos, base + 12)
            if (tamano <= 0 || offset <= 0 || offset + tamano > datos.size) continue
            if (ancho > mejorAncho) {
                mejorAncho = ancho
                mejorOffset = offset
                mejorTamano = tamano
            }
        }
        if (mejorOffset < 0 || mejorTamano <= 0) return null
        val imagen = datos.copyOfRange(mejorOffset, mejorOffset + mejorTamano)
        if (esPng(imagen)) {
            return try {
                BitmapFactory.decodeByteArray(imagen, 0, imagen.size)
            } catch (e: Exception) {
                null
            }
        }
        return decodificarBmp(imagen)
    }

    /** BMP suelto como el que llevan dentro los .ico antiguos. */
    private fun decodificarBmp(datos: ByteArray): Bitmap? {
        if (datos.size < 40) return null
        val cabecera = leerInt(datos, 0)
        if (cabecera < 12) return null
        val ancho = leerInt(datos, 4)
        val altoDoble = leerInt(datos, 8)
        val bits = leerShort(datos, 14)
        val compresion = leerInt(datos, 16)
        if (ancho <= 0 || altoDoble <= 0 || compresion != 0) return null
        if (bits != 32 && bits != 24) return null
        val alto = altoDoble / 2
        if (alto <= 0) return null
        val bytesPorFila = ((ancho * bits + 31) / 32) * 4
        val inicio = cabecera
        if (inicio + bytesPorFila * alto > datos.size) return null

        val pixeles = IntArray(ancho * alto)
        for (y in 0 until alto) {
            val fila = inicio + (alto - 1 - y) * bytesPorFila
            for (x in 0 until ancho) {
                val p = fila + x * (bits / 8)
                if (p + 2 >= datos.size) continue
                val azul = datos[p].toInt() and 0xFF
                val verde = datos[p + 1].toInt() and 0xFF
                val rojo = datos[p + 2].toInt() and 0xFF
                val alfa = if (bits == 32 && p + 3 < datos.size) datos[p + 3].toInt() and 0xFF else 255
                pixeles[y * ancho + x] = (alfa shl 24) or (rojo shl 16) or (verde shl 8) or azul
            }
        }
        return try {
            Bitmap.createBitmap(pixeles, ancho, alto, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            null
        }
    }

    internal fun escalarIcono(mapa: Bitmap): Bitmap {
        val mayor = if (mapa.width > mapa.height) mapa.width else mapa.height
        if (mayor <= LADO_MAXIMO) return mapa
        val factor = LADO_MAXIMO.toFloat() / mayor
        val ancho = Math.max(1, (mapa.width * factor).toInt())
        val alto = Math.max(1, (mapa.height * factor).toInt())
        return try {
            Bitmap.createScaledBitmap(mapa, ancho, alto, true)
        } catch (e: Exception) {
            mapa
        }
    }

    private fun leerShort(datos: ByteArray, posicion: Int): Int {
        if (posicion + 2 > datos.size) return 0
        return (datos[posicion].toInt() and 0xFF) or ((datos[posicion + 1].toInt() and 0xFF) shl 8)
    }

    private fun leerInt(datos: ByteArray, posicion: Int): Int {
        if (posicion + 4 > datos.size) return 0
        return (datos[posicion].toInt() and 0xFF) or
                ((datos[posicion + 1].toInt() and 0xFF) shl 8) or
                ((datos[posicion + 2].toInt() and 0xFF) shl 16) or
                ((datos[posicion + 3].toInt() and 0xFF) shl 24)
    }
}
