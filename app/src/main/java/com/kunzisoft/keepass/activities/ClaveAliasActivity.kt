package com.kunzisoft.keepass.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.legacy.DatabaseActivity
import com.kunzisoft.keepass.app.ClaveAlias
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.database.ContextualDatabase

/**
 * Los alias de SimpleLogin, con la llave que está guardada en la bóveda.
 *
 * Antes un alias en Clave era una entrada escrita a mano: no se sabía cuáles
 * existían de verdad ni cuál quedaba libre. Esta pantalla le pregunta a
 * SimpleLogin su lista, enseña cuáles están sin usar y deja crear uno nuevo.
 *
 * Se abre de dos maneras:
 *  - desde el formulario de una entrada de tipo alias, para elegir o crear el
 *    alias que va en esa entrada (ahí devuelve el correo);
 *  - desde Ajustes, solo para ver la lista.
 */
class ClaveAliasActivity : DatabaseActivity() {

    override val mostrarProgreso: Boolean = false
    override fun applyCustomStyle(): Boolean = false

    private var database: ContextualDatabase? = null
    private lateinit var contenido: LinearLayout
    private var elegir = false
    private var cargando = false
    private var llaveBuena: ClaveAlias.Llave? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        elegir = intent.getBooleanExtra(EXTRA_ELEGIR, false)

