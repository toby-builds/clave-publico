package com.kunzisoft.keepass.app

import android.content.Context
import android.net.Uri
import com.kunzisoft.keepass.database.ContextualDatabase
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saca una copia de la bóveda fuera del teléfono.
 *
 * El archivo de la bóveda vive en la carpeta privada de la app, donde no se
 * llega con un explorador ni por USB. Esta es la puerta para sacarlo: se elige
 * dónde guardarlo (Descargas, Drive, Dropbox, el correo) y se copia el archivo
 * tal cual, cifrado con su contraseña de siempre. La app no guarda ninguna
 * llave para esto ni manda nada a ningún sitio.
 */
object ClaveExportar {

    /** El nombre que se propone, con la fecha del día. */
    fun nombreSugerido(): String {
        val fecha = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(Date())
        return "clave-$fecha.kdbx"
    }

    /** Copia el archivo de la bóveda al destino que eligió el usuario. */
    fun copiar(contexto: Context, database: ContextualDatabase, destino: Uri): Boolean {
        val ruta = database.fileUri?.path
        if (ruta.isNullOrEmpty()) {
            android.util.Log.e("ClaveExportar", "La boveda no tiene archivo")
            return false
        }
        val origen = File(ruta)
        if (!origen.exists()) {
            android.util.Log.e("ClaveExportar", "No existe el archivo de la boveda")
            return false
        }
        return try {
            val salida = contexto.contentResolver.openOutputStream(destino, "wt")
            if (salida == null) {
                android.util.Log.e("ClaveExportar", "No se pudo abrir el destino")
                return false
            }
            salida.use { flujo ->
                origen.inputStream().use { entrada -> entrada.copyTo(flujo) }
            }
            android.util.Log.i(
                "ClaveExportar",
                "copia hecha bytes=" + origen.length() + " nombre=" + nombreSugerido()
            )
            true
        } catch (e: Exception) {
            android.util.Log.e("ClaveExportar", "No se pudo copiar la boveda", e)
            false
        }
    }
}
