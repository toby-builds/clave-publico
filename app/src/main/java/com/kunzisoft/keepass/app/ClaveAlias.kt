package com.kunzisoft.keepass.app

import android.util.Log
import com.kunzisoft.keepass.database.ContextualDatabase
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Los alias de SimpleLogin de Toby, leídos con su llave de la API.
 *
 * La llave no se le pide a nadie: está guardada en la bóveda, en una entrada que
 * se llama "SimpleLogin" (o con un campo que lo diga). Aquí se busca y se usa.
 *
 * La API es la de SimpleLogin y está documentada en
 * github.com/simple-login/app/blob/master/docs/api.md: la llave va en la
 * cabecera `Authentication` (no en `Authorization`), la lista sale de
 * `/api/v2/aliases` por páginas de 20, y un alias nuevo se pide con
 * `POST /api/alias/random/new`.
 */
object ClaveAlias {

    private const val BASE = "https://app.simplelogin.io"
    private const val ETIQUETA = "ClaveAlias"

    /** Dónde estaba la llave, para poder decirlo en pantalla. */
    data class Llave(val clave: String, val entrada: String)

    data class Alias(
        val id: String,
        val email: String,
        val nota: String,
        val activo: Boolean,
        val recibidos: Int
    ) {
        val usado: Boolean get() = recibidos > 0
    }

    data class Cuenta(val nombre: String, val premium: Boolean, val maximo: Int)

    // ------------------------------------------------------------------ la llave

    /**
     * Las llaves que pueden ser la de SimpleLogin, en orden: primero las de una
     * entrada que se llame "SimpleLogin", después las de un campo que se llame
     * "api", "llave", "key" o "token". La pantalla las prueba en ese orden hasta
     * que una contesta, así da igual cómo se llame la entrada.
     */
    fun llaves(database: ContextualDatabase): List<Llave> {
        val raiz = database.rootGroup ?: return emptyList()
        val encontradas = mutableListOf<Pair<String, String>>()
        recorrer(raiz, encontradas)
        val ordenadas = encontradas.filter { it.first.contains("simplelogin", true) } +
            encontradas.filterNot { it.first.contains("simplelogin", true) }
        return ordenadas.map { Llave(it.second, it.first) }.take(6)
    }

    private fun recorrer(
        grupo: com.kunzisoft.keepass.database.element.Group,
        salida: MutableList<Pair<String, String>>
    ) {
        try {
            grupo.getChildEntries().forEach { entrada ->
                val titulo = entrada.title
                val campos = mutableListOf<Pair<String, String>>()
                try {
                    entrada.getExtraFields().forEach { campo ->
                        val valor = campo.protectedValue.toString()
                        if (valor.isNotBlank()) campos.add(campo.name to valor)
                    }
                } catch (e: Exception) {
                }
                // Un campo que se llame como una llave de API.
                campos.firstOrNull { (nombre, valor) ->
                    valor.length >= 20 && (
                        nombre.contains("api", true) || nombre.contains("llave", true) ||
                            nombre.contains("key", true) || nombre.contains("token", true)
                        )
                }?.let { (_, valor) -> salida.add(titulo to valor) }
                // O la contraseña, si la entrada es la de SimpleLogin.
                if (titulo.contains("simplelogin", true)) {
                    val contrasena = try {
                        String(entrada.password)
                    } catch (e: Exception) {
                        ""
                    }
                    if (contrasena.length >= 20) salida.add(titulo to contrasena)
                }
            }
            grupo.getChildGroups().forEach { recorrer(it, salida) }
        } catch (e: Exception) {
            Log.e(ETIQUETA, "No se pudo recorrer la boveda", e)
        }
    }

    // -------------------------------------------------------------------- la API

    /** El nombre y el plan, que es de donde sale cuántos alias caben. */
    fun cuenta(clave: String): Cuenta? {
        val texto = pedir("GET", "/api/user_info", clave, null) ?: return null
        return try {
            val j = JSONObject(texto)
            Cuenta(
                nombre = j.optString("name", ""),
                premium = j.optBoolean("is_premium", false),
                maximo = j.optInt("max_alias_free_plan", 0)
            )
        } catch (e: Exception) {
            Log.e(ETIQUETA, "Respuesta rara de user_info", e)
            null
        }
    }

    /** Todos los alias, página a página (la API da 20 por página). */
    fun listar(clave: String): List<Alias> {
        val todos = mutableListOf<Alias>()
        var pagina = 0
        while (pagina < 50) {
            val texto = pedir("GET", "/api/v2/aliases?page_id=$pagina", clave, null) ?: break
            val lote = try {
                val j = JSONObject(texto)
                val lista = j.optJSONArray("aliases") ?: break
                (0 until lista.length()).mapNotNull { i ->
                    val a = lista.optJSONObject(i) ?: return@mapNotNull null
                    Alias(
                        id = a.optString("id", ""),
                        email = a.optString("email", ""),
                        nota = a.optString("note", "").let { if (it == "null") "" else it },
                        activo = a.optBoolean("enabled", true),
                        recibidos = a.optInt("nb_forward", 0) + a.optInt("nb_reply", 0)
                    )
                }
            } catch (e: Exception) {
                Log.e(ETIQUETA, "Respuesta rara de aliases", e)
                break
            }
            if (lote.isEmpty()) break
            todos.addAll(lote)
            pagina++
        }
        return todos
    }

    /** Un alias nuevo, al azar, con la nota que se le ponga. */
    fun crear(clave: String, nota: String): Alias? {
        val cuerpo = JSONObject().put("note", nota).toString()
        val texto = pedir("POST", "/api/alias/random/new", clave, cuerpo) ?: return null
        return try {
            val a = JSONObject(texto)
            Alias(
                id = a.optString("id", ""),
                email = a.optString("email", ""),
                nota = a.optString("note", "").let { if (it == "null") "" else it },
                activo = a.optBoolean("enabled", true),
                recibidos = 0
            )
        } catch (e: Exception) {
            Log.e(ETIQUETA, "Respuesta rara al crear", e)
            null
        }
    }

    /**
     * Una llamada a la API. Devuelve el cuerpo si va bien y null si no; el motivo
     * se queda en el registro con la etiqueta ClaveAlias.
     */
    private fun pedir(metodo: String, ruta: String, clave: String, cuerpo: String?): String? {
        var conexion: HttpURLConnection? = null
        return try {
            conexion = URL(BASE + ruta).openConnection() as HttpURLConnection
            conexion.requestMethod = metodo
            conexion.connectTimeout = 10000
            conexion.readTimeout = 20000
            // SimpleLogin lee la llave de esta cabecera, no de Authorization.
            conexion.setRequestProperty("Authentication", clave)
            conexion.setRequestProperty("Accept", "application/json")
            if (cuerpo != null) {
                conexion.doOutput = true
                conexion.setRequestProperty("Content-Type", "application/json")
                conexion.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val codigo = conexion.responseCode
            val flujo = if (codigo in 200..299) conexion.inputStream else conexion.errorStream
            val texto = flujo?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (codigo !in 200..299) {
                Log.e(ETIQUETA, "SimpleLogin contesto $codigo en $ruta: $texto")
                return null
            }
            texto
        } catch (e: Exception) {
            Log.e(ETIQUETA, "No se pudo hablar con SimpleLogin", e)
            null
        } finally {
            try {
                conexion?.disconnect()
            } catch (e: Exception) {
            }
        }
    }
}
