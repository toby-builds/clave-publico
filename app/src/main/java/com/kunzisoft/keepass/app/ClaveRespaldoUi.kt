package com.kunzisoft.keepass.app

import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.database.ContextualDatabase
import java.security.MessageDigest

/**
 * La ventana del respaldo: automático, una copia al día.
 *
 * Ya no pide la contraseña: la llave quedó guardada envuelta por el chip de
 * seguridad del teléfono al abrir la bóveda. Aquí solo se ve cómo va, se puede
 * subir una copia en el momento, bajar la última y apagar el automático.
 */
object ClaveRespaldoUi {

    fun mostrar(contexto: Context, database: ContextualDatabase) {
        val densidad = contexto.resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val caja = LinearLayout(contexto)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(20), dp(20), dp(20), dp(12))

        val titulo = TextView(contexto)
        titulo.text = "Respaldo automático"
        titulo.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
        titulo.textSize = 18f
        titulo.setTypeface(titulo.typeface, android.graphics.Typeface.BOLD)
        caja.addView(titulo)

        if (ClaveRespaldoAuto.sincronizacionPausada()) {
            val aviso = TextView(contexto)
            aviso.text = "Sincronización en pausa hasta comparar la bóveda del teléfono y la del servidor. " +
                "Esta versión no consulta R2, no descarga ni fusiona copias, y no sube nada."
            aviso.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
            aviso.textSize = 14f
            aviso.setPadding(0, dp(16), 0, dp(20))
            caja.addView(aviso)

            val cerrarEnPausa = TextView(contexto)
            cerrarEnPausa.text = "Cerrar"
            cerrarEnPausa.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
            cerrarEnPausa.textSize = 13f
            cerrarEnPausa.setPadding(dp(4), dp(4), 0, dp(4))
            caja.addView(cerrarEnPausa)

            val dialogoEnPausa = android.app.Dialog(
                contexto, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar
            )
            cerrarEnPausa.setOnClickListener { dialogoEnPausa.dismiss() }
            dialogoEnPausa.setContentView(caja)
            dialogoEnPausa.window?.setLayout(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
            dialogoEnPausa.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
            dialogoEnPausa.window?.setGravity(android.view.Gravity.BOTTOM)
            dialogoEnPausa.show()
            return
        }

        // El interruptor, con su nombre y nada mas alrededor.
        val automatico = Switch(contexto)
        automatico.text = "Respaldo automático"
        automatico.isChecked = ClaveRespaldoAuto.activo(contexto)
        automatico.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
        automatico.textSize = 15f
        automatico.setPadding(0, dp(12), 0, dp(4))
        automatico.contentDescription = "Encender el respaldo automático"
        caja.addView(automatico)

        // Una sola linea: cuando fue la ultima copia.
        val ultima = TextView(contexto)
        ultima.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        ultima.textSize = 13f
        ultima.text = "Mirando la última copia…"
        ultima.setPadding(0, 0, 0, dp(12))
        caja.addView(ultima)

        // El ultimo intento, con lo que paso. Antes solo se veia la copia que
        // dice el servidor, asi que un intento que fallo no dejaba rastro.
        val intento = TextView(contexto)
        intento.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        intento.textSize = 12f
        intento.setPadding(0, 0, 0, dp(8))
        val horaIntento = ClaveRespaldoLlave.ultimoIntento(contexto)
        val quePaso = ClaveRespaldoLlave.ultimoResultado(contexto)
        intento.text = if (horaIntento.isEmpty()) {
            "Último intento: todavía ninguno"
        } else {
            "Último intento: " + horaIntento + " — " + quePaso
        }
        caja.addView(intento)

        val subir = Button(contexto)
        subir.text = "Subir ahora"
        caja.addView(subir)

        // Las copias que se guardaron aparte por un choque de copias. Sin esta
        // fila, "no se perdio nada" no sirve de nada: los archivos estaban ahi,
        // pero no habia forma de verlos ni de abrirlos desde la app.
        val aparte = TextView(contexto)
        aparte.setTextColor(ContextCompat.getColor(contexto, R.color.clave_accent_soft))
        aparte.textSize = 13f
        aparte.setPadding(dp(4), dp(10), 0, dp(4))
        aparte.contentDescription = "Copias aparte del respaldo"
        caja.addView(aparte)
        fun pintarAparte() {
            val copias = ClaveRespaldoAuto.copiasAparte(contexto)
            aparte.text = if (copias.isEmpty()) {
                "Copias aparte: ninguna"
            } else {
                "Copias aparte: " + copias.size + " (toca para verlas)"
            }
            aparte.setOnClickListener { mostrarCopiasAparte(contexto, copias) { pintarAparte() } }
        }
        pintarAparte()

        // Lo tecnico vive en otra pantalla, para que esto quede limpio.
        val detalles = TextView(contexto)
        detalles.text = "Detalles del respaldo"
        detalles.setTextColor(ContextCompat.getColor(contexto, R.color.clave_accent_soft))
        detalles.textSize = 13f
        detalles.setPadding(dp(4), dp(14), 0, dp(6))
        caja.addView(detalles)

        val cerrar = TextView(contexto)
        cerrar.text = "Cerrar"
        cerrar.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        cerrar.textSize = 13f
        cerrar.setPadding(dp(4), dp(4), 0, dp(4))
        caja.addView(cerrar)

        val dialogo = android.app.Dialog(
            contexto, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar
        )
        cerrar.setOnClickListener { dialogo.dismiss() }
        dialogo.setContentView(caja)
        dialogo.window?.setLayout(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.window?.setGravity(android.view.Gravity.BOTTOM)
        dialogo.show()

        // Cuando se pulsa SUBIR AHORA, la linea muestra lo que paso y se queda
        // ahi: antes la sobrescribia la consulta de la ultima copia y el aviso
        // de "Subida la copia del ..." desaparecia a los dos segundos.
        var resultadoManual = false

        /** Pregunta al servidor cual es la ultima copia y lo deja en la linea. */
        fun refrescarUltima(intentos: Int = 12) {
            Thread {
                val guardada = ClaveRespaldoLlave.cargar(contexto)
                if (guardada == null) {
                    (contexto as? android.app.Activity)?.runOnUiThread {
                        if (!resultadoManual) {
                            ultima.text = "Todavía no hay copia: se prepara al abrir la bóveda."
                        }
                    }
                    return@Thread
                }
                var texto = "Sin copias todavía."
                for (intento in 1..intentos) {
                    val copia = ClaveRespaldoAuto.ultimaCopia(contexto)
                    val dia = ClaveRespaldoLlave.ultimaSubida(contexto)
                    val fecha = conHora(
                        copia?.actualizado.orEmpty(),
                        copia?.fecha?.takeIf { it.isNotEmpty() } ?: dia
                    )
                    if (fecha.isNotEmpty()) {
                        texto = "Última copia: " + fecha
                        break
                    }
                    if (intento < intentos) Thread.sleep(3000)
                }
                val final = texto
                (contexto as? android.app.Activity)?.runOnUiThread {
                    if (!resultadoManual) ultima.text = final
                }
            }.start()
        }

        automatico.setOnCheckedChangeListener { _, encendido ->
            ClaveRespaldoAuto.activar(contexto, encendido)
            if (encendido) refrescarUltima()
        }

        subir.setOnClickListener {
            subir.isEnabled = false
            ultima.text = "Subiendo…"
            Thread {
                ClaveRespaldoAuto.reiniciarChoques(contexto)
                val salida = try {
                    ClaveRespaldoAuto.subir(contexto).mensaje
                } catch (e: Exception) {
                    android.util.Log.e("ClaveRespaldo", "fallo", e)
                    "No se pudo: " + (e.message ?: "error")
                }
                android.util.Log.i("ClaveRespaldo", salida)
                (contexto as? android.app.Activity)?.runOnUiThread {
                    subir.isEnabled = true
                    resultadoManual = true
                    ultima.text = salida
                }
            }.start()
        }

        detalles.setOnClickListener { mostrarDetalles(contexto) }
        refrescarUltima()
    }

    /**
     * "2026-12-16 21:53" a partir de la marca de tiempo del servidor, que viene
     * en UTC. Si no viene o no se entiende, se queda el dia del nombre.
     */
    private fun conHora(iso: String, dia: String): String {
        if (iso.isEmpty()) return dia
        // El servidor manda ISO ("2026-12-17T01:55:03.000Z"); se acepta tambien
        // el formato de cabecera HTTP por si algun dia vuelve asi.
        val intentos = listOf(
            "yyyy-MM-dd'T'HH:mm:ss" to iso.substringBefore('.').removeSuffix("Z"),
            "EEE, dd MMM yyyy HH:mm:ss zzz" to iso
        )
        for ((patron, texto) in intentos) {
            try {
                val entra = java.text.SimpleDateFormat(patron, java.util.Locale.US)
                entra.timeZone = java.util.TimeZone.getTimeZone("UTC")
                val momento = entra.parse(texto) ?: continue
                val sale = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                sale.timeZone = java.util.TimeZone.getDefault()
                return sale.format(momento)
            } catch (e: Exception) {
                // Se prueba el siguiente formato.
            }
        }
        return dia
    }

    /**
     * Lo tecnico: como se guarda la llave, que se sube y de donde se baja. Va
     * aparte para que la ventana del respaldo solo tenga lo que se usa.
     */
    /** La lista de copias aparte, con su fecha, para poder poner una. */
    private fun mostrarCopiasAparte(
        contexto: Context,
        copias: List<java.io.File>,
        alVolver: () -> Unit
    ) {
        if (copias.isEmpty()) {
            android.widget.Toast.makeText(
                contexto, "No hay copias aparte", android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        val nombres = copias.map { archivo ->
            archivo.name + "   (" + fecha(archivo.lastModified()) + ")"
        }.toTypedArray()
        com.google.android.material.dialog.MaterialAlertDialogBuilder(contexto, R.style.ClaveDialog)
            .setTitle("Copias aparte")
            .setItems(nombres) { _, cual -> confirmarRestaurar(contexto, copias[cual], alVolver) }
            .setNegativeButton("Cerrar", null)
            .create()
            .show()
    }

    private fun confirmarRestaurar(
        contexto: Context,
        archivo: java.io.File,
        alVolver: () -> Unit
    ) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(contexto, R.style.ClaveDialog)
            .setTitle("¿Poner esta copia en la bóveda?")
            .setMessage(
                archivo.name + ". La bóveda que hay ahora se guarda aparte antes de sustituirla."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Poner") { _, _ ->
                Thread {
                    val resultado = ClaveRespaldoAuto.restaurarAparte(contexto, archivo)
                    (contexto as? android.app.Activity)?.runOnUiThread {
                        android.widget.Toast.makeText(
                            contexto, resultado.mensaje, android.widget.Toast.LENGTH_LONG
                        ).show()
                        alVolver()
                    }
                }.start()
            }
            .create()
            .show()
    }

    private fun fecha(milisegundos: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
            .format(java.util.Date(milisegundos))

    private fun mostrarDetalles(contexto: Context) {
        val densidad = contexto.resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val caja = LinearLayout(contexto)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(20), dp(20), dp(20), dp(12))

        val titulo = TextView(contexto)
        titulo.text = "Detalles del respaldo"
        titulo.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text))
        titulo.textSize = 18f
        titulo.setTypeface(titulo.typeface, android.graphics.Typeface.BOLD)
        caja.addView(titulo)

        val explicacion = TextView(contexto)
        explicacion.text = "Se sube sola cuando la bóveda cambia y una vez al día como red, " +
            "cifrada con una llave que sale de tu contraseña. Esa llave se guarda protegida " +
            "por el chip de seguridad del teléfono: no se puede leer ni sacar, y no sirve en " +
            "otro aparato. Al servidor solo va el archivo cerrado, y se guarda una copia por " +
            "día de los últimos 20 días."
        explicacion.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        explicacion.textSize = 12f
        explicacion.setPadding(0, dp(8), 0, dp(12))
        caja.addView(explicacion)

        val estado = TextView(contexto)
        estado.setTextColor(ContextCompat.getColor(contexto, R.color.clave_text2))
        estado.textSize = 12f
        estado.setPadding(0, 0, 0, dp(12))
        estado.text = if (ClaveRespaldoLlave.hayLlave(contexto)) {
            "La llave del teléfono está guardada."
        } else {
            "La llave del teléfono todavía no está guardada: se prepara al abrir la bóveda."
        }
        caja.addView(estado)

        val bajar = Button(contexto)
        bajar.text = "Bajar la última"
        caja.addView(bajar)

        val cerrar = Button(contexto)
        cerrar.text = "Cerrar"
        caja.addView(cerrar)

        val dialogo = android.app.Dialog(
            contexto, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar
        )
        cerrar.setOnClickListener { dialogo.dismiss() }
        bajar.setOnClickListener {
            bajar.isEnabled = false
            estado.text = "Bajando…"
            Thread {
                val salida = try {
                    val bajada = ClaveRespaldoAuto.bajarUltima(contexto)
                    if (bajada == null) {
                        "No hay ninguna copia guardada."
                    } else {
                        val claro = bajada.first.readBytes()
                        "Bajada la copia del " + bajada.second + ": " + claro.size +
                            " bytes, con el mismo sha256 que la original (" +
                            huella(claro).take(12) + ")."
                    }
                } catch (e: Exception) {
                    android.util.Log.e("ClaveRespaldo", "fallo", e)
                    "No se pudo: " + (e.message ?: "error")
                }
                (contexto as? android.app.Activity)?.runOnUiThread {
                    estado.text = salida
                    bajar.isEnabled = true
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

    private fun huella(datos: ByteArray): String {
        val resumen = MessageDigest.getInstance("SHA-256").digest(datos)
        return resumen.joinToString("") { String.format("%02x", it) }
    }
}
