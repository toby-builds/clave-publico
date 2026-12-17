package com.kunzisoft.keepass.app

import android.util.Base64
import com.kunzisoft.encrypt.argon2.Argon2Transformer
import com.kunzisoft.encrypt.argon2.Argon2Type
import java.math.BigInteger
import java.net.URLDecoder

/**
 * Importar los codigos de Ente Auth.
 *
 * Ente exporta de dos formas (Ajustes > Datos > Exportar codigos):
 *  - texto plano: un archivo con una linea otpauth:// por codigo;
 *  - cifrado: un JSON con version, kdfParams (Argon2id) y los datos cifrados
 *    con el flujo XChaCha20-Poly1305 de libsodium (secretstream), protegido con
 *    una contrasena que se elige al exportar.
 *
 * Aqui se leen las dos. La clave sale de Argon2id con los parametros que trae el
 * propio archivo y el descifrado esta escrito aqui abajo, sin librerias nuevas,
 * probado contra un vector publicado por Ente.
 */
object ClaveEnte {

    /** Un codigo de un solo uso ya entendido. */
    data class Codigo(
        val emisor: String,
        val cuenta: String,
        val secreto: String,
        val algoritmo: String,
        val digitos: Int,
        val periodo: Int
    ) {
        /** Como se llama la entrada si hay que crearla. */
        fun titulo(): String = when {
            emisor.isNotEmpty() && cuenta.isNotEmpty() -> emisor + ": " + cuenta
            emisor.isNotEmpty() -> emisor
            cuenta.isNotEmpty() -> cuenta
            else -> "Codigo"
        }
    }

    /** Lo que salio de leer un archivo: los codigos o el motivo de que no haya. */
    data class Lectura(
        val codigos: List<Codigo> = emptyList(),
        val formato: String = "",
        val error: String? = null
    )

    /**
     * Lee el archivo: texto plano de otpauth:// o el JSON cifrado de Ente.
     * Para el cifrado hace falta la contrasena del export.
     */
    fun leerArchivo(bytes: ByteArray, contrasena: String?): Lectura {
        if (bytes.isEmpty()) return Lectura(error = "El archivo esta vacio")
        val texto = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        if (texto.trimStart().firstOrNull() == '{') {
            if (contrasena.isNullOrEmpty()) {
                return Lectura(error = "Ese export viene cifrado: hace falta la contrasena del export.")
            }
            return leerCifrado(texto, contrasena)
        }
        val codigos = leerTexto(texto)
        return if (codigos.isEmpty()) {
            Lectura(error = "No hay ningun codigo otpauth:// en el archivo")
        } else {
            Lectura(codigos = codigos, formato = "Texto de Ente Auth")
        }
    }

