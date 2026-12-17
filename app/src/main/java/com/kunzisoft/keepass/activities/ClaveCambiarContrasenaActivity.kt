package com.kunzisoft.keepass.activities

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.legacy.DatabaseActivity
import com.kunzisoft.keepass.app.ClaveAjustes
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.app.ClaveRespaldo
import com.kunzisoft.keepass.app.ClaveRespaldoAuto
import com.kunzisoft.keepass.app.ClaveRespaldoLlave
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.MainCredential
import java.io.File

/**
 * Cambiar la contraseña de la bóveda.
 *
 * Lo que hace, en orden, y por qué:
 *
 *  1. Comprueba la contraseña actual contra la bóveda abierta. Si no abre, no
 *     se toca nada y se dice.
 *  2. Deja una copia del archivo tal como está (cifrado con la contraseña
 *     vieja) antes de escribir nada.
 *  3. Guarda la bóveda cifrada con la contraseña nueva.
 *  4. Abre el archivo guardado con la contraseña nueva, desde cero y sin tocar
 *     la bóveda que está en pantalla. Si esa prueba falla, devuelve la copia en
 *     su sitio y dice que no se cambió nada.
 *  5. Borra la huella guardada (que llevaba dentro la contraseña vieja) y la
 *     vuelve a enlazar con la nueva.
 *  6. Vuelve a preparar la llave del respaldo, que sale de la contraseña, y sube
 *     una copia nueva.
 *
 * La contraseña nueva no se guarda en ningún sitio. Si se olvida, no hay quien
 * la recupere: eso se dice en la pantalla, sin adornos.
 */
class ClaveCambiarContrasenaActivity : DatabaseActivity() {

    /** El tema lo pone ClaveTheme, como en la lista y en el formulario. */
    override fun applyCustomStyle(): Boolean = false

    private lateinit var actualView: EditText
    private lateinit var nuevaView: EditText
    private lateinit var repetirView: EditText
    private lateinit var errorView: TextView
    private lateinit var botonView: TextView
    private lateinit var formularioView: View
    private lateinit var hechoView: View

