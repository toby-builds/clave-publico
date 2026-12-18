package com.kunzisoft.keepass.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.legacy.DatabaseActivity
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.app.ClaveRespaldo
import com.kunzisoft.keepass.app.ClaveAjustes
import com.kunzisoft.keepass.app.ClaveRespaldoAuto
import com.kunzisoft.keepass.app.ClaveRespaldoLlave
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.MainCredential
import com.kunzisoft.keepass.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_CREATE_TASK
import com.kunzisoft.keepass.services.DatabaseTaskNotificationService.Companion.ACTION_DATABASE_LOAD_TASK
import com.kunzisoft.keepass.tasks.ActionRunnable
import kotlinx.coroutines.launch
import java.io.File

/**
 * Pantalla única de entrada: la contraseña maestra.
 *
 * Primera vez: pide crearla y repetirla. Después: solo pedirla.
 * No muestra nombres de archivo ni nada de KeePass.
 */
class ClaveUnlockActivity : DatabaseActivity() {

    private lateinit var passwordView: EditText
    private lateinit var confirmView: EditText
    private lateinit var errorView: TextView
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var actionView: TextView

    /** El tema lo pone ClaveTheme (claro u oscuro segun el telefono). */
    override fun applyCustomStyle(): Boolean = false

    private var creating = false
    private var working = false
    private lateinit var vaultFile: File

