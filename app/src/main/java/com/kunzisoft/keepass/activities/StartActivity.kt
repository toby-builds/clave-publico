package com.kunzisoft.keepass.activities

import android.content.Intent
import android.os.Bundle
import com.kunzisoft.keepass.R
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/**
 * Punto de entrada: decide si hay que crear la contraseña maestra o pedirla,
 * y va derecho a la pantalla de la clave. Nada de archivos ni de carpetas.
 */
class StartActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applySafeDefaults()

        val vaultFile = File(filesDir, VAULT_FILE_NAME)
        val create = !vaultFile.exists() || vaultFile.length() == 0L

        // Se llega aquí tocando un aviso de contraseña filtrada: hay que acabar en
        // la pantalla Seguridad. Si la bóveda sigue abierta en este mismo proceso
        // no se vuelve a pedir la contraseña.
        val abrirSeguridad = intent.getBooleanExtra(
            com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD, false
        )
        val entradaId = intent.getStringExtra(
            com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_ID
        ).orEmpty()
        val entradaTitulo = intent.getStringExtra(
            com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_TITULO
        ).orEmpty()
        val entradaUsuario = intent.getStringExtra(
            com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_USUARIO
        ).orEmpty()
        // Tocando un aviso con la bóveda abierta: se deja el encargo de abrir
        // esa ficha concreta y se vuelve a la pantalla que ya estaba.
        if (abrirSeguridad && bovedaAbierta() && entradaId.isNotEmpty()) {
            com.kunzisoft.keepass.app.ClaveFiltradas.pedirAbrirEntrada(
                entradaId, entradaTitulo, entradaUsuario
            )
            finish()
            return
        }
        // Con la bóveda abierta se deja el encargo y se vuelve a la pantalla que
        // ya estaba: así Seguridad se abre encima y no se monta una segunda lista
        // de la bóveda (que dejaba a Seguridad abriéndose y cerrándose sola).
        // Cerrada, el encargo viaja en el extra hasta la lista, como siempre.
        if (abrirSeguridad && bovedaAbierta()) {
            com.kunzisoft.keepass.app.ClaveFiltradas.pedirAbrirSeguridad()
            finish()
            return
        }

        // Si la bóveda sigue abierta en este proceso, se vuelve a donde estaba
        // sin pedir nada: como Proton. Solo se pide al abrir si se cerró la app
        // o si él le dio a cerrar la bóveda.
        if (!create && bovedaAbierta()) {
            finish()
            return
        }

        startActivity(
            ClaveUnlockActivity.intent(
                this, create, abrirSeguridad, entradaId, entradaTitulo, entradaUsuario
            )
        )
        finish()
    }

    /** Si la bóveda ya está descifrada en este proceso. */
    private fun bovedaAbierta(): Boolean = try {
        val boveda = com.kunzisoft.keepass.database.ContextualDatabase.getInstance()
        boveda != null && boveda.loaded
    } catch (e: Exception) {
        false
    }

    /**
     * Ajustes de fábrica, una sola vez: que la app se bloquee al apagar la pantalla
     * (así la notificación de "abierta" desaparece sola) y que se bloquee al salir.
     */
    private fun applySafeDefaults() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)

        // TEMPORAL: capturas permitidas mientras corregimos (pedido por Toby, 14 dic).
        // Va fuera del bloque de una sola vez para que también aplique a quien ya
        // tenía los ajustes puestos. Se quita esta línea al terminar las correcciones.
        prefs.edit().putBoolean(getString(R.string.enable_screenshot_mode_key), true).apply()

        // La boveda queda abierta hasta que el usuario cierre la sesion o mate
        // la app. Nada de bloquear al apagar la pantalla ni al salir.
        if (prefs.getBoolean("clave_sin_bloqueo_aplicado", false)) return
        prefs.edit()
            .putBoolean(getString(R.string.lock_database_screen_off_key), false)
            .putBoolean(getString(R.string.lock_database_back_root_key), false)
            .putBoolean("clave_sin_bloqueo_aplicado", true)
            .apply()
    }

    companion object {
        private const val VAULT_FILE_NAME = "vault.kdbx"
    }
}
