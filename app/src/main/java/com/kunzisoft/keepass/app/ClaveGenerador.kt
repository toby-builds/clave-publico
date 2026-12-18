package com.kunzisoft.keepass.app

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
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

        val caja = LinearLayout(contexto)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(20), dp(20), dp(20), dp(12))

        val titulo = TextView(contexto)
        titulo.text = "Generar contraseña"
        titulo.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
        // Encabezado de Proton (headline, 20 sp).
        titulo.textSize = 20f
        titulo.typeface = Typeface.DEFAULT_BOLD
        caja.addView(titulo)

        val valor = TextView(contexto)
        valor.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
        valor.textSize = 22f
        valor.typeface = Typeface.MONOSPACE
        valor.setPadding(0, dp(18), 0, dp(6))
        valor.setTextIsSelectable(true)
        // Dos lineas siempre: si la contraseña pasa de una a dos lineas, la
        // ventana cambiaba de alto y daba un salto. Con el hueco reservado,
        // no se mueve nada.
        valor.minLines = 2
        valor.maxLines = 2
        caja.addView(valor)

        // El ojo: la contraseña se puede tapar, como en Proton.
        var aLaVista = true
        val ojo = TextView(contexto)
        ojo.text = "Ocultar"
        ojo.setTextColor(ContextCompat.getColor(contexto, R.color.clave_accent_soft))
        ojo.textSize = 14f
        ojo.setPadding(0, 0, 0, dp(8))
        ojo.isClickable = true
        ojo.setOnClickListener {
            aLaVista = !aLaVista
            ojo.text = if (aLaVista) "Ocultar" else "Ver"
            val real = valor.tag as? String ?: ""
            valor.text = if (aLaVista) real else "•".repeat(real.length)
        }
        caja.addView(ojo)

        val insignia = TextView(contexto)
        insignia.text = "Segura"
        insignia.setTextColor(ContextCompat.getColor(contexto, R.color.clave_verde))
        insignia.textSize = 14f
        insignia.setBackgroundResource(R.drawable.bg_pildora_verde)
        insignia.setPadding(dp(10), dp(4), dp(10), dp(4))
        caja.addView(insignia)

        // El tipo, como Proton: aleatoria o memorable.
        var memorable = false
        val tipos = LinearLayout(contexto)
        tipos.orientation = LinearLayout.HORIZONTAL
        tipos.setPadding(0, dp(16), 0, 0)
        val aleatoriaVista = TextView(contexto)
        aleatoriaVista.text = "Aleatoria"
        aleatoriaVista.textSize = 14f
        val memorableVista = TextView(contexto)
        memorableVista.text = "Memorable"
        memorableVista.textSize = 14f
        fun pintarTipos() {
            aleatoriaVista.setTextColor(
                ContextCompat.getColor(
                    contexto,
                    if (memorable) R.color.clave_text2 else R.color.clave_accent
                )
            )
            memorableVista.setTextColor(
                ContextCompat.getColor(
                    contexto,
                    if (memorable) R.color.clave_accent else R.color.clave_text2
                )
            )
        }
        aleatoriaVista.setPadding(0, dp(4), dp(20), dp(4))
        memorableVista.setPadding(0, dp(4), 0, dp(4))
        tipos.addView(aleatoriaVista)
        tipos.addView(memorableVista)
        caja.addView(tipos)

        val largoEtiqueta = TextView(contexto)
        largoEtiqueta.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        largoEtiqueta.textSize = 13f
        largoEtiqueta.minLines = 1
        largoEtiqueta.maxLines = 1
        largoEtiqueta.setPadding(0, dp(18), 0, dp(4))
        caja.addView(largoEtiqueta)

        val largo = SeekBar(contexto)
        largo.max = MAXIMO - MINIMO
        largo.progress = POR_DEFECTO - MINIMO
        caja.addView(largo)

        fun interruptor(texto: String, encendido: Boolean): Switch {
            val switch = Switch(contexto)
            switch.text = texto
            switch.isChecked = encendido
            switch.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
            switch.textSize = 15f
            caja.addView(switch)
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
                largoEtiqueta.text = "Cuatro palabras y un número"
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
            largoEtiqueta.text = "Largo: " + cuantos + " caracteres"
            android.util.Log.i("ClaveGenerador", "generada largo=" + cuantos)
        }

        aleatoriaVista.setOnClickListener {
            memorable = false
            pintarTipos()
            largo.visibility = android.view.View.VISIBLE
            simbolos.visibility = android.view.View.VISIBLE
            mayusculas.visibility = android.view.View.VISIBLE
            generar()
        }
        memorableVista.setOnClickListener {
            memorable = true
            pintarTipos()
            // Se ocultan, no se quitan: asi el hueco se queda y la ventana no
            // encoge al pasar a Memorable.
            largo.visibility = android.view.View.INVISIBLE
            simbolos.visibility = android.view.View.INVISIBLE
            mayusculas.visibility = android.view.View.INVISIBLE
            generar()
        }
        pintarTipos()
        largo.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            // Arrastrando solo cambia la etiqueta; la contraseña se genera al
            // soltar la barra. Antes se generaba en cada tiron.
            override fun onProgressChanged(barra: SeekBar?, valorBarra: Int, delUsuario: Boolean) {
                largoEtiqueta.text = "Largo: " + (MINIMO + largo.progress) + " caracteres"
            }
            override fun onStartTrackingTouch(barra: SeekBar?) {}
            override fun onStopTrackingTouch(barra: SeekBar?) {
                generar()
            }
        })
        simbolos.setOnCheckedChangeListener { _, _ -> generar() }
        mayusculas.setOnCheckedChangeListener { _, _ -> generar() }

        val otra = Button(contexto)
        otra.text = "Otra"
        otra.setOnClickListener { generar() }
        caja.addView(otra)

        val copiar = Button(contexto)
        copiar.text = "Copiar y cerrar"
        copiar.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) }
        copiar.setBackgroundResource(R.drawable.bg_pildora_acento)
        copiar.setTextColor(ContextCompat.getColor(contexto, R.color.clave_accent_text))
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
