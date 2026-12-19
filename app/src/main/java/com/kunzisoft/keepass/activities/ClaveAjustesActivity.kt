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

        // Como Proton: las filas van dentro de tarjetas, con su raya entre una y
        // otra, y las que se encienden llevan su explicacion debajo.
        abrirTarjeta(contenedor)
        selector(contenedor, "Tema", nombreTema()) { elegirTema() }
        selector(contenedor, "Borrar del portapapeles", nombrePortapapeles()) {
            elegirPortapapeles()
        }
        selector(contenedor, "Bloquear con", nombreBloqueo()) { elegirBloqueo() }
        selector(contenedor, "Cerrar la bóveda sola", nombreCierre()) { elegirCierre() }
        cerrarTarjeta()

        // El guardado lo hace el servicio de relleno, asi que el interruptor
        // escribe la misma preferencia que lee el servicio.
        encabezado(contenedor, "Relleno")
        interruptor(
            contenedor,
            "Pedir guardar contraseñas",
            PreferencesUtil.askToSaveAutofillData(this),
            "Cuando envías un formulario con una contraseña que no está en la bóveda, " +
                "Clave te pregunta si quieres guardarla."
        ) { valor ->
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putBoolean(getString(R.string.autofill_ask_to_save_data_key), valor).apply()
        }

        encabezado(contenedor, "Privacidad")
        interruptor(
            contenedor,
            "Usar íconos web",
            ClaveAjustes.iconosWeb(this),
            "Decida si quiere ver los íconos de sitio web en sus elementos."
        ) { valor ->
            ClaveAjustes.guardarIconosWeb(this, valor)
        }
        // La revision de filtraciones sale a internet: se puede apagar aqui.
        interruptor(
            contenedor,
            "Revisar contraseñas filtradas",
            ClaveAjustes.filtradas(this),
            "Solo se envían los cinco primeros caracteres de un código derivado de " +
                "cada contraseña. La contraseña no sale del teléfono."
        ) { valor ->
            ClaveAjustes.guardarFiltradas(this, valor)
        }
        interruptor(
            contenedor,
            "Permitir capturas de pantalla",
            PreferencesUtil.isScreenshotModeEnabled(this),
            "Si se activa, podrá tomar capturas de pantalla de la aplicación y ver su " +
                "vista previa en la lista de aplicaciones recientes."
        ) { valor ->
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putBoolean(getString(R.string.enable_screenshot_mode_key), valor).apply()
        }

        encabezado(contenedor, "Mostrar")
        interruptor(
            contenedor,
            "Usuario siempre visible",
            ClaveAjustes.usuarioVisible(this),
            "El nombre de usuario se queda a la vista al abrir una entrada."
        ) { valor ->
            ClaveAjustes.guardarUsuarioVisible(this, valor)
        }
        interruptor(
            contenedor,
            "Completado siempre visible",
            ClaveAjustes.completadoVisible(this),
            "Los datos completados se quedan a la vista después de rellenarlos."
        ) { valor ->
            ClaveAjustes.guardarCompletadoVisible(this, valor)
        }

        encabezado(contenedor, "La bóveda")
        abrirTarjeta(contenedor)
        // Las llaves de acceso viven en su pantalla, la que ya trae la app. Solo
        // se ofrece en Android 14 o más, que es donde Android deja que una app
        // sea gestor de llaves; en versiones anteriores no hay nada que abrir.
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            selector(contenedor, "Llaves de acceso", "Abrir") {
                startActivity(
                    android.content.Intent(
                        this,
                        com.kunzisoft.keepass.settings.PasskeysSettingsActivity::class.java
                    )
                )
            }
        }
        // La contrasena de la boveda se cambia aqui, con la boveda abierta.
        selector(contenedor, "Cambiar la contraseña de la bóveda", "Abrir") {
            startActivity(
                android.content.Intent(
                    this,
                    ClaveCambiarContrasenaActivity::class.java
                )
            )
        }
        // El respaldo estaba en el cajon y Proton no lo tiene ahi porque su
        // boveda vive en su nube. Aqui es un archivo en el telefono, asi que se
        // muda a donde Proton tiene lo de la boveda: Ajustes.
        selector(contenedor, "Respaldo", "Abrir") {
            startActivity(ClaveRespaldoActivity.intent(this))
        }
        // La cola de ordenes se mira sola al abrir la app y cada 15 minutos.
        // Esta fila es para no tener que esperar: se toca y se revisa en el
        // momento, con el resultado dicho en un aviso.
        selector(contenedor, "Órdenes de Instinct", "Revisar ahora") {
            Thread {
                val escritas = com.kunzisoft.keepass.app.ClaveOrdenesAuto
                    .revisarAhora(applicationContext)
                runOnUiThread {
                    android.widget.Toast.makeText(
                        this,
                        if (escritas > 0) "Listo: $escritas entrada(s) escrita(s)"
                        else "Nada nuevo",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }.start()
        }
        // Los alias viven en la cuenta de SimpleLogin, no en la bóveda: aquí se
        // ven todos y se crea uno nuevo, para saber cuál está ocupado.
        selector(contenedor, "Alias de SimpleLogin", "Abrir") {
            startActivity(ClaveAliasActivity.intent(this, false))
        }
        cerrarTarjeta()

        val hueco = View(this)
        hueco.layoutParams = LinearLayout.LayoutParams(1, 24)
        contenedor.addView(hueco)

        val cerrar = TextView(this)
        cerrar.text = "Cerrar sesión"
        cerrar.setTextColor(ContextCompat.getColor(this, R.color.clave_peligro))
        cerrar.textSize = 16f
        cerrar.setPadding(dp(4), dp(20), dp(4), dp(20))
        cerrar.setOnClickListener { cerrarSesion() }
        contenedor.addView(cerrar)
    }

    /** La tarjeta abierta, para que las filas que vengan entren dentro. */
    private var tarjeta: LinearLayout? = null

    private fun abrirTarjeta(contenedor: LinearLayout) {
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(10)
        caja.layoutParams = parametros
        contenedor.addView(caja)
        tarjeta = caja
    }

    private fun cerrarTarjeta() {
        tarjeta = null
    }

    /** El nombre de un grupo de ajustes, como "Privacidad" en Proton. */
    private fun encabezado(contenedor: LinearLayout, texto: String) {
        val vista = TextView(this)
        vista.text = texto
        vista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        vista.textSize = 18f
        // El "bold" de Proton es W500, no W700 (PassTypography.kt:88-97).
        vista.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
        vista.setPadding(dp(4), dp(18), dp(4), dp(10))
        contenedor.addView(vista)
    }

    /** La raya entre filas, que empieza donde empieza el texto. */
    private fun separador(caja: LinearLayout) {
        if (caja.childCount == 0) return
        val cajaRaya = LinearLayout(this)
        cajaRaya.setPadding(dp(16), 0, 0, 0)
        val raya = View(this)
        raya.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_border))
        raya.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
        )
        cajaRaya.addView(raya)
        caja.addView(cajaRaya)
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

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
        hojaOpciones("Cerrar la bóveda sola", etiquetas, actual) { cual ->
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
        // Como Proton: la hoja no lleva titulo y pone primero el claro, despues
        // el oscuro y al final el del sistema, con la marca en el elegido.
        val valores = arrayOf(ClaveTema.CLARO, ClaveTema.OSCURO, ClaveTema.SISTEMA)
        val etiquetas = arrayOf("Modo claro", "Modo oscuro", "Del sistema")
        val actual = valores.indexOf(ClaveTema.actual(this)).coerceAtLeast(0)
        hojaOpciones(null, etiquetas, actual) { cual ->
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
        hojaOpciones("Bloquear con", etiquetas, actual) { cual ->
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
        // Como Proton: una hoja con el titulo centrado, la tarjeta del tiempo y
        // la frase que explica que hace. El tiempo se elige en otra hoja.
        val valores = intArrayOf(0, 15, 30, 60)
        val etiquetas = arrayOf("Nunca", "15 segundos", "30 segundos", "1 minuto")

        val hoja = hojaVacia("Portapapeles")
        val contenido = hoja.contenido
        abrirTarjeta(contenido)
        // El valor se guarda en una variable aparte porque la fila todavía no
        // existe cuando se arma su propia pulsación: nombrarla dentro de su
        // inicialización no compila.
        var filaValor: TextView? = null
        filaValor = selectorVivo(
            contenido,
            "Borrar portapapeles",
            nombrePortapapeles()
        ) {
            val actual = valores.indexOf(ClaveAjustes.segundosPortapapeles(this))
                .coerceAtLeast(0)
            hojaOpciones("Borrar portapapeles", etiquetas, actual) { cual ->
                ClaveAjustes.guardarPortapapeles(this, valores[cual])
                filaValor?.text = nombrePortapapeles()
                pintar()
            }
        }
        cerrarTarjeta()

        val nota = TextView(this)
        nota.text = "Lo que se copia se borra del portapapeles pasado ese tiempo, " +
            "para que no quede a la vista de otras aplicaciones."
        nota.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        nota.textSize = 13f
        nota.setPadding(dp(4), dp(8), dp(4), dp(8))
        contenido.addView(nota)
        hoja.dialogo.show()
    }

    /** Una hoja de las de Proton: fondo redondeado arriba y titulo centrado. */
    private class Hoja(val dialogo: android.app.Dialog, val contenido: LinearLayout)

    private fun hojaVacia(titulo: String?): Hoja {
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_hoja)
        // Proton (PassDimens.kt:33-37): 16 a los lados y 32 abajo.
        caja.setPadding(dp(16), dp(16), dp(16), dp(32))

        if (titulo != null) {
            val nombre = TextView(this)
            nombre.text = titulo
            nombre.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
            nombre.textSize = 20f
            nombre.setTypeface(nombre.typeface, android.graphics.Typeface.BOLD)
            nombre.gravity = Gravity.CENTER_HORIZONTAL
            nombre.setPadding(0, dp(4), 0, dp(14))
            caja.addView(nombre)
        }

        val dialogo = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        dialogo.setContentView(caja)
        dialogo.window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialogo.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogo.window?.setGravity(Gravity.BOTTOM)
        return Hoja(dialogo, caja)
    }

    /**
     * Una fila que abre una lista y se queda con el valor elegido: devuelve el
     * texto del valor para poder cambiarlo sin volver a pintar la hoja entera.
     */
    private fun selectorVivo(
        contenedor: LinearLayout,
        titulo: String,
        valor: String,
        alPulsar: () -> Unit
    ): TextView {
        val caja = tarjeta ?: run {
            abrirTarjeta(contenedor)
            val nueva = tarjeta!!
            cerrarTarjeta()
            nueva
        }
        separador(caja)
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(16), dp(14), dp(16), dp(14))
        fila.isClickable = true
        fila.setOnClickListener { alPulsar() }

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val etiqueta = TextView(this)
        etiqueta.text = titulo
        etiqueta.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        etiqueta.textSize = 14f
        columna.addView(etiqueta)

        val detalle = TextView(this)
        detalle.text = valor
        detalle.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        detalle.textSize = 17f
        columna.addView(detalle)
        fila.addView(columna)

        val flecha = TextView(this)
        flecha.text = "›"
        flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        flecha.textSize = 18f
        flecha.setPadding(dp(8), 0, 0, 0)
        fila.addView(flecha)

        caja.addView(fila)
        return detalle
    }

    /** La hoja de opciones de Proton: filas con la marca en la elegida. */
    private fun hojaOpciones(
        titulo: String?,
        opciones: Array<String>,
        actual: Int,
        alElegir: (Int) -> Unit
    ) {
        val hoja = hojaVacia(titulo)
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        hoja.contenido.addView(caja)

        opciones.forEachIndexed { indice, texto ->
            if (indice > 0) separador(caja)
            val fila = LinearLayout(this)
            fila.orientation = LinearLayout.HORIZONTAL
            fila.gravity = Gravity.CENTER_VERTICAL
            fila.setPadding(dp(16), dp(16), dp(16), dp(16))
            fila.isClickable = true

            val nombre = TextView(this)
            nombre.text = texto
            nombre.textSize = 17f
            nombre.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (indice == actual) R.color.clave_accent_soft else R.color.clave_text
                )
            )
            nombre.layoutParams =
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            fila.addView(nombre)

            if (indice == actual) {
                val marca = TextView(this)
                marca.text = "✓"
                marca.setTextColor(ContextCompat.getColor(this, R.color.clave_accent_soft))
                marca.textSize = 20f
                fila.addView(marca)
            }

            fila.setOnClickListener {
                hoja.dialogo.dismiss()
                alElegir(indice)
            }
            caja.addView(fila)
        }
        hoja.dialogo.show()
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
        contenedor: LinearLayout,
        titulo: String,
        valor: String,
        alPulsar: () -> Unit
    ) {
        // La tarjeta abierta manda; si no hay ninguna, se crea una para esta fila.
        val caja = tarjeta ?: run {
            abrirTarjeta(contenedor)
            val nueva = tarjeta!!
            cerrarTarjeta()
            nueva
        }
        separador(caja)

        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(16), dp(14), dp(16), dp(14))
        fila.isClickable = true
        fila.setOnClickListener { alPulsar() }

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        // Como Proton: el nombre en pequeño arriba y el valor debajo, que es lo
        // que dice en qué está puesto el ajuste.
        val etiqueta = TextView(this)
        etiqueta.text = titulo
        etiqueta.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        etiqueta.textSize = 14f
        columna.addView(etiqueta)

        val detalle = TextView(this)
        detalle.text = valor
        detalle.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        detalle.textSize = 17f
        columna.addView(detalle)
        fila.addView(columna)

        val flecha = TextView(this)
        flecha.text = "›"
        flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        flecha.textSize = 18f
        flecha.setPadding(dp(8), 0, 0, 0)
        fila.addView(flecha)

        caja.addView(fila)
    }

    private fun interruptor(
        contenedor: LinearLayout,
        titulo: String,
        encendido: Boolean,
        explicacion: String = "",
        alCambiar: (Boolean) -> Unit
    ) {
        // Como Proton: cada interruptor en su tarjeta y, debajo de la tarjeta,
        // la frase que dice qué cambia al encenderlo.
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = if (explicacion.isEmpty()) dp(10) else dp(6)
        caja.layoutParams = parametros

        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(16), dp(16), dp(12), dp(16))

        val etiqueta = TextView(this)
        etiqueta.text = titulo
        etiqueta.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        etiqueta.textSize = 17f
        etiqueta.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        fila.addView(etiqueta)

        val control = Switch(this)
        control.isChecked = encendido
        control.contentDescription = titulo
        control.setOnCheckedChangeListener { _, valor -> alCambiar(valor) }
        fila.addView(control)
        caja.addView(fila)
        contenedor.addView(caja)

        if (explicacion.isNotEmpty()) {
            val nota = TextView(this)
            nota.text = explicacion
            nota.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            nota.textSize = 13f
            nota.setPadding(dp(4), dp(2), dp(4), dp(16))
            contenedor.addView(nota)
        }
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, ClaveAjustesActivity::class.java)
    }
}
