package com.kunzisoft.keepass.app

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import java.security.SecureRandom

/**
 * El generador de contraseñas, con la cara de Proton Pass.
 *
 * Arriba la contraseña generada, con su botón para otra y su insignia de
 * "Segura"; debajo el largo, los símbolos y las mayúsculas; y abajo, a lo ancho,
 * "Copiar y cerrar". Se usa desde el cajón y desde el formulario, para que no
 * haya que inventarse la contraseña a mano.
 */
object ClaveGenerador {

    private const val MINIMO = 12
    private const val MAXIMO = 40
    private const val POR_DEFECTO = 20
    private const val SIN_CONFUSION = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val SIMBOLOS = "!@#$%&*+-=?"

    /**
     * Palabras para la contraseña memorable, en español y sin tildes: se
     * escriben en cualquier teclado y no se confunden entre sí.
     */
    private val PALABRAS = arrayOf(
        "agua", "aire", "alba", "alto", "amigo", "ancla", "arbol", "arena",
        "barco", "blanco", "brisa", "buho", "cable", "calma", "campo", "canto",
        "caracol", "cedro", "cielo", "claro", "cobre", "colmillo", "coral", "costa",
        "delfin", "diente", "dulce", "duende", "eco", "enero", "estrella", "faro",
        "fiesta", "fuego", "gacela", "girasol", "gota", "granito", "hielo", "hoja",
        "hormiga", "hueso", "isla", "jardin", "jaula", "labio", "ladera", "lampara",
        "lento", "libro", "limon", "luna", "madera", "maiz", "mango", "mano",
        "marfil", "marea", "miel", "molino", "monte", "muro", "naranja", "nave",
        "nido", "nube", "nuez", "ola", "olivo", "oro", "oso", "pajaro",
        "palma", "panal", "papel", "pared", "piedra", "pino", "pluma", "pozo",
        "puente", "queso", "rama", "raton", "rayo", "reloj", "remo", "rio",
        "roble", "rosa", "rueda", "sal", "seda", "selva", "silla", "sol",
        "sombra", "taza", "techo", "tierra", "tigre", "tren", "trigo", "uva",
        "vapor", "vela", "verde", "viaje", "viento", "vidrio", "yeso", "zorro"
    )

    private const val PALABRAS_MEMORABLE = 4

    private val azar = SecureRandom()

    fun mostrar(contexto: Context, alUsar: (String) -> Unit) {
        val densidad = contexto.resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()
        fun color(id: Int) = ContextCompat.getColor(contexto, id)

        val caja = LinearLayout(contexto)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(20), dp(18), dp(20), dp(20))

        // Proton: el titulo de la hoja va centrado.
        val titulo = TextView(contexto)
        titulo.text = "Generar contraseña"
        titulo.setTextColor(color(R.color.clave_text))
        titulo.textSize = 20f
        titulo.typeface = Typeface.DEFAULT_BOLD
        titulo.gravity = Gravity.CENTER_HORIZONTAL
        caja.addView(titulo)

        // La contraseña va dentro de una tarjeta con borde, y al lado el boton
        // redondo de otra: antes era texto suelto y el boton "Otra" iba abajo.
        val filaValor = LinearLayout(contexto)
        filaValor.orientation = LinearLayout.HORIZONTAL
        filaValor.gravity = Gravity.CENTER_VERTICAL
        filaValor.setPadding(0, dp(16), 0, 0)

        val tarjetaValor = LinearLayout(contexto)
        tarjetaValor.orientation = LinearLayout.HORIZONTAL
        tarjetaValor.gravity = Gravity.CENTER_VERTICAL
        tarjetaValor.setBackgroundResource(R.drawable.bg_field_clave)
        tarjetaValor.setPadding(dp(14), dp(14), dp(10), dp(14))
        tarjetaValor.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val valor = TextView(contexto)
        valor.setTextColor(color(R.color.clave_text))
        valor.textSize = 20f
        valor.typeface = Typeface.MONOSPACE
        valor.setTextIsSelectable(true)
        // Dos lineas siempre: si la contraseña pasa de una a dos lineas, la
        // ventana cambiaba de alto y daba un salto. Con el hueco reservado,
        // no se mueve nada.
        valor.minLines = 2
        valor.maxLines = 2
        valor.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        tarjetaValor.addView(valor)

        val vistoBueno = ImageView(contexto)
        vistoBueno.layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
        vistoBueno.setImageResource(R.drawable.ic_shield_white_24dp)
        vistoBueno.setColorFilter(color(R.color.clave_verde))
        vistoBueno.contentDescription = null
        tarjetaValor.addView(vistoBueno)
        filaValor.addView(tarjetaValor)

