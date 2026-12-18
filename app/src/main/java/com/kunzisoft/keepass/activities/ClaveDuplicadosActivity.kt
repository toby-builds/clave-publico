package com.kunzisoft.keepass.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.legacy.DatabaseActivity
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveCriterio
import com.kunzisoft.keepass.app.ClaveDosPasos
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.element.Entry
import com.kunzisoft.keepass.database.element.Group

/**
 * Los elementos repetidos de la boveda, agrupados y con vista previa.
 *
 * Se repiten dos cosas: el mismo codigo de dos pasos en dos entradas (el mismo
 * secreto guardado dos veces) y el mismo titulo con el mismo usuario cuando
 * ademas comparten el secreto de dos pasos, o a una de las dos le falta.
 *
 * Esta pantalla no elige nada sola: ensena las dos entradas lado a lado, con su
 * nombre, su usuario y si el secreto es distinto, y Toby marca cual se va. Lo
 * que se manda va a la Papelera, de donde se puede recuperar.
 */
class ClaveDuplicadosActivity : DatabaseActivity() {

    private lateinit var grupos: LinearLayout
    private lateinit var resumen: TextView
    private lateinit var boton: TextView

    /** Lo que Toby marco en cada grupo. Null es "no se va ninguno". */
    private val elegidos = LinkedHashMap<String, Entry>()

    /** El boton de cada entrada, para marcarlo al tocar su fila. */
    private val botonesDe = LinkedHashMap<Entry, RadioButton>()

    private var cargado = false

