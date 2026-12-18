package com.kunzisoft.keepass.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.database.element.node.NodeId

/**
 * La lista de tipos de elemento, la que Proton abre al elegir "Más" en la hoja
 * de agregar.
 *
 * En Proton (CreateItemScreen.kt) esto no es una hoja: es una pantalla con su
 * "Empezar desde cero" arriba del todo y los tipos agrupados por Tecnología y
 * Finanzas, cada uno en su fila. Aquí se arma igual, en código, porque las
 * filas salen de la misma lista que usaba la hoja.
 */
class ClaveTiposActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val raiz = FrameLayout(this)
        raiz.id = R.id.clave_root
        raiz.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_bg))
        ClaveBarras.preparar(this, raiz)
        setContentView(raiz)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        raiz.addView(
            columna,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // La barra: cerrar en un círculo y el nombre de la pantalla al lado.
        val barra = LinearLayout(this)
        barra.orientation = LinearLayout.HORIZONTAL
        barra.gravity = Gravity.CENTER_VERTICAL
        barra.setPadding(dp(12), dp(8), dp(16), dp(8))

        val cerrar = ImageView(this)
        cerrar.layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        cerrar.setBackgroundResource(R.drawable.bg_vault_menu_circle)
        cerrar.setImageResource(R.drawable.ic_close_white_24dp)
        cerrar.setColorFilter(ContextCompat.getColor(this, R.color.clave_text))
        cerrar.setPadding(dp(14), dp(14), dp(14), dp(14))
        cerrar.contentDescription = "Cerrar"
        cerrar.setOnClickListener { finish() }
        barra.addView(cerrar)

        val titulo = TextView(this)
        titulo.text = "Elemento personalizado"
        titulo.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        titulo.textSize = 24f
        titulo.setTypeface(titulo.typeface, android.graphics.Typeface.BOLD)
        titulo.setPadding(dp(12), 0, 0, 0)
        titulo.layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        )
        barra.addView(titulo)
        columna.addView(barra)

        val desplazable = ScrollView(this)
        desplazable.isFillViewport = true
        val lista = LinearLayout(this)
        lista.orientation = LinearLayout.VERTICAL
        lista.setPadding(dp(16), dp(8), dp(16), dp(24))
        desplazable.addView(lista)
        columna.addView(
            desplazable,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        // "Empezar desde cero", arriba y a lo ancho, como Proton.
        val desdeCero = LinearLayout(this)
        desdeCero.orientation = LinearLayout.HORIZONTAL
        desdeCero.gravity = Gravity.CENTER
        desdeCero.setBackgroundResource(R.drawable.bg_field_clave)
        desdeCero.isClickable = true
        desdeCero.setPadding(0, dp(16), 0, dp(16))
        val lapiz = ImageView(this)
        lapiz.layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        lapiz.setImageResource(R.drawable.ic_mode_edit_white_24dp)
        lapiz.setColorFilter(ContextCompat.getColor(this, R.color.clave_accent_soft))
        lapiz.contentDescription = null
        desdeCero.addView(lapiz)
        val textoDesdeCero = TextView(this)
        textoDesdeCero.text = "Empezar desde cero"
        textoDesdeCero.setTextColor(ContextCompat.getColor(this, R.color.clave_accent_soft))
        textoDesdeCero.textSize = 16f
        textoDesdeCero.setPadding(dp(10), 0, 0, 0)
        desdeCero.addView(textoDesdeCero)
        desdeCero.setOnClickListener { abrir(ClaveFormularioActivity.TIPO_MAS) }
        lista.addView(
            desdeCero,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(18) }
        )

        // Los tipos, agrupados como en Proton: primero Tecnología, después
        // Finanzas. El que no tiene grupo es el de "Empezar desde cero".
        var grupoActual: String? = null
        ClaveAddSheet.secundarios.filter { it.grupo.isNotEmpty() }.forEach { tipo ->
            if (tipo.grupo != grupoActual) {
                grupoActual = tipo.grupo
                val encabezado = TextView(this)
                encabezado.text = tipo.grupo
                encabezado.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
                encabezado.textSize = 15f
                encabezado.setPadding(dp(4), dp(14), dp(4), dp(8))
                lista.addView(encabezado)
            }
            lista.addView(
                fila(tipo),
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            )
        }
    }

    /** Una fila de la lista: el icono del tipo y su nombre. */
    private fun fila(tipo: ClaveAddSheet.Tipo): View {
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(64)
        fila.setBackgroundResource(R.drawable.bg_field_clave)
        fila.isClickable = true
        fila.setPadding(dp(20), 0, dp(20), 0)

        val glifo = ImageView(this)
        glifo.layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
        glifo.setImageResource(tipo.icono)
        glifo.setColorFilter(ContextCompat.getColor(this, tipo.tinte))
        glifo.contentDescription = null
        fila.addView(glifo)

        val nombre = TextView(this)
        nombre.text = tipo.titulo
        nombre.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        nombre.textSize = 17f
        nombre.setPadding(dp(16), 0, 0, 0)
        fila.addView(nombre)

        fila.setOnClickListener { abrir(tipo.clave) }
        return fila
    }

    private fun abrir(clave: String) {
        startActivity(ClaveFormularioActivity.intent(this, clave, null, grupoId))
        finish()
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    private val grupoId: NodeId<*>?
        get() {
            @Suppress("DEPRECATION")
            return intent.getParcelableExtra(EXTRA_GRUPO) as? NodeId<*>
        }

    companion object {
        private const val EXTRA_GRUPO = "clave:grupo"

        fun intent(contexto: Context, grupo: NodeId<*>?): Intent =
            Intent(contexto, ClaveTiposActivity::class.java).apply {
                putExtra(EXTRA_GRUPO, grupo as android.os.Parcelable?)
            }
    }
}
