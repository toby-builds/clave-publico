package com.kunzisoft.keepass.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.app.ClaveAjustes
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveDosPasos
import com.kunzisoft.keepass.app.ClaveFavicon
import com.kunzisoft.keepass.app.ClaveIconos
import com.kunzisoft.keepass.otp.OtpElement

/**
 * Ficha de una entrada con la cara nueva.
 *
 * Recibe los datos por el intent para no depender de la boveda en este paso, y
 * se vuelve a pintar con lo que devuelve el formulario cuando se edita desde
 * aqui: el boton "Editar" de la barra de arriba hace lo mismo que el del menu
 * de tres puntos, que antes era el unico que funcionaba.
 */
class VaultEntryActivity : AppCompatActivity() {

    private val refresco = Handler(Looper.getMainLooper())
    private var otpElement: OtpElement? = null
    private var otpVista: TextView? = null
    private var sitioActual: String = ""
    private var nodeId: com.kunzisoft.keepass.database.element.node.NodeId<*>? = null
    private var tipo: String = ClaveFormularioActivity.TIPO_LOGIN

    /** Vuelve del formulario con los datos guardados y repinta la ficha. */
    private val editarLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            val datos = resultado.data
            if (resultado.resultCode == RESULT_OK && datos != null) {
                pintar(datos)
                // La lista se entera al volver: la entrada puede haber cambiado.
                setResult(RESULT_OK)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vault_entry)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))

        @Suppress("DEPRECATION")
        nodeId = intent.getParcelableExtra(EXTRA_NODE) as? com.kunzisoft.keepass.database.element.node.NodeId<*>
        tipo = intent.getStringExtra(EXTRA_TIPO) ?: ClaveFormularioActivity.TIPO_LOGIN

        findViewById<ImageView>(R.id.entry_back).setOnClickListener { finish() }
        findViewById<ImageView>(R.id.entry_edit).setOnClickListener { abrirEdicion() }
        findViewById<ImageView>(R.id.entry_more).setOnClickListener { masAcciones() }
        findViewById<TextView>(R.id.entry_open_site).setOnClickListener {
            if (sitioActual.isNotEmpty()) {
                val completa = if (sitioActual.startsWith("http")) sitioActual else "https://$sitioActual"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(completa)))
                } catch (e: Exception) {
                    Toast.makeText(this, "No hay navegador para abrir el sitio", Toast.LENGTH_SHORT).show()
                }
            }
        }

        pintar(intent)
    }

    /** El "Editar" de arriba: abre el mismo formulario que el menu de tres puntos. */
    private fun abrirEdicion() {
        val id = nodeId
        if (id == null) {
            Toast.makeText(this, "Abre la entrada desde la lista para editarla", Toast.LENGTH_SHORT).show()
            return
        }
        editarLauncher.launch(ClaveFormularioActivity.intent(this, tipo, id))
    }

    private fun pintar(datos: Intent) {
        val title = datos.getStringExtra(EXTRA_TITLE).orEmpty()
        val username = datos.getStringExtra(EXTRA_USER).orEmpty()
        val password = datos.getStringExtra(EXTRA_PASSWORD).orEmpty()
        val url = datos.getStringExtra(EXTRA_URL).orEmpty()
        val note = datos.getStringExtra(EXTRA_NOTE).orEmpty()
        sitioActual = url

        refresco.removeCallbacksAndMessages(null)
        otpElement = null
        otpVista = null

        pintarLogo(datos, title, url)

        findViewById<TextView>(R.id.entry_title).text = title

        // La boveda, en la pildora verde de debajo del nombre, como en Proton.
        val boveda = datos.getStringExtra(EXTRA_BOVEDA).orEmpty()
        val pildora = findViewById<TextView>(R.id.entry_boveda)
        if (boveda.isNotEmpty()) {
            pildora.text = boveda
            pildora.visibility = View.VISIBLE
        } else {
            pildora.visibility = View.GONE
        }
        // Sin sitio no hay icono que traer: se dice, para que no parezca un fallo.
        findViewById<TextView>(R.id.entry_sin_sitio).visibility =
            if (url.isEmpty()) View.VISIBLE else View.GONE

        val tarjetas: LinearLayout = findViewById(R.id.entry_cards)
        tarjetas.removeAllViews()

        // Primera tarjeta: usuario, contrasena y codigo de dos pasos, cada uno
        // con su icono a la izquierda y separados por una linea fina.
        val cuenta = tarjeta(tarjetas)
        var primera = true
        if (username.isNotEmpty() && ClaveAjustes.usuarioVisible(this)) {
            fila(
                cuenta, R.drawable.ic_person_white_24dp, "Usuario", username,
                primera = primera, copiar = username
            )
            primera = false
        }
        if (password.isNotEmpty()) {
            fila(
                cuenta, R.drawable.ic_key_white_24dp, "Contraseña", MASCARA,
                primera = primera, revelar = password, copiar = password,
                insignia = if (esSegura(password)) "Segura" else null
            )
            primera = false
        }
        // 2FA: vale el enlace otpauth:// completo o el secreto Base32 suelto.
        val otpTexto = datos.getStringExtra(EXTRA_OTP).orEmpty()
        val elemento = ClaveDosPasos.elemento(otpTexto)
        if (elemento != null) {
            otpElement = elemento
            filaDosPasos(cuenta, elemento, primera)
            primera = false
        }
        if (primera) {
            // Sin usuario, sin contrasena y sin codigo: la tarjeta sobra.
            tarjetas.removeView(cuenta)
        }

        // Los campos propios del tipo (tarjeta, identidad, mas...) en su tarjeta.
        datos.getStringArrayExtra(EXTRA_EXTRAS)?.forEach { raw ->
            val partes = raw.split("|", limit = 2)
            val etiqueta = partes.getOrElse(0) { "" }
            val valor = partes.getOrElse(1) { "" }
            if (etiqueta.isNotEmpty() && valor.isNotEmpty()) {
                val caja = tarjeta(tarjetas)
                fila(
                    caja, R.drawable.ic_tipo_mas, etiqueta, valor,
                    primera = true, copiar = valor
                )
            }
        }

        // Sitios web: la direccion en morado y la pildora del dominio.
        if (url.isNotEmpty()) {
            val caja = tarjeta(tarjetas)
            fila(
                caja, R.drawable.ic_web_white_24dp, "Sitios web", url,
                primera = true, colorValor = R.color.clave_accent_soft,
                pildora = "Dominio principal y subdominios",
                copiar = url
            )
        }

        // Nota, en su tarjeta aparte.
        if (note.isNotEmpty()) {
            val caja = tarjeta(tarjetas)
            fila(caja, R.drawable.ic_tipo_nota, "Nota", note, primera = true)
        }

        // Los archivos adjuntos, a la vista sin tener que entrar a Editar.
        val adjuntos = datos.getStringArrayListExtra(EXTRA_ADJUNTOS).orEmpty()
        if (adjuntos.isNotEmpty()) {
            val caja = tarjeta(tarjetas)
            var primerAdjunto = true
            adjuntos.forEach { raw ->
                val partes = raw.split("|", limit = 2)
                val nombre = partes.getOrElse(0) { "" }
                val ruta = partes.getOrElse(1) { "" }
                if (nombre.isNotEmpty() && ruta.isNotEmpty()) {
                    fila(
                        caja, R.drawable.ic_attach_file_white_24dp,
                        if (primerAdjunto) "Archivos adjuntos" else "Archivo adjunto",
                        nombre, primera = primerAdjunto, abrir = ruta
                    )
                    primerAdjunto = false
                }
            }
            if (primerAdjunto) tarjetas.removeView(caja)
        }

        // Metadatos: cuando se modifico y cuando se creo.
        val creado = datos.getLongExtra(EXTRA_CREADO, 0L)
        val modificado = datos.getLongExtra(EXTRA_MODIFICADO, 0L)
        if (creado > 0L || modificado > 0L) {
            val caja = tarjeta(tarjetas)
            var primerDato = true
            if (modificado > 0L) {
                fila(
                    caja, R.drawable.ic_mode_edit_white_24dp, "Modificado",
                    fecha(modificado), primera = primerDato
                )
                primerDato = false
            }
            if (creado > 0L) {
                fila(
                    caja, R.drawable.ic_tipo_mas, "Creado", fecha(creado),
                    primera = primerDato
                )
            }
        }

        findViewById<TextView>(R.id.entry_open_site).visibility =
            if (ClaveAjustes.completadoVisible(this)) View.VISIBLE else View.GONE
    }

    /** La imagen propia si la hay; si no, la inicial en un circulo de color. */
    private fun pintarLogo(datos: Intent, title: String, url: String) {
        val logo = findViewById<ImageView>(R.id.entry_logo)
        val bytes = datos.getByteArrayExtra(EXTRA_ICONO)
        val propio = try {
            if (bytes != null && bytes.isNotEmpty()) {
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } else {
                null
            }
        } catch (e: Exception) {
            null
        }
        val lado = (64 * resources.displayMetrics.density).toInt()
        val semilla = url.ifEmpty { title }
        val relleno = androidx.core.content.ContextCompat.getColor(this, R.color.clave_logo_box)
        if (propio != null) {
            logo.setImageBitmap(
                ClaveIconos.iconoRedondo(
                    propio, lado, relleno,
                    "propio|" + semilla + "|" + (bytes?.contentHashCode() ?: 0)
                )
            )
            return
        }
        logo.setImageBitmap(ClaveIconos.letraBitmap(title, lado, ClaveIconos.color(semilla)))
        // El mismo icono del sitio que se ve en la lista, para que la ficha no
        // ensene otra cosa distinta de la fila.
        if (url.isNotEmpty() && ClaveAjustes.iconosWeb(this)) {
            ClaveFavicon.cargar(this, url) { mapa ->
                if (mapa != null && sitioActual == url) {
                    logo.setImageBitmap(ClaveIconos.iconoRedondo(mapa, lado, relleno, url))
                }
            }
        }
    }

    /** Una tarjeta: fondo de superficie y esquinas redondeadas, como en Proton. */
    private fun tarjeta(contenedor: LinearLayout): LinearLayout {
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(12)
        caja.layoutParams = parametros
        contenedor.addView(caja)
        return caja
    }

    /** La linea fina entre dos campos de la misma tarjeta. */
    private fun separador(caja: LinearLayout) {
        val linea = View(this)
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 1
        )
        parametros.marginStart = dp(52)
        linea.layoutParams = parametros
        linea.setBackgroundColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_border)
        )
        caja.addView(linea)
    }

    /**
     * Un campo de una tarjeta: su icono a la izquierda, la etiqueta pequena y el
     * valor grande. Devuelve la vista del valor por si hay que cambiarlo.
     */
    private fun fila(
        caja: LinearLayout,
        icono: Int,
        etiqueta: String,
        valor: String,
        primera: Boolean,
        monospace: Boolean = false,
        revelar: String? = null,
        copiar: String? = null,
        insignia: String? = null,
        pildora: String? = null,
        colorValor: Int = R.color.clave_text,
        /** La ruta de un adjunto: la fila se puede tocar para abrirlo. */
        abrir: String? = null
    ): TextView {
        if (!primera) separador(caja)
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = android.view.Gravity.CENTER_VERTICAL
        // Proton: 16 dp por los cuatro lados (PassItemDetailFieldRow.kt).
        fila.setPadding(dp(16), dp(16), dp(12), dp(16))

        val vistaIcono = ImageView(this)
        vistaIcono.layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
        vistaIcono.setImageResource(icono)
        vistaIcono.setColorFilter(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_accent_soft)
        )
        vistaIcono.contentDescription = etiqueta
        fila.addView(vistaIcono)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        )
        // 8 dp entre el icono y el texto, como Proton.
        columna.setPadding(dp(8), 0, dp(8), 0)
        fila.addView(columna)

        val vistaEtiqueta = TextView(this)
        vistaEtiqueta.text = etiqueta
        vistaEtiqueta.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_text2)
        )
        // Etiqueta del campo: la SectionTitle de Proton, 14 sp en peso normal.
        vistaEtiqueta.textSize = 14f
        columna.addView(vistaEtiqueta)

        val vistaValor = TextView(this)
        vistaValor.text = valor
        vistaValor.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, colorValor)
        )
        // Valor del campo: body1 de Proton, 16 sp.
        vistaValor.textSize = 16f
        if (monospace) vistaValor.typeface = android.graphics.Typeface.MONOSPACE
        vistaValor.setPadding(0, dp(2), 0, 0)
        columna.addView(vistaValor)

        if (pildora != null) {
            val etiquetaDominio = TextView(this)
            etiquetaDominio.text = pildora
            etiquetaDominio.setTextColor(
                androidx.core.content.ContextCompat.getColor(this, R.color.clave_accent_soft)
            )
            etiquetaDominio.textSize = 12f
            etiquetaDominio.setBackgroundResource(R.drawable.bg_pildora_suave)
            etiquetaDominio.setPadding(dp(10), dp(5), dp(10), dp(5))
            val parametros = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            parametros.topMargin = dp(8)
            etiquetaDominio.layoutParams = parametros
            columna.addView(etiquetaDominio)
        }

        if (insignia != null) {
            val marca = TextView(this)
            marca.text = insignia
            marca.setTextColor(
                androidx.core.content.ContextCompat.getColor(this, R.color.clave_verde)
            )
            marca.textSize = 13f
            marca.setBackgroundResource(R.drawable.bg_pildora_verde)
            marca.setPadding(dp(8), dp(4), dp(10), dp(4))
            fila.addView(marca)
        }

        if (revelar != null) {
            val ojo = ImageView(this)
            ojo.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            ojo.setImageResource(R.drawable.ic_visibility_white_24dp)
            ojo.setColorFilter(
                androidx.core.content.ContextCompat.getColor(this, R.color.clave_accent_soft)
            )
            ojo.contentDescription = "Mostrar u ocultar"
            ojo.setPadding(dp(9), dp(9), dp(9), dp(9))
            ojo.setOnClickListener {
                val visible = vistaValor.text.toString() == revelar
                vistaValor.text = if (visible) MASCARA else revelar
                ojo.alpha = if (visible) 1f else 0.5f
            }
            fila.addView(ojo)
        }

        if (copiar != null) {
            val boton = ImageView(this)
            boton.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            boton.setImageResource(R.drawable.ic_copy_clave)
            boton.setColorFilter(
                androidx.core.content.ContextCompat.getColor(this, R.color.clave_text2)
            )
            boton.contentDescription = "Copiar " + etiqueta
            boton.setPadding(dp(9), dp(9), dp(9), dp(9))
            boton.setOnClickListener { copiar(etiqueta, copiar) }
            fila.addView(boton)
            // Tocar el valor tambien copia, como en Proton.
            vistaValor.setOnClickListener { copiar(etiqueta, copiar) }
        }

        // Un adjunto se abre con un toque: se queda a la vista en la ficha, sin
        // tener que entrar a Editar para encontrarlo.
        if (abrir != null) {
            fila.setOnClickListener { abrirArchivo(abrir) }
            val flecha = ImageView(this)
            flecha.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            flecha.setImageResource(R.drawable.ic_attach_file_white_24dp)
            flecha.setColorFilter(
                androidx.core.content.ContextCompat.getColor(this, R.color.clave_text2)
            )
            flecha.contentDescription = "Abrir " + valor
            flecha.setPadding(dp(9), dp(9), dp(9), dp(9))
            flecha.setOnClickListener { abrirArchivo(abrir) }
            fila.addView(flecha)
        }

        caja.addView(fila)
        return vistaValor
    }

    /** Abre un adjunto que ya esta copiado en la cache. */
    private fun abrirArchivo(ruta: String) {
        try {
            val archivo = java.io.File(ruta)
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this, packageName + ".clavearchivos", archivo
            )
            val nombre = archivo.name
            val mime = when {
                nombre.endsWith(".png", true) -> "image/png"
                nombre.endsWith(".jpg", true) || nombre.endsWith(".jpeg", true) -> "image/jpeg"
                nombre.endsWith(".pdf", true) -> "application/pdf"
                else -> "*/*"
            }
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (e: Exception) {
            android.util.Log.e("ClaveAdjuntos", "No hay con que abrir el adjunto", e)
            Toast.makeText(this, "No hay app para abrir ese archivo", Toast.LENGTH_LONG).show()
        }
    }

    /** Una fecha como las de Proton: "03 de noviembre de 2026 19:24". */
    private fun fecha(millis: Long): String {
        return try {
            val formato = java.text.SimpleDateFormat(
                "dd 'de' MMMM 'de' yyyy HH:mm", java.util.Locale("es", "ES")
            )
            formato.format(java.util.Date(millis))
        } catch (e: Exception) {
            ""
        }
    }

    /** Si la contrasena es larga y variada, la insignia verde de Proton. */
    private fun esSegura(password: String): Boolean =
        password.length >= 12 && password.toSet().size > 4

    /** El menu del boton de tres puntos de la barra. */
    private fun masAcciones() {
        val opciones = mutableListOf("Copiar usuario", "Copiar contraseña")
        if (otpElement != null) opciones.add("Copiar código")
        opciones.add("Editar")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setItems(opciones.toTypedArray()) { _, cual ->
                when (opciones[cual]) {
                    "Copiar usuario" -> copiar(
                        "Usuario", intent.getStringExtra(EXTRA_USER).orEmpty()
                    )
                    "Copiar contraseña" -> copiar(
                        "Contraseña", intent.getStringExtra(EXTRA_PASSWORD).orEmpty()
                    )
                    "Copiar código" -> copiar(
                        "Código",
                        otpElement?.let { String(it.tokenFormatted).replace(" ", "") }.orEmpty()
                    )
                    "Editar" -> abrirEdicion()
                }
            }
            .show()
    }

    /** Copia y, si esta puesto en Ajustes, borra el portapapeles a los segundos elegidos. */
    private fun copiar(etiqueta: String, valor: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(etiqueta, valor))
        Toast.makeText(this, "Copiado", Toast.LENGTH_SHORT).show()
        val segundos = ClaveAjustes.segundosPortapapeles(this)
        if (segundos > 0) {
            refresco.postDelayed({
                try {
                    clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
                } catch (e: Exception) {
                    android.util.Log.w("VaultEntryActivity", "No se pudo limpiar el portapapeles", e)
                }
            }, segundos * 1000L)
        }
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    /**
     * El codigo de dos pasos dentro de la tarjeta: el codigo en dos bloques, el
     * arco que se cierra con los segundos al lado y el boton de copiar. Tocar el
     * codigo tambien lo copia.
     */
    private fun filaDosPasos(caja: LinearLayout, element: OtpElement, primera: Boolean) {
        if (!primera) separador(caja)
        val fila = LayoutInflater.from(this).inflate(R.layout.item_entry_otp, caja, false)
        val codigo = fila.findViewById<TextView>(R.id.otp_code)
        val anillo = fila.findViewById<com.kunzisoft.keepass.app.ClaveAnillo>(R.id.otp_anillo)
        val segundosVista = fila.findViewById<TextView>(R.id.otp_segundos)
        otpVista = codigo
        val periodo = try {
            element.period
        } catch (e: Exception) {
            30
        }

        fun copiarCodigo() {
            copiar("Código", String(element.tokenFormatted).replace(" ", ""))
            Toast.makeText(this, "Código copiado", Toast.LENGTH_SHORT).show()
        }
        fila.findViewById<ImageView>(R.id.otp_copy).setOnClickListener { copiarCodigo() }
        fila.setOnClickListener { copiarCodigo() }
        caja.addView(fila)

        val tick = object : Runnable {
            override fun run() {
                val segundos = try {
                    element.secondsRemaining
                } catch (e: Exception) {
                    0
                }
                // Dos bloques de tres, separados por un punto, como en Proton.
                codigo.text = String(element.tokenFormatted).replace(" ", " · ")
                segundosVista.text = segundos.toString()
                anillo.pintar(segundos, periodo)
                android.util.Log.i(
                    "ClaveAnillo",
                    "restantes=" + segundos + " periodo=" + periodo
                )
                refresco.postDelayed(this, 1000)
            }
        }
        tick.run()
    }

    override fun onDestroy() {
        refresco.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_OTP = "entry_otp"
        const val EXTRA_BOVEDA = "entry_boveda"
        const val EXTRA_CREADO = "entry_creado"
        const val EXTRA_MODIFICADO = "entry_modificado"
        /** Los adjuntos como "nombre|ruta": ya copiados a la cache. */
        const val EXTRA_ADJUNTOS = "entry_adjuntos"
        const val EXTRA_TITLE = "entry_title"
        const val EXTRA_USER = "entry_user"
        const val EXTRA_PASSWORD = "entry_password"
        const val EXTRA_URL = "entry_url"
        const val EXTRA_NOTE = "entry_note"
        const val EXTRA_EXTRAS = "entry_extras"
        const val EXTRA_NODE = "entry_node"
        const val EXTRA_TIPO = "entry_tipo"
        const val EXTRA_ICONO = "entry_icono"
        private const val MASCARA = "••••••••••••"

        fun intent(
            context: Context,
            title: String,
            username: String,
            password: String,
            url: String,
            note: String,
            otpSecret: String = "",
            extras: Array<String> = emptyArray(),
            nodeId: com.kunzisoft.keepass.database.element.node.NodeId<*>? = null,
            tipo: String = ClaveFormularioActivity.TIPO_LOGIN,
            icono: ByteArray? = null,
            boveda: String = "",
            creado: Long = 0L,
            modificado: Long = 0L,
            adjuntos: ArrayList<String> = arrayListOf()
        ): Intent = Intent(context, VaultEntryActivity::class.java).apply {
            putStringArrayListExtra(EXTRA_ADJUNTOS, adjuntos)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_USER, username)
            putExtra(EXTRA_PASSWORD, password)
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_NOTE, note)
            putExtra(EXTRA_OTP, otpSecret)
            putExtra(EXTRA_EXTRAS, extras)
            putExtra(EXTRA_NODE, nodeId as android.os.Parcelable?)
            putExtra(EXTRA_TIPO, tipo)
            putExtra(EXTRA_ICONO, icono)
            putExtra(EXTRA_BOVEDA, boveda)
            putExtra(EXTRA_CREADO, creado)
            putExtra(EXTRA_MODIFICADO, modificado)
        }

        /** Lo que el formulario devuelve al guardar, con las mismas claves. */
        fun datosDe(
            title: String,
            username: String,
            password: String,
            url: String,
            note: String,
            otpSecret: String,
            extras: Array<String>,
            icono: ByteArray?,
            boveda: String = "",
            creado: Long = 0L,
            modificado: Long = 0L,
            adjuntos: ArrayList<String> = arrayListOf()
        ): Intent = Intent().apply {
            putStringArrayListExtra(EXTRA_ADJUNTOS, adjuntos)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_USER, username)
            putExtra(EXTRA_PASSWORD, password)
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_NOTE, note)
            putExtra(EXTRA_OTP, otpSecret)
            putExtra(EXTRA_EXTRAS, extras)
            putExtra(EXTRA_ICONO, icono)
        }
    }
}
