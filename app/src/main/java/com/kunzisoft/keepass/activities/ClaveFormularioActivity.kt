/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 *
 * This file is part of KeePassDX.
 *
 *  KeePassDX is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  KeePassDX is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with KeePassDX.  If not, see <http://www.gnu.org/licenses/>.
 *
 */
package com.kunzisoft.keepass.activities

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.legacy.DatabaseActivity
import com.kunzisoft.keepass.app.ClaveAdjuntos
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveDosPasos
import com.kunzisoft.keepass.app.ClaveGenerador
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.app.ClaveIconos
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.element.Entry
import com.kunzisoft.keepass.database.element.Field
import com.kunzisoft.keepass.database.element.Group
import com.kunzisoft.keepass.database.element.icon.IconImage
import com.kunzisoft.keepass.database.element.icon.IconImageCustom
import com.kunzisoft.keepass.database.element.node.NodeId
import com.kunzisoft.keepass.database.element.security.ProtectedString
import com.kunzisoft.keepass.otp.OtpEntryFields
import com.kunzisoft.keepass.services.DatabaseTaskNotificationService
import com.kunzisoft.keepass.tasks.ActionRunnable
import com.kunzisoft.keepass.tasks.BinaryDatabaseManager

/**
 * Formulario de un elemento nuevo o existente, con los campos de su tipo.
 *
 * Los campos de cada tipo salen de los formularios de Proton Pass
 * (CreateItemBottomSheetContents.kt:150-230): inicio de sesion con usuario,
 * contrasena y sitio; nota con su caja; contrasena sola; tarjeta con titular,
 * numero, caducidad y CVV; identidad con nombre, apellidos, telefono, correo y
 * direccion; alias con su aviso; y "mas" con usuario, contrasena, sitio y un
 * campo libre. Los que no son usuario/contrasena/sitio/nota se guardan como
 * campos propios de la entrada, protegidos si son secreto.
 */
class ClaveFormularioActivity : DatabaseActivity() {

    private data class Campo(
        val clave: String,
        val etiqueta: String,
        val tipo: Int,
        val protegido: Boolean = false,
        val pista: String = "",
        /** La seccion que lo agrupa, si va dentro de una que se abre y se cierra. */
        val seccion: String = "",
        /** La tarjeta en la que va: los campos de la misma clave van juntos. */
        val tarjeta: String = "",
        /** Si trae opciones, la fila es una lista que se elige, no un texto. */
        val opciones: List<String> = emptyList()
    )

    private val vistas = LinkedHashMap<String, EditText>()

    /** El "Está por crear" del alias, que cambia cuando viene de SimpleLogin. */
    private var estadoAlias: TextView? = null
    private lateinit var contenedor: LinearLayout
    private var tipo: String = TIPO_LOGIN
    private var nodeId: NodeId<*>? = null

    /** Boveda donde se guarda lo nuevo: la que este elegida en la lista. */
    private var grupoId: NodeId<*>? = null
    private var cargado = false

    /** Lo que habia escrito al abrir: sirve para saber si hay cambios que perder. */
    private var huellaInicial = ""

    /** Hay un guardado en marcha: no se puede pulsar dos veces ni cerrar sin esperar. */
    private var guardando = false

    /** Icono propio elegido aqui: gana sobre el icono del sitio y queda guardado. */
    private var iconoUri: Uri? = null

    /** El recorte circular ya hecho, a 192 px: es lo que se guarda como icono. */
    private var iconoBytes: ByteArray? = null
    private var iconoQuitado = false
    private var iconoActual: Bitmap? = null
    private var iconoVista: ImageView? = null

    /** La entrada que se esta editando, para devolverla pintada a la ficha. */
    private var entradaActual: Entry? = null

    /** Archivos que se adjuntan al guardar: nombre, bytes y tipo. */
    private val adjuntosNuevos = mutableListOf<Triple<String, ByteArray, String>>()

    /** Los que ya tiene la entrada, para enseñarlos y poder abrirlos. */
    private val adjuntosActuales = mutableListOf<String>()

    /** Donde se pintan los adjuntos, para refrescar solo esa parte. */
    private var adjuntosContenedor: LinearLayout? = null

