package com.kunzisoft.keepass.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.app.ClaveAjustes
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveDosPasos
import com.kunzisoft.keepass.app.ClaveIconos
import com.kunzisoft.keepass.otp.OtpElement

/**
 * La pantalla de códigos, como la de Proton Pass.
 *
 * Una lista con todas las entradas que tienen código de dos pasos, su cuenta y
 * el código vivo a la derecha, que se refresca solo. Arriba, cuántos hay, y un
 * buscador. Tocar una fila copia el código.
 */
class ClaveCodigosActivity : AppCompatActivity() {

    private val tic = Handler(Looper.getMainLooper())
    private var todas = listOf<Codigo>()
    private var pintadas = mutableListOf<Fila>()
    private var lista: LinearLayout? = null
    private var buscar: EditText? = null

    private class Codigo(val titulo: String, val cuenta: String, val secreto: String)

    private class Fila(
        val elemento: OtpElement,
        val codigo: TextView,
        val segundos: TextView,
        val barra: View,
        val ancho: Int,
        val copiar: () -> Unit
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_codigos)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))

        lista = findViewById(R.id.codigos_lista)
        buscar = findViewById(R.id.codigos_buscar)
        findViewById<View>(R.id.codigos_back).setOnClickListener { finish() }

        todas = (intent.getStringArrayExtra(EXTRA_CODIGOS) ?: emptyArray()).mapNotNull { raw ->
            val partes = raw.split("|", limit = 3)
            if (partes.size < 3) return@mapNotNull null
            Codigo(partes[0], partes[1], partes[2])
        }
        // Antes la pastilla enseñaba un número suelto ("18") y se leía como una
        // cuenta atrás. Ahora dice lo que es: cuántos códigos hay.
        findViewById<TextView>(R.id.codigos_cuenta).text =
            if (todas.size == 1) "1 código" else todas.size.toString() + " códigos"

        buscar?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { pintar() }
            override fun afterTextChanged(s: Editable?) {}
        })

        pintar()
    }

    /** Arma la lista con lo que pase el buscador. */
    private fun pintar() {
        val caja = lista ?: return
        caja.removeAllViews()
        pintadas.clear()
        tic.removeCallbacksAndMessages(null)

        val consulta = buscar?.text?.toString()?.trim()?.lowercase().orEmpty()
        val visibles = todas.filter {
            consulta.isEmpty() ||
                it.titulo.lowercase().contains(consulta) ||
                it.cuenta.lowercase().contains(consulta)
        }
        if (visibles.isEmpty()) {
            val vacio = TextView(this)
            vacio.text = if (todas.isEmpty()) {
                "Todavía no hay ningún código. Añade uno con un QR o en una entrada."
            } else {
                "Ningún código coincide con la búsqueda."
            }
            vacio.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            vacio.textSize = 15f
            vacio.setPadding(dp(16), dp(24), dp(16), 0)
            caja.addView(vacio)
            return
        }

        visibles.forEachIndexed { i, item ->
            val elemento = ClaveDosPasos.elemento(item.secreto)
            if (elemento == null) return@forEachIndexed
            if (i > 0) caja.addView(separador())
            caja.addView(fila(item, elemento))
        }
        refrescar()
        tic.postDelayed(object : Runnable {
            override fun run() {
                refrescar()
                tic.postDelayed(this, 1000)
            }
        }, 1000)
    }

    private fun fila(item: Codigo, elemento: OtpElement): View {
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(64)
        fila.setPadding(dp(8), dp(6), dp(8), dp(6))

        val avatar = ImageView(this)
        val lado = dp(40)
        avatar.layoutParams = LinearLayout.LayoutParams(lado, lado)
        avatar.setImageBitmap(
            ClaveIconos.letraBitmap(item.titulo, lado, ClaveIconos.color(item.titulo))
        )
        fila.addView(avatar)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        columna.setPadding(dp(16), 0, dp(8), 0)
        val titulo = TextView(this)
        titulo.text = item.titulo
        titulo.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        titulo.textSize = 16f
        titulo.maxLines = 1
        val cuenta = TextView(this)
        cuenta.text = item.cuenta
        cuenta.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        cuenta.textSize = 14f
        cuenta.maxLines = 1
        columna.addView(titulo)
        columna.addView(cuenta)
        fila.addView(columna)

        // A la derecha, el código con su cuenta atrás debajo: los segundos que
        // le quedan y una barra fina que se vacía, como en Proton.
        val derecha = LinearLayout(this)
        derecha.orientation = LinearLayout.VERTICAL
        derecha.gravity = Gravity.END

        val codigo = TextView(this)
        codigo.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        codigo.textSize = 19f
        codigo.typeface = android.graphics.Typeface.MONOSPACE
        derecha.addView(codigo)

        val anchoBarra = dp(72)
        val marco = FrameLayout(this)
        marco.layoutParams = LinearLayout.LayoutParams(anchoBarra, dp(3)).apply {
            topMargin = dp(5)
        }
        marco.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_border))
        val barra = View(this)
        barra.layoutParams = LinearLayout.LayoutParams(anchoBarra, dp(3))
        barra.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_accent_soft))
        marco.addView(barra)
        derecha.addView(marco)

        val segundos = TextView(this)
        segundos.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        segundos.textSize = 11f
        segundos.gravity = Gravity.END
        segundos.setPadding(0, dp(3), 0, 0)
        derecha.addView(segundos)

        fila.addView(derecha)

        val copiar = {
            copiarCodigo(String(elemento.tokenFormatted).replace(" ", ""))
            Unit
        }
        fila.setOnClickListener { copiar() }
        pintadas.add(Fila(elemento, codigo, segundos, barra, anchoBarra, copiar))
        return fila
    }

    private fun refrescar() {
        pintadas.forEach { fila ->
            try {
                fila.codigo.text = String(fila.elemento.tokenFormatted).replace(" ", " · ")
            } catch (e: Exception) {
                fila.codigo.text = "······"
            }
            val quedan = try {
                fila.elemento.secondsRemaining
            } catch (e: Exception) {
                0
            }
            val periodo = try {
                fila.elemento.period
            } catch (e: Exception) {
                30
            }
            fila.segundos.text = quedan.toString() + " s"
            fila.segundos.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (quedan <= 5) R.color.clave_peligro else R.color.clave_text2
                )
            )
            val ancho = (fila.ancho * quedan / periodo.coerceAtLeast(1)).coerceIn(0, fila.ancho)
            (fila.barra.layoutParams as? LinearLayout.LayoutParams)?.let { parametros ->
                parametros.width = ancho
                fila.barra.layoutParams = parametros
            }
        }
    }

    private fun separador(): View {
        val linea = View(this)
        linea.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        linea.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_border))
        val margen = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
        margen.leftMargin = dp(64)
        linea.layoutParams = margen
        return linea
    }

    private fun copiarCodigo(valor: String) {
        if (valor.isEmpty()) return
        try {
            val portapapeles = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            portapapeles.setPrimaryClip(ClipData.newPlainText("Código", valor))
            Toast.makeText(this, "Código copiado", Toast.LENGTH_SHORT).show()
            val segundos = ClaveAjustes.segundosPortapapeles(this)
            if (segundos > 0) {
                tic.postDelayed({
                    try {
                        portapapeles.setPrimaryClip(ClipData.newPlainText("", ""))
                    } catch (e: Exception) {
                        android.util.Log.w("ClaveCodigos", "No se pudo limpiar", e)
                    }
                }, segundos * 1000L)
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveCodigos", "No se pudo copiar", e)
        }
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        tic.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_CODIGOS = "codigos"

        fun intent(context: Context, codigos: Array<String>): Intent =
            Intent(context, ClaveCodigosActivity::class.java).apply {
                putExtra(EXTRA_CODIGOS, codigos)
            }
    }
}
