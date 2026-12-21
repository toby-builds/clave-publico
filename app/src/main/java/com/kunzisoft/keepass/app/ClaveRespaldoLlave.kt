package com.kunzisoft.keepass.app

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * La llave del respaldo, guardada envuelta por el chip de seguridad del teléfono.
 *
 * De la contraseña de la bóveda salen dos cosas: la llave que cifra la copia y
 * el permiso que entiende el servidor. Las dos hacen falta para subir sola una
 * vez al día, y ninguna puede quedar escrita tal cual en un archivo.
 *
 * Así que se guardan cifradas con una llave que vive en el Android Keystore:
 *
 *  - esa llave la genera el sistema dentro del almacén de claves y no se puede
 *    leer ni sacar del teléfono (en la mayoría de los aparatos ni sale del chip);
 *  - solo se puede usar con el teléfono desbloqueado, así que una copia nunca
 *    se sube con la pantalla bloqueada;
 *  - no sirve en otro teléfono: si el aparato se pierde, lo guardado no abre nada.
 *
 * Si el Keystore se invalida (por ejemplo, si el usuario borra la llave o
 * cambia el método de bloqueo de forma incompatible), [cargar] devuelve null y
 * la app vuelve a envolver la llave en el siguiente desbloqueo de la bóveda.
 */
object ClaveRespaldoLlave {

    private const val ALIAS = "clave_respaldo_v1"
    private const val PREFS = "clave_respaldo"
    private const val ENVUELTA = "llave_envuelta"
    private const val ARCHIVO = "archivo_boveda"
    private const val ULTIMA = "ultima_subida"
    private const val SUBIDA_MTIME = "subida_mtime"
    /** Cuando se subio la copia, en ISO UTC, tal como lo dijo el servidor. */
    private const val HORA_SUBIDA = "subida_hora"
    /** Versión del objeto remoto que acompañaba a la última copia aceptada. */
    private const val ETAG_SUBIDA = "subida_etag"
    /** Huella de la bóveda local que se sincronizó con esa versión. */
    private const val HUELLA_SUBIDA = "subida_sha256"
    /** Cuando se intento subir por ultima vez y que paso. */
    private const val ULTIMO_INTENTO = "ultimo_intento"
    private const val ULTIMO_RESULTADO = "ultimo_resultado"
    private const val ETIQUETA = "AES/GCM/NoPadding"
    private const val TAMANO_IV = 12

