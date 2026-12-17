package com.kunzisoft.keepass.activities

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Huella digital para abrir la app sin escribir la contraseña maestra.
 *
 * La contraseña se guarda cifrada con una clave del Keystore de Android atada a la
 * huella: no se puede leer sin que el sistema autentique al dueño, y si se registran
 * huellas nuevas la clave se invalida y hay que volver a la contraseña.
 */
object ClaveBiometric {

    private const val KEY_ALIAS = "clave_biometric_key"
    private const val PREFS = "clave_biometric"
    private const val PREF_CIPHER = "cipher"
    private const val PREF_IV = "iv"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun isAvailable(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val manager = BiometricManager.from(context)
        // Solo huella fuerte, igual que al guardar y al pedirla.
        val result = manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        )
        return result == BiometricManager.BIOMETRIC_SUCCESS && hasSavedSecret(context)
    }

    /**
     * Si el teléfono puede guardar la huella. Se pide huella FUERTE, como Notas:
     * la clave del Keystore se ata a AUTH_BIOMETRIC_STRONG, así que aceptar
     * huella débil aquí solo llevaría a un fallo más tarde.
     */
    fun canEnroll(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val resultado = BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        android.util.Log.i("ClaveBiometric", "canEnroll: " + resultado)
        return resultado == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun hasSavedSecret(context: Context): Boolean =
        prefs(context).getString(PREF_CIPHER, null) != null

    /**
     * Guarda la contraseña maestra cifrada con una clave que exige huella.
     *
     * La clave del Keystore pide autenticación para TODO uso, también para
     * cifrar, así que no se puede guardar a escondidas: hay que pedir la huella
     * aquí mismo. Antes se intentaba cifrar sin pedirla, Android lo rechazaba y
     * el fallo se tragaba en silencio, que es por lo que la opción no aparecía
     * nunca en el teléfono.
     */
    fun guardarConHuella(
        activity: FragmentActivity,
        contrasena: CharArray,
        alTerminar: (Boolean, String) -> Unit
    ) {
        if (!canEnroll(activity)) {
            alTerminar(false, "Este teléfono no tiene ninguna huella registrada.")
            return
        }
        // Como Notas: se borra lo anterior antes de crear la clave nueva.
        borrar(activity)
        try {
            val cifrador = Cipher.getInstance(TRANSFORMATION)
            cifrador.init(Cipher.ENCRYPT_MODE, createKey())
            val iv = cifrador.iv
            android.util.Log.i("ClaveBiometric", "clave creada; pidiendo la huella")
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Guardar la huella")
                .setSubtitle("Toca el lector para entrar sin escribir la contraseña")
                .setNegativeButtonText("Ahora no")
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG
                )
                .build()
            val peticion = BiometricPrompt(
                activity,
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult
                    ) {
                        try {
                            val cifrado = result.cryptoObject?.cipher?.doFinal(
                                String(contrasena).toByteArray(Charsets.UTF_8)
                            )
                            if (cifrado == null) {
                                android.util.Log.i(
                                    "ClaveBiometric", "huella guardada=false: sin cifrado"
                                )
                                alTerminar(false, "No se pudo guardar la huella.")
                                return
                            }
                            prefs(activity).edit()
                                .putString(
                                    PREF_CIPHER,
                                    Base64.encodeToString(cifrado, Base64.NO_WRAP)
                                )
                                .putString(
                                    PREF_IV,
                                    Base64.encodeToString(iv, Base64.NO_WRAP)
                                )
                                .apply()
                            android.util.Log.i("ClaveBiometric", "huella guardada=true")
                            alTerminar(true, "Huella activada")
                        } catch (e: Exception) {
                            android.util.Log.i(
                                "ClaveBiometric", "huella guardada=false: " + e.message
                            )
                            alTerminar(false, "No se pudo guardar la huella: " + e.message)
                        }
                    }

                    override fun onAuthenticationError(codigo: Int, texto: CharSequence) {
                        android.util.Log.i(
                            "ClaveBiometric", "huella no guardada (" + codigo + "): " + texto
                        )
                        alTerminar(false, "cancelado")
                    }
                }
            )
            peticion.authenticate(info, BiometricPrompt.CryptoObject(cifrador))
        } catch (e: Exception) {
            android.util.Log.i("ClaveBiometric", "no se pudo preparar: " + e.message)
            alTerminar(false, "No se pudo preparar la huella: " + e.message)
        }
    }

    /** Borra lo guardado y la clave del Keystore. Se hace antes de crear otra. */
    fun borrar(context: Context) {
        prefs(context).edit().clear().apply()
        try {
            keyStore().deleteEntry(KEY_ALIAS)
        } catch (e: Exception) {
            android.util.Log.i("ClaveBiometric", "no se pudo borrar la clave: " + e.message)
        }
        android.util.Log.i("ClaveBiometric", "borrado")
    }

    fun forget(context: Context) {
        prefs(context).edit().clear().apply()
        try {
            keyStore().deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
        }
    }

    /** Pide la huella y devuelve la contraseña descifrada. */
    fun prompt(
        activity: FragmentActivity,
        onSuccess: (CharArray) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(prefs(activity).getString(PREF_IV, "") ?: "", Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, iv))

            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Entrar con huella")
                .setSubtitle("Toca el lector para abrir Clave")
                .setNegativeButtonText("Usar la contraseña")
                // Solo huella fuerte: es lo mismo que se pide al guardar y lo que
                // pide Notas. Combinar fuerte y débil hacía que la librería
                // rechazara la petición antes de mostrar nada.
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG
                )
                .build()

            val biometricPrompt = BiometricPrompt(
                activity,
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        try {
                            val decrypted = result.cryptoObject?.cipher?.doFinal(
                                Base64.decode(
                                    prefs(activity).getString(PREF_CIPHER, "") ?: "",
                                    Base64.NO_WRAP
                                )
                            )
                            if (decrypted != null) {
                                onSuccess(String(decrypted, Charsets.UTF_8).toCharArray())
                            } else {
                                android.util.Log.i("ClaveBiometric", "descifrado vacio")
                                onError("No se pudo leer la contraseña guardada: vino vacía.")
                            }
                        } catch (e: Exception) {
                            android.util.Log.i(
                                "ClaveBiometric",
                                "no se pudo descifrar: " + e.javaClass.name + ": " + e.message
                            )
                            onError(
                                "No se pudo leer la contraseña guardada (" +
                                    e.javaClass.simpleName + ": " +
                                    (e.message ?: "sin detalle") + ")."
                            )
                        }
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        onError(errString.toString())
                    }
                }
            )
            biometricPrompt.authenticate(
                promptInfo,
                BiometricPrompt.CryptoObject(cipher)
            )
        } catch (e: KeyPermanentlyInvalidatedException) {
            android.util.Log.i("ClaveBiometric", "clave invalidada: " + e.message)
            forget(activity)
            onError("La huella cambió. Escribe la contraseña.")
        } catch (e: Exception) {
            android.util.Log.i(
                "ClaveBiometric",
                "no se pudo pedir la huella: " + e.javaClass.name + ": " + e.message
            )
            onError(
                "No se pudo pedir la huella (" + e.javaClass.simpleName + ": " +
                    (e.message ?: "sin detalle") + "). Escribe la contraseña."
            )
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun getKey(): SecretKey {
        val store = keyStore()
        val existing = store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey
        return createKey()
    }

    private fun createKey(): SecretKey {
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder.setInvalidatedByBiometricEnrollment(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Como Notas: autenticación por uso (0 segundos) y solo huella fuerte.
            builder.setUserAuthenticationParameters(
                0, KeyProperties.AUTH_BIOMETRIC_STRONG
            )
        }
        generator.init(builder.build())
        return generator.generateKey()
    }
}
