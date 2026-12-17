package com.kunzisoft.keepass.app

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * La regla de conflicto del respaldo, aparte y sin Android de por medio.
 *
 * El problema que resuelve: la copia del portal y la bóveda del teléfono pueden
 * cambiar por su lado. Antes de subir hay que mirar quién cambió, para no
 * pisar en silencio lo que hizo el otro.
 *
 * La comparación es entre dos relojes absolutos: la hora en que se escribió la
 * copia del servidor y la fecha del archivo de la bóveda en el teléfono. No se
 * usa "cuándo subí yo", porque ese apunte se borra cuando cambia la llave del
 * respaldo y entonces no hay con qué comparar (fue el fallo de la 0.5.66).
 *
 * Las tres salidas:
 *
 *  - [Decision.SUBIR]: el archivo del teléfono es más nuevo. Se sube, y si la
 *    copia del servidor no es la que subimos nosotros, se guarda antes aparte.
 *  - [Decision.APLICAR_DEL_PORTAL]: la copia del servidor es más nueva que el
 *    archivo del teléfono. Se baja, se pone en su sitio (guardando antes la del
 *    teléfono aparte), se avisa y NO se sube nada.
 *  - [Decision.SUBIR_Y_GUARDAR_PORTAL]: no se puede decidir (las dos a menos de
 *    dos minutos, o una hora que no se entiende). No se elige: se guarda aparte
 *    la del portal y se sube la del teléfono, avisando.
 */
object ClaveRespaldoConflicto {

    /**
     * Margen de dos minutos: por debajo de eso no se decide nada, porque puede
     * ser cosa de relojes y elegir mal cuesta una entrada.
     */
    const val MARGEN_MS: Long = 2L * 60L * 1000L

    enum class Decision {
        SUBIR,
        APLICAR_DEL_PORTAL,
        SUBIR_Y_GUARDAR_PORTAL
    }

    /**
     * @param horaServidor cuándo se escribió la copia del servidor, ISO UTC ("2026-12-17T23:22:53.123Z"). Vacío si no hay copia.
     * @param mtimeArchivo cuándo cambió por última vez el archivo de la bóveda en el teléfono, en milisegundos.
     */
    fun decidir(
        horaServidor: String,
        mtimeArchivo: Long,
        margenMs: Long = MARGEN_MS
    ): Decision {
        // Sin copia en el servidor no hay nada que comparar.
        if (horaServidor.isEmpty()) return Decision.SUBIR
        val servidor = enMilisegundos(horaServidor)
            ?: return Decision.SUBIR_Y_GUARDAR_PORTAL
        if (mtimeArchivo <= 0L) return Decision.SUBIR_Y_GUARDAR_PORTAL
        val diferencia = servidor - mtimeArchivo
        return when {
            diferencia > margenMs -> Decision.APLICAR_DEL_PORTAL
            diferencia < -margenMs -> Decision.SUBIR
            else -> Decision.SUBIR_Y_GUARDAR_PORTAL
        }
    }

    /** La hora del servidor en milisegundos. Null si no se entiende. */
    fun enMilisegundos(iso: String): Long? {
        val limpio = iso.trim()
        if (limpio.isEmpty()) return null
        val formatos = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SS'Z'"
        )
        for (formato in formatos) {
            try {
                val lector = SimpleDateFormat(formato, Locale.US)
                lector.timeZone = TimeZone.getTimeZone("UTC")
                lector.isLenient = false
                lector.parse(limpio)?.let { return it.time }
            } catch (_: Exception) {
                // Se prueba el siguiente formato.
            }
        }
        return null
    }
}