    /** Una linea otpauth:// por codigo. */
    fun leerTexto(texto: String): List<Codigo> {
        return texto.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("otpauth://", ignoreCase = true) }
            .mapNotNull { parsear(it) }
            .toList()
    }

    /** El JSON cifrado de Ente: se deriva la clave y se descifra. */
    fun leerCifrado(texto: String, contrasena: String): Lectura {
        return try {
            val raiz = org.json.JSONObject(texto)
            val version = raiz.optInt("version", 1)
            if (version != 1) {
                return Lectura(
                    error = "Ese export es de una version de Ente que no se leer (v" + version + ")"
                )
            }
            val kdf = raiz.optJSONObject("kdfParams")
                ?: return Lectura(error = "El export no trae los parametros de la clave")
            val memLimit = kdf.optInt("memLimit", 0)
            val opsLimit = kdf.optInt("opsLimit", 0)
            val salt = kdf.optString("salt", "")
            val cifrado = raiz.optString("encryptedData", "")
            val cabecera = raiz.optString("encryptionNonce", "")
            if (salt.isEmpty() || cifrado.isEmpty() || cabecera.isEmpty()) {
                return Lectura(error = "Al export le falta la sal, los datos o la cabecera")
            }
            val clave = ClaveEnteCrypto.derivarClave(contrasena, salt, memLimit, opsLimit)
            val plano = try {
                ClaveEnteCrypto.descifrar(
                    Base64.decode(cifrado, Base64.DEFAULT),
                    clave,
                    Base64.decode(cabecera, Base64.DEFAULT)
                )
            } catch (e: OutOfMemoryError) {
                return Lectura(error = "Ese export pide demasiada memoria para este telefono")
            } catch (e: Exception) {
                return Lectura(error = "No se pudo descifrar: revisa la contrasena del export.")
            }
            val codigos = leerTexto(String(plano, Charsets.UTF_8))
            if (codigos.isEmpty()) {
                Lectura(error = "El export se abrio pero no trae codigos")
            } else {
                Lectura(codigos = codigos, formato = "Export cifrado de Ente Auth")
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveEnte", "JSON de Ente ilegible", e)
            Lectura(error = "El archivo no es un export de Ente Auth")
        }
    }

    /** otpauth://totp/Emisor:cuenta?secret=...&issuer=...&digits=6&period=30 */
    fun parsear(uri: String): Codigo? {
        return try {
            val sinEsquema = uri.substringAfter("://")
            val tipo = sinEsquema.substringBefore('/').lowercase()
            if (tipo != "totp") return null
            val resto = sinEsquema.substringAfter('/', "")
            val etiqueta = URLDecoder.decode(resto.substringBefore('?'), "UTF-8").trim()
            val parametros = mutableMapOf<String, String>()
            resto.substringAfter('?', "").split('&').forEach { trozo ->
                if (trozo.isNotEmpty()) {
                    val clave = trozo.substringBefore('=').lowercase()
                    val valor = URLDecoder.decode(trozo.substringAfter('=', ""), "UTF-8")
                    parametros[clave] = valor
                }
            }
            val secreto = parametros["secret"].orEmpty().trim()
            if (secreto.isEmpty()) return null
            val emisorDelParametro = parametros["issuer"].orEmpty().trim()
            val emisorDeLaEtiqueta =
                if (etiqueta.contains(':')) etiqueta.substringBefore(':').trim() else ""
            val cuenta = if (etiqueta.contains(':')) etiqueta.substringAfter(':').trim() else etiqueta
            Codigo(
                emisor = emisorDelParametro.ifEmpty { emisorDeLaEtiqueta },
                cuenta = cuenta,
                secreto = secreto,
                algoritmo = parametros["algorithm"].orEmpty().uppercase().ifEmpty { "SHA1" },
                digitos = parametros["digits"]?.toIntOrNull() ?: 6,
                periodo = parametros["period"]?.toIntOrNull() ?: 30
            )
        } catch (e: Exception) {
            android.util.Log.w("ClaveEnte", "otpauth ilegible: se salta", e)
            null
        }
    }
}

/**
 * La criptografia del export de Ente: Argon2id para la clave y el flujo
 * XChaCha20-Poly1305 de libsodium (crypto_secretstream) para los datos,
 * escritos aqui sin librerias nuevas.
 *
 * Ente cifra todo el export en un solo trozo con la etiqueta FINAL, asi que
 * descifrar es un unico "pull" del flujo. Hay dos detalles que no son los de un
 * AEAD normal y que estan copiados de libsodium a proposito: el primer byte del
 * cifrado es la etiqueta del trozo (no texto), y el relleno que se firma es
 * "largo % 16", no el relleno "correcto" hasta 16.
 */
object ClaveEnteCrypto {

    /**
     * La clave del export: Argon2id con la sal y los limites del archivo.
     * Ente guarda memLimit en bytes; Argon2 lo pide en KiB.
     */
    fun derivarClave(
        contrasena: String,
        saltBase64: String,
        memLimit: Int,
        opsLimit: Int
    ): ByteArray {
        val salt = Base64.decode(saltBase64, Base64.DEFAULT)
        // Un memLimit por debajo del minimo de Argon2 (8 KiB) solo puede venir ya en KiB.
        val memoriaKib = if (memLimit < 8192) memLimit else memLimit / 1024
        val operaciones = if (opsLimit < 1) 3 else opsLimit
        return Argon2Transformer.transformKey(
            Argon2Type.ARGON2_ID,
            contrasena.toByteArray(Charsets.UTF_8),
            salt,
            1u,
            memoriaKib.coerceAtLeast(8).toUInt(),
            operaciones.toUInt(),
            19
        )
    }