    /**
     * La contraseña con la que se abrió la bóveda, solo para envolver la llave
     * del respaldo automático y no volver a pedirla nunca más. Se borra en
     * cuanto se usa.
     */
    private var contrasenaDelRespaldo: CharArray? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_unlock)
        com.kunzisoft.keepass.app.ClaveBarras.preparar(this, findViewById(R.id.clave_root))

        passwordView = findViewById(R.id.clave_password)
        confirmView = findViewById(R.id.clave_confirm)
        errorView = findViewById(R.id.clave_error)
        titleView = findViewById(R.id.clave_title)
        subtitleView = findViewById(R.id.clave_subtitle)
        actionView = findViewById(R.id.clave_action)

        vaultFile = File(filesDir, VAULT_FILE_NAME)
        creating = intent.getBooleanExtra(EXTRA_CREATE, false) ||
                !vaultFile.exists() || vaultFile.length() == 0L
        // TRAZA DE DIAGNOSTICO (0.5.25): que archivo ve el arranque en frio.
        android.util.Log.i(
            "ClaveGuardado",
            "Arranque: creating=$creating archivo=${ClaveGuardado.describir(vaultFile)}"
        )

        if (creating) {
            titleView.text = "Crea tu contraseña maestra"
            subtitleView.text = "Con esta abres todo. No la pierdas."
            confirmView.visibility = View.VISIBLE
            actionView.text = "Crear"
        }

        actionView.setOnClickListener { onAction() }

        // En un teléfono nuevo: bajar la copia cifrada con solo la contraseña.
        val restaurar = findViewById<TextView>(R.id.clave_restaurar)
        if (creating) {
            restaurar.visibility = View.VISIBLE
            restaurar.setOnClickListener {
                errorView.visibility = View.GONE
                com.kunzisoft.keepass.app.ClaveRestaurarUi.mostrar(this, vaultFile) { clave ->
                    android.util.Log.i("ClaveRestaurar", "archivo restaurado, abriendo")
                    unlockWith(clave.toCharArray())
                }
            }
        } else {
            restaurar.visibility = View.GONE
        }

        val fingerprintView = findViewById<TextView>(R.id.clave_fingerprint)
        if (!creating && ClaveBiometric.isAvailable(this)) {
            fingerprintView.visibility = View.VISIBLE
            fingerprintView.setOnClickListener {
                errorView.visibility = View.GONE
                ClaveBiometric.prompt(
                    activity = this,
                    onSuccess = { password -> unlockWith(password) },
                    onError = { message -> showError(message) }
                )
            }
            // Con la llave ya guardada, la huella es la entrada normal: se pide
            // sola al abrir. La contraseña queda debajo, como respaldo.
            if (ClaveBiometric.hasSavedSecret(this)) {
                fingerprintView.post {
                    if (!working && !isFinishing) {
                        errorView.visibility = View.GONE
                        ClaveBiometric.prompt(
                            activity = this,
                            onSuccess = { password -> unlockWith(password) },
                            onError = { message -> showError(message) }
                        )
                    }
                }
            }
        } else {
            fingerprintView.visibility = View.GONE
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mDatabaseViewModel.databaseState.collect { database ->
                        if (database?.loaded == true && working) {
                            openList()
                        }
                    }
                }
            }
        }
    }

    private fun onAction() {
        if (working) return
        val password = passwordView.text.toString()
        if (password.isEmpty()) {
            showError("Escribe la contraseña.")
            return
        }
        if (creating && password != confirmView.text.toString()) {
            showError("Las dos contraseñas no son iguales.")
            return
        }
        errorView.visibility = View.GONE
        working = true

        val credential = MainCredential(password = password.toCharArray())
        if (creating) {
            // La bóveda recién creada también necesita su llave de respaldo. Sin
            // esto, el respaldo no empezaba hasta el siguiente desbloqueo con la
            // contraseña escrita, y el primer día se quedaba sin copia.
            contrasenaDelRespaldo = password.toCharArray()
            vaultFile.parentFile?.mkdirs()
            if (!vaultFile.exists()) vaultFile.createNewFile()
            try {
                mDatabaseViewModel.createDatabase(Uri.fromFile(vaultFile), credential)
            } catch (e: Exception) {
                working = false
                showError("No se pudo crear. Inténtalo otra vez.")
            }
        } else {
            // La llave del respaldo se prepara también al entrar escribiendo la
            // contraseña. Antes solo se preparaba al crear la bóveda o al entrar
            // con la huella, así que quien siempre escribe su contraseña se
            // quedaba para siempre con "Falta la llave guardada en el teléfono".
            contrasenaDelRespaldo = password.toCharArray()
            try {
                mDatabaseViewModel.loadDatabase(
                    databaseUri = Uri.fromFile(vaultFile),
                    mainCredential = credential,
                    readOnly = false,
                    allowUserVerification = false,
                    cipherEncryptDatabase = null
                )
            } catch (e: Exception) {
                working = false
                showError("No se pudo abrir. Inténtalo otra vez.")
            }
        }
    }

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        // Solo si la bóveda está ABIERTA de verdad. Antes bastaba con que
        // llegara el objeto: con la contraseña equivocada la app entraba a la
        // lista igual (vacía) mientras el archivo fallaba en segundo plano, y
        // parecía que la contraseña era buena. Lo pilló la prueba de cambiar la
        // contraseña, entrando con la anterior después de cambiarla.
        if (working && database.loaded) {
            // La bóveda puede llegar por aquí en vez de por
            // onDatabaseActionFinished: en ese caso la llave del respaldo no se
            // preparaba nunca y la ventana se quedaba en "Preparando la llave".
            prepararRespaldo()
            openList()
        }
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        if (result.isSuccess && actionTask == ACTION_DATABASE_LOAD_TASK) {
            // TRAZA DE DIAGNOSTICO (0.5.25): que se leyo, y si el archivo cambio desde el guardado.
            android.util.Log.i(
                "ClaveGuardado",
                "Abierta: loaded=${database.loaded} uri=${database.fileUri} " +
                    "raizNula=${database.rootGroup == null} " +
                    "entradas=${ClaveGuardado.contarEntradas(database)} " +
                    "archivo=${ClaveGuardado.describir(vaultFile)} " +
                    "arbol=${ClaveGuardado.describirArbol(database)}"
            )
            // Cerrar sesion limpia la boveda en el sitio (BroadcastAction.kt:170-184) y el
            // servicio solo avisa a los listeners cuando cambia la instancia
            // (DatabaseTaskNotificationService.kt:323-329). Al volver a entrar la instancia
            // es la misma, asi que onDatabaseRetrieved no llega y esta pantalla se quedaba
            // esperando para siempre. El resultado de la accion si llega siempre.
            //
            // La huella se guarda aqui, en cualquier entrada con la contrasena escrita y
            // no solo al crear la boveda: antes, quien ya tenia boveda no podia activarla
            // nunca. Se vuelve a guardar en cada entrada para que, si cambia la contrasena,
            // la guardada sea siempre la ultima.
            seguirTrasAbrir()
        } else if (result.isSuccess && actionTask == ACTION_DATABASE_CREATE_TASK) {
            seguirTrasAbrir()
        } else if (!result.isSuccess) {
            working = false
            showError(if (creating) "No se pudo crear la contraseña." else "Contraseña incorrecta.")
        }
    }

    /**
     * Lo que pasa al abrir la bóveda: si el ajuste pide huella y todavía no hay
     * ninguna guardada, se pide aquí (la clave del Keystore no deja cifrar sin
     * la huella) y después se abre la lista. Si no, se abre directamente.
     */
    private fun seguirTrasAbrir() {
        prepararRespaldo()
        // La primera vez que entra con la contraseña se enlaza la huella, para
        // que a partir de ahí la entrada normal sea el dedo. Si no hay huella en
        // el teléfono, esto no hace nada y se entra igual.
        if (enlazarHuellaSiToca()) return
        openList()
    }

    /**
     * Enlaza la llave de la huella con la contraseña que acaba de escribir. Se
     * pide la huella una vez; después la app la pedirá sola al abrir.
     * Devuelve true si se lanzó el diálogo (la lista se abre al terminar).
     */
    private fun enlazarHuellaSiToca(): Boolean {
        if (creating) return false
        if (ClaveAjustes.bloqueo(this) == ClaveAjustes.BLOQUEO_BIOMETRICO) return false
        if (ClaveBiometric.hasSavedSecret(this)) return false
        if (!ClaveBiometric.canEnroll(this)) return false
        val clave = contrasenaDelRespaldo ?: return false
        ClaveBiometric.guardarConHuella(this, clave.copyOf()) { ok, mensaje ->
            android.util.Log.i("ClaveBiometric", "enlazar: ok=" + ok + " " + mensaje)
            if (ok) {
                ClaveAjustes.guardarBloqueo(this, ClaveAjustes.BLOQUEO_BIOMETRICO)
            }
            openList()
        }
        return true
    }

    private fun unlockWith(password: CharArray) {
        if (working) return
        working = true
        contrasenaDelRespaldo = password.copyOf()
        // Red de seguridad: si en 20 segundos no se ha abierto ni ha habido error,
        // se dice, en vez de dejar la pantalla clavada con la contrasena puesta.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (working && !isFinishing) {
                working = false
                showError("La bóveda no respondió. Inténtalo otra vez.")
            }
        }, 20000)
        try {
            mDatabaseViewModel.loadDatabase(
                databaseUri = Uri.fromFile(vaultFile),
                mainCredential = MainCredential(password = password),
                readOnly = false,
                allowUserVerification = false,
                cipherEncryptDatabase = null
            )
        } catch (e: Exception) {
            working = false
            showError("No se pudo abrir. Inténtalo otra vez.")
        }
    }

    /**
     * Envuelve la llave del respaldo con el chip de seguridad del teléfono, en
     * segundo plano. A partir de aquí la copia se sube sola una vez al día, sin
     * volver a pedir la contraseña. La contraseña se borra al terminar.
     */
    private fun prepararRespaldo() {
        val contrasena = contrasenaDelRespaldo ?: return
        contrasenaDelRespaldo = null
        // La llave se prepara siempre, aunque el respaldo esté apagado: es local
        // y no manda nada. Así, el día que se enciende, sube sin volver a pedir
        // la contraseña. Lo que solo pasa con el respaldo encendido es subir.
        val encendido = ClaveRespaldoAuto.activo(this)
        val ruta = vaultFile.absolutePath
        val contexto = applicationContext
        // Todo en su hilo: aquí dentro se abre la llave del chip de seguridad,
        // que puede tardar, y antes se hacía en el hilo principal (se notaba
        // como un tirón justo al entrar).
        Thread {
            try {
                android.util.Log.i(
                    "ClaveRespaldoAuto",
                    "preparar: hayLlave=" + ClaveRespaldoLlave.hayLlave(contexto)
                )
                if (ClaveRespaldoLlave.hayLlave(contexto)) {
                    if (encendido) {
                        ClaveRespaldoAuto.programar(contexto)
                        ClaveRespaldoAuto.subirSiToca(contexto)
                    }
                    return@Thread
                }
                val derivadas = ClaveRespaldo.derivar(String(contrasena))
                val guardada = ClaveRespaldoLlave.guardar(
                    contexto, derivadas.llave, derivadas.permiso, ruta
                )
                java.util.Arrays.fill(derivadas.llave, 0)
                android.util.Log.i("ClaveRespaldoAuto", "llave preparada=" + guardada)
                if (guardada && ClaveRespaldoAuto.activo(contexto)) {
                    ClaveRespaldoAuto.programar(contexto)
                    ClaveRespaldoAuto.subirSiToca(contexto)
                }
            } catch (e: Exception) {
                android.util.Log.e("ClaveRespaldoAuto", "no se pudo preparar la llave", e)
            } finally {
                java.util.Arrays.fill(contrasena, '\u0000')
            }
        }.start()
    }

    private fun openList() {
        if (isFinishing) return
        // Si se abrió la bóveda porque una app pidió una llave de acceso, se
        // vuelve a esa pantalla en vez de quedarse en la lista.
        if (intent.getBooleanExtra(EXTRA_VOLVER_AL_PASSKEY, false)) {
            val vuelta = com.kunzisoft.keepass.credentialprovider.activity
                .ClaveVolverA.tomar(this)
            if (vuelta != null) {
                startActivity(vuelta)
                finish()
                return
            }
        }
        val destino = Intent(this, VaultListActivity::class.java)
        // Viniendo de un aviso de contraseña filtrada, la lista abre Seguridad.
        if (intent.getBooleanExtra(
                com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD, false
            )
        ) {
            destino.putExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD, true)
        }
        // El aviso de filtradas trae también qué entrada hay que abrir.
        intent.getStringExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_ID)
            ?.takeIf { it.isNotEmpty() }?.let { id ->
                destino.putExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_ID, id)
                destino.putExtra(
                    com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_TITULO,
                    intent.getStringExtra(
                        com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_TITULO
                    ).orEmpty()
                )
                destino.putExtra(
                    com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_USUARIO,
                    intent.getStringExtra(
                        com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_USUARIO
                    ).orEmpty()
                )
            }
        startActivity(destino)
        finish()
    }

    private fun showError(message: String) {
        errorView.text = message
        errorView.visibility = View.VISIBLE
    }

    companion object {
        private const val EXTRA_CREATE = "create_vault"
        /** Se abrió la bóveda porque una app pidió una llave de acceso. */
        const val EXTRA_VOLVER_AL_PASSKEY = "volver_al_passkey"
        private const val VAULT_FILE_NAME = "vault.kdbx"

        fun intent(
            context: android.content.Context,
            create: Boolean,
            abrirSeguridad: Boolean = false,
            entradaId: String = "",
            entradaTitulo: String = "",
            entradaUsuario: String = ""
        ): Intent =
            Intent(context, ClaveUnlockActivity::class.java)
                .putExtra(EXTRA_CREATE, create)
                .putExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD, abrirSeguridad)
                .putExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_ID, entradaId)
                .putExtra(
                    com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_TITULO,
                    entradaTitulo
                )
                .putExtra(
                    com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_ENTRADA_USUARIO,
                    entradaUsuario
                )
    }
}