        // El circulo de "otra", como el de Proton: redondo y del color de acento.
        val otra = ImageView(contexto)
        val ladoBoton = dp(48)
        val parametrosOtra = LinearLayout.LayoutParams(ladoBoton, ladoBoton)
        parametrosOtra.marginStart = dp(10)
        otra.layoutParams = parametrosOtra
        otra.setBackgroundResource(R.drawable.bg_circulo_clave)
        otra.setImageResource(R.drawable.ic_autorenew_white_24dp)
        otra.setColorFilter(color(R.color.clave_accent))
        otra.setPadding(dp(12), dp(12), dp(12), dp(12))
        otra.contentDescription = "Generar otra"
        filaValor.addView(otra)
        caja.addView(filaValor)

        // La insignia de segura, con su escudo, como Proton; antes era una
        // pildora verde que parecia un boton.
        val filaSegura = LinearLayout(contexto)
        filaSegura.orientation = LinearLayout.HORIZONTAL
        filaSegura.gravity = Gravity.CENTER
        filaSegura.setPadding(0, dp(10), 0, 0)
        val escudo = ImageView(contexto)
        escudo.layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
        escudo.setImageResource(R.drawable.ic_shield_white_24dp)
        escudo.setColorFilter(color(R.color.clave_verde))
        escudo.contentDescription = null
        filaSegura.addView(escudo)
        val insignia = TextView(contexto)
        insignia.text = "Segura"
        insignia.setTextColor(color(R.color.clave_verde))
        insignia.textSize = 14f
        insignia.setPadding(dp(6), 0, 0, 0)
        filaSegura.addView(insignia)
        caja.addView(filaSegura)

        // El ojo: la contraseña se puede tapar, como en la ficha de la entrada.
        var aLaVista = true
        val ojo = TextView(contexto)
        ojo.text = "Ocultar"
        ojo.setTextColor(color(R.color.clave_accent_soft))
        ojo.textSize = 13f
        ojo.setPadding(0, dp(8), 0, 0)
        ojo.gravity = Gravity.END
        ojo.isClickable = true
        ojo.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        caja.addView(ojo)

        // El tipo, como Proton: la etiqueta a la izquierda y una pildora con
        // flecha a la derecha que abre las dos opciones.
        var memorable = false
        val filaTipo = LinearLayout(contexto)
        filaTipo.orientation = LinearLayout.HORIZONTAL
        filaTipo.gravity = Gravity.CENTER_VERTICAL
        filaTipo.setPadding(0, dp(14), 0, dp(6))
        val etiquetaTipo = TextView(contexto)
        etiquetaTipo.text = "Tipo"
        etiquetaTipo.setTextColor(color(R.color.clave_text))
        etiquetaTipo.textSize = 15f
        etiquetaTipo.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        filaTipo.addView(etiquetaTipo)
        val pildoraTipo = TextView(contexto)
        pildoraTipo.setTextColor(color(R.color.clave_accent_text))
        pildoraTipo.textSize = 14f
        pildoraTipo.typeface = Typeface.DEFAULT_BOLD
        pildoraTipo.setBackgroundResource(R.drawable.bg_pildora_acento)
        pildoraTipo.setPadding(dp(14), dp(8), dp(14), dp(8))
        filaTipo.addView(pildoraTipo)
        caja.addView(filaTipo)

        val largoEtiqueta = TextView(contexto)
        largoEtiqueta.setTextColor(color(R.color.clave_text))
        largoEtiqueta.textSize = 15f
        largoEtiqueta.minLines = 1
        largoEtiqueta.maxLines = 1

        val largo = SeekBar(contexto)
        largo.max = MAXIMO - MINIMO
        largo.progress = POR_DEFECTO - MINIMO
        largo.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        // El largo, en una fila con su nombre a la izquierda, como Proton.
        val filaSlider = LinearLayout(contexto)
        filaSlider.orientation = LinearLayout.HORIZONTAL
        filaSlider.gravity = Gravity.CENTER_VERTICAL
        filaSlider.setPadding(0, dp(8), 0, 0)
        filaSlider.addView(largoEtiqueta)
        filaSlider.addView(largo)
        caja.addView(filaSlider)

        fun interruptor(texto: String, encendido: Boolean): Switch {
            // La fila con el nombre a la izquierda y el interruptor a la
            // derecha, que es donde Proton lo pone.
            val fila = LinearLayout(contexto)
            fila.orientation = LinearLayout.HORIZONTAL
            fila.gravity = Gravity.CENTER_VERTICAL
            fila.setPadding(0, dp(6), 0, dp(6))
            val nombre = TextView(contexto)
            nombre.text = texto
            nombre.setTextColor(color(R.color.clave_text))
            nombre.textSize = 15f
            nombre.layoutParams =
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            fila.addView(nombre)
            val switch = Switch(contexto)
            switch.isChecked = encendido
            switch.contentDescription = texto
            fila.addView(switch)
            caja.addView(fila)
            return switch
        }
        val simbolos = interruptor("Símbolos", true)
        val mayusculas = interruptor("Mayúsculas", true)

