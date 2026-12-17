package com.kunzisoft.keepass.app

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Que los colores del tema se lean: contraste mínimo para texto.
 *
 * Toby lo vio en modo claro: el verde de la app quedaba casi pegado al fondo
 * (3,2 a 1) y el gris secundario iba muy justo. Esta prueba lee las dos paletas
 * de verdad, la de día y la de noche, y falla si algún par de texto baja de
 * 4,5 a 1, que es el mínimo aceptado para texto normal.
 *
 * No hace falta emulador: son cuentas con los colores del proyecto.
 */
class ClaveContrasteTest {

    private val minimo = 4.5

    @Test
    fun lasDosPaletasSeLeen() {
        val dia = colores("src/main/res/values/colors_clave.xml")
        val noche = colores("src/main/res/values-night/colors_clave.xml")
        assertTrue("faltan colores en la paleta de día", dia.size >= 10)
        assertTrue("faltan colores en la paleta de noche", noche.size >= 10)

        revisar("día", dia)
        revisar("noche", noche)
    }

    private fun revisar(nombre: String, c: Map<String, String>) {
        val pares = listOf(
            Triple("clave_text", "clave_bg", "texto principal sobre el fondo"),
            Triple("clave_text", "clave_surface", "texto principal sobre la tarjeta"),
            Triple("clave_text2", "clave_bg", "texto secundario sobre el fondo"),
            Triple("clave_text2", "clave_surface", "texto secundario sobre la tarjeta"),
            Triple("clave_verde", "clave_bg", "verde sobre el fondo"),
            Triple("clave_verde", "clave_verde_suave", "verde dentro de su pastilla"),
            Triple("clave_accent_soft", "clave_bg", "morado de texto sobre el fondo"),
            Triple("clave_peligro", "clave_bg", "rojo de aviso sobre el fondo"),
            Triple("clave_accent_text", "clave_accent", "texto del botón principal")
        )
        val problemas = mutableListOf<String>()
        pares.forEach { (frente, fondo, que) ->
            val a = c[frente] ?: return@forEach
            val b = c[fondo] ?: return@forEach
            val razon = contraste(a, b)
            println("$nombre: $que = ${"%.2f".format(razon)}:1 ($a sobre $b)")
            if (razon < minimo) {
                problemas.add("$nombre: $que da ${"%.2f".format(razon)}:1 ($a sobre $b)")
            }
        }
        if (problemas.isNotEmpty()) {
            fail("Contraste por debajo de $minimo:1:\n" + problemas.joinToString("\n"))
        }
    }

    /** Lee los colores #RRGGBB de un archivo de recursos. */
    private fun colores(relativo: String): Map<String, String> {
        // El tipo va escrito a mano y el fallo se lanza: con fail() el valor de
        // vuelta es Unit y el archivo deja de ser un File, que fue lo que rompió
        // la compilación de la prueba en la corrida del 16 de diciembre.
        val archivo: File = listOf(File(relativo), File("app/$relativo"))
            .firstOrNull { it.exists() }
            ?: throw AssertionError("no encuentro $relativo (se buscó desde ${File(".").absolutePath})")
        // Se lee con una expresión regular a propósito: los archivos son dos
        // listas de <color name="...">#RRGGBB</color> y así la prueba no depende
        // de qué versión de javax.xml traiga el Android de turno.
        val patron = Regex("<color\\s+name=\"([^\"]+)\">([^<]+)</color>")
        val salida = mutableMapOf<String, String>()
        patron.findAll(archivo.readText()).forEach { encontrado ->
            val valor = encontrado.groupValues[2].trim()
            // Se aceptan #RRGGBB y #AARRGGBB (del que se queda el color, sin el
            // alfa); una referencia a otro color (@color/...) no es un color y
            // se salta en vez de reventar la prueba.
            if (valor.startsWith("#")) {
                val limpio = valor.substring(1)
                if (limpio.length == 6 || limpio.length == 8) {
                    salida[encontrado.groupValues[1]] = "#" + limpio.takeLast(6)
                }
            }
        }
        return salida
    }

    /** Contraste según la fórmula de siempre (WCAG 2.1). */
    private fun contraste(uno: String, otro: String): Double {
        val a = luminancia(uno)
        val b = luminancia(otro)
        val claro = maxOf(a, b)
        val oscuro = minOf(a, b)
        return (claro + 0.05) / (oscuro + 0.05)
    }

    private fun luminancia(hex: String): Double {
        val limpio = hex.trim().removePrefix("#")
        require(limpio.length == 6) { "color no válido: $hex" }
        val r = limpio.substring(0, 2).toInt(16)
        val g = limpio.substring(2, 4).toInt(16)
        val b = limpio.substring(4, 6).toInt(16)
        return 0.2126 * canal(r) + 0.7152 * canal(g) + 0.0722 * canal(b)
    }

    private fun canal(valor: Int): Double {
        val c = valor / 255.0
        return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
}
