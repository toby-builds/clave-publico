package com.kunzisoft.keepass.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import com.kunzisoft.keepass.database.element.Field
import com.kunzisoft.keepass.database.element.security.ProtectedString
import com.kunzisoft.keepass.otp.OtpElement
import com.kunzisoft.keepass.otp.OtpEntryFields
import com.kunzisoft.keepass.otp.OtpType
import java.util.Locale

/**
 * Qué sitios ofrecen verificación en dos pasos, según la lista pública de
 * 2fa.directory.
 *
 * La lista viene dentro de la app (assets/sitios-dos-pasos.txt, solo los dominios)
 * y se refresca sola como mucho una vez cada 30 días, en segundo plano, para no
 * gastar datos cada vez que se abre la pantalla. Si el refresco falla, se sigue
 * usando la copia que haya.
 *
 * Sirve para no señalar como fallo a un sitio que ni siquiera ofrece dos pasos:
 * solo se avisa de las cuentas cuyo sitio sí lo ofrece y no tienen el código
 * guardado.
 */
object ClaveDosPasos {


    /** Campo que lee el motor (KeePassXC y KeePassDX usan el mismo). */
    const val CAMPO = "otp"

    /** Nombres viejos que el motor tambien entiende y que se juntan en uno solo. */
    val CAMPOS_VIEJOS = arrayOf("TOTP Seed", "TOTP Settings")

    private const val ESQUEMA = "otpauth://"

    /**
     * Lo que hay que guardar para el texto escrito, o null si no es ni un
     * enlace ni un secreto Base32.
     */
    fun aTextoParaGuardar(entrada: String, titulo: String, usuario: String): String? {
        val texto = entrada.trim()
        if (texto.isEmpty()) return null
        if (esEnlace(texto)) {
            val elemento = OtpEntryFields.parseOTPUri(texto) ?: return null
            return enlaceDe(elemento, titulo, usuario)
        }
        val secreto = limpiar(texto)
        if (!pareceBase32(secreto)) return null
        val elemento = elementoDesdeSecreto(secreto) ?: return null
        return enlaceDe(elemento, titulo, usuario)
    }

    /** El elemento para calcular el codigo ahora mismo, venga como venga. */
    fun elemento(texto: String): OtpElement? {
        val limpio = texto.trim()
        if (limpio.isEmpty()) return null
        if (esEnlace(limpio)) return OtpEntryFields.parseOTPUri(limpio)
        val secreto = limpiar(limpio)
        if (!pareceBase32(secreto)) return null
        return elementoDesdeSecreto(secreto)
    }

    /** El campo listo para guardar en la entrada. */
    fun campo(texto: String, titulo: String, usuario: String): Field? {
        val guardable = aTextoParaGuardar(texto, titulo, usuario) ?: return null
        return Field(CAMPO, ProtectedString(true, guardable))
    }

    /** Secreto Base32 compacto, para poder mostrarlo cuando haga falta. */
    fun secretoBase32(texto: String): String {
        val elemento = elemento(texto) ?: return ""
        return try {
            String(elemento.getBase32Secret())
        } catch (e: Exception) {
            ""
        }
    }

    private fun enlaceDe(elemento: OtpElement, titulo: String, usuario: String): String? {
        val campo = OtpEntryFields.buildOtpField(elemento, titulo, usuario)
        val enlace = campo.protectedValue.toString()
        return enlace.ifEmpty { null }
    }

    private fun esEnlace(texto: String): Boolean =
        texto.lowercase(Locale.ENGLISH).startsWith(ESQUEMA)

