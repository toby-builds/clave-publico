package com.kunzisoft.keepass.app

import android.content.Context
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import java.io.File

/**
 * Restaurar en un teléfono nuevo con solo la contraseña.
 *
 * Baja la última copia cifrada del servidor, la abre con la llave que sale de
 * la contraseña y la deja donde el arranque la busca. Si la contraseña no es
 * la misma, el descifrado falla y no se escribe nada: no hay forma de dejar un
 * archivo a medias.
 */
object ClaveRestaurarUi {

    fun mostrar(contexto: Context, archivoDestino: File, alListo: (String) -> Unit) {
        val densidad = contexto.resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val caja = LinearLayout(contexto)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(20), dp(20), dp(20), dp(12))

        val titulo = TextView(contexto)
        titulo.text = "Restaurar desde el respaldo"
        titulo.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
        titulo.textSize = 18f
        titulo.setTypeface(titulo.typeface, android.graphics.Typeface.BOLD)
        caja.addView(titulo)

        val explicacion = TextView(contexto)
        explicacion.text = "Escribe la contraseña de la bóveda. De ella salen la llave y el " +
            "permiso; si es la de siempre, baja la última copia y la abre."
        explicacion.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        explicacion.textSize = 12f
        explicacion.setPadding(0, dp(6), 0, dp(10))
        caja.addView(explicacion)

        val contrasena = EditText(contexto)
        contrasena.hint = "Contraseña de la bóveda"
        contrasena.contentDescription = "Contraseña de la bóveda"
        contrasena.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        contrasena.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
        contrasena.setHintTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        contrasena.setBackgroundResource(R.drawable.bg_field_clave)
        contrasena.setPadding(dp(14), dp(12), dp(14), dp(12))
        caja.addView(contrasena)

        val estado = TextView(contexto)
        estado.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        estado.textSize = 12f
        estado.setPadding(0, dp(10), 0, 0)
        caja.addView(estado)

        val boton = Button(contexto)
        boton.text = "Restaurar"
        caja.addView(boton)

        val dialogo = android.app.Dialog(contexto, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)

        boton.setOnClickListener {
            val clave = contrasena.text.toString()
            if (clave.isEmpty()) {
                estado.text = "Escribe la contraseña."
                return@setOnClickListener
            }
            boton.isEnabled = false
            estado.text = "Bajando la última copia…"
            Thread {
                var mensaje: String
                var listo = false
                try {
                    val derivadas = ClaveRespaldo.derivar(clave)
                    val copia = ClaveRespaldo.pedirUltima(derivadas.permiso)
                    if (copia == null) {
                        mensaje = "No hay ninguna copia guardada para esa contraseña."
                    } else {
                        val cifrado = ClaveRespaldo.bajar(copia.url, copia.etag)
                        val claro = ClaveRespaldo.descifrar(cifrado, derivadas.llave)
                        if (copia.sha256.isNotEmpty() &&
                            copia.sha256 != ClaveRespaldo.sha256Hex(claro)
                        ) {
                            throw IllegalStateException("la huella del servidor no coincide con el archivo descargado")
                        }
                        // El archivo se escribe entero o no se escribe.
                        val temporal = File(archivoDestino.parentFile, archivoDestino.name + ".tmp")
                        temporal.writeBytes(claro)
                        if (temporal.renameTo(archivoDestino)) {
                            mensaje = "Restaurada la copia del " + copia.fecha + " (" + claro.size + " bytes)."
                            listo = true
                        } else {
                            temporal.delete()
                            mensaje = "No se pudo dejar el archivo en su sitio."
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("ClaveRestaurar", "fallo", e)
                    mensaje = "No se pudo restaurar: " + (e.message ?: "error")
                }
                (contexto as? android.app.Activity)?.runOnUiThread {
                    estado.text = mensaje
                    boton.isEnabled = true
                    android.util.Log.i("ClaveRestaurar", "resultado: " + mensaje)
                    if (listo) {
                        dialogo.dismiss()
                        alListo(clave)
                    }
                }
            }.start()
        }

        dialogo.setContentView(caja)
        dialogo.window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.window?.setGravity(android.view.Gravity.BOTTOM)
        dialogo.show()
    }
}
