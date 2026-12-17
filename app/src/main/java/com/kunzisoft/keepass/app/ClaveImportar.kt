/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 *
 * This file is part of KeePassDX.
 *
 * KeePassDX is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option)
 * any later version.
 *
 * KeePassDX is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 *
 * You should have received a copy of the GNU General Public License along with
 * KeePassDX. If not, see <http://www.gnu.org/licenses/>.
 *
 */
package com.kunzisoft.keepass.app

/**
 * Lee el CSV que exporta Proton Pass y lo deja en filas listas para guardar.
 *
 * El formato lo manda Proton (WebClients, packages/pass/lib/export/csv.ts):
 * cabecera "type,name,url,email,username,password,note,totp,createTime,modifyTime,vault".
 * Las columnas se leen por nombre, no por posicion: si Proton cambia el orden, la
 * contrasena no acaba en el sitio del usuario.
 *
 * Los tipos de tarjeta e identidad no vienen en columnas: Proton mete el contenido
 * como JSON dentro de la columna de la nota (EXPORT_AS_JSON_TYPES en ese archivo).
 * Aqui se abre ese JSON y se deja en lineas legibles.
 */
object ClaveImportar {

    /** Una fila del CSV ya separada por columnas conocidas. */
    data class Fila(
        val tipo: String,
        val nombre: String,
        val url: String,
        val email: String,
        val usuario: String,
        val password: String,
        val nota: String,
        val totp: String,
        val boveda: String,
        /** En el JSON de Proton viene el estado: 1 es normal, 2 es papelera. */
        val enPapelera: Boolean = false,
        /** Los campos propios del elemento, ya con su etiqueta. */
        val campos: List<Pair<String, String>> = emptyList(),
        /** Todas las direcciones; la primera es la del elemento. */
        val urls: List<String> = emptyList()
    )

    /** Lo que salio de leer un archivo: las filas o el motivo de que no haya. */
    data class Lectura(
        val filas: List<Fila> = emptyList(),
        val formato: String = "",
        val error: String? = null
    )

    /** Etiquetas de las claves del JSON de tarjeta e identidad. */
    private val NOMBRES = mapOf(
        "cardholderName" to "Titular",
        "cardType" to "Tipo de tarjeta",
        "number" to "Numero",
        "cvc" to "CVC",
        "expirationDate" to "Caducidad",
        "pin" to "PIN",
        "fullName" to "Nombre",
        "email" to "Correo",
        "phoneNumber" to "Telefono",
        "streetAddress" to "Direccion",
        "zipCode" to "Codigo postal",
        "city" to "Ciudad",
        "state" to "Provincia",
        "county" to "Condado",
        "country" to "Pais",
        "floor" to "Piso",
        "company" to "Empresa",
        "jobTitle" to "Puesto",
        "ssid" to "Red",
        "security" to "Seguridad"
    )

    /**
     * Devuelve las filas del CSV. Si el archivo no trae la cabecera de Proton,
     * devuelve una lista vacia en vez de inventarse columnas.
     */
    fun leer(texto: String): List<Fila> {
        val limpio = texto.removePrefix("\uFEFF")
        val filas = parseCsv(limpio)
        if (filas.isEmpty()) return emptyList()
        val cabecera = filas.first().map { it.trim().lowercase() }
        if (!cabecera.contains("name")) return emptyList()

        fun col(nombre: String): Int = cabecera.indexOf(nombre)
        val iTipo = col("type")
        val iNombre = col("name")
        val iUrl = col("url")
        val iEmail = col("email")
        val iUsuario = col("username")
        val iPassword = col("password")
        val iNota = col("note")
        val iTotp = col("totp")
        val iBoveda = col("vault")

        fun valor(fila: List<String>, i: Int): String =
            if (i >= 0 && i < fila.size) fila[i] else ""

        return filas.drop(1)
            .filter { fila -> fila.any { it.isNotBlank() } }
            .map { fila ->
                Fila(
                    tipo = valor(fila, iTipo).trim().lowercase(),
                    nombre = valor(fila, iNombre).trim(),
                    url = valor(fila, iUrl).trim(),
                    email = valor(fila, iEmail).trim(),
                    usuario = valor(fila, iUsuario).trim(),
                    // La contrasena se deja tal cual: un espacio puede ser parte de ella.
                    password = valor(fila, iPassword),
                    nota = valor(fila, iNota),
                    totp = valor(fila, iTotp).trim(),
                    boveda = valor(fila, iBoveda).trim(),
                    urls = valor(fila, iUrl).split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                )
            }
    }

