package com.kunzisoft.keepass.app

import android.content.Context
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.element.Entry
import java.io.File

/**
 * Los adjuntos de una entrada, listos para verse fuera del formulario.
 *
 * La ficha no tiene la boveda abierta: recibe los datos por el intent. Por eso
 * los adjuntos se copian a la cache y se pasan como "nombre|ruta", que es lo
 * que la ficha necesita para enseñarlos y abrirlos. La carpeta "adjuntos" ya
 * esta declarada en el FileProvider, asi que abrirlos no necesita permisos.
 */
object ClaveAdjuntos {

    private const val CARPETA = "adjuntos"

    /** Copia los adjuntos de la entrada a la cache. Devuelve "nombre|ruta". */
    fun volcar(
        contexto: Context,
        database: ContextualDatabase,
        entrada: Entry
    ): ArrayList<String> {
        val salida = ArrayList<String>()
        val carpeta = File(contexto.cacheDir, CARPETA)
        try {
            carpeta.mkdirs()
        } catch (e: Exception) {
            android.util.Log.e("ClaveAdjuntos", "No se pudo crear la carpeta", e)
            return salida
        }
        val adjuntos = try {
            entrada.getAttachments(database.attachmentPool)
        } catch (e: Exception) {
            android.util.Log.e("ClaveAdjuntos", "No se pudieron leer los adjuntos", e)
            return salida
        }
        adjuntos.forEach { adjunto ->
            try {
                val bytes = adjunto.binaryData.getInputDataStream(database.binaryCache)
                    .use { flujo -> flujo.readBytes() }
                val archivo = File(carpeta, nombreSeguro(adjunto.name))
                archivo.writeBytes(bytes)
                salida.add(adjunto.name + "|" + archivo.absolutePath)
            } catch (e: Exception) {
                android.util.Log.e("ClaveAdjuntos", "No se pudo copiar " + adjunto.name, e)
            }
        }
        android.util.Log.i(
            "ClaveAdjuntos",
            "preparados para la ficha=" + salida.size + " de " + adjuntos.size
        )
        return salida
    }

    /** Un nombre que se pueda usar como archivo sin salirse de la carpeta. */
    private fun nombreSeguro(nombre: String): String {
        val limpio = nombre.replace('/', '_').replace('\\', '_').trim()
        return if (limpio.isEmpty()) "adjunto" else limpio
    }
}