    override val mostrarProgreso: Boolean = false
    override fun applyCustomStyle(): Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_duplicados)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))
        grupos = findViewById(R.id.duplicados_grupos)
        resumen = findViewById(R.id.duplicados_resumen)
        boton = findViewById(R.id.duplicados_borrar)
        findViewById<View>(R.id.duplicados_volver).setOnClickListener { finish() }
        boton.setOnClickListener { confirmar() }
        boton.visibility = View.GONE
    }

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        if (cargado) return
        cargado = true
        calcular(database)
    }

    /** Busca los repetidos y los pinta. No modifica nada. */
    private fun calcular(database: ContextualDatabase) {
        grupos.removeAllViews()
        elegidos.clear()
        botonesDe.clear()
        val raiz = database.rootGroup ?: run {
            resumen.text = "La bóveda todavía no está abierta."
            return
        }
        val papelera = try {
            database.recycleBin
        } catch (e: Exception) {
            null
        }
        val vivas = mutableListOf<Entry>()
        recorrer(raiz, papelera, vivas)

        // 1. El mismo codigo de dos pasos dos veces.
        val porSecreto = LinkedHashMap<String, MutableList<Entry>>()
        vivas.forEach { entrada ->
            val secreto = secretoDe(entrada)
            if (secreto.isNotEmpty()) {
                porSecreto.getOrPut(secreto) { mutableListOf() }.add(entrada)
            }
        }
        // 2. El mismo titulo con el mismo usuario, y el secreto igual o ausente
        //    en alguna de las dos. Dos entradas del mismo correo con secretos
        //    distintos no son repetidas.
        val porTitulo = LinkedHashMap<String, MutableList<Entry>>()
        vivas.forEach { entrada ->
            val clave = ClaveCriterio.claveTitulo(entrada.title, entrada.username)
            porTitulo.getOrPut(clave) { mutableListOf() }.add(entrada)
        }

        var nGrupos = 0
        porSecreto.forEach { (secreto, lista) ->
            if (lista.size > 1) {
                nGrupos++
                pintarGrupo(
                    "Mismo código de dos pasos",
                    secreto.take(4) + "…" + secreto.takeLast(4),
                    lista
                )
            }
        }
        porTitulo.forEach { (_, lista) ->
            if (lista.size < 2) return@forEach
            agruparPorSecreto(lista).forEach { mismo ->
                nGrupos++
                val primera = mismo.first()
                pintarGrupo(
                    "Mismo nombre y usuario",
                    primera.title + " · " + primera.username.ifEmpty { "(sin usuario)" },
                    mismo
                )
            }
        }

        resumen.text = if (nGrupos == 0) {
            "No hay nada repetido en esta bóveda."
        } else {
            "$nGrupos " + (if (nGrupos == 1) "grupo con repetidos" else "grupos con repetidos") +
                " · elige qué se va de cada uno"
        }
        actualizarBoton()
        android.util.Log.i("ClaveDuplicados", "grupos=" + nGrupos)
    }

    /**
     * Parte una lista de entradas con el mismo titulo y usuario en grupos que de
     * verdad se repiten: los que comparten secreto, o los que lo tienen vacio.
     */
    private fun agruparPorSecreto(lista: List<Entry>): List<List<Entry>> {
        val montones = mutableListOf<MutableList<Entry>>()
        lista.forEach { entrada ->
            val secreto = secretoDe(entrada)
            val destino = montones.firstOrNull { monton ->
                val otro = secretoDe(monton.first())
                otro.isEmpty() || secreto.isEmpty() || otro == secreto
            }
            if (destino != null) destino.add(entrada) else montones.add(mutableListOf(entrada))
        }
        return montones.filter { it.size > 1 }
    }

    /** Recorre los grupos y junta las entradas vivas (sin papelera ni plantillas). */
    private fun recorrer(
        grupo: Group,
        papelera: Group?,
        salida: MutableList<Entry>
    ) {
        if (papelera != null && grupo == papelera) return
        try {
            grupo.getChildEntries().forEach { entrada -> salida.add(entrada) }
        } catch (e: Exception) {
            android.util.Log.w("ClaveDuplicados", "No se pudieron leer las entradas", e)
        }
        try {
            grupo.getChildGroups().forEach { hijo -> recorrer(hijo, papelera, salida) }
        } catch (e: Exception) {
            android.util.Log.w("ClaveDuplicados", "No se pudieron leer los grupos", e)
        }
    }

    /** El secreto Base32 de la entrada, venga como enlace o como semilla vieja. */
    private fun secretoDe(entrada: Entry): String {
        return try {
            val campo = entrada.getExtraFields().firstOrNull {
                it.name == ClaveDosPasos.CAMPO || it.name == "TOTP Seed"
            } ?: return ""
            val valor = campo.protectedValue.toString()
            if (valor.isBlank()) return ""
            val base = ClaveDosPasos.secretoBase32(valor)
            ClaveCriterio.secreto(base.ifEmpty { valor })
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * Un grupo de repetidos: por que se repiten y las entradas una debajo de la
     * otra, cada una con su nombre, su usuario, su boveda y su secreto. Toby
     * marca cual se va; ninguna se marca sola.
     */
    private fun pintarGrupo(titulo: String, detalle: String, lista: List<Entry>) {
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_field_clave)
        caja.setPadding(dp(18), dp(16), dp(18), dp(12))
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(12)
        caja.layoutParams = parametros

        val cabecera = TextView(this)
        cabecera.text = titulo
        cabecera.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        // Encabezado: caption de Proton (12 sp).
        cabecera.textSize = 12f
        cabecera.setTypeface(cabecera.typeface, android.graphics.Typeface.BOLD)
        caja.addView(cabecera)

        val sub = TextView(this)
        sub.text = detalle
        sub.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        sub.textSize = 14f
        sub.setPadding(0, dp(2), 0, dp(8))
        caja.addView(sub)

        val secretos = lista.map { secretoDe(it) }.filter { it.isNotEmpty() }.distinct()
        val clave = detalle + "|" + lista.size

        val opciones = RadioGroup(this)
        opciones.orientation = RadioGroup.VERTICAL
        lista.forEach { entrada ->
            val fila = LinearLayout(this)
            fila.orientation = LinearLayout.HORIZONTAL
            fila.gravity = android.view.Gravity.CENTER_VERTICAL
            fila.setPadding(0, dp(6), 0, dp(6))

            val marca = RadioButton(this)
            marca.buttonTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.clave_accent_soft)
            )
            marca.id = View.generateViewId()
            marca.tag = entrada
            // Nombre accesible: la prueba toca por texto, no por coordenadas.
            marca.contentDescription = "Elegir " + entrada.title.ifEmpty { "(sin nombre)" }
            botonesDe[entrada] = marca
            fila.addView(
                marca,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )

            val texto = LinearLayout(this)
            texto.orientation = LinearLayout.VERTICAL
            texto.setPadding(dp(4), 0, 0, 0)
            texto.layoutParams =
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

            val nombre = TextView(this)
            nombre.text = entrada.title.ifEmpty { "(sin nombre)" }
            nombre.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
            nombre.textSize = 16f
            texto.addView(nombre)

            val boveda = entrada.parent?.title.orEmpty()
            val secreto = secretoDe(entrada)
            val partes = mutableListOf(entrada.username.ifEmpty { "(sin usuario)" })
            if (boveda.isNotEmpty()) partes.add(boveda)
            partes.add(
                when {
                    secreto.isEmpty() -> "sin código de dos pasos"
                    secretos.size > 1 -> "secreto distinto"
                    else -> "mismo secreto"
                }
            )
            val cuenta = TextView(this)
            cuenta.text = partes.joinToString(" · ")
            cuenta.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            cuenta.textSize = 12f
            texto.addView(cuenta)

            fila.addView(texto)
            // Tocar la fila entera marca su boton: es lo que espera cualquiera,
            // y ademas la prueba puede tocar por el nombre de la entrada.
            fila.isClickable = true
            fila.contentDescription = "Elegir " + entrada.title.ifEmpty { "(sin nombre)" }
            fila.setOnClickListener { marca.isChecked = true }
            opciones.addView(fila)
        }
        // Los botones van dentro de su fila, no colgando del grupo, asi que el
        // grupo no se entera de nada: cada boton avisa y aqui se desmarcan los
        // demas. Antes el boton se marcaba pero la pantalla no se enteraba, y
        // el boton de mandar a la Papelera no aparecia.
        val botones = mutableListOf<RadioButton>()
        lista.forEach { entrada ->
            val marca = botonesDe[entrada]
            if (marca != null) {
                botones.add(marca)
                marca.setOnCheckedChangeListener { _, marcado ->
                    if (marcado) {
                        botones.forEach { otro -> if (otro !== marca) otro.isChecked = false }
                        elegidos[clave] = entrada
                    } else if (elegidos[clave] === entrada) {
                        elegidos.remove(clave)
                    }
                    actualizarBoton()
                }
            }
        }
        caja.addView(opciones)
        grupos.addView(caja)
    }

    /** La entrada que quedo marcada en un grupo, si hay alguna. */
    private fun cajaDe(grupo: RadioGroup, marcado: Int): Entry? {
        if (marcado == View.NO_ID) return null
        val vista = grupo.findViewById<View>(marcado) ?: return null
        return vista.tag as? Entry
    }

    /** El boton solo existe cuando hay algo marcado, y dice cuantas van. */
    private fun actualizarBoton() {
        val cuantos = elegidos.size
        boton.visibility = if (cuantos == 0) View.GONE else View.VISIBLE
        boton.text = if (cuantos == 1) {
            "Mandar 1 a la Papelera"
        } else {
            "Mandar $cuantos a la Papelera"
        }
    }

    /** Pregunta antes de tocar nada: lo que se borra se va a la Papelera. */
    private fun confirmar() {
        if (elegidos.isEmpty()) return
        val nombres = elegidos.values.joinToString(", ") { it.title }
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("¿Mandar a la Papelera lo marcado?")
            .setMessage(
                (if (elegidos.size == 1) "Se va " else "Se van " + elegidos.size + ": ") +
                    nombres + ".\n\nSe puede recuperar en Papelera, en el cajón."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Mandar") { _, _ -> borrar() }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    private fun borrar() {
        val database = mDatabase ?: return
        var movidos = 0
        var errores = 0
        elegidos.values.forEach { entrada ->
            try {
                database.recycle(entrada, "Papelera")
                movidos++
                android.util.Log.i("ClaveDuplicados", "a la papelera titulo=" + entrada.title)
            } catch (e: Exception) {
                errores++
                android.util.Log.e("ClaveDuplicados", "No se pudo mover " + entrada.title, e)
            }
        }
        // Si algo se movio, la lista de atras tiene que rehacerse al volver. Sin
        // este aviso la entrada seguia a la vista y parecia que no paso nada.
        if (movidos > 0) setResult(RESULT_OK)
        val escrito = ClaveGuardado.guardar(this, database)
        val lineas = mutableListOf(
            "A la Papelera: " + movidos,
            "Con error: " + errores
        )
        if (!escrito) lineas.add("Ojo: la bóveda no se pudo escribir en el archivo.")
        android.util.Log.i("ClaveDuplicados", "resumen " + lineas.joinToString(" | "))
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Listo")
            .setMessage(
                lineas.joinToString("\n") +
                    "\n\nSe pueden recuperar desde Papelera, en el cajón."
            )
            .setPositiveButton("Listo") { _, _ -> finish() }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, ClaveDuplicadosActivity::class.java)
    }
}