    /**
     * CSV de verdad: comillas dobles para los campos con comas o saltos de linea,
     * y dos comillas seguidas para una comilla dentro del texto.
     */
    fun parseCsv(texto: String): List<List<String>> {
        val filas = mutableListOf<List<String>>()
        var fila = mutableListOf<String>()
        val campo = StringBuilder()
        var entreComillas = false
        var i = 0
        while (i < texto.length) {
            val c = texto[i]
            if (entreComillas) {
                when {
                    c == '"' && i + 1 < texto.length && texto[i + 1] == '"' -> {
                        campo.append('"')
                        i++
                    }
                    c == '"' -> entreComillas = false
                    else -> campo.append(c)
                }
            } else {
                when (c) {
                    '"' -> entreComillas = true
                    ',' -> {
                        fila.add(campo.toString())
                        campo.setLength(0)
                    }
                    '\r' -> Unit
                    '\n' -> {
                        fila.add(campo.toString())
                        campo.setLength(0)
                        filas.add(fila)
                        fila = mutableListOf()
                    }
                    else -> campo.append(c)
                }
            }
            i++
        }
        if (campo.isNotEmpty() || fila.isNotEmpty()) {
            fila.add(campo.toString())
            filas.add(fila)
        }
        return filas
    }

    /**
     * Lee el CSV de Enpass: el que sale de Ajustes > Exportar > CSV. Las
     * columnas se leen por nombre, no por posicion, porque Enpass cambia el
     * orden segun la version: Title,Username,Password,Website,Note,Tags,Category.
     */
    fun leerEnpass(texto: String): List<Fila> {
        val limpio = texto.removePrefix("\uFEFF")
        val filas = parseCsv(limpio)
        if (filas.isEmpty()) return emptyList()
        val cabecera = filas.first().map { it.trim().lowercase() }
        fun col(vararg nombres: String): Int =
            nombres.map { cabecera.indexOf(it) }.firstOrNull { it >= 0 } ?: -1
        val iTitulo = col("title", "titulo")
        val iUsuario = col("username", "user", "usuario")
        val iPassword = col("password", "contrasena")
        val iSitio = col("website", "url", "web site", "sitio")
        val iNota = col("note", "notes", "nota")
        val iCategoria = col("category", "categoria")
        val iEtiquetas = col("tags", "etiquetas")
        val iOtp = col("totp", "otp", "one-time password")
        if (iTitulo < 0 && iPassword < 0) return emptyList()

        fun valor(fila: List<String>, i: Int): String =
            if (i >= 0 && i < fila.size) fila[i] else ""

        return filas.drop(1)
            .filter { fila -> fila.any { it.isNotBlank() } }
            .map { fila ->
                val categoria = valor(fila, iCategoria).trim()
                val etiquetas = valor(fila, iEtiquetas).trim()
                val nota = valor(fila, iNota)
                // La categoria y las etiquetas no se pierden: van a la nota,
                // porque una entrada de este contenedor no tiene campo propio.
                val extra = mutableListOf<String>()
                if (categoria.isNotEmpty() && !categoria.equals("Login", true)) {
                    extra.add("Categoria: " + categoria)
                }
                if (etiquetas.isNotEmpty()) extra.add("Etiquetas: " + etiquetas)
                Fila(
                    tipo = "login",
                    nombre = valor(fila, iTitulo).trim(),
                    url = valor(fila, iSitio).trim(),
                    email = "",
                    usuario = valor(fila, iUsuario).trim(),
                    password = valor(fila, iPassword),
                    nota = (listOf(nota.trim()) + extra).filter { it.isNotEmpty() }.joinToString("\n"),
                    totp = valor(fila, iOtp).trim(),
                    boveda = "",
                    urls = listOf(valor(fila, iSitio).trim()).filter { it.isNotEmpty() }
                )
            }
    }