    private val elegirAdjunto =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) anadirAdjunto(uri)
        }

    /**
     * La imagen se elige del gestor de archivos, no del selector de fotos: asi
     * se ve el nombre del archivo y no hay que adivinar cual es la miniatura.
     */
    private val elegirImagen =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                // La imagen no se estira a un cuadrado: se abre el recorte circular
                // para acomodarla, y lo que se guarda es lo que se ve en el circulo.
                try {
                    recortarImagen.launch(ClaveRecorteActivity.intent(this, uri))
                } catch (e: Exception) {
                    android.util.Log.e("ClaveFormulario", "No se pudo abrir el recorte", e)
                    iconoUri = uri
                    iconoQuitado = false
                    iconoActual = leerImagen(uri)
                    pintarIconoVista()
                }
            }
        }

    private val recortarImagen =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            val bytes = if (resultado.resultCode == android.app.Activity.RESULT_OK) {
                @Suppress("DEPRECATION")
                resultado.data?.getByteArrayExtra(ClaveRecorteActivity.EXTRA_BYTES)
            } else {
                null
            }
            if (bytes != null && bytes.isNotEmpty()) {
                iconoBytes = bytes
                iconoUri = null
                iconoQuitado = false
                iconoActual = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                pintarIconoVista()
            }
        }

    // El alias deja de escribirse a mano: esta pantalla trae la lista de
    // SimpleLogin y devuelve el que se elija o el que se cree.
    private val elegirAlias =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            if (resultado.resultCode != android.app.Activity.RESULT_OK) return@registerForActivityResult
            val correo = resultado.data?.getStringExtra(ClaveAliasActivity.EXTRA_ALIAS).orEmpty()
            if (correo.isBlank()) return@registerForActivityResult
            vistas["alias"]?.setText(correo)
            estadoAlias?.text = "De SimpleLogin"
        }

    override val mostrarProgreso: Boolean = false
    override fun applyCustomStyle(): Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_formulario)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))

        tipo = intent.getStringExtra(EXTRA_TIPO) ?: TIPO_LOGIN
        @Suppress("DEPRECATION")
        nodeId = intent.getParcelableExtra(EXTRA_NODE) as? NodeId<*>
        @Suppress("DEPRECATION")
        grupoId = intent.getParcelableExtra(EXTRA_GRUPO) as? NodeId<*>

        contenedor = findViewById(R.id.form_campos)
        findViewById<TextView>(R.id.form_titulo).text = tituloDe(tipo)
        findViewById<View>(R.id.form_volver).setOnClickListener { finish() }
        findViewById<View>(R.id.form_guardar).setOnClickListener { guardar() }
        // La barra de arriba, como Proton: cerrar, la boveda donde entra y el
        // boton que lo crea. El boton dice "Guardar" cuando se edita algo que
        // ya existe, porque entonces no se crea nada.
        findViewById<TextView>(R.id.form_guardar).text =
            if (nodeId == null) "Crear" else "Guardar"
        findViewById<View>(R.id.form_boveda).setOnClickListener { elegirBoveda() }
        pintarCampos()

        // Un QR con la dirección de un sitio: el formulario ya viene con el
        // nombre y la dirección puestos, para no escribirlos a mano.
        intent.getStringExtra(EXTRA_TITULO)?.takeIf { it.isNotEmpty() }?.let { puesto ->
            vistas["titulo"]?.setText(puesto)
        }
        intent.getStringExtra(EXTRA_SITIO)?.takeIf { it.isNotEmpty() }?.let { puesto ->
            vistas["sitio"]?.setText(puesto)
        }
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        if (actionTask != DatabaseTaskNotificationService.ACTION_DATABASE_SAVE) return
        guardando = false
        if (result.isSuccess) {
            android.widget.Toast.makeText(this, "Guardado", android.widget.Toast.LENGTH_SHORT).show()
            finish()
        } else {
            android.widget.Toast.makeText(
                this,
                "No se pudo guardar. La bóveda sigue como estaba.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        if (cargado) return
        cargado = true
        pintarBoveda()
        val id = nodeId ?: return
        val entrada = buscar(database.rootGroup, id) ?: return
        rellenar(entrada, database)
    }

    private fun tituloDe(tipo: String): String = when (tipo) {
        TIPO_NOTA -> "Nota"
        TIPO_PASSWORD -> "Contraseña"
        TIPO_TARJETA -> "Tarjeta"
        TIPO_IDENTIDAD -> "Identidad"
        TIPO_ALIAS -> "Alias"
        TIPO_MAS -> "Más"
        TIPO_SSH -> "Clave SSH"
        TIPO_WIFI -> "Red WiFi"
        else -> "Inicio de sesión"
    }

    /** Los campos del tipo, más las etiquetas, que van en todas las pantallas. */
    private fun camposConEtiquetas(tipo: String): List<Campo> =
        camposDe(tipo) + Campo(
            "etiquetas", "Etiquetas", TEXTO,
            pista = "casa, trabajo (separadas por comas)"
        )

    private fun camposDe(tipo: String): List<Campo> = when (tipo) {
        TIPO_NOTA -> listOf(
            Campo("titulo", "Nombre", TEXTO, pista = "Nota del banco"),
            Campo("nota", "Cuerpo de la nota", MULTILINEA, pista = "Escribe aquí")
        )
        TIPO_PASSWORD -> listOf(
            Campo("titulo", "Nombre", TEXTO, pista = "WiFi del trabajo"),
            Campo("contrasena", "Contraseña", CONTRASENA, protegido = true),
            Campo("nota", "Nota", MULTILINEA)
        )
        // Los nombres de Proton (CreateCardScreen.kt): los cinco campos de la
        // tarjeta en una sola tarjeta, y la nota en la suya.
        TIPO_TARJETA -> listOf(
            Campo("titulo", "Nombre", TEXTO),
            Campo("titular", "Titular de la tarjeta", TEXTO),
            Campo("numero", "Número de tarjeta", NUMERO, protegido = true),
            Campo("caducidad", "Fecha de expiración", NUMERO),
            Campo("cvv", "Código de seguridad", NUMERO, protegido = true),
            Campo("pin", "Código PIN", NUMERO, protegido = true),
            Campo("nota", "Nota", MULTILINEA)
        )
        // Como Proton: secciones que se abren y se cierran.
        // Las secciones y los nombres de Proton (CreateIdentityScreen.kt): en
        // lo personal van el nombre, el correo y el telefono; la direccion va
        // aparte y el trabajo aparte.
        TIPO_IDENTIDAD -> listOf(
            Campo("titulo", "Nombre", TEXTO),
            Campo("nombre", "Nombre completo", TEXTO, seccion = "Detalles personales"),
            Campo("correo", "Correo electrónico", TEXTO, seccion = "Detalles personales"),
            Campo("telefono", "Número de teléfono", NUMERO, seccion = "Detalles personales"),
            Campo("apellidos", "Apellidos", TEXTO, seccion = "Detalles personales"),
            Campo("nacimiento", "Fecha de nacimiento", TEXTO, seccion = "Detalles personales"),
            Campo("documento", "Documento", TEXTO, seccion = "Detalles personales"),
            Campo("direccion", "Dirección", MULTILINEA, seccion = "Detalles de dirección"),
            Campo("ciudad", "Ciudad", TEXTO, seccion = "Detalles de dirección"),
            Campo("pais", "País o región", TEXTO, seccion = "Detalles de dirección"),
            Campo("empresa", "Organización", TEXTO, seccion = "Detalles de trabajo"),
            Campo("cargo", "Cargo", TEXTO, seccion = "Detalles de trabajo"),
            Campo("nota", "Nota", MULTILINEA)
        )
        TIPO_ALIAS -> listOf(
            Campo("titulo", "Nombre", TEXTO, pista = "Alias de compras"),
            Campo("alias", "Alias de correo", TEXTO, pista = "nombre@dominio"),
            Campo("nota", "Nota", MULTILINEA)
        )
        // El orden y los nombres de Proton (CreateSshKeyScreen.kt): la clave,
        // luego el usuario y luego el anfitrion, cada uno en su tarjeta.
        TIPO_SSH -> listOf(
            Campo("titulo", "Nombre", TEXTO),
            Campo("contrasena", "Clave privada o contraseña", CONTRASENA, protegido = true, tarjeta = "clave"),
            Campo("usuario", "Nombre de usuario", TEXTO, tarjeta = "usuario"),
            Campo("host", "Anfitrión", TEXTO, tarjeta = "anfitrion"),
            Campo("puerto", "Puerto", NUMERO, tarjeta = "anfitrion"),
            Campo("nota", "Nota", MULTILINEA)
        )
        // Como Proton (CreateWifiScreen.kt): el nombre de la red, la contrasena
        // y el tipo de seguridad, que alli es una lista y no un texto.
        TIPO_WIFI -> listOf(
            Campo("titulo", "Nombre", TEXTO),
            Campo("ssid", "Nombre (SSID)", TEXTO),
            Campo("contrasena", "Contraseña", CONTRASENA, protegido = true),
            Campo(
                "seguridad", "Tipo de seguridad", TEXTO,
                opciones = listOf("Sin especificar", "WPA2", "WPA3", "WEP", "Abierta")
            ),
            Campo("nota", "Nota", MULTILINEA)
        )
        // El elemento libre: en Proton empieza vacio y se le van agregando
        // campos. Aqui hay un par de campos propios, que van primero, y debajo
        // los de siempre para que la entrada siga sirviendo de login.
        TIPO_MAS -> listOf(
            Campo("titulo", "Nombre", TEXTO),
            Campo("extra_nombre", "Nombre del campo", TEXTO, tarjeta = "propio"),
            Campo("extra_valor", "Valor del campo", TEXTO, protegido = true, tarjeta = "propio"),
            Campo("usuario", "Nombre de usuario", TEXTO, tarjeta = "usuario"),
            Campo("contrasena", "Contraseña", CONTRASENA, protegido = true, tarjeta = "usuario"),
            Campo("sitio", "Sitio web", TEXTO, tarjeta = "sitio"),
            Campo("nota", "Nota", MULTILINEA)
        )
        // El orden de Proton (CreateLoginScreen.kt): usuario, contraseña y la
        // clave de dos pasos en la misma tarjeta; después el sitio, la nota y
        // las etiquetas, cada uno en la suya.
        else -> listOf(
            Campo("titulo", "Nombre", TEXTO),
            Campo("usuario", "Nombre de usuario", TEXTO, tarjeta = "credenciales"),
            Campo("contrasena", "Contraseña", CONTRASENA, protegido = true, tarjeta = "credenciales"),
            Campo("dos_pasos", "Clave secreta 2FA (TOTP)", TEXTO, tarjeta = "credenciales"),
            Campo("sitio", "Sitio web", TEXTO, tarjeta = "sitio"),
            Campo("nota", "Nota", MULTILINEA, tarjeta = "nota")
        )
    }

    private fun pintarCampos() {
        contenedor.removeAllViews()
        pintarIcono(contenedor)
        // Como Proton: el nombre va en su propia tarjeta arriba, con la
        // etiqueta pequeña y la letra grande, y los campos van después en
        // tarjetas de filas, sin repetir el nombre del campo encima.
        pintarTarjetaTitulo(contenedor)
        if (tipo == TIPO_ALIAS) pintarTarjetaAlias(contenedor)

        // Los campos van por secciones: las de identidad se abren y se cierran,
        // como las de Proton; el resto va corrido.
        var seccionActual = ""
        var destino = contenedor
        var tarjeta: LinearLayout? = null
        var claveTarjeta: String? = null
        camposConEtiquetas(tipo).forEach { campo ->
            // El nombre ya está en la tarjeta de arriba, y el alias en la suya.
            if (campo.clave == "titulo" || campo.clave == "alias") return@forEach
            if (campo.seccion != seccionActual) {
                seccionActual = campo.seccion
                tarjeta = null
                claveTarjeta = null
                if (seccionActual.isEmpty()) {
                    destino = contenedor
                } else {
                    // Proton deja cerradas las de contacto y trabajo.
                    val abierta = seccionActual != "Detalles de contacto" &&
                        seccionActual != "Detalles de trabajo"
                    val (cabecera, caja) = cabeceraDeSeccion(seccionActual, abierta)
                    contenedor.addView(cabecera)
                    contenedor.addView(caja)
                    destino = caja
                }
            }
            // Cada grupo de campos en su tarjeta: las credenciales juntas, y el
            // sitio, la nota y las etiquetas cada uno en la suya.
            val aparte = if (campo.clave == "nota" || campo.clave == "etiquetas") {
                campo.clave
            } else {
                ""
            }
            val clave = campo.seccion + "|" + campo.tarjeta + "|" + aparte
            if (tarjeta == null || clave != claveTarjeta) {
                tarjeta = nuevaTarjeta(destino)
                claveTarjeta = clave
            }
            if (seccionActual.isNotEmpty()) {
                clavesPorSeccion.getOrPut(seccionActual) { mutableListOf() }.add(campo.clave)
            }
            pintarFila(tarjeta!!, campo)
        }
        pintarAdjuntos(contenedor)
        val hueco = View(this)
        hueco.layoutParams = LinearLayout.LayoutParams(1, 120)
        contenedor.addView(hueco)
        huellaInicial = huella()
    }

    /**
     * Las dos tarjetas del alias, como las de Proton: arriba el alias que se
     * está por crear y debajo el correo al que se reenvía. Nuestra app no tiene
     * servicio de alias, así que el alias se escribe a mano; el reenvío es el
     * que ya usa la app.
     */
    private fun pintarTarjetaAlias(padre: LinearLayout) {
        val tarjeta = nuevaTarjeta(padre)
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = android.view.Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(64)
        fila.setPadding(dp(18), dp(8), dp(18), dp(8))

        val glifo = ImageView(this)
        glifo.layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
        glifo.setImageResource(R.drawable.ic_tipo_alias)
        glifo.setColorFilter(ContextCompat.getColor(this, R.color.clave_tipo_alias_icono))
        glifo.contentDescription = null
        fila.addView(glifo)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        columna.setPadding(dp(16), 0, 0, 0)

        val estado = TextView(this)
        estado.text = "Está por crear"
        estado.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        estado.textSize = 13f
        columna.addView(estado)
        estadoAlias = estado

        val entrada = EditText(this)
        entrada.hint = "Alias de correo"
        entrada.contentDescription = "Alias de correo"
        entrada.setTextColor(ContextCompat.getColor(this, R.color.clave_tipo_alias_texto))
        entrada.setHintTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        entrada.textSize = 16f
        entrada.setBackgroundResource(0)
        entrada.setPadding(0, dp(2), 0, dp(2))
        entrada.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        entrada.inputType = InputType.TYPE_CLASS_TEXT
        entrada.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        columna.addView(entrada)
        fila.addView(columna)
        tarjeta.addView(fila)
        vistas["alias"] = entrada
        // Tocar la fila (fuera del campo, que es para escribir) abre la lista de
        // SimpleLogin para elegir o crear el alias. Sin botones nuevos.
        fila.isClickable = true
        fila.setOnClickListener {
            elegirAlias.launch(ClaveAliasActivity.intent(this, true))
        }

        // El reenvío, en su tarjeta y con su nombre encima, como Proton.
        val reenvio = nuevaTarjeta(padre)
        reenvio.setPadding(dp(18), dp(14), dp(18), dp(14))
        val etiquetaReenvio = TextView(this)
        etiquetaReenvio.text = "Reenviar a"
        etiquetaReenvio.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        etiquetaReenvio.textSize = 13f
        reenvio.addView(etiquetaReenvio)

        val direccion = TextView(this)
        direccion.text = "registro@miemmanuel.com"
        direccion.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        direccion.textSize = 16f
        direccion.setPadding(0, dp(2), 0, 0)
        reenvio.addView(direccion)
    }

    /** Una tarjeta de la hoja: el fondo de Proton y aire abajo. */
    private fun nuevaTarjeta(padre: LinearLayout): LinearLayout {
        val tarjeta = LinearLayout(this)
        tarjeta.orientation = LinearLayout.VERTICAL
        tarjeta.setBackgroundResource(R.drawable.bg_field_clave)
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(12)
        tarjeta.layoutParams = parametros
        padre.addView(tarjeta)
        return tarjeta
    }

    /**
     * La tarjeta del nombre, como la de Proton: "Título" pequeño y debajo el
     * nombre en letra grande, con "Sin título" mientras no se escriba nada.
     */
    private fun pintarTarjetaTitulo(padre: LinearLayout) {
        val tarjeta = nuevaTarjeta(padre)
        tarjeta.setPadding(dp(18), dp(12), dp(18), dp(10))

        val etiqueta = TextView(this)
        etiqueta.text = "Título"
        etiqueta.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        etiqueta.textSize = 13f
        etiqueta.letterSpacing = 0.01f
        tarjeta.addView(etiqueta)

        val entrada = EditText(this)
        entrada.hint = "Sin título"
        entrada.contentDescription = "Título"
        entrada.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        entrada.setHintTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        entrada.textSize = 24f
        entrada.setTypeface(entrada.typeface, android.graphics.Typeface.BOLD)
        entrada.setBackgroundResource(0)
        entrada.setPadding(0, dp(2), 0, dp(2))
        entrada.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        entrada.inputType = InputType.TYPE_CLASS_TEXT
        entrada.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        tarjeta.addView(entrada)
        vistas["titulo"] = entrada
    }

    /**
     * Una seccion que se abre y se cierra. Devuelve la cabecera (con la flecha)
     * y la caja donde entran sus campos, que empieza abierta.
     */
    /** Las secciones pintadas, para poder abrirlas cuando tienen datos. */
    private val secciones = LinkedHashMap<String, Pair<LinearLayout, TextView>>()

    /** Que campos van en cada seccion, para saber si tiene algo dentro. */
    private val clavesPorSeccion = LinkedHashMap<String, MutableList<String>>()

    private fun cabeceraDeSeccion(
        nombre: String,
        abierta: Boolean = true
    ): Pair<LinearLayout, LinearLayout> {
        val cabecera = LinearLayout(this)
        cabecera.orientation = LinearLayout.HORIZONTAL
        cabecera.gravity = android.view.Gravity.CENTER_VERTICAL
        cabecera.setPadding(dp(4), dp(20), dp(4), dp(6))
        cabecera.isClickable = true

        // Como Proton: la flecha va delante del nombre, no detras.
        val flecha = TextView(this)
        flecha.text = "⌃"
        flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        flecha.textSize = 15f
        flecha.setPadding(0, 0, dp(10), 0)
        cabecera.addView(flecha)

        val titulo = TextView(this)
        titulo.text = nombre
        titulo.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        titulo.textSize = 16f
        titulo.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        cabecera.addView(titulo)

        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(12)
        caja.layoutParams = parametros
        // Como Proton: las de contacto y trabajo empiezan cerradas, las demas
        // abiertas. Si al editar tienen algo dentro, se abren solas.
        caja.visibility = if (abierta) View.VISIBLE else View.GONE
        flecha.text = if (abierta) "⌃" else "⌄"
        cabecera.setOnClickListener {
            val visible = caja.visibility == View.VISIBLE
            caja.visibility = if (visible) View.GONE else View.VISIBLE
            flecha.text = if (visible) "⌄" else "⌃"
        }
        secciones[nombre] = Pair(caja, flecha)
        return Pair(cabecera, caja)
    }

    /** Los campos de contraseña, para volver a taparlos al salir de la pantalla. */
    private val camposOcultos = mutableListOf<EditText>()

    override fun onPause() {
        super.onPause()
        // Al salir, todo tapado otra vez.
        for (campo in camposOcultos) {
            campo.inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
    }

    /**
     * Una fila de la tarjeta, como las de Proton: el icono del campo, el texto
     * que dice qué es mientras está vacío y, si ya tiene algo escrito, el
     * nombre del campo en pequeño encima para no perder de vista qué es.
     */
    private fun pintarFila(padre: LinearLayout, campo: Campo) {
        // La raya entre filas, que empieza donde empieza el texto.
        if (padre.childCount > 0) {
            // Proton: la raya va de lado a lado de la tarjeta, sin sangrar
            // (PassDivider.kt:29) y del color del borde.
            val raya = View(this)
            raya.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_border))
            raya.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
            )
            padre.addView(raya)
        }

        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = android.view.Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(56)
        fila.setPadding(dp(18), 0, dp(8), 0)

        val glifo = ImageView(this)
        val lado = dp(22)
        glifo.layoutParams = LinearLayout.LayoutParams(lado, lado)
        glifo.setImageResource(iconoDeCampo(campo.clave))
        glifo.setColorFilter(ContextCompat.getColor(this, R.color.clave_text2))
        glifo.contentDescription = null
        fila.addView(glifo)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        columna.setPadding(dp(16), dp(8), 0, dp(8))

        val nombre = TextView(this)
        nombre.text = campo.etiqueta
        nombre.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        nombre.textSize = 12f
        nombre.visibility = View.GONE
        columna.addView(nombre)

        val entrada = EditText(this)
        entrada.hint = campo.etiqueta
        // Nombre accesible: es lo que leen el lector de pantalla y las pruebas.
        // El de las etiquetas lleva apellido para que no se confunda con la
        // etiqueta de arriba (que dice lo mismo).
        entrada.contentDescription =
            if (campo.clave == "etiquetas") "Etiquetas de la entrada" else campo.etiqueta
        entrada.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        entrada.setHintTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        entrada.textSize = 16f
        entrada.setBackgroundResource(0)
        entrada.setPadding(0, 0, 0, 0)
        entrada.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        columna.addView(entrada)
        fila.addView(columna)

        // El nombre del campo aparece solo cuando ya hay algo escrito: vacío,
        // el texto de dentro ya dice qué es.
        fun refrescarNombre() {
            nombre.visibility = if (entrada.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        refrescarNombre()
        entrada.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = refrescarNombre()
        })

        // Las filas con opciones (el tipo de seguridad del WiFi) no se
        // escriben: se tocan y se elige, como la lista de Proton.
        if (campo.opciones.isNotEmpty()) {
            entrada.isFocusable = false
            entrada.isClickable = true
            entrada.setOnClickListener {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(
                    this, R.style.ClaveDialog
                )
                    .setTitle(campo.etiqueta)
                    .setItems(campo.opciones.toTypedArray()) { _, cual ->
                        entrada.setText(campo.opciones[cual])
                    }
                    .show()
            }
            val flecha = TextView(this)
            flecha.text = "⌄"
            flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            flecha.textSize = 16f
            flecha.setPadding(dp(8), 0, dp(8), 0)
            fila.addView(flecha)
        }
        // La contraseña se puede generar aquí mismo.
        if (campo.clave == "contrasena") {
            val generar = TextView(this)
            generar.text = "Generar"
            generar.setTextColor(ContextCompat.getColor(this, R.color.clave_accent_soft))
            generar.textSize = 13f
            generar.setPadding(dp(8), dp(8), dp(8), dp(8))
            generar.setOnClickListener {
                ClaveGenerador.mostrar(this) { nueva -> entrada.setText(nueva) }
            }
            fila.addView(generar)
        }
        // El mismo ojo que ya tiene la pantalla de ver la entrada: se puede mirar
        // lo que se escribe, también al crear. Vuelve a ocultarse al salir de la
        // pantalla, para que no se quede a la vista por descuido.
        if (campo.tipo == CONTRASENA) {
            val ojo = ImageView(this)
            ojo.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            ojo.setImageResource(R.drawable.ic_visibility_white_24dp)
            ojo.setColorFilter(ContextCompat.getColor(this, R.color.clave_accent_soft))
            ojo.contentDescription = "Mostrar u ocultar"
            ojo.setPadding(dp(9), dp(9), dp(9), dp(9))
            ojo.alpha = 0.5f
            // Se lleva la cuenta aquí y no se adivina mirando el tipo del campo:
            // el tipo de "contraseña visible" también lleva el bit de contraseña
            // y la cuenta salía mal.
            var revelado = false
            ojo.setOnClickListener {
                revelado = !revelado
                entrada.inputType = if (revelado) {
                    android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                // El cursor se queda al final al cambiar el tipo.
                entrada.setSelection(entrada.text.length)
                ojo.alpha = if (revelado) 1f else 0.5f
                camposOcultos.add(entrada)
            }
            fila.addView(ojo)
        }
        entrada.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        when (campo.tipo) {
            CONTRASENA -> entrada.inputType =
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            MULTILINEA -> {
                entrada.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                entrada.minLines = 3
                entrada.gravity = android.view.Gravity.TOP
            }
            NUMERO -> entrada.inputType = InputType.TYPE_CLASS_NUMBER
            else -> entrada.inputType = InputType.TYPE_CLASS_TEXT
        }
        padre.addView(fila)
        vistas[campo.clave] = entrada
    }

    /** El icono que lleva cada campo, del juego que ya usa la app. */
    private fun iconoDeCampo(clave: String): Int = when (clave) {
        "usuario" -> R.drawable.ic_person_white_24dp
        "contrasena" -> R.drawable.ic_key_white_24dp
        "sitio" -> R.drawable.ic_web_white_24dp
        "nota" -> R.drawable.ic_tipo_nota
        "dos_pasos" -> R.drawable.ic_shield_white_24dp
        "numero", "caducidad" -> R.drawable.ic_tipo_tarjeta
        "titular" -> R.drawable.ic_person_white_24dp
        "cvv" -> R.drawable.ic_shield_white_24dp
        "pin" -> R.drawable.ic_nav_grid
        "nombre", "apellidos", "nacimiento", "documento" -> R.drawable.ic_person_white_24dp
        "direccion", "ciudad", "pais" -> R.drawable.ic_web_white_24dp
        "empresa", "cargo" -> R.drawable.ic_tipo_mas
        "ssid", "seguridad" -> R.drawable.ic_tipo_wifi
        "host", "puerto" -> R.drawable.ic_tipo_ssh
        "alias" -> R.drawable.ic_tipo_alias
        "correo" -> R.drawable.ic_web_white_24dp
        "telefono" -> R.drawable.ic_person_white_24dp
        "titulo" -> R.drawable.ic_tipo_login
        else -> R.drawable.ic_tipo_mas
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    private fun rellenar(entrada: Entry, database: ContextualDatabase) {
        entradaActual = entrada
        vistas["titulo"]?.setText(entrada.title)
        vistas["usuario"]?.setText(entrada.username)
        vistas["etiquetas"]?.setText(etiquetasDelUsuario(entrada).joinToString(", "))
        vistas["contrasena"]?.setText(String(entrada.password))
        vistas["sitio"]?.setText(entrada.url)
        vistas["nota"]?.setText(entrada.notes)
        try {
            entrada.getExtraFields().forEach { campo ->
                vistas[campo.name]?.setText(campo.protectedValue.toString())
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveFormulario", "No se pudieron leer los campos", e)
        }
        rellenarDosPasos(entrada)
        adjuntosActuales.clear()
        try {
            entrada.getAttachments(database.attachmentPool).forEach { adjunto ->
                adjuntosActuales.add(adjunto.name)
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveAdjuntos", "No se pudieron leer los adjuntos", e)
        }
        pintarListaAdjuntos()
        if (iconoUri == null && !iconoQuitado) {
            iconoActual = iconoDeLaEntrada(database, entrada)
            pintarIconoVista()
        }
        abrirSeccionesConDatos()
        huellaInicial = huella()
    }

    /**
     * Si una seccion cerrada tiene algo dentro, se abre: cerrarla con datos
     * dentro seria esconder lo que la entrada ya trae.
     */
    private fun abrirSeccionesConDatos() {
        clavesPorSeccion.forEach { (nombre, claves) ->
            val conDatos = claves.any { clave ->
                !vistas[clave]?.text.isNullOrEmpty()
            }
            if (!conDatos) return@forEach
            val (caja, flecha) = secciones[nombre] ?: return@forEach
            caja.visibility = View.VISIBLE
            flecha.text = "⌃"
        }
    }

    /** Las etiquetas del usuario: las de la app ("clave:...") no se enseñan. */
    private fun etiquetasDelUsuario(entrada: Entry): List<String> = try {
        val todas = (0 until entrada.tags.size()).map { entrada.tags.get(it).name }
        todas.filter { it.isNotBlank() && !it.startsWith("clave:") }
    } catch (e: Exception) {
        emptyList()
    }

    /**
     * Guarda las etiquetas del usuario sin perder las de la app: las de la app
     * marcan el tipo y el anclado, y si se borraran se perderían los iconos.
     */
    private fun ponerEtiquetas(entrada: Entry, delUsuario: List<String>) {
        try {
            val todas = (0 until entrada.tags.size()).map { entrada.tags.get(it).name }
            val deLaApp = todas.filter { it.startsWith("clave:") }
            val nuevas = com.kunzisoft.keepass.database.element.Tags()
            (deLaApp + delUsuario).distinct().forEach { nuevas.put(it) }
            entrada.tags = nuevas
        } catch (e: Exception) {
            android.util.Log.e("ClaveFormulario", "No se pudieron guardar las etiquetas", e)
        }
    }

    /** El 2FA que ya tuviera la entrada, venga como enlace o como semilla vieja. */
    private fun rellenarDosPasos(entrada: Entry) {
        val vista = vistas["dos_pasos"] ?: return
        var actual = ""
        try {
            actual = entrada.getExtraFields()
                .firstOrNull { it.name == ClaveDosPasos.CAMPO }
                ?.protectedValue?.toString().orEmpty()
            if (actual.isEmpty()) {
                actual = entrada.getExtraFields()
                    .firstOrNull { it.name == "TOTP Seed" }
                    ?.protectedValue?.toString().orEmpty()
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveFormulario", "No se pudo leer el 2FA", e)
        }
        if (actual.isNotEmpty()) vista.setText(actual)
    }

    private fun guardar() {
        if (guardando) return
        val database = mDatabase
        if (database == null) {
            // Sin boveda abierta no se guarda nada: mejor decirlo que dejarlo pasar.
            android.widget.Toast.makeText(
                this,
                "La bóveda todavía no está abierta. Espera un momento y vuelve a darle a Guardar.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        val titulo = vistas["titulo"]?.text?.toString()?.trim().orEmpty()
        if (titulo.isEmpty()) {
            vistas["titulo"]?.error = "Ponle un nombre"
            return
        }
        try {
            val id = nodeId
            val existente = if (id != null) buscar(database.rootGroup, id) else null
            val entrada = existente ?: database.createEntry() ?: return
            entrada.title = titulo
            vistas["usuario"]?.let { entrada.username = it.text.toString() }
            vistas["contrasena"]?.let { entrada.password = it.text.toString().toCharArray() }
            vistas["sitio"]?.let { entrada.url = it.text.toString() }
            vistas["nota"]?.let { entrada.notes = it.text.toString() }
            // Las etiquetas del usuario van al campo de etiquetas de siempre, y
            // las que usa la app ("clave:...") se quedan como estaban.
            val delUsuario = vistas["etiquetas"]?.text?.toString().orEmpty()
                .split(',').map { it.trim() }.filter { it.isNotEmpty() }
            ponerEtiquetas(entrada, delUsuario)

            camposConEtiquetas(tipo)
                .filter { it.clave !in ESTANDAR }
                .forEach { campo ->
                    val valor = vistas[campo.clave]?.text?.toString().orEmpty()
                    if (valor.isNotEmpty()) {
                        entrada.putExtraField(
                            Field(campo.etiqueta, ProtectedString(campo.protegido, valor))
                        )
                    } else {
                        // Vaciado a proposito: el campo viejo se va, no se queda con el valor de antes.
                        entrada.entryKDBX?.removeField(campo.etiqueta)
                    }
                }
            // El campo libre de "Mas": el nombre lo pone el usuario.
            val nombreLibre = vistas["extra_nombre"]?.text?.toString().orEmpty().trim()
            val valorLibre = vistas["extra_valor"]?.text?.toString().orEmpty()
            if (nombreLibre.isNotEmpty() && valorLibre.isNotEmpty()) {
                entrada.putExtraField(Field(nombreLibre, ProtectedString(true, valorLibre)))
            }

            // 2FA de verdad: se guarda como enlace en el campo que lee el motor.
            // Acepta el enlace otpauth:// completo y el secreto Base32 a mano.
            val dosPasos = vistas["dos_pasos"]?.text?.toString()?.trim().orEmpty()
            var otpGuardado = ""
            if (dosPasos.isNotEmpty()) {
                val campoOtp = ClaveDosPasos.campo(
                    dosPasos,
                    titulo,
                    vistas["usuario"]?.text?.toString().orEmpty()
                )
                if (campoOtp == null) {
                    vistas["dos_pasos"]?.error =
                        "Pon el secreto Base32 o el enlace otpauth:// completo"
                    return
                }
                entrada.putExtraField(campoOtp)
                ClaveDosPasos.CAMPOS_VIEJOS.forEach { viejo ->
                    entrada.entryKDBX?.removeField(viejo)
                }
                try {
                    entrada.tags.put(OtpEntryFields.OTP_TAG)
                } catch (e: Exception) {
                    android.util.Log.w("ClaveFormulario", "No se pudo marcar el 2FA", e)
                }
                otpGuardado = campoOtp.protectedValue.toString()
            } else {
                entrada.entryKDBX?.removeField(ClaveDosPasos.CAMPO)
            }

            // La imagen propia, si se eligio una: gana sobre el icono del sitio.
            aplicarIcono(database, entrada)
            // Los archivos que se adjuntaron en este formulario.
            aplicarAdjuntos(database, entrada)

            entrada.tags.put(ETIQUETA_TIPO + tipo)
            android.util.Log.i(
                "ClaveGuardado",
                "Antes de anadir: base id=${System.identityHashCode(database)} " +
                    "entradasEnRaiz=${database.rootGroup?.getChildEntries()?.size ?: -1}"
            )
            if (existente == null) {
                // Lo nuevo entra en la boveda elegida en el cajon; si no hay
                // ninguna, en la raiz.
                val destino = grupoDestino(database) ?: database.rootGroup
                destino?.let { boveda -> database.addEntryTo(entrada, boveda) }
            } else {
                database.updateEntry(entrada)
            }
            android.util.Log.i(
                "ClaveGuardado",
                "Despues de anadir: base id=${System.identityHashCode(database)} " +
                    "entradasEnRaiz=${database.rootGroup?.getChildEntries()?.size ?: -1} " +
                    "titulo=${entrada.title}"
            )
            // Se escribe en el archivo antes de cerrar la pantalla, y solo se
            // cierra si la escritura ha ido bien.
            guardando = true
            val contexto = applicationContext
            Thread {
                val escrito = ClaveGuardado.guardar(contexto, database)
                runOnUiThread {
                    guardando = false
                    if (escrito) {
                        // La ficha se repinta con esto: el "Editar" de arriba
                        // tiene que dejar los datos nuevos a la vista.
                        setResult(RESULT_OK, resultado(titulo, otpGuardado, entrada))
                        android.widget.Toast.makeText(
                            this, "Guardado", android.widget.Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    } else {
                        android.widget.Toast.makeText(
                            this,
                            "No se pudo guardar en el archivo. La bóveda sigue como estaba.",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }.start()
        } catch (e: Exception) {
            android.util.Log.e("ClaveFormulario", "No se pudo guardar", e)
            android.widget.Toast.makeText(this, "No se pudo guardar", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** La fila del icono: la imagen propia, o la inicial con color si no hay. */
    private fun pintarIcono(contenedor: LinearLayout) {
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = android.view.Gravity.CENTER_VERTICAL
        fila.setPadding(0, 10, 0, 10)

        val vista = ImageView(this)
        val lado = (56 * resources.displayMetrics.density).toInt()
        vista.layoutParams = LinearLayout.LayoutParams(lado, lado)
        vista.contentDescription = "Icono de la entrada"
        vista.scaleType = ImageView.ScaleType.FIT_CENTER
        vista.setBackgroundResource(R.drawable.bg_logo_box)
        fila.addView(vista)
        iconoVista = vista

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.setPadding(28, 0, 0, 0)

        val elegir = TextView(this)
        elegir.text = "Elegir imagen"
        elegir.contentDescription = "Elegir imagen"
        elegir.setTextColor(ContextCompat.getColor(this, R.color.clave_accent_soft))
        elegir.textSize = 15f
        elegir.setPadding(0, 14, 0, 14)
        elegir.setOnClickListener { pedirImagen() }
        columna.addView(elegir)

        val quitar = TextView(this)
        quitar.text = "Quitar imagen"
        quitar.contentDescription = "Quitar imagen"
        quitar.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        quitar.textSize = 13f
        quitar.setPadding(0, 4, 0, 14)
        quitar.setOnClickListener {
            iconoUri = null
            iconoBytes = null
            iconoQuitado = true
            iconoActual = null
            pintarIconoVista()
        }
        columna.addView(quitar)
        fila.addView(columna)

        contenedor.addView(fila)
        pintarIconoVista()
    }

    private fun pintarIconoVista() {
        val vista = iconoVista ?: return
        val mapa = iconoActual
        if (mapa != null) {
            // Redondo, igual que en la lista: lo que se ve aqui es lo que se vera alli.
            val lado = (56 * resources.displayMetrics.density).toInt()
            vista.setImageBitmap(
                ClaveIconos.iconoRedondo(
                    mapa, lado, android.graphics.Color.TRANSPARENT,
                    "form|" + lado + "|" + (iconoBytes?.contentHashCode()
                        ?: iconoUri?.toString()?.hashCode() ?: 0)
                )
            )
            return
        }
        if (iconoQuitado) {
            vista.setImageDrawable(null)
            return
        }
        val lado = (56 * resources.displayMetrics.density).toInt()
        val titulo = vistas["titulo"]?.text?.toString().orEmpty()
        val sitio = vistas["sitio"]?.text?.toString().orEmpty()
        vista.setImageBitmap(
            ClaveIconos.letraBitmap(titulo, lado, ClaveIconos.color(sitio.ifEmpty { titulo }))
        )
    }

    private fun pedirImagen() {
        try {
            elegirImagen.launch(arrayOf("image/*"))
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                this, "No hay app para elegir imagenes", android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** Lee la imagen elegida sin cargarla entera en memoria. */
    private fun leerImagen(uri: Uri): Bitmap? {
        return try {
            val medidas = BitmapFactory.Options()
            medidas.inJustDecodeBounds = true
            contentResolver.openInputStream(uri)?.use { flujo ->
                BitmapFactory.decodeStream(flujo, null, medidas)
            }
            var muestra = 1
            while (medidas.outWidth / muestra > 256 || medidas.outHeight / muestra > 256) {
                muestra *= 2
            }
            val finales = BitmapFactory.Options()
            finales.inSampleSize = muestra
            contentResolver.openInputStream(uri)?.use { flujo ->
                BitmapFactory.decodeStream(flujo, null, finales)
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveFormulario", "No se pudo leer la imagen", e)
            null
        }
    }

    /** El icono propio que ya tuviera la entrada, si tiene uno. */
    private fun iconoDeLaEntrada(database: ContextualDatabase, entrada: Entry): Bitmap? {
        return try {
            val propio = entrada.icon.custom
            if (propio.isUnknown) {
                null
            } else {
                val binario = database.getBinaryForCustomIcon(propio.uuid)
                if (binario == null || !binario.dataExists()) {
                    null
                } else {
                    BitmapFactory.decodeStream(binario.getInputDataStream(database.binaryCache))
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveFormulario", "No se pudo leer el icono", e)
            null
        }
    }

    /** Guarda la imagen elegida como icono propio de la entrada. */
    private fun aplicarIcono(database: ContextualDatabase, entrada: Entry) {
        val recorte = iconoBytes
        if (recorte != null && recorte.isNotEmpty()) {
            var nuevo: IconImageCustom? = null
            try {
                database.buildNewCustomIcon { icono, binario ->
                    if (icono != null && binario != null) {
                        // Se guarda el recorte de 192 px sin volver a tocarlo: si se
                        // reescalara otra vez, el icono se veria blando en la lista.
                        BinaryDatabaseManager.storeBytesInBinary(database.binaryCache, recorte, binario)
                        if (binario.getSize() > 0L) {
                            nuevo = icono
                        } else {
                            database.removeCustomIcon(icono)
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("ClaveFormulario", "No se pudo guardar el recorte", e)
            }
            val creado = nuevo
            if (creado != null) {
                entrada.icon = IconImage(entrada.icon.standard, creado)
                // La cache de lo dibujado se vacia: el icono nuevo tiene que
                // verse en la lista y en la ficha, no el que estaba antes.
                ClaveIconos.limpiar()
                android.util.Log.i(
                    "ClaveIcono",
                    "icono propio hash=" + recorte.contentHashCode() + " bytes=" + recorte.size
                )
            } else {
                android.widget.Toast.makeText(
                    this, "No se pudo guardar la imagen", android.widget.Toast.LENGTH_LONG
                ).show()
            }
            return
        }
        val uri = iconoUri
        if (uri != null) {
            var nuevo: IconImageCustom? = null
            try {
                database.buildNewCustomIcon { icono, binario ->
                    if (icono != null && binario != null) {
                        BinaryDatabaseManager.resizeBitmapAndStoreDataInBinaryFile(
                            contentResolver, database, uri, binario
                        )
                        if (binario.getSize() > 0L) {
                            nuevo = icono
                        } else {
                            database.removeCustomIcon(icono)
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("ClaveFormulario", "No se pudo guardar la imagen", e)
            }
            val creado = nuevo
            if (creado != null) {
                entrada.icon = IconImage(entrada.icon.standard, creado)
                ClaveIconos.limpiar()
                android.util.Log.i("ClaveIcono", "icono propio desde uri=" + uri)
            } else {
                android.widget.Toast.makeText(
                    this, "No se pudo leer esa imagen", android.widget.Toast.LENGTH_LONG
                ).show()
            }
        } else if (iconoQuitado) {
            entrada.icon = IconImage(entrada.icon.standard, IconImageCustom())
        }
    }

    /** Lo que se devuelve a la ficha para que se repinte sin volver a la lista. */
    private fun resultado(titulo: String, otp: String, entrada: Entry): Intent {
        val extras = mutableListOf<String>()
        camposConEtiquetas(tipo)
            .filter { it.clave !in ESTANDAR }
            .forEach { campo ->
                val valor = vistas[campo.clave]?.text?.toString().orEmpty()
                if (valor.isNotEmpty()) extras.add(campo.etiqueta + "|" + valor)
            }
        val nombreLibre = vistas["extra_nombre"]?.text?.toString()?.trim().orEmpty()
        val valorLibre = vistas["extra_valor"]?.text?.toString().orEmpty()
        if (nombreLibre.isNotEmpty() && valorLibre.isNotEmpty()) {
            extras.add(nombreLibre + "|" + valorLibre)
        }
        return VaultEntryActivity.datosDe(
            title = titulo,
            username = vistas["usuario"]?.text?.toString().orEmpty(),
            password = vistas["contrasena"]?.text?.toString().orEmpty(),
            url = vistas["sitio"]?.text?.toString().orEmpty(),
            note = vistas["nota"]?.text?.toString().orEmpty(),
            otpSecret = otp,
            extras = extras.toTypedArray(),
            icono = bytesDelIcono(entrada),
            adjuntos = try {
                val base = mDatabase
                if (base != null) ClaveAdjuntos.volcar(this, base, entrada) else arrayListOf()
            } catch (e: Exception) {
                android.util.Log.e("ClaveAdjuntos", "No se pudieron preparar los adjuntos", e)
                arrayListOf()
            }
        )
    }

    private fun bytesDelIcono(entrada: Entry): ByteArray? {
        return try {
            val database = mDatabase ?: return null
            val propio = entrada.icon.custom
            if (propio.isUnknown) {
                null
            } else {
                val binario = database.getBinaryForCustomIcon(propio.uuid)
                if (binario == null || !binario.dataExists()) {
                    null
                } else {
                    binario.getInputDataStream(database.binaryCache).use { it.readBytes() }
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun huella(): String =
        vistas.entries.joinToString("|") { it.key + "=" + it.value.text.toString() }

    private fun hayCambios(): Boolean = huella() != huellaInicial

    /** La puerta para guardar y para salir: atras pregunta antes de tirar lo escrito. */
    override fun onBackPressed() {
        if (!hayCambios()) {
            super.onBackPressed()
            return
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("¿Guardar antes de salir?")
            .setMessage("Lo que has escrito se pierde si sales sin guardar.")
            .setNegativeButton("Salir sin guardar") { _, _ -> finish() }
            .setNeutralButton("Seguir aquí", null)
            .setPositiveButton("Guardar") { _, _ -> guardar() }
            .show()
    }

    /**
     * La boveda donde va a entrar lo nuevo, dicha en la barra de arriba. Si no
     * se elige ninguna, "Personal" es la raiz de la boveda.
     */
    private fun pintarBoveda() {
        val vista = findViewById<TextView>(R.id.form_boveda) ?: return
        val database = mDatabase
        val grupo = if (database == null) null else grupoDestino(database)
        val nombre = grupo?.title?.takeIf { it.isNotBlank() } ?: "Personal"
        vista.text = nombre + " ⌄"
    }

    /** Elige la boveda de destino sin salir del formulario. */
    private fun elegirBoveda() {
        val database = mDatabase ?: return
        val raiz = database.rootGroup ?: return
        val grupos = mutableListOf<Group>()
        juntarGrupos(raiz, grupos)
        if (grupos.isEmpty()) return
        val nombres = grupos.map { grupo ->
            val padre = grupo.parent?.title.orEmpty()
            if (padre.isEmpty() || padre == raiz.title) grupo.title else padre + " / " + grupo.title
        }.toTypedArray()
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Guardar en")
            .setItems(nombres) { _, cual ->
                grupoId = grupos[cual].nodeId
                pintarBoveda()
                android.util.Log.i("ClaveFormulario", "boveda elegida=" + nombres[cual])
            }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    private fun juntarGrupos(grupo: Group, salida: MutableList<Group>) {
        val papelera = try {
            mDatabase?.recycleBin
        } catch (e: Exception) {
            null
        }
        if (papelera != null && grupo == papelera) return
        salida.add(grupo)
        try {
            grupo.getChildGroups().forEach { hijo -> juntarGrupos(hijo, salida) }
        } catch (e: Exception) {
            android.util.Log.w("ClaveFormulario", "No se pudieron leer los grupos", e)
        }
    }

    /** La boveda elegida, buscada por su id. Null si no hay ninguna. */
    private fun grupoDestino(database: ContextualDatabase): Group? {
        val id = grupoId ?: return null
        return buscarGrupo(database.rootGroup, id)
    }

    private fun buscarGrupo(group: Group?, id: NodeId<*>): Group? {
        if (group == null) return null
        if (group.nodeId == id) return group
        group.getChildGroups().forEach { hijo ->
            buscarGrupo(hijo, id)?.let { return it }
        }
        return null
    }

    private fun buscar(group: Group?, id: NodeId<*>): Entry? {
        if (group == null) return null
        group.getChildEntries().forEach { entrada ->
            if (entrada.nodeId == id) return entrada
        }
        group.getChildGroups().forEach { hijo ->
            buscar(hijo, id)?.let { return it }
        }
        return null
    }

    /** La seccion de archivos adjuntos: lo que hay y el boton de adjuntar. */
    private fun pintarAdjuntos(contenedor: LinearLayout) {
        val etiqueta = TextView(this)
        etiqueta.text = "ARCHIVOS ADJUNTOS"
        etiqueta.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        // Sobrelinea de Proton (10 sp con interletra abierta).
        etiqueta.textSize = 10f
        etiqueta.letterSpacing = 0.09f
        etiqueta.setPadding(0, 18, 0, 8)
        contenedor.addView(etiqueta)

        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        contenedor.addView(caja)
        adjuntosContenedor = caja
        pintarListaAdjuntos()
    }

    /** Vuelve a pintar solo la lista de adjuntos, sin tocar lo escrito. */
    private fun pintarListaAdjuntos() {
        val caja = adjuntosContenedor ?: return
        caja.removeAllViews()
        if (adjuntosActuales.isEmpty() && adjuntosNuevos.isEmpty()) {
            val vacio = TextView(this)
            vacio.text = "Ninguno. Adjunta la cédula o la foto de una tarjeta."
            vacio.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            vacio.textSize = 14f
            vacio.setPadding(0, 0, 0, 8)
            caja.addView(vacio)
        }
        adjuntosActuales.forEach { nombre ->
            val fila = TextView(this)
            fila.text = "📎 " + nombre
            fila.contentDescription = "Adjunto " + nombre
            fila.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
            fila.textSize = 14f
            fila.setPadding(0, 8, 0, 8)
            fila.setOnClickListener { verAdjuntoGuardado(nombre) }
            caja.addView(fila)
        }
        adjuntosNuevos.forEach { adjunto ->
            val fila = TextView(this)
            fila.text = "📎 " + adjunto.first + " (" + kb(adjunto.second.size) +
                ", se guarda al dar Guardar)"
            fila.contentDescription = "Adjunto " + adjunto.first
            fila.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
            fila.textSize = 14f
            fila.setPadding(0, 8, 0, 8)
            fila.setOnClickListener { verAdjunto(adjunto.first, adjunto.second, adjunto.third) }
            caja.addView(fila)
        }
        val boton = TextView(this)
        boton.text = "Adjuntar archivo"
        boton.contentDescription = "Adjuntar archivo"
        boton.setTextColor(ContextCompat.getColor(this, R.color.clave_accent_soft))
        boton.textSize = 15f
        boton.setPadding(0, 12, 0, 12)
        boton.setOnClickListener {
            try {
                // Cualquier archivo, no solo fotos: la cedula en PDF tambien va.
                elegirAdjunto.launch(arrayOf("*/*"))
            } catch (e: Exception) {
                android.widget.Toast.makeText(
                    this, "No hay app para elegir imágenes", android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
        caja.addView(boton)
    }

    /** Guarda el archivo elegido en la lista de lo que se adjunta al guardar. */
    private fun anadirAdjunto(uri: Uri) {
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { flujo -> flujo.readBytes() }
        } catch (e: Exception) {
            android.util.Log.e("ClaveAdjuntos", "No se pudo leer el archivo", e)
            null
        }
        if (bytes == null || bytes.isEmpty()) {
            android.widget.Toast.makeText(
                this, "No se pudo leer ese archivo", android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        if (bytes.size > 8 * 1024 * 1024) {
            android.widget.Toast.makeText(
                this, "Ese archivo es muy grande (más de 8 MB)", android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        val nombre = nombreDe(uri)
        adjuntosNuevos.add(Triple(nombre, bytes, contentResolver.getType(uri).orEmpty()))
        pintarListaAdjuntos()
        android.util.Log.i("ClaveAdjuntos", "elegido nombre=$nombre bytes=${bytes.size}")
    }

    /** El nombre del archivo elegido; si el selector no lo dice, uno con la fecha. */
    private fun nombreDe(uri: Uri): String {
        var nombre = ""
        try {
            contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) nombre = cursor.getString(0).orEmpty()
            }
        } catch (e: Exception) {
            android.util.Log.w("ClaveAdjuntos", "El selector no dijo el nombre", e)
        }
        if (nombre.isBlank()) {
            val tipo = contentResolver.getType(uri).orEmpty()
            val extension = when {
                tipo.contains("png") -> ".png"
                tipo.contains("pdf") -> ".pdf"
                else -> ".jpg"
            }
            nombre = "adjunto-" + System.currentTimeMillis() + extension
        }
        return nombre
    }

    /** Mete los adjuntos nuevos en la entrada, en el mismo archivo de la boveda. */
    private fun aplicarAdjuntos(database: ContextualDatabase, entrada: Entry) {
        if (adjuntosNuevos.isEmpty()) return
        adjuntosNuevos.forEach { adjunto ->
            try {
                val binario = com.kunzisoft.keepass.database.element.binary.BinaryByte()
                BinaryDatabaseManager.storeBytesInBinary(
                    database.binaryCache, adjunto.second, binario
                )
                entrada.putAttachment(
                    com.kunzisoft.keepass.database.element.Attachment(adjunto.first, binario),
                    database.attachmentPool
                )
                val total = entrada.getAttachments(database.attachmentPool).size
                android.util.Log.i(
                    "ClaveAdjuntos",
                    "adjunto nombre=" + adjunto.first + " bytes=" + adjunto.second.size +
                        " total=" + total
                )
            } catch (e: Exception) {
                android.util.Log.e("ClaveAdjuntos", "No se pudo adjuntar " + adjunto.first, e)
                android.widget.Toast.makeText(
                    this, "No se pudo adjuntar " + adjunto.first, android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /** Abre un adjunto que ya esta guardado en la entrada. */
    private fun verAdjuntoGuardado(nombre: String) {
        val database = mDatabase ?: return
        val entrada = entradaActual ?: return
        try {
            val adjunto = entrada.getAttachments(database.attachmentPool)
                .firstOrNull { it.name == nombre } ?: return
            val bytes = adjunto.binaryData.getInputDataStream(database.binaryCache)
                .use { flujo -> flujo.readBytes() }
            verAdjunto(nombre, bytes, "")
        } catch (e: Exception) {
            android.util.Log.e("ClaveAdjuntos", "No se pudo abrir el adjunto", e)
            android.widget.Toast.makeText(
                this, "No se pudo abrir el adjunto", android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    /** Enseña el archivo con el visor del telefono, sin dejarlo suelto en ninguna carpeta. */
    private fun verAdjunto(nombre: String, bytes: ByteArray, tipo: String) {
        try {
            val carpeta = java.io.File(cacheDir, "adjuntos")
            if (!carpeta.exists()) carpeta.mkdirs()
            val archivo = java.io.File(carpeta, nombre.replace("/", "_"))
            archivo.writeBytes(bytes)
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this, packageName + ".clavearchivos", archivo
            )
            val mime = tipo.ifEmpty {
                when {
                    nombre.endsWith(".png", true) -> "image/png"
                    nombre.endsWith(".pdf", true) -> "application/pdf"
                    else -> "image/*"
                }
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (e: Exception) {
            android.util.Log.e("ClaveAdjuntos", "No hay con que abrir el adjunto", e)
            android.widget.Toast.makeText(
                this, "No hay app para abrir ese archivo", android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun kb(bytes: Int): String = when {
        bytes >= 1024 * 1024 -> String.format(java.util.Locale.ENGLISH, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> (bytes / 1024).toString() + " KB"
        else -> bytes.toString() + " B"
    }

    companion object {
        private const val EXTRA_TIPO = "form_tipo"
        private const val EXTRA_NODE = "form_node"
        private const val EXTRA_GRUPO = "form_grupo"
        private const val EXTRA_TITULO = "form_titulo"
        private const val EXTRA_SITIO = "form_sitio"

        const val TIPO_LOGIN = "login"
        const val TIPO_NOTA = "nota"
        const val TIPO_PASSWORD = "password"
        const val TIPO_TARJETA = "tarjeta"
        const val TIPO_IDENTIDAD = "identidad"
        const val TIPO_ALIAS = "alias"
        const val TIPO_MAS = "mas"
        const val TIPO_SSH = "ssh"
        const val TIPO_WIFI = "wifi"

        private const val TEXTO = 0
        private const val CONTRASENA = 1
        private const val MULTILINEA = 2
        private const val NUMERO = 3

        private const val ETIQUETA_TIPO = "clave:"
        private val ESTANDAR =
            setOf("titulo", "usuario", "contrasena", "sitio", "nota", "dos_pasos", "etiquetas")

        fun intent(
            context: Context,
            tipo: String,
            nodeId: NodeId<*>? = null,
            grupoId: NodeId<*>? = null,
            titulo: String? = null,
            sitio: String? = null
        ): Intent =
            Intent(context, ClaveFormularioActivity::class.java).apply {
                putExtra(EXTRA_TIPO, tipo)
                putExtra(EXTRA_NODE, nodeId as android.os.Parcelable?)
                putExtra(EXTRA_GRUPO, grupoId as android.os.Parcelable?)
                putExtra(EXTRA_TITULO, titulo)
                putExtra(EXTRA_SITIO, sitio)
            }
    }
}