        val raiz = LinearLayout(this)
        raiz.id = R.id.clave_root
        raiz.orientation = LinearLayout.VERTICAL
        raiz.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_bg))
        ClaveBarras.preparar(this, raiz)
        setContentView(raiz)

        val barra = LinearLayout(this)
        barra.orientation = LinearLayout.HORIZONTAL
        barra.gravity = Gravity.CENTER_VERTICAL
        barra.setPadding(dp(8), dp(12), dp(16), dp(4))

        val volver = ImageView(this)
        volver.layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        volver.setBackgroundResource(R.drawable.bg_vault_menu_circle)
        volver.setImageResource(R.drawable.ic_back_clave)
        volver.setColorFilter(ContextCompat.getColor(this, R.color.clave_text))
        volver.setPadding(dp(14), dp(14), dp(14), dp(14))
        volver.contentDescription = "Volver"
        volver.setOnClickListener { finish() }
        barra.addView(volver)

        val titulo = TextView(this)
        titulo.text = if (elegir) "Elige un alias" else "Alias"
        titulo.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        titulo.textSize = 28f
        titulo.setTypeface(titulo.typeface, android.graphics.Typeface.BOLD)
        titulo.setPadding(dp(8), 0, 0, 0)
        titulo.layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        )
        barra.addView(titulo)
        raiz.addView(barra)

        val marco = ScrollView(this)
        marco.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        )
        marco.isFillViewport = true
        raiz.addView(marco)

        contenido = LinearLayout(this)
        contenido.orientation = LinearLayout.VERTICAL
        contenido.setPadding(dp(16), dp(8), dp(16), dp(24))
        marco.addView(contenido)

        aviso("Buscando tus alias en SimpleLogin…")
    }

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        this.database = database
        cargar()
    }

    /** La llave sale de la bóveda; con ella se piden la cuenta y la lista. */
    private fun cargar() {
        if (cargando) return
        val base = database
        if (base == null) {
            aviso("La bóveda no está abierta.")
            return
        }
        val llaves = ClaveAlias.llaves(base)
        if (llaves.isEmpty()) {
            sinLlave()
            return
        }
        cargando = true
        aviso("Buscando tus alias en SimpleLogin…")
        Thread {
            // Se prueban las llaves en orden hasta que una contesta: así no
            // importa cómo se llame la entrada donde está guardada.
            var cuenta: ClaveAlias.Cuenta? = null
            var buena: ClaveAlias.Llave? = null
            for (candidata in llaves) {
                cuenta = ClaveAlias.cuenta(candidata.clave)
                if (cuenta != null) {
                    buena = candidata
                    break
                }
            }
            val lista = if (buena == null) emptyList() else ClaveAlias.listar(buena.clave)
            runOnUiThread {
                cargando = false
                llaveBuena = buena
                if (cuenta == null || buena == null) {
                    fallo(llaves.first().entrada)
                } else {
                    pintar(cuenta, lista, buena.entrada)
                }
            }
        }.start()
    }

    // ------------------------------------------------------------------ pintado

    private fun limpiar() {
        contenido.removeAllViews()
    }

    private fun aviso(texto: String) {
        limpiar()
        contenido.addView(
            nota(texto, "Necesita la bóveda abierta y la llave de SimpleLogin guardada en ella.")
        )
    }

    private fun sinLlave() {
        limpiar()
        contenido.addView(
            nota(
                "No encontré la llave de SimpleLogin en la bóveda.",
                "Guarda una entrada llamada «SimpleLogin» con la llave de la API en la " +
                    "contraseña o en un campo aparte, y vuelve a abrir esta pantalla."
            )
        )
    }

    private fun fallo(entrada: String) {
        limpiar()
        contenido.addView(
            nota(
                "SimpleLogin no contestó.",
                "La llave que encontré en «$entrada» no sirvió, o no hay conexión. " +
                    "Revisa la llave en la bóveda y vuelve a intentarlo."
            )
        )
        contenido.addView(
            fila("Volver a intentarlo", "Pide la lista otra vez") { cargar() }
        )
    }

    private fun pintar(cuenta: ClaveAlias.Cuenta, lista: List<ClaveAlias.Alias>, entrada: String) {
        limpiar()
        val total = lista.size
        val libres = lista.count { !it.usado }

        // El plan: en el gratis cabe un número fijo de alias, y cuando se llena
        // no deja crear más. Eso es lo que hay que ver de un vistazo.
        val detallePlan = when {
            cuenta.premium -> "$total en tu cuenta, sin límite de plan"
            cuenta.maximo > 0 -> "$total de ${cuenta.maximo} del plan gratis"
            else -> "$total en tu cuenta"
        }
        val cabecera = nota(
            if (libres == 0) "Ninguno sin usar" else "$libres sin usar de $total",
            detallePlan
        )
        contenido.addView(cabecera)

        val lleno = !cuenta.premium && cuenta.maximo > 0 && total >= cuenta.maximo
        contenido.addView(
            fila(
                "Crear alias nuevo",
                if (lleno) "El plan gratis está lleno: no deja crear más"
                else "Al azar, en uno de tus dominios de SimpleLogin"
            ) { if (lleno) avisoCorto("El plan gratis está lleno") else pedirNota() }
        )

        if (lista.isEmpty()) {
            contenido.addView(nota("Todavía no tienes alias.", "Crea el primero con la fila de arriba."))
            return
        }

        contenido.addView(encabezado("Tus alias"))
        lista.sortedBy { it.usado }.forEach { alias ->
            contenido.addView(filaAlias(alias))
        }
        contenido.addView(
            nota(
                "La lista sale de tu cuenta de SimpleLogin, no de la bóveda.",
                "La llave la tomé de «$entrada»."
            )
        )
    }

    private fun filaAlias(alias: ClaveAlias.Alias): View {
        val detalle = when {
            !alias.activo -> "Desactivado"
            alias.usado -> "Recibió ${alias.recibidos} correo" + if (alias.recibidos == 1) "" else "s"
            else -> "Sin usar"
        }
        val texto = if (alias.nota.isBlank()) detalle else "$detalle · ${alias.nota}"
        return fila(alias.email, texto) {
            if (elegir) {
                val datos = Intent()
                datos.putExtra(EXTRA_ALIAS, alias.email)
                datos.putExtra(EXTRA_NOTA, alias.nota)
                setResult(RESULT_OK, datos)
                finish()
            } else {
                avisoCorto(if (alias.usado) "Ya recibió correo" else "Todavía sin usar")
            }
        }
    }

    /** Un alias nuevo: la nota es opcional y ayuda a saber para qué es. */
    private fun pedirNota() {
        val campo = EditText(this)
        campo.hint = "Para qué es (opcional)"
        campo.setSingleLine(true)
        val caja = LinearLayout(this)
        caja.setPadding(dp(24), dp(8), dp(24), 0)
        caja.addView(
            campo,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        AlertDialog.Builder(this)
            .setTitle("Alias nuevo")
            .setView(caja)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Crear") { _, _ -> crear(campo.text.toString().trim()) }
            .show()
    }

    private fun crear(notaTexto: String) {
        val llave = llaveBuena ?: return
        avisoCorto("Creando el alias…")
        Thread {
            val nuevo = ClaveAlias.crear(llave.clave, notaTexto)
            runOnUiThread {
                if (nuevo == null) {
                    avisoCorto("No se pudo crear el alias")
                } else if (elegir) {
                    val datos = Intent()
                    datos.putExtra(EXTRA_ALIAS, nuevo.email)
                    datos.putExtra(EXTRA_NOTA, nuevo.nota)
                    setResult(RESULT_OK, datos)
                    finish()
                } else {
                    avisoCorto("Creado: " + nuevo.email)
                    cargar()
                }
            }
        }.start()
    }

    private fun avisoCorto(texto: String) {
        android.widget.Toast.makeText(this, texto, android.widget.Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------------ piezas

    private fun encabezado(texto: String): View {
        val vista = TextView(this)
        vista.text = texto
        vista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        vista.textSize = 18f
        vista.setTypeface(
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        )
        vista.setPadding(dp(4), dp(18), dp(4), dp(10))
        return vista
    }

    /** Un texto suelto con su explicación debajo. */
    private fun nota(titulo: String, detalle: String): View {
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        caja.setPadding(dp(16), dp(14), dp(16), dp(14))
        caja.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }

        val arriba = TextView(this)
        arriba.text = titulo
        arriba.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        arriba.textSize = 17f
        caja.addView(arriba)

        if (detalle.isNotBlank()) {
            val abajo = TextView(this)
            abajo.text = detalle
            abajo.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            abajo.textSize = 14f
            abajo.setPadding(0, dp(2), 0, 0)
            caja.addView(abajo)
        }
        return caja
    }

    /** Una fila pulsable: su nombre, su frase y la flecha. */
    private fun fila(nombre: String, detalle: String, alPulsar: () -> Unit): View {
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.HORIZONTAL
        caja.gravity = Gravity.CENTER_VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        caja.isClickable = true
        caja.setPadding(dp(16), dp(14), dp(16), dp(14))
        caja.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val nombreVista = TextView(this)
        nombreVista.text = nombre
        nombreVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        nombreVista.textSize = 17f
        nombreVista.maxLines = 1
        nombreVista.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        columna.addView(nombreVista)

        if (detalle.isNotBlank()) {
            val detalleVista = TextView(this)
            detalleVista.text = detalle
            detalleVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            detalleVista.textSize = 14f
            detalleVista.setPadding(0, dp(2), 0, 0)
            columna.addView(detalleVista)
        }
        caja.addView(columna)

        val flecha = TextView(this)
        flecha.text = "›"
        flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        flecha.textSize = 18f
        flecha.setPadding(dp(8), 0, 0, 0)
        caja.addView(flecha)

        caja.setOnClickListener { alPulsar() }
        return caja
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_ELEGIR = "elegir"
        const val EXTRA_ALIAS = "alias"
        const val EXTRA_NOTA = "nota"

        fun intent(context: Context, elegir: Boolean): Intent =
            Intent(context, ClaveAliasActivity::class.java).putExtra(EXTRA_ELEGIR, elegir)
    }
}
