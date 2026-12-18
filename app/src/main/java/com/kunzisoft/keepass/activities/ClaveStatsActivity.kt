package com.kunzisoft.keepass.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.app.ClaveBarras

/**
 * Pantallas de seguridad, categorias y perfil. Reciben los datos ya contados
 * desde la lista, para no volver a abrir la boveda.
 *
 * Una fila con valor vacio es un titulo de seccion; una fila con etiqueta y
 * valor vacios es un separador.
 */
class ClaveStatsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_stats)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))

        findViewById<TextView>(R.id.stats_title).text =
            intent.getStringExtra(EXTRA_TITLE).orEmpty()
        findViewById<View>(R.id.stats_back).setOnClickListener { finish() }

        val container = findViewById<LinearLayout>(R.id.stats_container)
        intent.getStringArrayExtra(EXTRA_ROWS)?.forEach { raw ->
            val parts = raw.split("|", limit = 2)
            val label = parts.getOrElse(0) { "" }
            val value = parts.getOrElse(1) { "" }

            if (label.isEmpty() && value.isEmpty()) {
                val hueco = View(this)
                hueco.layoutParams = LinearLayout.LayoutParams(1, 40)
                container.addView(hueco)
                return@forEach
            }

            if (value.isEmpty()) {
                val seccion = TextView(this)
                seccion.text = label
                seccion.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
                // Encabezado de seccion: caption de Proton (12 sp).
                seccion.textSize = 12f
                seccion.setPadding(0, 20, 0, 12)
                seccion.setTextIsSelectable(false)
                container.addView(seccion)
                return@forEach
            }

            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(0, 22, 0, 22)

            val labelView = TextView(this)
            labelView.text = label
            labelView.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
            labelView.textSize = 16f
            labelView.maxLines = 1
            labelView.ellipsize = android.text.TextUtils.TruncateAt.END
            labelView.layoutParams =
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

            val valueView = TextView(this)
            valueView.text = value
            valueView.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            valueView.textSize = 14f
            valueView.maxLines = 1
            valueView.ellipsize = android.text.TextUtils.TruncateAt.END

            row.addView(labelView)
            row.addView(valueView)
            container.addView(row)
        }
    }

    companion object {
        private const val EXTRA_TITLE = "stats_title"
        private const val EXTRA_ROWS = "stats_rows"

        fun intent(context: Context, title: String, rows: Array<String>): Intent =
            Intent(context, ClaveStatsActivity::class.java)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ROWS, rows)
    }
}
