package com.kunzisoft.keepass.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.legacy.DatabaseActivity
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveExportar
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.app.ClaveRespaldoUi
import com.kunzisoft.keepass.database.ContextualDatabase

/**
 * El respaldo de la bóveda, con las dos cosas que ya hacía el cajón.
 *
 * Estaban en el cajón y en Proton no hay respaldo: todo vive en su nube. Aquí
 * la bóveda es un archivo en el teléfono, así que el respaldo no puede
 * desaparecer: se muda a Ajustes, que es donde Proton tiene lo de la bóveda
 * (Ajustes > La bóveda). Esta pantalla es la que abre esa fila.
 */
class ClaveRespaldoActivity : DatabaseActivity() {

    override val mostrarProgreso: Boolean = false
    override fun applyCustomStyle(): Boolean = false

    private var database: ContextualDatabase? = null

    private val elegirDestino =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { destino ->
            if (destino == null) return@registerForActivityResult
            val base = database
            if (base == null) {
                aviso("La bóveda no está abierta")
                return@registerForActivityResult
            }
            // Se escribe la bóveda primero, para que la copia lleve lo último.
            val guardada = ClaveGuardado.guardar(this, base)
            val copiada = ClaveExportar.copiar(this, base, destino)
            android.util.Log.i(
                "ClaveRespaldo", "copia guardada=" + guardada + " copiada=" + copiada
            )
            aviso(
                if (copiada) "Copia guardada" else "No se pudo guardar la copia"
            )
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
        titulo.text = "Respaldo"
        titulo.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        titulo.textSize = 28f
        titulo.setTypeface(titulo.typeface, android.graphics.Typeface.BOLD)
        titulo.setPadding(dp(8), 0, 0, 0)
        titulo.layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        )
        barra.addView(titulo)
        raiz.addView(barra)

        val contenido = LinearLayout(this)
        contenido.orientation = LinearLayout.VERTICAL
        contenido.setPadding(dp(16), dp(8), dp(16), dp(24))
        raiz.addView(contenido)

        contenido.addView(
            fila(
                "Guardar una copia en el teléfono",
                "Un archivo .kdbx; eliges dónde (Descargas, Drive, Dropbox)"
            ) {
                elegirDestino.launch(ClaveExportar.nombreSugerido())
            }
        )
        contenido.addView(
            fila(
                "Respaldo automático",
                "Una copia al día, cifrada con tu contraseña"
            ) {
                val base = database
                if (base == null) aviso("La bóveda no está abierta")
                else ClaveRespaldoUi.mostrar(this, base)
            }
        )

        val nota = TextView(this)
        nota.text = "La copia sale cifrada con tu contraseña: sin ella no se puede abrir, " +
            "ni por ti ni por nadie."
        nota.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        nota.textSize = 13f
        nota.setPadding(dp(4), dp(14), dp(4), 0)
        contenido.addView(nota)
    }

    /** Una fila de la pantalla: su nombre, su frase y la flecha. */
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
        columna.addView(nombreVista)

        val detalleVista = TextView(this)
        detalleVista.text = detalle
        detalleVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        detalleVista.textSize = 14f
        detalleVista.setPadding(0, dp(2), 0, 0)
        columna.addView(detalleVista)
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

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        this.database = database
    }

    private fun aviso(texto: String) {
        android.widget.Toast.makeText(this, texto, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, ClaveRespaldoActivity::class.java)
    }
}