    private fun elementoDesdeSecreto(secreto: String): OtpElement? {
        val elemento = OtpElement()
        return try {
            elemento.setBase32Secret(secreto.toCharArray())
            // Una frase de letras tambien pasa por Base32 (solo usa A-Z y 2-7),
            // asi que se pide el minimo de un secreto de verdad: 10 bytes.
            // "MICLAVEDELBANCO" se queda en 9 y no cuela.
            val bytes = elemento.secret
            if (bytes == null || bytes.size < 10) {
                null
            } else {
                elemento.type = OtpType.TOTP
                elemento
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Quita espacios, guiones y relleno: lo que sobra al copiar y pegar. */
    private fun limpiar(texto: String): String {
        val salida = StringBuilder()
        texto.forEach { c ->
            if (!c.isWhitespace() && c != '-' && c != '=') salida.append(c)
        }
        return salida.toString().uppercase(Locale.ENGLISH)
    }

    private fun pareceBase32(texto: String): Boolean {
        if (texto.length < 8) return false
        return texto.all { (it in 'A'..'Z') || (it in '2'..'7') }
    }


    private const val ASSET = "sitios-dos-pasos.txt"
    private const val ARCHIVO = "sitios-dos-pasos.txt"
    private const val SERVIDOR = "https://api.2fa.directory/v3/tfa.json"
    private const val DIAS = 30L
    private const val DIA_MS = 24L * 3600L * 1000L

    /** Los dominios que ofrecen dos pasos: la copia refrescada o la de dentro. */
    fun lista(context: Context): Set<String> {
        val archivo = File(context.filesDir, ARCHIVO)
        if (archivo.exists() && archivo.length() > 1000) {
            return leerLineas(archivo.readText())
        }
        return try {
            context.assets.open(ASSET).bufferedReader().use { leerLineas(it.readText()) }
        } catch (e: Exception) {
            android.util.Log.i("ClaveDosPasos", "sin lista: " + e.message)
            emptySet()
        }
    }

    private fun leerLineas(texto: String): Set<String> =
        texto.lineSequence()
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toSet()

    /** El dominio de una dirección: sin esquema, sin ruta y sin www. */
    fun dominio(url: String): String {
        var texto = url.trim().lowercase(Locale.US)
        if (texto.isEmpty()) return ""
        texto = texto.substringAfter("://", texto)
        texto = texto.substringBefore('/').substringBefore('?').substringBefore('#')
        texto = texto.substringAfter('@', texto)
        texto = texto.substringBefore(':')
        if (texto.startsWith("www.")) texto = texto.removePrefix("www.")
        return texto
    }

    /**
     * Si el sitio de esa dirección está en la lista. Mira también el dominio
     * padre: "accounts.google.com" cuenta como "google.com".
     */
    fun ofrece(lista: Set<String>, url: String): Boolean {
        if (lista.isEmpty()) return false
        var host = dominio(url)
        while (host.isNotEmpty()) {
            if (lista.contains(host)) return true
            val corte = host.indexOf('.')
            if (corte < 0) return false
            host = host.substring(corte + 1)
        }
        return false
    }

    /**
     * Baja la lista si la copia tiene más de 30 días. No bloquea nada: si falla,
     * se queda la que hubiera.
     */
    fun refrescarSiToca(context: Context) {
        val archivo = File(context.filesDir, ARCHIVO)
        if (archivo.exists()) {
            val dias = (System.currentTimeMillis() - archivo.lastModified()) / DIA_MS
            if (dias in 0..DIAS) return
        }
        val contexto = context.applicationContext
        Thread {
            try {
                val conexion = URL(SERVIDOR).openConnection() as HttpURLConnection
                conexion.connectTimeout = 10000
                conexion.readTimeout = 20000
                conexion.setRequestProperty("User-Agent", "TobyContrasenas")
                val texto = try {
                    if (conexion.responseCode != 200) {
                        throw java.io.IOException("el servidor contestó " + conexion.responseCode)
                    }
                    conexion.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    conexion.disconnect()
                }
                val raiz = org.json.JSONArray(texto)
                val dominios = sortedSetOf<String>()
                for (i in 0 until raiz.length()) {
                    val par = raiz.optJSONArray(i) ?: continue
                    val datos = par.optJSONObject(1) ?: continue
                    val dominio = datos.optString("domain").trim().lowercase(Locale.US)
                    val dosPasos = datos.optJSONArray("tfa")
                    if (dominio.isNotEmpty() && dosPasos != null && dosPasos.length() > 0) {
                        dominios.add(dominio)
                    }
                }
                if (dominios.isEmpty()) {
                    throw java.io.IOException("la lista vino vacía")
                }
                val temporal = File(contexto.filesDir, ARCHIVO + ".tmp")
                temporal.writeText(dominios.joinToString("\n") + "\n")
                if (!temporal.renameTo(archivo)) {
                    temporal.delete()
                    throw java.io.IOException("no se pudo dejar la lista en su sitio")
                }
                android.util.Log.i("ClaveDosPasos", "lista refrescada: " + dominios.size)
            } catch (e: Exception) {
                android.util.Log.i("ClaveDosPasos", "no se pudo refrescar: " + e.message)
            }
        }.start()
    }
}