    /** Descifra el export: un unico trozo del flujo, con etiqueta al final. */
    fun descifrar(cifrado: ByteArray, clave: ByteArray, cabecera: ByteArray): ByteArray {
        require(clave.size == 32) { "La clave tiene que ser de 32 bytes" }
        require(cabecera.size == 24) { "La cabecera del flujo tiene que ser de 24 bytes" }
        require(cifrado.size >= 17) { "El cifrado es demasiado corto" }

        // init_pull: la subclave sale de los 16 primeros bytes de la cabecera y
        // los 8 ultimos son el inonce del flujo, con el contador empezando en 1.
        val subclave = hChaCha20(clave, cabecera.copyOfRange(0, 16))
        val nonce = intArrayOf(1, leerInt(cabecera, 16), leerInt(cabecera, 20))

        val clavePoly = palabrasABytes(bloqueChaCha20(subclave, 0, nonce)).copyOfRange(0, 32)
        val keystream = palabrasABytes(bloqueChaCha20(subclave, 1, nonce))
        val bloque = ByteArray(64)
        bloque[0] = cifrado[0]
        for (i in 0 until 64) bloque[i] = (bloque[i].toInt() xor keystream[i].toInt()).toByte()
        // El byte 0 de "bloque" es ahora la etiqueta del trozo; para firmar vuelve
        // a ser el byte crudo del cifrado.
        bloque[0] = cifrado[0]

        val largo = cifrado.size - 17
        val cuerpo = cifrado.copyOfRange(1, 1 + largo)
        val mac = cifrado.copyOfRange(1 + largo, cifrado.size)
        val relleno = largo % 16
        val datos = ByteArray(64 + largo + relleno + 16)
        System.arraycopy(bloque, 0, datos, 0, 64)
        System.arraycopy(cuerpo, 0, datos, 64, largo)
        System.arraycopy(le64(0), 0, datos, 64 + largo + relleno, 8)
        System.arraycopy(le64((64 + largo).toLong()), 0, datos, 64 + largo + relleno + 8, 8)
        if (!poly1305(clavePoly, datos).contentEquals(mac)) {
            throw SecurityException("La etiqueta no cuadra: contrasena equivocada o archivo tocado")
        }
        return xorChaCha20(cuerpo, subclave, nonce, 2)
    }

