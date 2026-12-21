package com.kunzisoft.keepass.app

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * El respaldo cifrado de la bóveda en el cubo de siempre.
 *
 * Lo importante: lo que se sube ya va cifrado con una llave que sale de la
 * contraseña de la bóveda, y esa llave no viaja a ningún sitio. El servidor
 * (el Worker del servidor tres) solo firma la subida y la bajada; nunca ve la
 * contraseña ni el contenido.
 *
 * Para que en un teléfono nuevo baste la contraseña, todo se deriva de ella:
 *
 *   contraseña + sal fija  ->  PBKDF2 (210.000 vueltas, SHA-256)
 *      primeros 32 bytes   ->  llave de cifrado (AES-256-GCM)
 *      últimos 32 bytes    ->  permiso del servidor (en hexadecimal)
 *
 * El servidor guarda la huella de ese permiso, no el permiso. La sal es fija
 * porque si no habría que guardarla en algún sitio del teléfono, y entonces
 * un teléfono nuevo no podría abrir nada.
 */
object ClaveRespaldo {

    /** El servidor del respaldo. */
    const val SERVIDOR = "https://clave-respaldo.cesarronier.workers.dev"

    private const val SAL = "clave-respaldo-boveda-v1"
    private const val VUELTAS = 210000
    private const val LARGO = 64
    private const val ETIQUETA_GCM = "AES/GCM/NoPadding"
    private const val TAMANO_IV = 12

    /** La llave de cifrado y el permiso del servidor, sacados de la contraseña. */
    class Derivadas(val llave: ByteArray, val permiso: String)

    fun derivar(contrasena: String): Derivadas {
        val fabrica = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val especificacion = javax.crypto.spec.PBEKeySpec(
            contrasena.toCharArray(),
            SAL.toByteArray(Charsets.UTF_8),
            VUELTAS,
            LARGO * 8
        )
        val bytes = fabrica.generateSecret(especificacion).encoded
        val llave = bytes.copyOfRange(0, 32)
        val permiso = bytes.copyOfRange(32, 64).joinToString("") {
            String.format("%02x", it)
        }
        return Derivadas(llave, permiso)
    }

