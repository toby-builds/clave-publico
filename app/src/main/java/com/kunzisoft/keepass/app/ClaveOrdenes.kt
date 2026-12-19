package com.kunzisoft.keepass.app

import android.content.Context
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.MainCredential
import com.kunzisoft.keepass.database.element.Entry
import com.kunzisoft.keepass.database.element.Group
import com.kunzisoft.keepass.utils.AppUtil.getLimits
import com.kunzisoft.keepass.utils.getBinaryDir
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * Las ordenes que manda Instinct: una entrada que hay que escribir en la boveda
 * sin que Toby tenga que abrir la app.
 *
 * El servidor de la cola ([URL_ORDENES]) solo guarda el paquete ya cifrado: el
 * telefono publica su llave publica, Instinct cifra con ella y aqui se descifra
 * con la llave privada, que vive en el Android Keystore y no sale del aparato.
 * Ni el servidor ni Instinct pueden leer la contrasena de la entrada.
 *
 * La boveda se abre con la contrasena maestra que guarda [ClaveOrdenLlave]
 * envuelta por el chip: no se pide huella. Si esa contrasena no esta (nunca se
 * abrio la boveda en este telefono, o el chip cambio), no se escribe nada y la
 * orden se queda esperando.
 */
object ClaveOrdenes {

    /** La cola de ordenes, desplegada aparte del servidor del respaldo. */
    const val URL_ORDENES = "https://clave-ordenes.cesarronier.workers.dev"