    private fun quarter(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 16)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 12)
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 8)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 7)
    }

    private fun bloqueChaCha20(clave: IntArray, contador: Int, nonce: IntArray): IntArray {
        val estado = IntArray(16)
        estado[0] = 0x61707865
        estado[1] = 0x3320646e
        estado[2] = 0x79622d32
        estado[3] = 0x6b206574
        for (i in 0 until 8) estado[4 + i] = clave[i]
        estado[12] = contador
        estado[13] = nonce[0]
        estado[14] = nonce[1]
        estado[15] = nonce[2]
        val x = estado.copyOf()
        repeat(10) {
            quarter(x, 0, 4, 8, 12); quarter(x, 1, 5, 9, 13)
            quarter(x, 2, 6, 10, 14); quarter(x, 3, 7, 11, 15)
            quarter(x, 0, 5, 10, 15); quarter(x, 1, 6, 11, 12)
            quarter(x, 2, 7, 8, 13); quarter(x, 3, 4, 9, 14)
        }
        for (i in 0 until 16) x[i] += estado[i]
        return x
    }

    /** HChaCha20: la subclave que necesita la cabecera de 24 bytes. */
    private fun hChaCha20(clave: ByteArray, cabecera16: ByteArray): IntArray {
        val estado = IntArray(16)
        estado[0] = 0x61707865
        estado[1] = 0x3320646e
        estado[2] = 0x79622d32
        estado[3] = 0x6b206574
        for (i in 0 until 8) estado[4 + i] = leerInt(clave, i * 4)
        for (i in 0 until 4) estado[12 + i] = leerInt(cabecera16, i * 4)
        repeat(10) {
            quarter(estado, 0, 4, 8, 12); quarter(estado, 1, 5, 9, 13)
            quarter(estado, 2, 6, 10, 14); quarter(estado, 3, 7, 11, 15)
            quarter(estado, 0, 5, 10, 15); quarter(estado, 1, 6, 11, 12)
            quarter(estado, 2, 7, 8, 13); quarter(estado, 3, 4, 9, 14)
        }
        return intArrayOf(
            estado[0], estado[1], estado[2], estado[3],
            estado[12], estado[13], estado[14], estado[15]
        )
    }

    private fun xorChaCha20(
        entrada: ByteArray,
        clave: IntArray,
        nonce: IntArray,
        contadorInicial: Int
    ): ByteArray {
        val salida = ByteArray(entrada.size)
        var contador = contadorInicial
        var i = 0
        while (i < entrada.size) {
            val bloque = palabrasABytes(bloqueChaCha20(clave, contador, nonce))
            val fin = minOf(i + 64, entrada.size)
            for (j in i until fin) {
                salida[j] = (entrada[j].toInt() xor bloque[j - i].toInt()).toByte()
            }
            i = fin
            contador++
        }
        return salida
    }

    private fun poly1305(clave: ByteArray, mensaje: ByteArray): ByteArray {
        val r = clave.copyOfRange(0, 16)
        // El "clamp" que manda Poly1305.
        r[3] = (r[3].toInt() and 15).toByte()
        r[7] = (r[7].toInt() and 15).toByte()
        r[11] = (r[11].toInt() and 15).toByte()
        r[15] = (r[15].toInt() and 15).toByte()
        r[4] = (r[4].toInt() and 252).toByte()
        r[8] = (r[8].toInt() and 252).toByte()
        r[12] = (r[12].toInt() and 252).toByte()
        val primo = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5))
        val rNum = leerGrande(r)
        var acumulado = BigInteger.ZERO
        var i = 0
        while (i < mensaje.size) {
            val fin = minOf(i + 16, mensaje.size)
            val bloque = ByteArray(fin - i + 1)
            System.arraycopy(mensaje, i, bloque, 0, fin - i)
            bloque[bloque.size - 1] = 1
            acumulado = acumulado.add(leerGrande(bloque)).multiply(rNum).mod(primo)
            i = fin
        }
        val conS = acumulado.add(leerGrande(clave.copyOfRange(16, 32)))
            .mod(BigInteger.ONE.shiftLeft(128))
        return aLittle(conS, 16)
    }

    private fun leerGrande(datos: ByteArray): BigInteger = BigInteger(1, datos.reversedArray())

    private fun aLittle(valor: BigInteger, largo: Int): ByteArray {
        val grande = valor.toByteArray()
        val salida = ByteArray(largo)
        val minimo = minOf(grande.size, largo)
        for (i in 0 until minimo) salida[i] = grande[grande.size - 1 - i]
        return salida
    }

    private fun leerInt(datos: ByteArray, posicion: Int): Int =
        (datos[posicion].toInt() and 0xFF) or
            ((datos[posicion + 1].toInt() and 0xFF) shl 8) or
            ((datos[posicion + 2].toInt() and 0xFF) shl 16) or
            ((datos[posicion + 3].toInt() and 0xFF) shl 24)

    private fun palabrasABytes(palabras: IntArray): ByteArray {
        val salida = ByteArray(palabras.size * 4)
        for (i in palabras.indices) {
            salida[i * 4] = (palabras[i] and 0xFF).toByte()
            salida[i * 4 + 1] = ((palabras[i] shr 8) and 0xFF).toByte()
            salida[i * 4 + 2] = ((palabras[i] shr 16) and 0xFF).toByte()
            salida[i * 4 + 3] = ((palabras[i] shr 24) and 0xFF).toByte()
        }
        return salida
    }

    private fun le64(valor: Long): ByteArray {
        val salida = ByteArray(8)
        for (i in 0 until 8) salida[i] = ((valor shr (8 * i)) and 0xFF).toByte()
        return salida
    }
}
