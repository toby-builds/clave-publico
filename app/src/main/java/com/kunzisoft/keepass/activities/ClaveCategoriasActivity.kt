package com.kunzisoft.keepass.activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.app.ClaveBarras

/**
 * Las categorías, con nombre y número: nada de letras sueltas.
 *
 * Antes esta pantalla agrupaba las entradas por la primera letra del nombre
 * (A, B, C…) y solo decía cuántas empezaban por esa letra: no servía para
 * encontrar nada ni se podía hacer nada con ello.
 *
 * Ahora enseña dos bloques. Por tipo, que es lo que la app ya distingue
 * (inicios de sesión, notas, tarjetas…), y por bóveda. Cada fila lleva su
 * icono, su nombre y cuántas entradas tiene, y al tocarla se vuelve a la lista
 * con solo esas.
 */
class ClaveCategoriasActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_categorias)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))
        container = findViewById(R.id.categorias_container)
        findViewById<View>(R.id.categorias_volver).setOnClickListener { finish() }

        val filas = intent.getStringArrayExtra(EXTRA_FILAS) ?: emptyArray()
        val iconos = intent.getIntArrayExtra(EXTRA_ICONOS) ?: IntArray(0)

        var seccion = ""
        filas.forEachIndexed { i, raw ->
            val partes = raw.split("|", limit = 5)
            val suya = partes.getOrElse(0) { "" }
            val nombre = partes.getOrElse(1) { "" }
            val detalle = partes.getOrElse(2) { "" }
            val cuantos = partes.getOrElse(3) { "0" }.toIntOrNull() ?: 0
            val accion = partes.getOrElse(4) { "" }

            if (suya != seccion) {
                seccion = suya
                container.addView(tituloDeSeccion(seccion))
            }
            container.addView(
                fila(
                    nombre = nombre,
                    detalle = detalle,
                    cuantos = cuantos,
                    icono = iconos.getOrElse(i) { 0 },
                    accion = if (accion.isEmpty()) null else accion
                )
            )
        }
    }

    private fun tituloDeSeccion(texto: String): TextView {
        val vista = TextView(this)
        vista.text = texto
        vista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        // Encabezado de grupo: caption de Proton (12 sp).
        vista.textSize = 12f
        vista.setTypeface(vista.typeface, android.graphics.Typeface.BOLD)
        vista.setPadding(dp(4), dp(16), dp(4), dp(10))
        return vista
    }

    private fun fila(
        nombre: String,
        detalle: String,
        cuantos: Int,
        icono: Int,
        accion: String?
    ): View {
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setBackgroundResource(R.drawable.bg_field_clave)
        fila.setPadding(dp(16), dp(14), dp(16), dp(14))
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(8)
        fila.layoutParams = parametros
        if (accion != null) {
            fila.isClickable = true
            fila.setOnClickListener {
                setResult(
                    Activity.RESULT_OK,
                    Intent().putExtra(EXTRA_ELECCION, accion)
                )
                finish()
            }
        }

        val azulejo = LinearLayout(this)
        azulejo.orientation = LinearLayout.VERTICAL
        azulejo.gravity = Gravity.CENTER
        azulejo.setBackgroundResource(R.drawable.bg_clave_azulejo)
        azulejo.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        if (icono != 0) {
            val dibujo = ImageView(this)
            dibujo.layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            dibujo.setImageResource(icono)
            dibujo.setColorFilter(ContextCompat.getColor(this, R.color.clave_text2))
            azulejo.addView(dibujo)
        }
        fila.addView(azulejo)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.setPadding(dp(16), 0, dp(8), 0)
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val nombreVista = TextView(this)
        nombreVista.text = nombre
        nombreVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        nombreVista.textSize = 16f
        columna.addView(nombreVista)

        if (detalle.isNotEmpty()) {
            val detalleVista = TextView(this)
            detalleVista.text = detalle
            detalleVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            detalleVista.textSize = 14f
            columna.addView(detalleVista)
        }
        fila.addView(columna)

        val numero = TextView(this)
        numero.text = cuantos.toString()
        numero.setTextColor(
            ContextCompat.getColor(
                this,
                if (cuantos == 0) R.color.clave_text2 else R.color.clave_text
            )
        )
        numero.textSize = 17f
        numero.setTypeface(numero.typeface, android.graphics.Typeface.BOLD)
        fila.addView(numero)

        if (accion != null) {
            val flecha = TextView(this)
            flecha.text = "›"
            flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            flecha.textSize = 18f
            flecha.setPadding(dp(8), 0, 0, 0)
            fila.addView(flecha)
        }
        return fila
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_FILAS = "categorias_filas"
        const val EXTRA_ICONOS = "categorias_iconos"
        const val EXTRA_ELECCION = "categorias_eleccion"

        /**
         * Cada fila es "sección|nombre|detalle|cuántos|acción". La acción va al
         * final y dice qué se abre al tocarla: "tipo:LOGIN", "boveda:Personal"
         * o "codigos". Los iconos van aparte, uno por fila.
         */
        fun intent(
            context: Context,
            filas: Array<String>,
            iconos: IntArray
        ): Intent = Intent(context, ClaveCategoriasActivity::class.java)
            .putExtra(EXTRA_FILAS, filas)
            .putExtra(EXTRA_ICONOS, iconos)
    }
}