        fun generar() {
            if (memorable) {
                val partes = mutableListOf<String>()
                repeat(PALABRAS_MEMORABLE) {
                    partes.add(PALABRAS[azar.nextInt(PALABRAS.size)])
                }
                partes.add((10 + azar.nextInt(90)).toString())
                val frase = partes.joinToString("-")
                valor.tag = frase
                valor.text = if (aLaVista) frase else "•".repeat(frase.length)
                largoEtiqueta.text = PALABRAS_MEMORABLE.toString() + " palabras"
                android.util.Log.i("ClaveGenerador", "generada memorable palabras=" + PALABRAS_MEMORABLE)
                return
            }
            val cuantos = MINIMO + largo.progress
            val letras = if (mayusculas.isChecked) SIN_CONFUSION else SIN_CONFUSION.lowercase()
            val alfabeto = if (simbolos.isChecked) letras + SIMBOLOS else letras
            val salida = StringBuilder()
            for (i in 0 until cuantos) {
                salida.append(alfabeto[azar.nextInt(alfabeto.length)])
            }
            valor.tag = salida.toString()
            valor.text = if (aLaVista) salida.toString() else "•".repeat(salida.length)
            largoEtiqueta.text = cuantos.toString() + " caracteres"
            android.util.Log.i("ClaveGenerador", "generada largo=" + cuantos)
        }

        fun pintarTipo() {
            pildoraTipo.text = if (memorable) "Contraseña memorable ⌄" else "Contraseña aleatoria ⌄"
        }
        fun elegirTipo(nuevo: Boolean) {
            memorable = nuevo
            pintarTipo()
            // Se ocultan, no se quitan: asi el hueco se queda y la ventana no
            // encoge al pasar a Memorable.
            val visible = if (memorable) android.view.View.INVISIBLE else android.view.View.VISIBLE
            largo.visibility = visible
            simbolos.visibility = visible
            mayusculas.visibility = visible
            generar()
        }
        pildoraTipo.isClickable = true
        pildoraTipo.setOnClickListener {
            val opciones = arrayOf("Contraseña aleatoria", "Contraseña memorable")
            com.google.android.material.dialog.MaterialAlertDialogBuilder(
                contexto, R.style.ClaveDialog
            )
                .setTitle("Tipo de contraseña")
                .setItems(opciones) { _, cual -> elegirTipo(cual == 1) }
                .show()
        }
        pintarTipo()

        ojo.setOnClickListener {
            aLaVista = !aLaVista
            ojo.text = if (aLaVista) "Ocultar" else "Ver"
            val real = valor.tag as? String ?: ""
            valor.text = if (aLaVista) real else "•".repeat(real.length)
        }
        largo.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            // Arrastrando solo cambia la etiqueta; la contraseña se genera al
            // soltar la barra. Antes se generaba en cada tiron.
            override fun onProgressChanged(barra: SeekBar?, valorBarra: Int, delUsuario: Boolean) {
                largoEtiqueta.text = (MINIMO + largo.progress).toString() + " caracteres"
            }
            override fun onStartTrackingTouch(barra: SeekBar?) {}
            override fun onStopTrackingTouch(barra: SeekBar?) {
                generar()
            }
        })
        simbolos.setOnCheckedChangeListener { _, _ -> generar() }
        mayusculas.setOnCheckedChangeListener { _, _ -> generar() }
        otra.setOnClickListener { generar() }

        val copiar = TextView(contexto)
        copiar.text = "Copiar y cerrar"
        copiar.gravity = Gravity.CENTER
        copiar.setTextColor(color(R.color.clave_accent_text))
        copiar.textSize = 15f
        copiar.typeface = Typeface.DEFAULT_BOLD
        copiar.setBackgroundResource(R.drawable.bg_pildora_acento)
        copiar.setPadding(0, dp(14), 0, dp(14))
        copiar.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) }
        caja.addView(copiar)

        val dialogo = Dialog(contexto, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        copiar.setOnClickListener {
            val texto = (valor.tag as? String) ?: valor.text.toString()
            try {
                val portapapeles = contexto.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                portapapeles.setPrimaryClip(ClipData.newPlainText("Contraseña", texto))
                Toast.makeText(contexto, "Contraseña copiada", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                android.util.Log.e("ClaveGenerador", "No se pudo copiar", e)
            }
            alUsar(texto)
            dialogo.dismiss()
        }

        dialogo.setContentView(caja)
        dialogo.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.window?.setGravity(Gravity.BOTTOM)
        generar()
        dialogo.show()
    }
}
