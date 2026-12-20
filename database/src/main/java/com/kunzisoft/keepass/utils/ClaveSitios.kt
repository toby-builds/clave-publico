package com.kunzisoft.keepass.utils

import java.util.Locale

/**
 * El criterio de "es el mismo sitio" para el autorrelleno.
 *
 * Tres niveles, en este orden:
 *
 *  1. EXACTO: la misma direccion, letra por letra (sin mayusculas ni punto final).
 *  2. DOMINIO: el mismo dominio propio con otro subdominio o con/sin www.
 *     "login.banco.com" y "www.banco.com" son el mismo sitio que "banco.com".
 *     Este nivel entra solo, sin preguntar.
 *  3. PREGUNTA: el nombre del sitio coincide pero la direccion no es la misma
 *     ("banco.com" guardado y la pagina es "banco.com.co"), o el nombre de uno
 *     esta dentro del otro ("notas-toby.pages.dev" guardado y la pagina es
 *     "notas-toby-2.pages.dev"). Aqui no se ofrece nada solo: se pregunta.
 *
 * En los dominios compartidos (pages.dev, github.io, blogspot...) conviven miles
 * de sitios que no tienen nada que ver, asi que el nivel 2 no existe ahi: la
 * entrada de una app no se ofrece en la pagina de otra. Solo queda el nivel 3, y
 * solo si el nombre coincide.
 *
 * Nada de esto se guarda: cada vez que hace falta se vuelve a decidir, para que
 * una respuesta de una vez no se convierta en regla para siempre.
 */
object ClaveSitios {

    /** Lo que puede pasar entre una entrada guardada y la pagina que se esta viendo. */
    enum class Nivel {
        /** La misma direccion, letra por letra. */
        EXACTO,
        /** Otro subdominio o con/sin www del mismo dominio propio: entra solo. */
        DOMINIO,
        /** El nombre coincide pero la direccion no: se pregunta antes de usarla. */
        PREGUNTA
    }

    /**
     * Dominios donde cada subdominio es un sitio distinto de otro cliente.
     * Se comparan por el final del host.
     */
    private val COMPARTIDOS = listOf(
        "pages.dev", "github.io", "gitlab.io", "blogspot.com", "netlify.app",
        "netlify.com", "vercel.app", "web.app", "firebaseapp.com", "herokuapp.com",
        "glitch.me", "onrender.com", "fly.dev", "workers.dev", "repl.co",
        "surge.sh", "translate.goog", "appspot.com", "azurewebsites.net",
        "wixsite.com", "weebly.com", "wordpress.com", "tumblr.com", "substack.com",
        "notion.site", "readthedocs.io", "ngrok.io", "ngrok-free.app",
        "trycloudflare.com", "jimdofree.com", "webnode.page", "carrd.co",
        "myshopify.com", "bigcartel.com", "square.site", "bubbleapps.io",
        "replit.app", "replit.dev", "vercel.dev", "railway.app", "deno.dev",
        "gitbook.io", "hashnode.dev", "bearblog.dev", "neocities.org",
        "blogspot.com.ar", "blogspot.com.co", "blogspot.com.br", "blogspot.mx"
    )

