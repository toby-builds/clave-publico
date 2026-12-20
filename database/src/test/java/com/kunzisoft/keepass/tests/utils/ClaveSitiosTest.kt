package com.kunzisoft.keepass.tests.utils

import com.kunzisoft.keepass.utils.ClaveSitios
import junit.framework.TestCase

/**
 * El criterio de "es el mismo sitio" del autorrelleno, en sus tres niveles.
 */
class ClaveSitiosTest : TestCase() {

    fun testMismaDireccion() {
        assertEquals(
            ClaveSitios.Nivel.EXACTO,
            ClaveSitios.nivel("https://www.banco.com/entrar", "www.banco.com")
        )
        assertEquals(ClaveSitios.Nivel.EXACTO, ClaveSitios.nivel("banco.com", "https://banco.com"))
        // Mayusculas y punto final no cambian la direccion.
        assertEquals(
            ClaveSitios.Nivel.EXACTO,
            ClaveSitios.nivel("https://WWW.Banco.com", "www.banco.com.")
        )
    }

    fun testMismoDominioConOtroSubdominioOSinWww() {
        assertEquals(ClaveSitios.Nivel.DOMINIO, ClaveSitios.nivel("https://banco.com", "login.banco.com"))
        assertEquals(ClaveSitios.Nivel.DOMINIO, ClaveSitios.nivel("https://www.banco.com", "banco.com"))
        assertEquals(ClaveSitios.Nivel.DOMINIO, ClaveSitios.nivel("https://banco.com", "www.banco.com"))
        assertEquals(ClaveSitios.Nivel.DOMINIO, ClaveSitios.nivel("https://mail.proton.me", "proton.me"))
        assertEquals(ClaveSitios.Nivel.DOMINIO, ClaveSitios.nivel("https://cuenta.proton.me", "mail.proton.me"))
        // Terminacion de pais de dos partes.
        assertEquals(ClaveSitios.Nivel.DOMINIO, ClaveSitios.nivel("https://www.banco.com.co", "banco.com.co"))
        assertEquals(ClaveSitios.Nivel.DOMINIO, ClaveSitios.nivel("https://aws.amazon.co.uk", "amazon.co.uk"))
    }

    fun testOtroSitioNoEsNada() {
        assertNull(ClaveSitios.nivel("https://otro.com", "banco.com"))
        assertNull(ClaveSitios.nivel("https://correo.com", "banco.com"))
        assertNull(ClaveSitios.nivel("https://banco.com", "otro.com"))
    }

    fun testMismoNombreConOtraTerminacionPregunta() {
        // Mismo nombre de sitio, otra terminacion: se pregunta.
        assertEquals(ClaveSitios.Nivel.PREGUNTA, ClaveSitios.nivel("https://banco.com", "banco.com.co"))
        assertEquals(ClaveSitios.Nivel.PREGUNTA, ClaveSitios.nivel("https://proton.me", "protonmail.com"))
        // El nombre del sitio metido dentro de la direccion.
        assertEquals(ClaveSitios.Nivel.PREGUNTA, ClaveSitios.nivel("https://banco.com", "bancolombia.com"))
        // Un nombre de tres letras no cuenta: esta en medio mundo.
        assertNull(ClaveSitios.nivel("https://app.com", "appbanco.com"))
    }

    fun testDominioCompartido() {
        // Dos apps distintas bajo el mismo techo: nunca se ofrece la una en la otra.
        assertNull(ClaveSitios.nivel("https://notas-toby.pages.dev", "https://otra-app.pages.dev"))
        assertNull(ClaveSitios.nivel("https://toby.github.io", "https://otro.github.io"))
        assertNull(ClaveSitios.nivel("https://uno.blogspot.com", "https://dos.blogspot.com"))
        // La misma app: es la misma direccion.
        assertEquals(
            ClaveSitios.Nivel.EXACTO,
            ClaveSitios.nivel("https://notas-toby.pages.dev", "notas-toby.pages.dev")
        )
        // La misma app con otro subdominio interno: pregunta.
        assertEquals(
            ClaveSitios.Nivel.PREGUNTA,
            ClaveSitios.nivel("https://app.notas.pages.dev", "app.notas-2.pages.dev")
        )
    }

    fun testAppRenombradaEnDominioCompartidoPregunta() {
        // notas-toby cambio de nombre a notas-toby-2: el nombre coincide, se pregunta.
        assertEquals(
            ClaveSitios.Nivel.PREGUNTA,
            ClaveSitios.nivel("https://notas-toby.pages.dev", "notas-toby-2.pages.dev")
        )
        // Pero la entrada de otra app no se cuela ni con pregunta.
        assertNull(ClaveSitios.nivel("https://notas-toby.pages.dev", "portal.pages.dev"))
    }

    fun testDireccionesIp() {
        assertEquals(ClaveSitios.Nivel.EXACTO, ClaveSitios.nivel("http://192.168.1.10:8080", "192.168.1.10"))
        assertNull(ClaveSitios.nivel("http://192.168.1.10", "192.168.1.11"))
    }

    fun testElOrdenPonePrimeroLaDireccionExacta() {
        val entradas = listOf(
            "https://otro.com",
            "https://login.banco.com",
            "https://banco.com"
        )
        val ordenadas = ClaveSitios.ordenar(entradas, "banco.com") { it }
        assertEquals(
            listOf("https://banco.com", "https://login.banco.com", "https://otro.com"),
            ordenadas
        )
    }

    fun testElMismoSitioNoEntraSoloCuandoEsPregunta() {
        // Lo que la busqueda automatica acepta sin preguntar son solo los dos primeros niveles.
        assertTrue(ClaveSitios.nivel("https://banco.com", "www.banco.com") == ClaveSitios.Nivel.DOMINIO)
        assertFalse(ClaveSitios.nivel("https://banco.com", "banco.com.co") == ClaveSitios.Nivel.DOMINIO)
        assertFalse(ClaveSitios.nivel("https://banco.com", "banco.com.co") == ClaveSitios.Nivel.EXACTO)
    }
}
