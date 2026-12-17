package com.kunzisoft.keepass.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * Lee el codigo QR de una imagen y lo deja en el enlace de dos pasos
 * (otpauth://...) que ya sabe guardar la entrada.
 *
 * La lectura la hace ZXing dentro del telefono: la imagen no sale de aqui ni se
 * manda a ningun sitio. Sirve la foto de la camara y la imagen elegida de la
 * galeria; las dos acaban en el mismo lector.
 */
object ClaveQr {

    /** Lo que se leyo del QR, ya separado para poder ensenarlo antes de guardar. */
    data class Codigo(
        val enlace: String,
        val emisor: String,
        val cuenta: String,
        val secreto: String
    ) {
        fun titulo(): String = emisor.ifEmpty { cuenta.ifEmpty { "Código de dos pasos" } }
    }

    /** Lee el QR de un mapa de bits ya cargado. Null si no hay codigo legible. */
    fun leer(bitmap: Bitmap): String? {
        if (bitmap.width < 8 || bitmap.height < 8) return null
        val ancho = bitmap.width
        val alto = bitmap.height
        val pixeles = IntArray(ancho * alto)
        bitmap.getPixels(pixeles, 0, ancho, 0, 0, ancho, alto)
        val fuente = RGBLuminanceSource(ancho, alto, pixeles)
        val imagen = BinaryBitmap(HybridBinarizer(fuente))
        val lector = MultiFormatReader()
        val pistas = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            // Con TRY_HARDER se leen los QR pequenos o algo torcidos de una foto.
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8"
        )
        return try {
            lector.setHints(pistas)
            lector.decode(imagen).text
        } catch (e: Exception) {
            android.util.Log.i("ClaveQr", "Sin codigo legible: " + e.message)
            null
        }
    }

    /**
     * Lee la imagen elegida (galeria o foto de la camara) sin cargarla entera:
     * se reduce hasta 1600 px, que es de sobra para un QR y no llena la memoria.
     */
    fun leerUri(context: Context, uri: Uri): String? {
        val mapa = cargar(context, uri) ?: return null
        val texto = leer(mapa)
        mapa.recycle()
        return texto
    }

    private fun cargar(context: Context, uri: Uri): Bitmap? {
        return try {
            val medidas = BitmapFactory.Options()
            medidas.inJustDecodeBounds = true
            context.contentResolver.openInputStream(uri)?.use { flujo ->
                BitmapFactory.decodeStream(flujo, null, medidas)
            }
            var muestra = 1
            while (medidas.outWidth / muestra > 1600 || medidas.outHeight / muestra > 1600) {
                muestra *= 2
            }
            val finales = BitmapFactory.Options()
            finales.inSampleSize = muestra
            context.contentResolver.openInputStream(uri)?.use { flujo ->
                BitmapFactory.decodeStream(flujo, null, finales)
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveQr", "No se pudo abrir la imagen", e)
            null
        }
    }

    /**
     * La dirección del sitio que trae un QR normal, o null si ese QR no es una
     * dirección. Acepta el enlace completo y también el dominio a pelo.
     */
    fun direccion(texto: String): String? {
        val limpio = texto.trim()
        if (limpio.isEmpty() || limpio.contains(' ')) return null
        val minusculas = limpio.lowercase()
        if (minusculas.startsWith("https://") || minusculas.startsWith("http://")) {
            return limpio
        }
        // Un dominio suelto: tienda.ejemplo.com/algo. Se le pone https delante.
        val primero = minusculas.substringBefore('/')
        if (primero.contains('.') && primero.length > 3 && !primero.startsWith('.')) {
            return "https://" + limpio
        }
        return null
    }

    /** El codigo de dos pasos del texto leido, o null si ese QR no es de 2FA. */
    fun codigo(texto: String): Codigo? {
        val limpio = texto.trim()
        if (!limpio.startsWith("otpauth://", ignoreCase = true)) return null
        val elemento = ClaveDosPasos.elemento(limpio) ?: return null
        val enlace = ClaveDosPasos.aTextoParaGuardar(limpio, "", "") ?: return null
        return Codigo(
            enlace = enlace,
            emisor = elemento.issuer.orEmpty(),
            cuenta = elemento.name.orEmpty(),
            secreto = ClaveDosPasos.secretoBase32(limpio)
        )
    }
}
