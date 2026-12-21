package com.kunzisoft.keepass.app

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Decide qué snapshot conservar antes de bajar o sustituir una bóveda. */
object ClaveRespaldoConflicto {

    /** Margen para que un pequeño desfase de relojes no cambie el ganador. */
    const val MARGEN_MS: Long = 2L * 60L * 1000L

    enum class Decision {
        SIN_CAMBIOS,
        SUBIR,
        APLICAR_DEL_PORTAL,
        SUBIR_Y_GUARDAR_PORTAL_ANTIGUA,
        SUBIR_Y_GUARDAR_PORTAL_INCIERTA
    }

    /**
     * El SHA-256 compara el contenido de la bóveda local con el metadata R2; el
     * ETag identifica la revisión remota. Las horas solo ordenan copias que ya
     * sabemos que difieren.
     */
    fun decidir(
        huellaLocal: String,
        huellaLocalSubida: String,
        huellaServidor: String,
        etagServidor: String,
        etagSubida: String,
        horaServidor: String,
        horaServidorSubida: String,
        margenMs: Long = MARGEN_MS
    ): Decision {
        if (huellaServidor.isNotEmpty() && huellaServidor == huellaLocal) {
            return Decision.SIN_CAMBIOS
        }
        if (huellaLocalSubida.isEmpty() || etagSubida.isEmpty() || etagServidor.isEmpty()) {
            return Decision.SUBIR_Y_GUARDAR_PORTAL_INCIERTA
        }
        if (etagServidor == etagSubida && huellaLocal == huellaLocalSubida) {
            // Ya se verificó esa misma versión del servidor contra ese archivo.
            return Decision.SIN_CAMBIOS
        }

        val localCambio = huellaLocal != huellaLocalSubida
        val servidorCambio = if (huellaServidor.isNotEmpty()) {
            huellaServidor != huellaLocalSubida
        } else {
            etagServidor != etagSubida
        }
        if (localCambio && !servidorCambio) {
            return Decision.SUBIR_Y_GUARDAR_PORTAL_ANTIGUA
        }
        if (!localCambio && !servidorCambio) {
            return Decision.SUBIR_Y_GUARDAR_PORTAL_INCIERTA
        }

        val servidorMs = enMilisegundos(horaServidor)
        if (localCambio && servidorCambio) {
            // Los dos lados divergen del último estado aceptado. El reloj no
            // decide quién pierde: conserva el archivo local y fusiona la
            // revisión remota; el PUT seguirá protegido por If-Match.
            return Decision.APLICAR_DEL_PORTAL
        }

        // Solo cambió el servidor. La hora se compara con la última versión
        // aceptada, no se usa por sí sola para afirmar igualdad de contenido.
        val horaAnterior = enMilisegundos(horaServidorSubida)
        if (servidorMs == null || horaAnterior == null) {
            return Decision.SUBIR_Y_GUARDAR_PORTAL_INCIERTA
        }
        return when {
            servidorMs > horaAnterior + margenMs -> Decision.APLICAR_DEL_PORTAL
            servidorMs < horaAnterior - margenMs ->
                Decision.SUBIR_Y_GUARDAR_PORTAL_ANTIGUA
            else -> Decision.SUBIR_Y_GUARDAR_PORTAL_INCIERTA
        }
    }

    /** La hora ISO UTC en milisegundos. Null si no se entiende. */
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
