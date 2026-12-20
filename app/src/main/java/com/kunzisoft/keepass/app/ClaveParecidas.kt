package com.kunzisoft.keepass.app

import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.element.Entry
import com.kunzisoft.keepass.database.element.Group
import com.kunzisoft.keepass.model.EntryInfo
import com.kunzisoft.keepass.utils.ClaveSitios

/**
 * Las entradas que "parecen el mismo sitio" que la pagina que se esta viendo.
 *
 * Solo cuenta el tercer nivel de [ClaveSitios]: el nombre del sitio coincide pero
 * la direccion no es la misma (otra terminacion, o el nombre metido dentro de la
 * direccion). Las del mismo dominio con otro subdominio no salen por aqui: esas
 * entran solas en la busqueda normal.
 *
 * Nada se guarda de esto: se calcula cada vez que hace falta y se pregunta antes
 * de usar la entrada, para que una respuesta de una vez no se vuelva regla.
 */
object ClaveParecidas {

    /** Tope de entradas que se ofrecen en la pregunta, para no llenar la lista. */
    private const val MAXIMO = 3

    fun buscar(database: ContextualDatabase, pagina: String?): List<EntryInfo> {
        val host = ClaveSitios.hostDe(pagina) ?: return emptyList()
        val encontradas = mutableListOf<EntryInfo>()
        val plantillas = try {
            database.templatesGroup
        } catch (e: Exception) {
            null
        }
        val papelera = try {
            database.recycleBin
        } catch (e: Exception) {
            null
        }
        try {
            database.rootGroup?.let { raiz ->
                recorrer(database, raiz, plantillas, papelera, host, encontradas, false)
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveParecidas", "No se pudo recorrer la boveda", e)
            return emptyList()
        }
        return encontradas
    }

    private fun recorrer(
        database: ContextualDatabase,
        group: Group,
        plantillas: Group?,
        papelera: Group?,
        host: String,
        salida: MutableList<EntryInfo>,
        dentroDePapelera: Boolean
    ) {
        if (salida.size >= MAXIMO) return
        // Las plantillas y la papelera no son entradas que se puedan usar.
        if (plantillas != null && group == plantillas) return
        if (dentroDePapelera || (papelera != null && group == papelera)) return

        for (entry in group.getChildEntries()) {
            if (salida.size >= MAXIMO) break
            if (esParecida(database, entry, host)) {
                salida.add(database.getEntryInfoFrom(entry))
            }
        }
        for (hijo in group.getChildGroups()) {
            if (salida.size >= MAXIMO) break
            recorrer(database, hijo, plantillas, papelera, host, salida, false)
        }
    }

    private fun esParecida(database: ContextualDatabase, entry: Entry, host: String): Boolean {
        return try {
            if (database.entryIsTemplate(entry)) return false
            ClaveSitios.nivel(entry.url, host) == ClaveSitios.Nivel.PREGUNTA
        } catch (e: Exception) {
            false
        }
    }
}