    /** Cifra: devuelve el IV delante y detrás el texto cifrado con su sello. */
    fun cifrar(datos: ByteArray, llave: ByteArray): ByteArray {
        val iv = ByteArray(TAMANO_IV)
        SecureRandom().nextBytes(iv)
        val cifrador = Cipher.getInstance(ETIQUETA_GCM)
        cifrador.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(llave, "AES"),
            GCMParameterSpec(128, iv)
        )
        val cifrado = cifrador.doFinal(datos)
        val salida = ByteArrayOutputStream()
        salida.write(iv)
        salida.write(cifrado)
        return salida.toByteArray()
    }

    /** Descifra lo que devolvió [cifrar]. Lanza excepción si la llave no es. */
    fun descifrar(datos: ByteArray, llave: ByteArray): ByteArray {
        if (datos.size <= TAMANO_IV) throw IllegalArgumentException("no hay datos")
        val iv = datos.copyOfRange(0, TAMANO_IV)
        val cuerpo = datos.copyOfRange(TAMANO_IV, datos.size)
        val descifrador = Cipher.getInstance(ETIQUETA_GCM)
        descifrador.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(llave, "AES"),
            GCMParameterSpec(128, iv)
        )
        return descifrador.doFinal(cuerpo)
    }

    /** El servidor no aceptó el permiso: la contraseña de la bóveda cambió. */
    class SinPermiso(mensaje: String) : Exception(mensaje)

    /** Lo que el servidor contesta al pedir la copia más reciente. */
    data class Copia(
        val url: String,
        val clave: String,
        val fecha: String,
        /** Hora de subida del objeto R2, en ISO UTC. Vacía si no viene. */
        val actualizado: String = "",
        /** ETag del objeto R2; es una identidad opaca, no se ordena. */
        val etag: String = "",
        /** SHA-256 del KDBX local, guardado como metadata del objeto R2. */
        val sha256: String = ""
    )

    /** Pide al servidor una subida condicional con huella de contenido. */
    fun pedirSubida(permiso: String, sha256: String, etagEsperado: String): Copia {
        val consulta = buildString {
            append("?sha256=")
            append(java.net.URLEncoder.encode(sha256, "UTF-8"))
            if (etagEsperado.isNotEmpty()) {
                append("&version=")
                append(java.net.URLEncoder.encode(etagEsperado, "UTF-8"))
            } else {
                append("&nueva=1")
            }
        }
        // "origen=telefono": el servidor no avisa al telefono de su propia subida.
        val texto = llamar(
            "$SERVIDOR/subir$consulta", permiso, "POST",
            mapOf("X-Clave-Origen" to "telefono")
        )
        return Copia(
            url = campo(texto, "url"),
            clave = campo(texto, "clave"),
            fecha = campo(texto, "fecha"),
            sha256 = campo(texto, "sha256")
        )
    }

    /** Pide la firma para bajar la copia más reciente. Null si no hay ninguna. */
    fun pedirUltima(permiso: String): Copia? {
        return try {
            val texto = llamar("$SERVIDOR/ultimo", permiso, "GET")
            Copia(
                url = campo(texto, "url"),
                clave = campo(texto, "clave"),
                fecha = campo(texto, "fecha"),
                actualizado = campo(texto, "actualizado"),
                etag = campo(texto, "etag"),
                sha256 = campo(texto, "sha256")
            )
        } catch (e: Exception) {
            android.util.Log.i("ClaveRespaldo", "sin copia previa: " + e.message)
            null
        }
    }

    /** Pide al Worker que recorte copias viejas solo tras verificar el PUT. */
    fun confirmarSubida(permiso: String, clave: String, etag: String, sha256: String) {
        val consulta = buildString {
            append("?clave=").append(java.net.URLEncoder.encode(clave, "UTF-8"))
            append("&version=").append(java.net.URLEncoder.encode(etag, "UTF-8"))
            append("&sha256=").append(java.net.URLEncoder.encode(sha256, "UTF-8"))
        }
        llamar("$SERVIDOR/confirmar$consulta", permiso, "POST")
    }

    /**
     * Apunta en el servidor el identificador del teléfono para los avisos.
     * Va con el mismo permiso que la subida: el servidor no ve la contraseña.
     */
    fun registrarDispositivo(permiso: String, token: String, paquete: String): Boolean {
        val conexion = URL("$SERVIDOR/token").openConnection() as HttpURLConnection
        conexion.requestMethod = "POST"
        conexion.doOutput = true
        conexion.setRequestProperty("Authorization", "Bearer $permiso")
        conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conexion.connectTimeout = 20000
        conexion.readTimeout = 30000
        val cuerpo = "{\"token\":\"" + token + "\",\"paquete\":\"" + paquete + "\"}"
        conexion.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
        val codigo = conexion.responseCode
        android.util.Log.i("ClaveRespaldo", "token registrado=" + codigo)
        return codigo in 200..299
    }

    /** Sube los bytes ya cifrados a la dirección firmada. Devuelve el código. */
    fun subir(
        urlFirmada: String,
        cifrado: ByteArray,
        sha256: String,
        etagEsperado: String,
        nueva: Boolean
    ): Int {
        val conexion = URL(urlFirmada).openConnection() as HttpURLConnection
        conexion.requestMethod = "PUT"
        conexion.doOutput = true
        conexion.setRequestProperty("Content-Type", "application/octet-stream")
        conexion.setRequestProperty("x-amz-meta-clave-sha256", sha256)
        if (etagEsperado.isNotEmpty()) {
            conexion.setRequestProperty("If-Match", etagEsperado)
        } else if (nueva) {
            conexion.setRequestProperty("If-None-Match", "*")
        }
        conexion.connectTimeout = 20000
        conexion.readTimeout = 30000
        conexion.outputStream.use { it.write(cifrado) }
        val codigo = conexion.responseCode
        android.util.Log.i("ClaveRespaldo", "subida=" + codigo + " bytes=" + cifrado.size)
        return codigo
    }

    /** Baja los bytes cifrados de la dirección firmada. */
    fun bajar(urlFirmada: String, etagEsperado: String = ""): ByteArray {
        val conexion = URL(urlFirmada).openConnection() as HttpURLConnection
        conexion.requestMethod = "GET"
        if (etagEsperado.isNotEmpty()) {
            conexion.setRequestProperty("If-Match", etagEsperado)
        }
        conexion.connectTimeout = 20000
        conexion.readTimeout = 60000
        return conexion.inputStream.use { it.readBytes() }
    }

    private fun llamar(
        direccion: String,
        permiso: String,
        metodo: String,
        cabeceras: Map<String, String> = emptyMap()
    ): String {
        val conexion = URL(direccion).openConnection() as HttpURLConnection
        conexion.requestMethod = metodo
        conexion.setRequestProperty("Authorization", "Bearer $permiso")
        for ((nombre, valor) in cabeceras) conexion.setRequestProperty(nombre, valor)
        conexion.connectTimeout = 20000
        conexion.readTimeout = 30000
        val codigo = conexion.responseCode
        val cuerpo = (if (codigo in 200..299) conexion.inputStream else conexion.errorStream)
            ?.use { it.readBytes() } ?: ByteArray(0)
        val texto = String(cuerpo, Charsets.UTF_8)
        if (codigo == 401 || codigo == 403) {
            throw SinPermiso("servidor " + codigo + ": " + texto)
        }
        if (codigo !in 200..299) throw IllegalStateException("servidor " + codigo + ": " + texto)
        return texto
    }

    /** SHA-256 hexadecimal del archivo KDBX cifrado localmente. */
    fun sha256Hex(datos: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(datos)
        .joinToString("") { String.format("%02x", it) }

    /** Saca un campo de texto del JSON que devuelve el servidor. */
    private fun campo(json: String, nombre: String): String =
        try {
            org.json.JSONObject(json).optString(nombre, "")
        } catch (_: Exception) {
            ""
        }
}