    /**
     * Lee el CSV de KeePass: la cabecera es siempre
     * "Account","Login Name","Password","Web Site","Comments" (KeePass 1.x y
     * el export CSV de KeePass 2.x). El nombre de la cuenta es el titulo.
     */
    fun leerKeePassCsv(texto: String): List<Fila> {
        val limpio = texto.removePrefix("\uFEFF")
        val filas = parseCsv(limpio)
        if (filas.isEmpty()) return emptyList()
        val cabecera = filas.first().map { it.trim().lowercase() }
        fun col(vararg nombres: String): Int =
            nombres.map { cabecera.indexOf(it) }.firstOrNull { it >= 0 } ?: -1
        val iCuenta = col("account", "title")
        val iUsuario = col("login name", "username", "user name")
        val iPassword = col("password")
        val iSitio = col("web site", "website", "url")
        val iNota = col("comments", "notes", "note")
        if (iCuenta < 0 || iPassword < 0) return emptyList()

        fun valor(fila: List<String>, i: Int): String =
            if (i >= 0 && i < fila.size) fila[i] else ""

        return filas.drop(1)
            .filter { fila -> fila.any { it.isNotBlank() } }
            .map { fila ->
                val sitio = valor(fila, iSitio).trim()
                Fila(
                    tipo = "login",
                    nombre = valor(fila, iCuenta).trim(),
                    url = sitio,
                    email = "",
                    usuario = valor(fila, iUsuario).trim(),
                    password = valor(fila, iPassword),
                    nota = valor(fila, iNota),
                    totp = "",
                    boveda = "",
                    urls = listOf(sitio).filter { it.isNotEmpty() }
                )
            }
    }