    /** Lo que se necesita para subir sin volver a pedir la contraseña. */
    class Guardada(val llave: ByteArray, val permiso: String, val archivo: String)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun claveDelKeystore(crear: Boolean): SecretKey? {
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        if (!crear) return null
        val generador = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        val constructor = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        // Con el teléfono bloqueado, la llave no se puede usar: la subida
        // automática espera a que se desbloquee.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            constructor.setUnlockedDeviceRequired(true)
        }
        return try {
            generador.init(constructor.build())
            generador.generateKey()
        } catch (e: Exception) {
            // Algunos aparatos no aceptan "solo con el teléfono desbloqueado".
            // Antes de quedarse sin respaldo, se genera sin esa condición.
            android.util.Log.w("ClaveRespaldoLlave", "sin exigir desbloqueo", e)
            val simple = KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            val otro = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
            )
            otro.init(simple)
            otro.generateKey()
        }
    }

    /** Guarda la llave y el permiso envueltos, y dónde está la bóveda. */
    fun guardar(context: Context, llave: ByteArray, permiso: String, archivo: String): Boolean {
        return try {
            val clave = claveDelKeystore(true) ?: return false
            val plano = llave.copyOf(32) + permiso.toByteArray(Charsets.UTF_8)
            val cifrador = Cipher.getInstance(ETIQUETA)
            cifrador.init(Cipher.ENCRYPT_MODE, clave)
            val cifrado = cifrador.doFinal(plano)
            val envuelto = Base64.encodeToString(cifrador.iv + cifrado, Base64.NO_WRAP)
            // Llave nueva: la fecha de la última subida que hubiera era de otra
            // llave, así que se borra. Si no, la app creería que la copia de hoy
            // ya está hecha y no subiría ninguna con la llave nueva.
            prefs(context).edit()
                .putString(ENVUELTA, envuelto)
                .putString(ARCHIVO, archivo)
                .remove(ULTIMA)
                .remove(SUBIDA_MTIME)
                .remove(HORA_SUBIDA)
                .remove(ETAG_SUBIDA)
                .remove(HUELLA_SUBIDA)
                .apply()
            android.util.Log.i("ClaveRespaldoLlave", "llave envuelta y guardada")
            true
        } catch (e: Exception) {
            android.util.Log.e("ClaveRespaldoLlave", "no se pudo envolver la llave", e)
            false
        }
    }

    /** Lo guardado, o null si no hay nada o el Keystore no lo puede abrir. */
    fun cargar(context: Context): Guardada? {
        val envuelto = prefs(context).getString(ENVUELTA, null) ?: return null
        val archivo = prefs(context).getString(ARCHIVO, null).orEmpty()
        if (archivo.isEmpty()) return null
        return try {
            val clave = claveDelKeystore(false) ?: return null
            val datos = Base64.decode(envuelto, Base64.NO_WRAP)
            if (datos.size <= TAMANO_IV + 32) return null
            val descifrador = Cipher.getInstance(ETIQUETA)
            descifrador.init(
                Cipher.DECRYPT_MODE,
                clave,
                GCMParameterSpec(128, datos.copyOfRange(0, TAMANO_IV))
            )
            val plano = descifrador.doFinal(datos.copyOfRange(TAMANO_IV, datos.size))
            val llave = plano.copyOfRange(0, 32)
            val permiso = String(plano.copyOfRange(32, plano.size), Charsets.UTF_8)
            Guardada(llave, permiso, archivo)
        } catch (e: Exception) {
            // El Keystore cambió por debajo: se vuelve a envolver al desbloquear.
            android.util.Log.w("ClaveRespaldoLlave", "no se pudo abrir la llave guardada", e)
            null
        }
    }

    /**
     * Hay llave solo si están las dos mitades: lo guardado y la llave del
     * teléfono que lo abre. Mirando solo lo guardado, un teléfono que perdió su
     * llave (restauración, cambio de chip, instalación encima) se quedaba
     * diciendo que sí para siempre y el respaldo no volvía a prepararse nunca.
     */
    fun hayLlave(context: Context): Boolean =
        prefs(context).getString(ENVUELTA, null) != null && claveDelKeystore(false) != null

    fun borrar(context: Context) {
        try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
        } catch (e: Exception) {
            android.util.Log.w("ClaveRespaldoLlave", "no se pudo borrar la llave", e)
        }
        // También se borra la huella y el ETag aceptados: pertenecían a la
        // llave anterior y no sirven para comparar la siguiente bóveda.
        prefs(context).edit().remove(ENVUELTA).remove(ARCHIVO).remove(ULTIMA)
            .remove(SUBIDA_MTIME).remove(HORA_SUBIDA).remove(ETAG_SUBIDA)
            .remove(HUELLA_SUBIDA).apply()
    }

    /** El día de la última copia subida, como 2026-12-16. Vacío si no hay. */
    fun ultimaSubida(context: Context): String =
        prefs(context).getString(ULTIMA, "").orEmpty()

    /**
     * Apunta la versión local y el ETag que quedaron sincronizados. La hora del
     * servidor sirve solo para desempatar cuando cambió alguna de las huellas.
     */
    fun marcarSubida(
        context: Context,
        dia: String,
        archivoMtime: Long = 0L,
        horaServidor: String = "",
        etag: String = "",
        huellaLocal: String = ""
    ) {
        val editor = prefs(context).edit()
            .putString(ULTIMA, dia)
            .putLong(SUBIDA_MTIME, archivoMtime)
            .putString(HORA_SUBIDA, horaServidor)
        if (etag.isNotEmpty()) editor.putString(ETAG_SUBIDA, etag)
        else editor.remove(ETAG_SUBIDA)
        if (huellaLocal.isNotEmpty()) editor.putString(HUELLA_SUBIDA, huellaLocal)
        else editor.remove(HUELLA_SUBIDA)
        editor.apply()
    }

    /** Cuándo cambió por última vez el archivo que se subió. */
    fun subidaMtime(context: Context): Long =
        prefs(context).getLong(SUBIDA_MTIME, 0L)

    /** La hora ISO UTC de la copia que subimos la última vez. Vacío si no se sabe. */
    fun horaSubida(context: Context): String =
        prefs(context).getString(HORA_SUBIDA, "").orEmpty()

    /** ETag remoto de la última copia conocida. */
    fun etagSubida(context: Context): String =
        prefs(context).getString(ETAG_SUBIDA, "").orEmpty()

    /** SHA-256 local de la bóveda que se sincronizó con el ETag guardado. */
    fun huellaSubida(context: Context): String =
        prefs(context).getString(HUELLA_SUBIDA, "").orEmpty()

    /**
     * Dónde está la bóveda, sin abrir la llave del Keystore. Sirve para decidir
     * si hay algo que subir sin tocar el chip, que es lo que puede tardar.
     */
    fun archivoGuardado(context: Context): String =
        prefs(context).getString(ARCHIVO, "").orEmpty()

    /** Apunta el último intento de subida y lo que pasó, para poder verlo. */
    fun marcarIntento(context: Context, hora: String, resultado: String) {
        prefs(context).edit()
            .putString(ULTIMO_INTENTO, hora)
            .putString(ULTIMO_RESULTADO, resultado)
            .apply()
    }

    /** Cuando fue el último intento, "2026-12-17 20:05". Vacío si no hubo. */
    fun ultimoIntento(context: Context): String =
        prefs(context).getString(ULTIMO_INTENTO, "").orEmpty()

    /** Qué pasó en ese intento. Vacío si no hubo. */
    fun ultimoResultado(context: Context): String =
        prefs(context).getString(ULTIMO_RESULTADO, "").orEmpty()
}
