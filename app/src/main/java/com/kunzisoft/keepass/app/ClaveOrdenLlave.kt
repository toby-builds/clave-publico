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
 * La contraseña maestra de la bóveda, guardada envuelta por el chip de
 * seguridad del teléfono.
 *
 * Sirve para una sola cosa: que el teléfono pueda escribir en la bóveda una
 * entrada que manda Instinct, sin pedirle la huella a Toby cada vez. Es el
 * mismo truco que [ClaveRespaldoLlave], con una llave aparte:
 *
 *  - la llave que envuelve esto la genera el sistema dentro del Android
 *    Keystore y no se puede leer ni sacar del teléfono;
 *  - solo se puede usar con el teléfono desbloqueado
 *    ([KeyGenParameterSpec.Builder.setUnlockedDeviceRequired]);
 *  - NO pide huella ni ningún otro gesto: el desbloqueo con huella de la app
 *    ([ClaveBiometric] y la pantalla de entrada) sigue igual y no se toca;
 *  - no sirve en otro teléfono: si el aparato se pierde, lo guardado no abre
 *    nada.
 *
 * La contraseña se envuelve en cada desbloqueo de la bóveda (es el único
 * momento en que se conoce) y se borra cuando Toby cambia la contraseña.
 */
object ClaveOrdenLlave {

    private const val ALIAS = "clave_orden_v1"
    private const val PREFS = "clave_orden"
    private const val ENVUELTA = "maestra_envuelta"
    private const val ETIQUETA = "AES/GCM/NoPadding"
    private const val TAMANO_IV = 12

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
        // Con el teléfono bloqueado la llave no se puede usar, así que una
        // orden nunca se escribe con la pantalla apagada.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            constructor.setUnlockedDeviceRequired(true)
        }
        return try {
            generador.init(constructor.build())
            generador.generateKey()
        } catch (e: Exception) {
            // Algunos aparatos no aceptan "solo con el teléfono desbloqueado".
            android.util.Log.w("ClaveOrdenLlave", "sin exigir desbloqueo", e)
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

    /** Guarda la contraseña maestra envuelta. Se llama al abrir la bóveda. */
    fun guardar(context: Context, maestra: CharArray): Boolean {
        if (maestra.isEmpty()) return false
        return try {
            val clave = claveDelKeystore(true) ?: return false
            val plano = String(maestra).toByteArray(Charsets.UTF_8)
            try {
                val cifrador = Cipher.getInstance(ETIQUETA)
                cifrador.init(Cipher.ENCRYPT_MODE, clave)
                val cifrado = cifrador.doFinal(plano)
                val envuelto = Base64.encodeToString(cifrador.iv + cifrado, Base64.NO_WRAP)
                prefs(context).edit().putString(ENVUELTA, envuelto).apply()
                android.util.Log.i("ClaveOrdenLlave", "contraseña maestra envuelta")
                true
            } finally {
                java.util.Arrays.fill(plano, 0)
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveOrdenLlave", "no se pudo envolver la contraseña", e)
            false
        }
    }

    /**
     * La contraseña maestra, o null si no hay nada o el Keystore no la puede
     * abrir. Quien la reciba tiene que borrarla con [borrarArray] al terminar.
     */
    fun cargar(context: Context): CharArray? {
        val envuelto = prefs(context).getString(ENVUELTA, null) ?: return null
        return try {
            val clave = claveDelKeystore(false) ?: return null
            val datos = Base64.decode(envuelto, Base64.NO_WRAP)
            if (datos.size <= TAMANO_IV) return null
            val descifrador = Cipher.getInstance(ETIQUETA)
            descifrador.init(
                Cipher.DECRYPT_MODE,
                clave,
                GCMParameterSpec(128, datos.copyOfRange(0, TAMANO_IV))
            )
            val plano = descifrador.doFinal(datos.copyOfRange(TAMANO_IV, datos.size))
            try {
                String(plano, Charsets.UTF_8).toCharArray()
            } finally {
                java.util.Arrays.fill(plano, 0)
            }
        } catch (e: Exception) {
            android.util.Log.w("ClaveOrdenLlave", "no se pudo abrir la contraseña guardada", e)
            null
        }
    }

    /** Hay contraseña solo si están las dos mitades: lo guardado y la llave del chip. */
    fun hay(context: Context): Boolean =
        prefs(context).getString(ENVUELTA, null) != null && claveDelKeystore(false) != null

    fun borrar(context: Context) {
        try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
        } catch (e: Exception) {
            android.util.Log.w("ClaveOrdenLlave", "no se pudo borrar la llave", e)
        }
        prefs(context).edit().remove(ENVUELTA).apply()
    }

    /** Borra un array de caracteres cuando ya no hace falta. */
    fun borrarArray(maestra: CharArray?) {
        if (maestra != null) java.util.Arrays.fill(maestra, '\u0000')
    }
}
