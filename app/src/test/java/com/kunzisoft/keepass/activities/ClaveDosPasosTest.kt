package com.kunzisoft.keepass.activities

import com.kunzisoft.keepass.app.ClaveDosPasos
import com.kunzisoft.keepass.otp.OtpEntryFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * El campo de dos pasos: lo que se escribe tiene que acabar en algo que el
 * motor sepa leer, venga como enlace otpauth:// o como secreto Base32.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ClaveDosPasosTest {

    private val secreto = "JBSWY3DPEHPK3PXP"

    @Test
    fun elSecretoBase32SeGuardaComoEnlace() {
        val guardado = ClaveDosPasos.aTextoParaGuardar(secreto, "GitHub", "toby")
        assertNotNull(guardado)
        assertTrue(guardado!!.startsWith("otpauth://totp/"))
        assertTrue(guardado.contains("secret=$secreto"))
    }

    @Test
    fun elSecretoSeAceptaConEspaciosYGuiones() {
        val guardado = ClaveDosPasos.aTextoParaGuardar("jbsw y3dp-ehpk 3pxp", "GitHub", "toby")
        assertNotNull(guardado)
        assertTrue(guardado!!.contains(secreto))
    }

    @Test
    fun elEnlaceCompletoSeAceptaYConservaElPeriodo() {
        val enlace = "otpauth://totp/GitHub:toby?secret=$secreto&period=60&digits=8&issuer=GitHub"
        val guardado = ClaveDosPasos.aTextoParaGuardar(enlace, "GitHub", "toby")
        assertNotNull(guardado)
        assertTrue(guardado!!.contains("period=60"))
        assertTrue(guardado.contains("digits=8"))
    }

    @Test
    fun loQueNoEsNiEnlaceNiBase32SeRechaza() {
        assertNull(ClaveDosPasos.aTextoParaGuardar("mi clave del banco", "Banco", "toby"))
        assertNull(ClaveDosPasos.aTextoParaGuardar("1234567890", "Banco", "toby"))
        assertNull(ClaveDosPasos.aTextoParaGuardar("", "Banco", "toby"))
    }

    @Test
    fun elCodigoQueSePintaTieneSeisDigitos() {
        val elemento = ClaveDosPasos.elemento(secreto)
        assertNotNull(elemento)
        val codigo = String(elemento!!.token)
        assertEquals(6, codigo.length)
        assertTrue(codigo.all { it.isDigit() })
        assertTrue(elemento.secondsRemaining in 0..30)
    }

    @Test
    fun elMotorLeeLoQueSeGuarda() {
        val guardado = ClaveDosPasos.aTextoParaGuardar(secreto, "GitHub", "toby")
        val elemento = OtpEntryFields.parseOTPUri(guardado!!)
        assertNotNull(elemento)
        assertEquals(secreto, String(elemento!!.getBase32Secret()))
    }
}
