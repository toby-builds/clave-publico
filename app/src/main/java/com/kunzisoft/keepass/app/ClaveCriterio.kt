package com.kunzisoft.keepass.app

import java.net.URI
import java.text.Normalizer
import java.util.Locale

/**
 * El criterio unico de los importadores.
 *
 * Antes cada importador decidia a su manera (Proton por titulo+usuario, Ente
 * por secreto), asi que el mismo archivo podia entrar dos veces o quedarse
 * fuera segun de donde viniera. Aqui esta todo lo que decide "esto ya esta" y
 * "este codigo va en aquella entrada", en un solo sitio, para que los cuatro
 * importadores (Proton, Ente, Enpass y KeePass) se comporten igual.
 *
 * Reglas:
 *  - Un secreto TOTP que ya esta en la boveda no se vuelve a meter.
 *  - Una entrada con el mismo titulo y el mismo usuario ya esta.
 *  - Dos entradas del mismo sitio y el mismo usuario son la misma, aunque el
 *    titulo no coincida: "www.paypal.com" y "PayPal" son el mismo sitio.
 *  - Un codigo se pega a la entrada que ya existe si el emisor o la cuenta
 *    coinciden con el dominio de su URL, no por el titulo.
 */
object ClaveCriterio {

    /** Una entrada que ya esta en la boveda, con lo justo para compararla. */
    class Entrada(
        val titulo: String,
        val usuario: String,
        val url: String,
        val tieneCodigo: Boolean,
        val enPapelera: Boolean,
        /** Su posicion en la lista de la boveda, para poder ir a la entrada. */
        val indice: Int = -1
    )

    /** Lo que ya hay en la boveda, leido una vez antes de importar. */
    class Existentes(
        /** Secretos TOTP ya guardados, normalizados. */
        val secretos: MutableSet<String>,
        val entradas: MutableList<Entrada>
    ) {
        /** Anota una entrada que se acaba de crear, para no repetirla en el mismo archivo. */
        fun anotar(titulo: String, usuario: String, url: String, tieneCodigo: Boolean) {
            entradas.add(Entrada(titulo, usuario, url, tieneCodigo, false))
        }

        /** La entrada con ese titulo y ese usuario, si ya esta. */
        fun porTitulo(titulo: String, usuario: String): Entrada? =
            entradas.firstOrNull {
                !it.enPapelera &&
                    normalizar(it.titulo) == normalizar(titulo) &&
                    normalizar(it.usuario) == normalizar(usuario)
            }

        /** La entrada del mismo sitio y el mismo usuario, aunque el titulo no coincida. */
        fun porDominio(emisor: String, cuenta: String, usuario: String): Entrada? =
            entradas.firstOrNull { entrada ->
                if (entrada.enPapelera) return@firstOrNull false
                val mismaCuenta = normalizar(entrada.usuario) == normalizar(usuario) ||
                    normalizar(entrada.usuario) == normalizar(cuenta)
                (mismaCuenta || normalizar(entrada.usuario).isEmpty()) &&
                    coincideDominio(emisor.ifEmpty { cuenta }, cuenta, entrada.url)
            }

        /** La entrada del mismo sitio que aun no tiene codigo de dos pasos. */
        fun sinCodigoPara(emisor: String, cuenta: String): Entrada? =
            entradas.firstOrNull {
                !it.enPapelera && !it.tieneCodigo &&
                    coincideDominio(emisor.ifEmpty { cuenta }, cuenta, it.url)
            }
    }

    /** Minusculas, sin acentos y sin signos: para comparar nombres. */
    fun normalizar(texto: String): String {
        val sinAcentos = Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return sinAcentos.lowercase(Locale.ENGLISH).replace(Regex("[^a-z0-9]+"), "")
    }

    /** El secreto tal como se compara: sin espacios ni guiones y en mayusculas. */
    fun secreto(valor: String): String =
        valor.replace(" ", "").replace("-", "").trim().uppercase(Locale.ENGLISH)

    /** La llave de una entrada para saber si ya esta. */
    fun claveTitulo(titulo: String, usuario: String): String =
        normalizar(titulo) + "|" + normalizar(usuario)

    /**
     * El dominio raiz de una direccion: "https://www.paypal.com/login" da
     * "paypal". Devuelve null si no hay una direccion que valga.
     */
    fun dominioDe(url: String): String? {
        val limpia = url.trim()
        if (limpia.isEmpty()) return null
        val conEsquema = if (limpia.contains("://")) limpia else "https://$limpia"
        val host = try {
            URI(conEsquema).host
        } catch (e: Exception) {
            null
        } ?: return null
        return raizDe(host)
    }

    /** "www.paypal.com" -> "paypal"; "aws.amazon.com" -> "amazon". */
    private fun raizDe(host: String): String? {
        val partes = host.lowercase(Locale.ENGLISH).split('.').filter { it.isNotEmpty() }
        if (partes.size < 2) return null
        // Con dos partes (paypal.com) la raiz es la primera; con tres o mas
        // (www.paypal.com, aws.amazon.co.uk) se salta los subdominios conocidos.
        val sinPrefijo = if (partes.first() == "www" || partes.first() == "m") {
            partes.drop(1)
        } else {
            partes
        }
        if (sinPrefijo.size < 2) return null
        return normalizar(sinPrefijo[sinPrefijo.size - 2])
    }

    /**
     * Si un codigo de Ente (emisor y cuenta) es de la entrada de esa direccion.
     * "PayPal" con "www.paypal.com" si; "AWS" con "aws.amazon.com" tambien,
     * porque el emisor aparece en el nombre del host.
     */
    fun coincideDominio(emisor: String, cuenta: String, url: String): Boolean {
        val host = url.trim().lowercase(Locale.ENGLISH)
        if (host.isEmpty()) return false
        val raiz = dominioDe(host) ?: return false
        val emisorNormal = normalizar(emisor)
        val cuentaNormal = normalizar(cuenta.substringBefore('@'))
        if (emisorNormal.isNotEmpty() && (emisorNormal == raiz || host.contains(emisorNormal))) {
            return true
        }
        if (cuentaNormal.isNotEmpty() && (cuentaNormal == raiz || host.contains(cuentaNormal))) {
            return true
        }
        return false
    }
}