    /**
     * Lee el XML de KeePass 2.x: grupos anidados con sus entradas dentro. Cada
     * entrada es una lista de <String> con Key/Value (Title, UserName,
     * Password, URL, Notes y el otp si lo tiene). La boveda de la fila es el
     * primer grupo de dentro de la raiz, para que los grupos no se pierdan.
     */
    fun leerKeePassXml(texto: String): List<Fila> {
        val salida = mutableListOf<Fila>()
        try {
            val parser = android.util.Xml.newPullParser()
            parser.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(java.io.StringReader(texto))
            val grupos = mutableListOf<String>()
            var enEntrada = false
            var clave = ""
            var titulo = ""
            var usuario = ""
            var password = ""
            var url = ""
            var nota = ""
            var otp = ""
            var leyendoClave = false
            var leyendoValor = false
            val buffer = StringBuilder()
            var evento = parser.eventType
            while (evento != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (evento) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> when (parser.name) {
                        "Group" -> grupos.add("")
                        "Name" -> if (!enEntrada && grupos.isNotEmpty()) {
                            buffer.setLength(0)
                            leyendoClave = true
                        }
                        "Entry" -> {
                            enEntrada = true
                            titulo = ""; usuario = ""; password = ""; url = ""
                            nota = ""; otp = ""
                        }
                        "Key" -> if (enEntrada) {
                            buffer.setLength(0)
                            leyendoClave = true
                        }
                        "Value" -> if (enEntrada) {
                            buffer.setLength(0)
                            leyendoValor = true
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.TEXT -> {
                        if (leyendoClave || leyendoValor) buffer.append(parser.text)
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> when (parser.name) {
                        "Group" -> if (grupos.isNotEmpty()) grupos.removeAt(grupos.size - 1)
                        "Name" -> if (leyendoClave && !enEntrada && grupos.isNotEmpty()) {
                            grupos[grupos.size - 1] = buffer.toString().trim()
                            leyendoClave = false
                        }
                        "Key" -> {
                            if (enEntrada) clave = buffer.toString().trim()
                            leyendoClave = false
                        }
                        "Value" -> {
                            if (enEntrada) {
                                val valor = buffer.toString()
                                when (clave) {
                                    "Title" -> titulo = valor.trim()
                                    "UserName" -> usuario = valor.trim()
                                    "Password" -> password = valor
                                    "URL" -> url = valor.trim()
                                    "Notes" -> nota = valor
                                    "otp", "TOTP Seed" -> otp = valor.trim()
                                }
                            }
                            leyendoValor = false
                        }
                        "Entry" -> {
                            enEntrada = false
                            if (titulo.isNotEmpty() || usuario.isNotEmpty() || url.isNotEmpty()) {
                                // grupos[0] es la raiz (el nombre de la base); la
                                // boveda es el primer grupo de dentro si lo hay.
                                val boveda = if (grupos.size >= 2) grupos[1] else ""
                                salida.add(
                                    Fila(
                                        tipo = "login",
                                        nombre = titulo,
                                        url = url,
                                        email = "",
                                        usuario = usuario,
                                        password = password,
                                        nota = nota,
                                        totp = otp,
                                        boveda = boveda,
                                        urls = listOf(url).filter { it.isNotEmpty() }
                                    )
                                )
                            }
                        }
                    }
                }
                evento = parser.next()
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveImportar", "XML de KeePass ilegible", e)
            return emptyList()
        }
        return salida
    }

    /**
     * Lee el archivo elegido, sea del formato que sea, y dice cual era. Los
     * cuatro importadores (Proton, Ente, Enpass y KeePass) acaban en el mismo
     * criterio: lo que ya esta no se repite y los codigos van a su entrada.
     */
    fun leerArchivo(bytes: ByteArray): Lectura {
        if (bytes.isEmpty()) return Lectura(error = "El archivo esta vacio")
        // Un ZIP empieza por "PK": dentro va data.json (o data.pgp si va cifrado).
        if (bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            return leerZip(bytes)
        }
        val texto = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        if (texto.trimStart().firstOrNull() == '{') {
            val filas = leerJson(texto)
            return if (filas.isEmpty()) {
                Lectura(error = "El JSON no trae elementos de Proton Pass")
            } else {
                Lectura(filas = filas, formato = "JSON de Proton Pass")
            }
        }
        // El XML de KeePass: grupos anidados con sus entradas.
        if (texto.trimStart().startsWith("<")) {
            if (!texto.contains("KeePass", ignoreCase = true) &&
                !texto.contains("<Entry", ignoreCase = true)
            ) {
                return Lectura(error = "Ese XML no parece un export de KeePass")
            }
            val filas = leerKeePassXml(texto)
            return if (filas.isEmpty()) {
                Lectura(error = "El XML de KeePass no trae entradas")
            } else {
                Lectura(filas = filas, formato = "XML de KeePass")
            }
        }
        val cabecera = parseCsv(texto).firstOrNull()?.map { it.trim().lowercase() }.orEmpty()
        if (cabecera.contains("type") && cabecera.contains("name")) {
            val filas = leer(texto)
            return if (filas.isEmpty()) {
                Lectura(error = "El CSV no trae la cabecera de Proton Pass")
            } else {
                Lectura(filas = filas, formato = "CSV de Proton Pass")
            }
        }
        if (cabecera.contains("account") && cabecera.contains("password")) {
            val filas = leerKeePassCsv(texto)
            return if (filas.isEmpty()) {
                Lectura(error = "El CSV de KeePass no trae cuentas")
            } else {
                Lectura(filas = filas, formato = "CSV de KeePass")
            }
        }
        if (cabecera.contains("title") && cabecera.contains("password")) {
            val filas = leerEnpass(texto)
            return if (filas.isEmpty()) {
                Lectura(error = "El CSV de Enpass no trae elementos")
            } else {
                Lectura(filas = filas, formato = "CSV de Enpass")
            }
        }
        return Lectura(
            error = "No reconozco ese archivo. Sirven el CSV, el ZIP o el JSON de Proton " +
                "Pass, el CSV de Enpass, el CSV o el XML de KeePass, y los codigos de Ente Auth."
        )
    }

    /** El ZIP del export: se busca data.json dentro. */
    private fun leerZip(bytes: ByteArray): Lectura {
        var json: String? = null
        var cifrado = false
        try {
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entrada = zip.nextEntry ?: break
                    val nombre = entrada.name.lowercase()
                    if (nombre.endsWith("data.json")) {
                        json = zip.readBytes().toString(Charsets.UTF_8)
                        break
                    }
                    if (nombre.endsWith("data.pgp")) cifrado = true
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveImportar", "No se pudo abrir el ZIP", e)
            return Lectura(error = "No se pudo abrir el ZIP")
        }
        val contenido = json
        if (contenido == null) {
            return Lectura(
                error = if (cifrado) {
                    "Ese ZIP viene cifrado (data.pgp). Exporta el ZIP sin cifrar o el CSV."
                } else {
                    "El ZIP no trae data.json: no parece un export de Proton Pass"
                }
            )
        }
        val filas = leerJson(contenido)
        return if (filas.isEmpty()) {
            Lectura(error = "El export no trae elementos")
        } else {
            Lectura(filas = filas, formato = "ZIP de Proton Pass (data.json)")
        }
    }

    /** El JSON del export: el de dentro del ZIP o el que se elija suelto. */
    fun leerJson(texto: String): List<Fila> {
        return try {
            val raiz = org.json.JSONObject(texto)
            val bovedas = raiz.optJSONObject("vaults") ?: return emptyList()
            val salida = mutableListOf<Fila>()
            val ids = bovedas.keys()
            while (ids.hasNext()) {
                val boveda = bovedas.optJSONObject(ids.next()) ?: continue
                val nombreBoveda = boveda.optString("name", "")
                val items = boveda.optJSONArray("items") ?: continue
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    salida.add(filaDeItem(item, nombreBoveda))
                }
            }
            salida
        } catch (e: Exception) {
            android.util.Log.e("ClaveImportar", "JSON ilegible", e)
            emptyList()
        }
    }

    private fun filaDeItem(item: org.json.JSONObject, boveda: String): Fila {
        val data = item.optJSONObject("data") ?: org.json.JSONObject()
        val meta = data.optJSONObject("metadata") ?: org.json.JSONObject()
        val contenido = data.optJSONObject("content") ?: org.json.JSONObject()
        val tipo = normalizarTipo(data.optString("type", "login"))
        val urls = mutableListOf<String>()
        contenido.optJSONArray("urls")?.let { arreglo ->
            for (i in 0 until arreglo.length()) {
                val u = arreglo.optString(i, "").trim()
                if (u.isNotEmpty()) urls.add(u)
            }
        }
        val campos = mutableListOf<Pair<String, String>>()
        data.optJSONArray("extraFields")?.let { arreglo ->
            for (i in 0 until arreglo.length()) {
                val campo = arreglo.optJSONObject(i) ?: continue
                val etiqueta = campo.optString("fieldName", "").ifEmpty { "Campo " + (i + 1) }
                val datos = campo.optJSONObject("data")
                val valor = when (campo.optString("type", "text")) {
                    "totp" -> datos?.optString("totpUri", "").orEmpty()
                    "timestamp" -> datos?.optString("timestamp", "").orEmpty()
                    else -> datos?.optString("content", "").orEmpty()
                }
                if (valor.isNotBlank()) campos.add(etiqueta to valor)
            }
        }
        val nota = meta.optString("note", "")
        // Tarjeta, identidad, SSH, wifi y los propios: su contenido no tiene columnas.
        val notaCompleta = if (tipo in listOf("tarjeta", "identidad", "mas")) {
            listOfNotNull(nota.takeIf { it.isNotBlank() }, contenidoLegible(contenido))
                .joinToString("\n")
        } else {
            nota
        }
        val usuario = when (tipo) {
            "login" -> contenido.optString("itemUsername", "")
            "alias" -> item.optString("aliasEmail", "")
            else -> ""
        }
        val email = if (tipo == "login") contenido.optString("itemEmail", "") else ""
        return Fila(
            tipo = tipo,
            nombre = meta.optString("name", "").trim(),
            url = urls.firstOrNull().orEmpty(),
            email = email,
            usuario = usuario,
            password = contenido.optString("password", ""),
            nota = notaCompleta,
            totp = contenido.optString("totpUri", ""),
            boveda = boveda,
            enPapelera = item.optInt("state", 1) != 1,
            campos = campos,
            urls = urls
        )
    }

    /** El contenido de una tarjeta, identidad, SSH o wifi en lineas legibles. */
    private fun contenidoLegible(contenido: org.json.JSONObject): String {
        val lineas = mutableListOf<String>()
        val claves = contenido.keys()
        while (claves.hasNext()) {
            val clave = claves.next()
            when (clave) {
                "urls", "autofillUrls", "passkeys", "sections", "extraFields" -> continue
            }
            val valor = contenido.optString(clave, "")
            if (valor.isBlank()) continue
            lineas.add((NOMBRES[clave] ?: clave) + ": " + valor)
        }
        return lineas.joinToString("\n")
    }

    /** Los tipos del JSON a los que ya usa Clave. */
    fun normalizarTipo(tipo: String): String = when (tipo) {
        "login", "alias", "note", "creditCard", "identity" -> etiquetaTipo(tipo)
        else -> "mas"
    }

    /** El tipo de Proton traducido a la etiqueta que ya usa Clave para el icono. */
    fun etiquetaTipo(tipo: String): String = when (tipo) {
        "login" -> "login"
        "alias" -> "alias"
        "note" -> "nota"
        "creditcard" -> "tarjeta"
        "identity" -> "identidad"
        else -> "mas"
    }

    /** El usuario que se guarda: si Proton solo trae correo, el correo es el usuario. */
    fun usuario(fila: Fila): String = when {
        fila.usuario.isNotEmpty() -> fila.usuario
        fila.tipo == "alias" -> fila.email
        else -> fila.email
    }

    /** La primera direccion del campo de Proton, que puede traer varias separadas por coma. */
    fun primeraUrl(url: String): String = url.split(",").firstOrNull()?.trim().orEmpty()

    /** La nota, con el JSON de tarjeta e identidad abierto en lineas legibles. */
    fun nota(fila: Fila): String {
        val partes = mutableListOf<String>()
        val propia = notaPlana(fila.nota)
        if (propia.isNotEmpty()) partes.add(propia)
        // Si el usuario y el correo son distintos, el correo no se pierde.
        if (fila.usuario.isNotEmpty() && fila.email.isNotEmpty() &&
            !fila.usuario.equals(fila.email, ignoreCase = true)
        ) {
            partes.add("Correo: ${fila.email}")
        }
        // Las demas direcciones del elemento tampoco se pierden.
        val urls = fila.url.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.size > 1) partes.add("Otras direcciones: ${urls.drop(1).joinToString(", ")}")
        return partes.joinToString("\n")
    }

    /** Abre el JSON de la columna de la nota cuando lo hay; si no, devuelve el texto tal cual. */
    fun notaPlana(nota: String): String {
        val texto = nota.trim()
        if (texto.isEmpty() || !texto.startsWith("{")) return nota
        return try {
            val json = org.json.JSONObject(texto)
            val lineas = mutableListOf<String>()
            val claves = json.keys()
            while (claves.hasNext()) {
                val clave = claves.next()
                if (clave == "note") continue
                val valor = json.optString(clave, "")
                if (valor.isBlank()) continue
                lineas.add("${NOMBRES[clave] ?: clave}: $valor")
            }
            val propia = json.optString("note", "")
            if (propia.isNotBlank()) lineas.add(0, propia)
            if (lineas.isEmpty()) nota else lineas.joinToString("\n")
        } catch (e: Exception) {
            android.util.Log.w("ClaveImportar", "Nota con JSON ilegible, se guarda tal cual", e)
            nota
        }
    }
}