    private var trabajando = false
    private lateinit var archivo: File

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_cambiar_contrasena)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))

        actualView = findViewById(R.id.contrasena_actual)
        nuevaView = findViewById(R.id.contrasena_nueva)
        repetirView = findViewById(R.id.contrasena_repetir)
        errorView = findViewById(R.id.contrasena_error)
        botonView = findViewById(R.id.contrasena_cambiar)
        formularioView = findViewById(R.id.contrasena_formulario)
        hechoView = findViewById(R.id.contrasena_hecho)

        archivo = File(filesDir, VAULT_FILE_NAME)

        findViewById<View>(R.id.contrasena_volver).setOnClickListener { finish() }
        findViewById<View>(R.id.contrasena_listo).setOnClickListener { finish() }
        botonView.setOnClickListener { cambiar() }
    }

    private fun cambiar() {
        if (trabajando) return
        val actual = actualView.text.toString()
        val nueva = nuevaView.text.toString()
        val repetir = repetirView.text.toString()
        when {
            actual.isEmpty() -> { mostrarError("Escribe la contraseña actual."); return }
            nueva.isEmpty() -> { mostrarError("Escribe la contraseña nueva."); return }
            nueva.length < 8 -> { mostrarError("La contraseña nueva necesita al menos 8 caracteres."); return }
            nueva != repetir -> { mostrarError("Las dos contraseñas nuevas no son iguales."); return }
            nueva == actual -> {
                mostrarError("La contraseña nueva es igual a la actual. No se cambió nada.")
                return
            }
        }
        val database = mDatabase
        if (database == null || database.loaded != true) {
            mostrarError("La bóveda no está abierta. Vuelve a entrar y prueba otra vez.")
            return
        }
        errorView.visibility = View.GONE
        trabajando = true
        botonView.text = "Cambiando..."
        botonView.isEnabled = false

        val contexto = applicationContext
        Thread {
            try {
                cambiarEnSegundoPlano(database, actual.toCharArray(), nueva.toCharArray())
            } catch (e: Exception) {
                android.util.Log.e("ClaveContrasena", "fallo inesperado", e)
                runOnUiThread {
                    trabajando = false
                    botonView.text = "Cambiar la contraseña"
                    botonView.isEnabled = true
                    mostrarError("No se pudo cambiar. No se cambió nada.")
                }
            }
        }.start()
    }

    private fun cambiarEnSegundoPlano(
        database: ContextualDatabase,
        actual: CharArray,
        nueva: CharArray
    ) {
        // 1. La contraseña actual tiene que abrir esta bóveda, y se comprueba
        //    abriendo el archivo con ella (en una bóveda aparte, sin tocar la
        //    que está en pantalla). No vale preguntarle al motor si la
        //    credencial es válida: isValidCredential solo mira que el texto se
        //    pueda codificar, así que daba por buena cualquier contraseña. La
        //    prueba de la 0.5.63 lo pilló: entró con una actual equivocada y
        //    cambió la contraseña igual.
        val abreActual = ClaveGuardado.abreCon(applicationContext, archivo, actual)
        if (!abreActual) {
            runOnUiThread {
                trabajando = false
                botonView.text = "Cambiar la contraseña"
                botonView.isEnabled = true
                mostrarError("La contraseña actual no abre la bóveda. No se cambió nada.")
            }
            return
        }

        // 2. Copia del archivo tal como está, cifrada con la contraseña vieja.
        val copia = ClaveGuardado.copiarCopiaAnterior(database)
        if (copia == null) {
            runOnUiThread {
                trabajando = false
                botonView.text = "Cambiar la contraseña"
                botonView.isEnabled = true
                mostrarError("No se pudo preparar la copia de la bóveda. No se cambió nada.")
            }
            return
        }

        // 3. Guardar cifrada con la contraseña nueva.
        val guardada = ClaveGuardado.guardarConContrasena(applicationContext, database, nueva)
        if (!guardada) {
            // Volver a la copia y dejar la bóveda abierta con la contraseña vieja.
            ClaveGuardado.restaurarCopiaAnterior(database)
            ClaveGuardado.borrarCopiaAnterior(database)
            recargarCon(actual)
            runOnUiThread {
                trabajando = false
                botonView.text = "Cambiar la contraseña"
                botonView.isEnabled = true
                mostrarError("No se pudo guardar. Se dejó la bóveda como estaba y no se cambió nada.")
            }
            return
        }

        // 4. Abrir el archivo guardado con la contraseña nueva, desde cero.
        val abreNueva = ClaveGuardado.abreCon(applicationContext, archivo, nueva)
        if (!abreNueva) {
            ClaveGuardado.restaurarCopiaAnterior(database)
            ClaveGuardado.borrarCopiaAnterior(database)
            recargarCon(actual)
            runOnUiThread {
                trabajando = false
                botonView.text = "Cambiar la contraseña"
                botonView.isEnabled = true
                mostrarError("La contraseña nueva no abrió la bóveda. Se volvió a la anterior y no se cambió nada.")
            }
            return
        }

        // 4 bis. Y la contraseña vieja tiene que DEJAR de abrir. Si sigue
        // abriendo, el cambio no se hizo de verdad: se vuelve a la copia y se
        // dice. Es la comprobación que faltaba: sin ella la pantalla podía
        // decir "cambiada" con la bóveda abriéndose todavía con la anterior.
        val abreVieja = ClaveGuardado.abreCon(applicationContext, archivo, actual)
        if (abreVieja) {
            ClaveGuardado.restaurarCopiaAnterior(database)
            ClaveGuardado.borrarCopiaAnterior(database)
            recargarCon(actual)
            runOnUiThread {
                trabajando = false
                botonView.text = "Cambiar la contraseña"
                botonView.isEnabled = true
                mostrarError(
                    "La bóveda seguía abriendo con la contraseña anterior, así que el cambio no valió. " +
                        "Se dejó todo como estaba."
                )
            }
            return
        }

        // La copia con la contraseña vieja ya no hace falta y no debe quedarse
        // en el teléfono: se borra en cuanto la nueva está probada y la vieja
        // ya no abre.
        ClaveGuardado.borrarCopiaAnterior(database)

        // 5. La huella llevaba dentro la contraseña vieja: se borra aquí, antes
        //    de enlazarla otra vez con la nueva. Solo se vuelve a enlazar si
        //    había una: a quien nunca la usó no se le pide nada.
        val habiaHuella = ClaveBiometric.hasSavedSecret(applicationContext)
        ClaveBiometric.borrar(applicationContext)

        // 6. La llave del respaldo sale de la contraseña: se vuelve a preparar
        //    con la nueva y se sube una copia nueva.
        prepararRespaldo(nueva)

        runOnUiThread { mostrarHecho(nueva.copyOf(), habiaHuella) }
    }

    /** Reabre la bóveda con la contraseña de siempre, si hubo que deshacer. */
    private fun recargarCon(contrasena: CharArray) {
        try {
            mDatabaseViewModel.loadDatabase(
                databaseUri = Uri.fromFile(archivo),
                mainCredential = MainCredential(password = contrasena.copyOf()),
                readOnly = false,
                allowUserVerification = false,
                cipherEncryptDatabase = null
            )
        } catch (e: Exception) {
            android.util.Log.e("ClaveContrasena", "no se pudo reabrir", e)
        }
    }

    private fun prepararRespaldo(contrasena: CharArray) {
        val ruta = archivo.absolutePath
        val contexto = applicationContext
        val copia = contrasena.copyOf()
        Thread {
            try {
                val derivadas = ClaveRespaldo.derivar(String(copia))
                val guardada = ClaveRespaldoLlave.guardar(
                    contexto, derivadas.llave, derivadas.permiso, ruta
                )
                java.util.Arrays.fill(derivadas.llave, 0)
                android.util.Log.i("ClaveContrasena", "llave del respaldo renovada=" + guardada)
                if (guardada) {
                    // Una copia nueva en el acto: la de antes abría con la
                    // contraseña vieja y ya no sirve con la nueva.
                    ClaveRespaldoAuto.subir(contexto)
                }
            } catch (e: Exception) {
                android.util.Log.e("ClaveContrasena", "no se pudo renovar la llave del respaldo", e)
            } finally {
                java.util.Arrays.fill(copia, '\u0000')
            }
        }.start()
    }

    private fun mostrarHecho(nueva: CharArray, habiaHuella: Boolean) {
        if (isFinishing) return
        trabajando = false
        formularioView.visibility = View.GONE
        hechoView.visibility = View.VISIBLE
        actualView.text.clear()
        nuevaView.text.clear()
        repetirView.text.clear()
        // La huella se vuelve a enlazar con la contraseña nueva: se pide una vez.
        // guardarConHuella borra la anterior antes de crear la nueva. Si el
        // teléfono no tiene huella registrada, se queda la contraseña y ya está.
        if (habiaHuella && ClaveBiometric.canEnroll(this)) {
            ClaveBiometric.guardarConHuella(this, nueva) { ok, mensaje ->
                android.util.Log.i("ClaveContrasena", "huella renovada=" + ok + " " + mensaje)
                if (ok) {
                    ClaveAjustes.guardarBloqueo(this, ClaveAjustes.BLOQUEO_BIOMETRICO)
                }
                java.util.Arrays.fill(nueva, '\u0000')
            }
        } else {
            java.util.Arrays.fill(nueva, '\u0000')
        }
    }

    private fun mostrarError(mensaje: String) {
        errorView.text = mensaje
        errorView.visibility = View.VISIBLE
    }

    companion object {
        private const val VAULT_FILE_NAME = "vault.kdbx"
    }
}
