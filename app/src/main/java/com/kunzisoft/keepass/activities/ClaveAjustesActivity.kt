package com.kunzisoft.keepass.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.ClaveBiometric
import com.kunzisoft.keepass.app.ClaveAjustes
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveTema
import com.kunzisoft.keepass.settings.PreferencesUtil

/**
 * Ajustes de Clave, con la lista de Proton Pass (su pantalla de ajustes) menos
 * lo que es de su cuenta: plan, correo de recuperacion, claves de seguridad y
 * borrar cuenta.
 *
 * "Bloquear con" tiene tres opciones y viene en Ninguno: con Ninguno la app no
 * se cierra al apagar la pantalla ni al salir, solo al cerrar sesion. Con PIN o
 * Biometrico se pide al abrir.
 */
class ClaveAjustesActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_ajustes)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))
        findViewById<View>(R.id.ajustes_volver).setOnClickListener { finish() }
        pintar()
    }

    private fun pintar() {
        val contenedor = findViewById<LinearLayout>(R.id.ajustes_container)
        contenedor.removeAllViews()

        // Las llaves de acceso viven en su pantalla, la que ya trae la app. Solo
        // se ofrece en Android 14 o más, que es donde Android deja que una app
        // sea gestor de llaves; en versiones anteriores no hay nada que abrir.
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            bloque(contenedor, "Cuenta") { tarjeta ->
                selector(tarjeta, "Llaves de acceso", "Abrir") {
                    startActivity(
                        android.content.Intent(
                            this,
                            com.kunzisoft.keepass.settings.PasskeysSettingsActivity::class.java
                        )
                    )
                }
                // La contrasena de la boveda se cambia aqui, con la boveda abierta.
                selector(tarjeta, "Cambiar la contraseña de la bóveda", "Abrir") {
                    startActivity(
                        android.content.Intent(
                            this,
                            ClaveCambiarContrasenaActivity::class.java
                        )
                    )
                }
            }
        } else {
            bloque(contenedor, "Cuenta") { tarjeta ->
                // La contrasena de la boveda se cambia aqui, con la boveda abierta.
                selector(tarjeta, "Cambiar la contraseña de la bóveda", "Abrir") {
                    startActivity(
                        android.content.Intent(
                            this,
                            ClaveCambiarContrasenaActivity::class.java
                        )
                    )
                }
            }
        }

        bloque(contenedor, "Tema") { tarjeta ->
            selector(tarjeta, "Tema", nombreTema()) { elegirTema() }
        }

        bloque(contenedor, "Portapapeles") { tarjeta ->
            selector(tarjeta, "Borrar del portapapeles", nombrePortapapeles()) {
                elegirPortapapeles()
            }
        }

        bloque(contenedor, "Privacidad") { tarjeta ->
            selector(tarjeta, "Cerrar la bóveda sola", nombreCierre()) { elegirCierre() }
            selector(tarjeta, "Bloquear con", nombreBloqueo()) { elegirBloqueo() }
            interruptor(
                tarjeta,
                "Iconos web de los sitios",
                ClaveAjustes.iconosWeb(this),
                "Decide si quiere ver los iconos de sitio web en sus elementos."
            ) { valor ->
                ClaveAjustes.guardarIconosWeb(this, valor)
            }
            // La revision de filtraciones sale a internet: se puede apagar aqui.
            interruptor(
                tarjeta,
                "Revisar contraseñas filtradas",
                ClaveAjustes.filtradas(this),
                "Establece la verificación de propiedad del sitio web entre una aplicación Android y un sitio web."
            ) { valor ->
                ClaveAjustes.guardarFiltradas(this, valor)
            }
            interruptor(
                tarjeta,
                "Permitir capturas de pantalla",
                PreferencesUtil.isScreenshotModeEnabled(this),
                "Si se activa, podrá tomar capturas de pantalla de la aplicación y ver la vista previa en la lista de aplicaciones recientes."
            ) { valor ->
                PreferenceManager.getDefaultSharedPreferences(this).edit()
                    .putBoolean(getString(R.string.enable_screenshot_mode_key), valor).apply()
            }
        }

        bloque(contenedor, "Mostrar") { tarjeta ->
            interruptor(
                tarjeta,
                "Usuario siempre visible",
                ClaveAjustes.usuarioVisible(this)
            ) { valor ->
                ClaveAjustes.guardarUsuarioVisible(this, valor)
            }
            interruptor(
                tarjeta,
                "Completado siempre visible",
                ClaveAjustes.completadoVisible(this)
            ) { valor ->
                ClaveAjustes.guardarCompletadoVisible(this, valor)
            }
        }

        // Cierre de sesion al final, fuera de los bloques de ajustes.
        val hueco = View(this)
        hueco.layoutParams = LinearLayout.LayoutParams(1, 20)
        contenedor.addView(hueco)

        val cerrar = TextView(this)
        cerrar.text = "Cerrar sesión"
        cerrar.setTextColor(ContextCompat.getColor(this, R.color.clave_peligro))
        cerrar.textSize = 16f
        cerrar.setPadding(0, 40, 0, 40)
        cerrar.setOnClickListener { cerrarSesion() }
        contenedor.addView(cerrar)
    }

    /**
     * Crea un bloque con su encabezado y una tarjeta redondeada (bg_tarjeta_clave)
     * dentro de la cual se anaden las filas del bloque.
     */
    private fun bloque(
        contenedor: LinearLayout,
        encabezado: String,
        construir: (LinearLayout) -> Unit
    ) {
        val densidad = resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val titulo = TextView(this)
        titulo.text = encabezado
        titulo.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        titulo.textSize = 13f
        titulo.letterSpacing = 0.02f
        titulo.setPadding(0, dp(18), 0, dp(6))
        contenedor.addView(titulo)

        val tarjeta = LinearLayout(this)
        tarjeta.orientation = LinearLayout.VERTICAL
        tarjeta.setBackgroundResource(R.drawable.bg_tarjeta_clave)
        tarjeta.setPadding(0, dp(4), 0, dp(4))
        contenedor.addView(tarjeta)

        construir(tarjeta)
    }

    private fun separador(tarjeta: LinearLayout) {
        val densidad = resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val linea = View(this)
        linea.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_border))
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        )
        params.setMargins(dp(16), 0, dp(16), 0)
        linea.layoutParams = params
        tarjeta.addView(linea)
    }

    private fun cerrarSesion() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("¿Cerrar la sesión?")
            .setMessage("Se cierra la bóveda y se pide la contraseña otra vez para entrar.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Cerrar sesión") { _, _ ->
                finishAffinity()
                startActivity(ClaveUnlockActivity.intent(this, create = false))
                finish()
            }
            .show()
    }

    private fun nombreTema(): String = when (ClaveTema.actual(this)) {
        ClaveTema.CLARO -> "Claro"
        ClaveTema.OSCURO -> "Oscuro"
        else -> "Del sistema"
    }

    private fun nombreBloqueo(): String = when (ClaveAjustes.bloqueo(this)) {
        ClaveAjustes.BLOQUEO_PIN -> "Código PIN"
        ClaveAjustes.BLOQUEO_BIOMETRICO -> "Biométrico"
        else -> "Ninguno"
    }

    private fun nombreCierre(): String = when (val minutos = ClaveAjustes.minutosCierre(this)) {
        0 -> "Nunca"
        5 -> "5 minutos"
        15 -> "15 minutos"
        60 -> "1 hora"
        else -> "$minutos minutos"
    }

    private fun elegirCierre() {
        val valores = intArrayOf(0, 5, 15, 60)
        val etiquetas = arrayOf("Nunca", "5 minutos", "15 minutos", "1 hora")
        val actual = valores.indexOf(ClaveAjustes.minutosCierre(this)).let { if (it < 0) 0 else it }
        desplegable("Cerrar la bóveda sola", etiquetas, actual) { cual ->
            ClaveAjustes.guardarMinutosCierre(this, valores[cual])
            pintar()
        }
    }

    private fun nombrePortapapeles(): String = when (ClaveAjustes.segundosPortapapeles(this)) {
        0 -> "Nunca"
        15 -> "15 segundos"
        60 -> "1 minuto"
        else -> "30 segundos"
    }

    private fun elegirTema() {
        val valores = arrayOf(ClaveTema.SISTEMA, ClaveTema.CLARO, ClaveTema.OSCURO)
        val etiquetas = arrayOf("Del sistema", "Claro", "Oscuro")
        val actual = valores.indexOf(ClaveTema.actual(this)).coerceAtLeast(0)
        desplegable("Tema", etiquetas, actual) { cual ->
            ClaveTema.guardar(this, valores[cual])
            ClaveTema.aplicar(this)
            pintar()
        }
    }

    private fun elegirBloqueo() {
        // Solo dos: "Código PIN" estaba en la lista y no hacia nada detras, asi que
        // elegirlo no cambiaba nada y parecia que si.
        val valores = arrayOf(
            ClaveAjustes.BLOQUEO_NINGUNO,
            ClaveAjustes.BLOQUEO_BIOMETRICO
        )
        val etiquetas = arrayOf("Ninguno", "Biométrico")
        val actual = valores.indexOf(ClaveAjustes.bloqueo(this)).coerceAtLeast(0)
        desplegable("Bloquear con", etiquetas, actual) { cual ->
            if (valores[cual] == ClaveAjustes.BLOQUEO_BIOMETRICO) {
                pedirContrasenaParaHuella()
            } else {
                ClaveAjustes.guardarBloqueo(this, ClaveAjustes.BLOQUEO_NINGUNO)
                ClaveBiometric.borrar(this)
                pintar()
            }
        }
    }

    /**
     * Como Notas: al elegir Biométrico se pide la contraseña aquí mismo y se
     * guarda con la huella en el acto. Si no se guarda, el ajuste NO se queda en
     * Biométrico: antes decía Biométrico y por dentro no había nada, que es lo
     * que dejó a Toby sin saber qué pasaba.
     */
    private fun pedirContrasenaParaHuella() {
        val densidad = resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(20), dp(12), dp(20), dp(4))

        val campo = android.widget.EditText(this)
        campo.hint = "Contraseña de la bóveda"
        campo.contentDescription = "Contraseña de la bóveda"
        campo.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        campo.setSingleLine(true)
        caja.addView(campo)

        val aviso = TextView(this)
        aviso.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        // Aviso: caption de Proton (12 sp, interletra 0.03).
        aviso.textSize = 12f
        aviso.setPadding(0, dp(8), 0, 0)
        aviso.visibility = View.GONE
        caja.addView(aviso)

        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(
            this, R.style.ClaveDialog
        )
            .setTitle("Escribe tu contraseña para activar la huella")
            .setView(caja)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Activar", null)
            .create()

        dialogo.setOnShowListener {
            dialogo.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val escrita = campo.text.toString()
                    if (escrita.isEmpty()) {
                        aviso.text = "Escribe la contraseña."
                        aviso.visibility = View.VISIBLE
                        return@setOnClickListener
                    }
                    ClaveBiometric.guardarConHuella(this, escrita.toCharArray()) { ok, mensaje ->
                        android.util.Log.i(
                            "ClaveBiometric", "activar: ok=" + ok + " " + mensaje
                        )
                        if (ok) {
                            ClaveAjustes.guardarBloqueo(
                                this, ClaveAjustes.BLOQUEO_BIOMETRICO
                            )
                            dialogo.dismiss()
                            pintar()
                            android.widget.Toast.makeText(
                                this, mensaje, android.widget.Toast.LENGTH_SHORT
                            ).show()
                        } else if (mensaje != "cancelado") {
                            aviso.text = mensaje
                            aviso.visibility = View.VISIBLE
                        }
                    }
                }
        }
        dialogo.show()
    }

    private fun elegirPortapapeles() {
        val valores = intArrayOf(0, 15, 30, 60)
        val etiquetas = arrayOf("Nunca", "15 segundos", "30 segundos", "1 minuto")
        val actual = valores.indexOf(ClaveAjustes.segundosPortapapeles(this)).coerceAtLeast(0)
        desplegable("Borrar del portapapeles", etiquetas, actual) { cual ->
            ClaveAjustes.guardarPortapapeles(this, valores[cual])
            pintar()
        }
    }

    /**
     * El desplegable de una opcion, con fondo solido propio.
     *
     * Antes la ventana del dialogo salia sin fondo y el texto se dibujaba encima
     * de las filas de Ajustes, como si estuviera pegado a la pantalla (lo vio
     * Toby con "Bloquear con"). El fondo se pone aqui, no solo en el estilo,
     * para que no dependa de que tema traiga la ventana.
     */
    private fun desplegable(
        titulo: String,
        etiquetas: Array<String>,
        actual: Int,
        alElegir: (Int) -> Unit
    ) {
        val constructor = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle(titulo)
            .setSingleChoiceItems(etiquetas, actual) { dialogo, cual ->
                dialogo.dismiss()
                alElegir(cual)
            }
        val dialogo = constructor.create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    private fun selector(
        tarjeta: LinearLayout,
        titulo: String,
        valor: String,
        alPulsar: () -> Unit
    ) {
        val densidad = resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(16), dp(14), dp(16), dp(14))
        fila.isClickable = true
        fila.setBackgroundResource(android.R.drawable.list_selector_background)
        fila.setOnClickListener { alPulsar() }

        val etiqueta = TextView(this)
        etiqueta.text = titulo
        etiqueta.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        etiqueta.textSize = 15f
        etiqueta.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val detalle = TextView(this)
        detalle.text = valor
        detalle.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        // Detalle de la fila: body2 de Proton (14 sp).
        detalle.textSize = 14f

        val flecha = TextView(this)
        flecha.text = "›"
        flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        flecha.textSize = 18f
        flecha.setPadding(dp(6), 0, 0, 0)

        fila.addView(etiqueta)
        fila.addView(detalle)
        fila.addView(flecha)
        tarjeta.addView(fila)
        separador(tarjeta)
    }

    private fun interruptor(
        tarjeta: LinearLayout,
        titulo: String,
        encendido: Boolean,
        nota: String? = null,
        alCambiar: (Boolean) -> Unit
    ) {
        val densidad = resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(16), dp(12), dp(16), dp(6))

        val etiqueta = TextView(this)
        etiqueta.text = titulo
        etiqueta.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        etiqueta.textSize = 15f
        etiqueta.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val control = Switch(this)
        control.isChecked = encendido
        control.setOnCheckedChangeListener { _, valor -> alCambiar(valor) }

        fila.addView(etiqueta)
        fila.addView(control)
        tarjeta.addView(fila)

        if (!nota.isNullOrBlank()) {
            val explicacion = TextView(this)
            explicacion.text = nota
            explicacion.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            explicacion.textSize = 12f
            explicacion.setPadding(dp(16), 0, dp(16), dp(10))
            tarjeta.addView(explicacion)
        }
        separador(tarjeta)
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, ClaveAjustesActivity::class.java)
    }
}