    private const val ALIAS = "clave_ordenes_v1"
    private const val PREFS = "clave_ordenes"
    private const val REGISTRADA = "llave_registrada"
    private const val FIRMA_REGISTRADA = "huella_llave"
    private const val ETIQUETA_RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    private const val ETIQUETA_AES = "AES/GCM/NoPadding"
    private const val ESPERA_MS = 20000

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * El par de llaves del telefono. La privada no sale del chip; de la publica
     * solo se saca su forma publica, que es lo que se manda al servidor.
     */
    private fun parDeLlaves(crear: Boolean): KeyPair? {
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry)?.let {
            return KeyPair(it.certificate.publicKey, it.privateKey)
        }
        if (!crear) return null
        val generador = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore"
        )
        val constructor = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setKeySize(2048)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            constructor.setUnlockedDeviceRequired(true)
        }
        return try {
            generador.initialize(constructor.build())
            generador.generateKeyPair()
        } catch (e: Exception) {
            Log.w("ClaveOrdenes", "sin exigir desbloqueo para la llave de ordenes", e)
            val simple = KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                .setKeySize(2048)
                .build()
            val otro = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore"
            )
            otro.initialize(simple)
            otro.generateKeyPair()
        }
    }

    /** La llave publica en base64 (SPKI DER), como la espera el servidor. */
    private fun llavePublica(par: KeyPair): String =
        Base64.encodeToString(par.public.encoded, Base64.NO_WRAP)

    private fun huella(par: KeyPair): String {
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(par.public.encoded)
        return d.joinToString("") { "%02x".format(it) }.take(32)
    }

    /**
     * Le dice al servidor cual es la llave publica de este telefono. Se repite
     * solo cuando la llave cambia (telefono nuevo, chip renovado).
     */
    fun registrar(context: Context): Boolean {
        val permiso = ClaveRespaldoLlave.cargar(context)?.permiso
        if (permiso.isNullOrEmpty()) {
            Log.i("ClaveOrdenes", "registro: todavia no hay permiso del respaldo")
            return false
        }
        val par = parDeLlaves(true) ?: return false
        val marca = huella(par)
        if (prefs(context).getString(REGISTRADA, "") == marca) return true
        val cuerpo = JSONObject().put("llavePublica", llavePublica(par)).toString()
        val (codigo, _) = pedir(URL_ORDENES + "/registro", "POST", cuerpo, permiso)
        if (codigo == 200) {
            prefs(context).edit().putString(REGISTRADA, marca).putString(FIRMA_REGISTRADA, marca).apply()
            Log.i("ClaveOrdenes", "llave publica registrada")
            return true
        }
        Log.w("ClaveOrdenes", "no se pudo registrar la llave: " + codigo)
        return false
    }

    /**
     * Pide las ordenes pendientes y las escribe. Devuelve cuantas se escribieron.
     * Nunca lanza: el trabajo del respaldo no se puede caer por esto.
     */
    fun procesar(context: Context): Int {
        return try {
            val permiso = ClaveRespaldoLlave.cargar(context)?.permiso
            if (permiso.isNullOrEmpty()) return 0
            if (!ClaveOrdenLlave.hay(context)) {
                Log.i("ClaveOrdenes", "sin contrasena guardada: no se puede escribir")
                return 0
            }
            registrar(context)
            val (codigo, texto) = pedir(URL_ORDENES + "/ordenes", "GET", null, permiso)
            if (codigo != 200) {
                Log.w("ClaveOrdenes", "no se pudieron pedir ordenes: " + codigo)
                return 0
            }
            val lista = JSONObject(texto).optJSONArray("ordenes") ?: JSONArray()
            if (lista.length() == 0) return 0
            var escritas = 0
            for (i in 0 until lista.length()) {
                val orden = lista.optJSONObject(i) ?: continue
                val id = orden.optString("id")
                val resultado = try {
                    escribir(context, descifrar(context, orden))
                } catch (e: Exception) {
                    Log.e("ClaveOrdenes", "no se pudo escribir la orden " + id, e)
                    "error: " + (e.message ?: e.javaClass.simpleName).take(120)
                }
                val acuse = JSONObject().put("id", id).put("resultado", resultado).toString()
                pedir(URL_ORDENES + "/hecha", "POST", acuse, permiso)
                if (resultado.startsWith("escrita") || resultado.startsWith("actualizada")) escritas++
                Log.i("ClaveOrdenes", "orden " + id + ": " + resultado)
            }
            escritas
        } catch (e: Exception) {
            Log.e("ClaveOrdenes", "fallo al procesar ordenes", e)
            0
        }
    }

    /** Abre el paquete: RSA-OAEP para la llave AES, y AES-GCM para el contenido. */
    private fun descifrar(context: Context, orden: JSONObject): JSONObject {
        val par = parDeLlaves(false) ?: throw IllegalStateException("sin llave del telefono")
        val cifrador = Cipher.getInstance(ETIQUETA_RSA)
        cifrador.init(
            Cipher.DECRYPT_MODE, par.private as PrivateKey,
            OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT
            )
        )
        val llave = cifrador.doFinal(Base64.decode(orden.optString("clave"), Base64.NO_WRAP))
        val iv = Base64.decode(orden.optString("iv"), Base64.NO_WRAP)
        val datos = Base64.decode(orden.optString("datos"), Base64.NO_WRAP)
        try {
            val aes = Cipher.getInstance(ETIQUETA_AES)
            aes.init(Cipher.DECRYPT_MODE, SecretKeySpec(llave, "AES"), GCMParameterSpec(128, iv))
            val plano = aes.doFinal(datos)
            try {
                return JSONObject(String(plano, Charsets.UTF_8))
            } finally {
                java.util.Arrays.fill(plano, 0)
            }
        } finally {
            java.util.Arrays.fill(llave, 0)
        }
    }

    /**
     * Escribe la entrada en la boveda. Si ya existe una con ese titulo en el
     * mismo grupo, primero se guarda una copia en el historial: lo que habia
     * antes nunca se pierde.
     */
    private fun escribir(context: Context, datos: JSONObject): String {
        val titulo = datos.optString("titulo").trim()
        val contrasena = datos.optString("contrasena")
        if (titulo.isEmpty()) return "error: falta el titulo"
        if (contrasena.isEmpty()) return "error: falta la contrasena"

        val ruta = ClaveRespaldoLlave.archivoGuardado(context)
        val archivo = File(ruta)
        if (ruta.isEmpty() || !archivo.exists()) return "error: no hay boveda en el telefono"

        val maestra = ClaveOrdenLlave.cargar(context) ?: return "error: no se pudo abrir la llave"
        val base = ContextualDatabase()
        val directorio = context.getBinaryDir()
        var credencial: com.kunzisoft.keepass.database.MasterCredential? = null
        try {
            credencial = MainCredential(password = maestra.copyOf())
                .toMasterCredential(context.contentResolver)
            base.fileUri = Uri.fromFile(archivo)
            base.loadData(
                databaseStream = FileInputStream(archivo),
                masterCredential = credencial,
                challengeResponseRetriever = { _, _ -> ByteArray(0) },
                readOnly = false,
                allowUserVerification = false,
                cacheDirectory = directorio,
                limits = context.getLimits(),
                fixDuplicateUUID = false,
                progressTaskUpdater = null
            )
            base.indicateUpToDateData()

            val grupo = grupoDe(base, datos.optString("grupo"))
            val existente = grupo.getChildEntries().firstOrNull { it.title == titulo }
            val resultado: String
            if (existente != null) {
                // La copia va antes de tocar nada: es la clave anterior la que
                // queda en el historial.
                try {
                    existente.addEntryToHistory(Entry(existente, copyHistory = false))
                } catch (e: Exception) {
                    Log.w("ClaveOrdenes", "no se pudo guardar la copia en el historial", e)
                }
                llenar(existente, datos)
                existente.touch(modified = true, touchParents = true)
                base.updateEntry(existente)
                resultado = "actualizada"
            } else {
                val entrada = base.createEntry() ?: return "error: la boveda no dejo crear la entrada"
                llenar(entrada, datos)
                base.addEntryTo(entrada, grupo)
                resultado = "escrita"
            }
            val guardado = ClaveGuardado.guardar(context, base)
            if (!guardado) return "error: no se pudo guardar la boveda"
            return resultado
        } finally {
            try {
                base.clearAndClose(directorio)
            } catch (_: Exception) {
            }
            try {
                credencial?.clear()
            } catch (_: Exception) {
            }
            java.util.Arrays.fill(maestra, '\u0000')
        }
    }

    /** El grupo de la ruta "A / B", creandolo si hace falta. Sin ruta, la raiz. */
    private fun grupoDe(base: ContextualDatabase, ruta: String): Group {
        var actual = base.rootGroup ?: throw IllegalStateException("la boveda no tiene raiz")
        val partes = ruta.split("/").map { it.trim() }.filter { it.isNotEmpty() }
        for (parte in partes) {
            val hijo = actual.getChildGroups().firstOrNull { it.title == parte }
            if (hijo != null) {
                actual = hijo
                continue
            }
            val nuevo = base.createGroup() ?: break
            nuevo.title = parte
            base.addGroupTo(nuevo, actual)
            actual = nuevo
        }
        return actual
    }

    private fun llenar(entrada: Entry, datos: JSONObject) {
        entrada.title = datos.optString("titulo").trim()
        entrada.username = datos.optString("usuario")
        entrada.password = datos.optString("contrasena").toCharArray()
        entrada.url = datos.optString("url")
        entrada.notes = datos.optString("nota")
    }

    /** Una llamada corta al servidor. Devuelve el codigo y el cuerpo. */
    private fun pedir(url: String, metodo: String, cuerpo: String?, permiso: String): Pair<Int, String> {
        var conexion: HttpURLConnection? = null
        return try {
            conexion = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = metodo
                connectTimeout = ESPERA_MS
                readTimeout = ESPERA_MS
                setRequestProperty("Authorization", "Bearer " + permiso)
                setRequestProperty("Accept", "application/json")
                if (cuerpo != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (cuerpo != null) {
                conexion.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val codigo = conexion.responseCode
            val texto = try {
                (if (codigo in 200..299) conexion.inputStream else conexion.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
            } catch (e: Exception) {
                ""
            }
            Pair(codigo, texto)
        } finally {
            try {
                conexion?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
