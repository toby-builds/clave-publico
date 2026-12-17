package com.kunzisoft.keepass.activities

import com.kunzisoft.keepass.app.ClaveEnte
import com.kunzisoft.keepass.app.ClaveEnteCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

/**
 * El importador de Ente Auth: que el descifrado del export cifrado sea el de
 * Ente de verdad (vector publicado por ellos) y que las lineas otpauth:// se
 * entiendan sin perder el emisor, la cuenta ni el secreto.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ClaveEnteTest {

    /**
     * Vector de Ente: clave derivada, cabecera del flujo y cifrado de "plain_text".
     * Si el descifrado se desvia un byte, esto no cuadra.
     */
    @Test
    fun descifraElVectorDeEnte() {
        val clave = Base64.getDecoder().decode("vp8d8Nee0BbIML4ab8Cp34uYnyrN77cRwTl920flyT0=")
        val cifrado = Base64.getDecoder().decode("kBXQ2PuX6y/aje5r22H0AehRPh6sQ0ULoeAO")
        val cabecera = Base64.getDecoder().decode("v7wsI+BFZsRMIjDm3rTxPhmi/CaUdkdJ")
        val plano = ClaveEnteCrypto.descifrar(cifrado, clave, cabecera)
        assertEquals("plain_text", String(plano, Charsets.UTF_8))
    }

    @Test(expected = SecurityException::class)
    fun conOtraClaveNoAbre() {
        val clave = ByteArray(32) { 7 }
        val cifrado = Base64.getDecoder().decode("kBXQ2PuX6y/aje5r22H0AehRPh6sQ0ULoeAO")
        val cabecera = Base64.getDecoder().decode("v7wsI+BFZsRMIjDm3rTxPhmi/CaUdkdJ")
        ClaveEnteCrypto.descifrar(cifrado, clave, cabecera)
    }

    @Test
    fun leeOtpauthConEmisorYCuenta() {
        val codigo = ClaveEnte.parsear(
            "otpauth://totp/GitHub:toby%40example.com?secret=JBSWY3DPEHPK3PXP" +
                "&issuer=GitHub&algorithm=SHA256&digits=8&period=60"
        )
        assertNotNull(codigo)
        assertEquals("GitHub", codigo!!.emisor)
        assertEquals("toby@example.com", codigo.cuenta)
        assertEquals("JBSWY3DPEHPK3PXP", codigo.secreto)
        assertEquals("SHA256", codigo.algoritmo)
        assertEquals(8, codigo.digitos)
        assertEquals(60, codigo.periodo)
        assertEquals("GitHub: toby@example.com", codigo.titulo())
    }

    @Test
    fun leeOtpauthSinEmisorNiParametros() {
        val codigo = ClaveEnte.parsear("otpauth://totp/Correo?secret=MFRGGZDFMZTWQ2LK")
        assertNotNull(codigo)
        assertEquals("Correo", codigo!!.cuenta)
        assertEquals("", codigo.emisor)
        assertEquals("SHA1", codigo.algoritmo)
        assertEquals(6, codigo.digitos)
        assertEquals(30, codigo.periodo)
    }

    @Test
    fun elEmisorDeLaEtiquetaGanaSiNoVieneElParametro() {
        val codigo = ClaveEnte.parsear("otpauth://totp/AWS:toby?secret=KRSXG5CTMVRXEZLU")
        assertNotNull(codigo)
        assertEquals("AWS", codigo!!.emisor)
        assertEquals("toby", codigo.cuenta)
    }

    @Test
    fun loQueNoEsOtpauthSeQuedaFuera() {
        assertNull(ClaveEnte.parsear("https://ejemplo.com"))
        assertNull(ClaveEnte.parsear("otpauth://totp/Sin secreto"))
        assertNull(ClaveEnte.parsear("otpauth://hotp/Viejo?secret=JBSWY3DPEHPK3PXP&counter=1"))
    }

    @Test
    fun leeUnArchivoDeTextoConBasuraAlrededor() {
        val texto = """
            # codigos de Ente
            otpauth://totp/GitHub:toby?secret=JBSWY3DPEHPK3PXP&issuer=GitHub
            linea que no es nada

            otpauth://totp/Correo?secret=MFRGGZDFMZTWQ2LK
        """.trimIndent()
        val codigos = ClaveEnte.leerTexto(texto)
        assertEquals(2, codigos.size)
        assertEquals("GitHub", codigos[0].emisor)
        assertEquals("Correo", codigos[1].cuenta)
    }
}