    /** Terminaciones de pais que van en dos partes ("banco.com.co"). */
    private val DOS_PARTES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "ltd.uk", "plc.uk",
        "com.au", "net.au", "org.au", "edu.au", "co.nz", "net.nz", "org.nz",
        "com.br", "net.br", "org.br", "com.ar", "net.ar", "org.ar",
        "com.co", "net.co", "org.co", "com.mx", "com.ve", "com.ec", "com.pe",
        "com.cl", "com.uy", "com.py", "com.bo", "com.do", "com.gt", "com.pa",
        "com.sv", "com.hn", "com.ni", "com.cr", "co.jp", "or.jp", "ne.jp",
        "co.kr", "or.kr", "com.cn", "net.cn", "org.cn", "com.hk", "com.tw",
        "com.sg", "com.my", "com.ph", "com.vn", "com.pk", "com.eg", "com.sa",
        "com.tr", "co.in", "co.za", "co.il", "com.ng", "com.ua", "co.id",
        "com.mm", "com.kw", "com.qa", "com.bh", "com.om", "com.es", "com.ru"
    )

    /** El host de una direccion, con la misma tolerancia que el resto de la app. */
    fun hostDe(direccion: String?): String? {
        val limpia = direccion?.trim().orEmpty()
        if (limpia.isEmpty()) return null
        val host = buildURLFromDomain(limpia)?.host ?: return null
        return normalizarHost(host)
    }

    private fun normalizarHost(host: String): String? {
        val sinPunto = host.trim().trimEnd('.').lowercase(Locale.ENGLISH)
        if (sinPunto.isEmpty()) return null
        // El usuario y la contrasena no forman parte del sitio.
        return sinPunto.substringAfterLast('@')
    }

    /** Si el host vive en un dominio donde cada cliente es un sitio aparte. */
    fun esCompartido(host: String): Boolean {
        val limpio = normalizarHost(host) ?: return false
        return COMPARTIDOS.any { limpio == it || limpio.endsWith("." + it) }
    }

    /** Si el host es una direccion IP: ahi no hay dominio ni subdominios que valgan. */
    fun esIp(host: String): Boolean {
        val limpio = normalizarHost(host) ?: return false
        if (!Regex("^[0-9.]+$").matches(limpio)) return false
        return limpio.split('.').all { parte -> parte.isNotEmpty() && parte.length <= 3 }
    }

    /**
     * El dominio propio de un host: "www.banco.com" da "banco.com" y
     * "aws.amazon.co.uk" da "amazon.co.uk".
     */
    fun dominioDe(host: String): String? {
        val limpio = normalizarHost(host) ?: return null
        if (esIp(limpio)) return limpio
        val partes = limpio.split('.').filter { it.isNotEmpty() }
        if (partes.size < 2) return null
        val dosPartes = partes.takeLast(2).joinToString(".")
        val cuantas = if (partes.size >= 3 && DOS_PARTES.contains(dosPartes)) 3 else 2
        return partes.takeLast(cuantas).joinToString(".")
    }

    /**
     * El nombre con el que se reconoce el sitio:
     *  - dominio propio: "banco" en "www.banco.com" y en "banco.com.co".
     *  - dominio compartido: lo que va antes del dominio compartido, entero:
     *    "notas-toby" en "notas-toby.pages.dev", "app.midominio" en
     *    "app.midominio.pages.dev".
     *  - una IP: la IP tal cual.
     */
    fun nombreDeSitio(host: String): String? {
        val limpio = normalizarHost(host) ?: return null
        if (esIp(limpio)) return limpio
        COMPARTIDOS.firstOrNull { limpio == it || limpio.endsWith("." + it) }?.let { sufijo ->
            val antes = limpio.removeSuffix(sufijo).trimEnd('.')
            return antes.ifEmpty { null }
        }
        val dominio = dominioDe(limpio) ?: return null
        return dominio.substringBefore('.').ifEmpty { null }
    }

    /**
     * Decide que hay entre la direccion guardada en la entrada y la de la pagina
     * que se esta viendo. Devuelve null cuando no hay nada que ver entre las dos.
     */
    fun nivel(guardado: String?, pagina: String?): Nivel? {
        val a = hostDe(guardado) ?: return null
        val b = hostDe(pagina) ?: return null
        if (a == b) return Nivel.EXACTO
        if (esIp(a) || esIp(b)) return null

        val nombreA = nombreDeSitio(a)
        val nombreB = nombreDeSitio(b)

        // Dominio compartido: el mismo techo no significa el mismo sitio.
        if (esCompartido(a) || esCompartido(b)) {
            return if (mismoNombre(nombreA, nombreB)) Nivel.PREGUNTA else null
        }

        val dominioA = dominioDe(a)
        val dominioB = dominioDe(b)
        if (dominioA != null && dominioA == dominioB) return Nivel.DOMINIO

        return if (mismoNombre(nombreA, nombreB)) Nivel.PREGUNTA else null
    }

    /**
     * Si dos nombres de sitio son el mismo nombre: iguales, o uno dentro del otro
     * con cuatro letras o mas ("notas-toby" dentro de "notas-toby-2"). Menos de
     * cuatro letras no cuenta: "app" esta en medio mundo.
     */
    fun mismoNombre(nombreA: String?, nombreB: String?): Boolean {
        val a = nombreA?.lowercase(Locale.ENGLISH)?.trim().orEmpty()
        val b = nombreB?.lowercase(Locale.ENGLISH)?.trim().orEmpty()
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        if (a.length >= 4 && b.contains(a)) return true
        if (b.length >= 4 && a.contains(b)) return true
        return false
    }

    /**
     * El puesto de una entrada para la pagina que se esta viendo: 0 la misma
     * direccion, 1 el mismo dominio, 2 lo demas. Sirve para que la coincidencia
     * exacta salga siempre primera.
     */
    fun puesto(guardado: String?, pagina: String?): Int = when (nivel(guardado, pagina)) {
        Nivel.EXACTO -> 0
        Nivel.DOMINIO -> 1
        Nivel.PREGUNTA -> 2
        null -> 3
    }

    /**
     * Ordena las entradas para una pagina: primero la direccion exacta, despues
     * el resto del mismo dominio. El orden de dentro de cada grupo no cambia.
     */
    fun <T> ordenar(entradas: List<T>, pagina: String?, urlDe: (T) -> String?): List<T> =
        entradas.sortedWith(compareBy { puesto(urlDe(it), pagina) })
}
