package com.kunzisoft.keepass.activities

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R

/**
 * Hoja del botón más, copiada de la de Proton Pass.
 *
 * Origen de la lista y del orden: CreateItemBottomSheetContents.kt, lineas
 * 72-115 (HomeFull): inicio de sesion, alias, nota, contrasena, tarjeta de
 * credito, identidad y mas. Las descripciones son las suyas
 * (R.string.item_type_*_description). El relleno de la hoja es 16 arriba y 32
 * abajo (PassDimens.kt:35-36) y el icono va en una caja de 40 dp.
 *
 * Las categorias del final son las de "Elemento personalizado" de Proton,
 * agrupadas igual: Tecnologia, Finanzas. Todas abren el formulario libre, que
 * es lo que Proton hace con ellas: el tipo solo cambia el nombre y el icono.
 *
 * Los dibujos son mios, no sus vectores: son aproximaciones, no copias.
 */
object ClaveAddSheet {

    data class Tipo(
        val titulo: String,
        val descripcion: String,
        val icono: Int,
        /** Lo que abre el formulario. */
        val clave: String,
        /** El encabezado bajo el que sale; vacio es sin encabezado. */
        val grupo: String = ""
    )

    // Colores de Proton Pass medidos en el telefono, tema oscuro.
    private val COLOR_MORADO = Color.parseColor("#A779FF")
    private val COLOR_VERDE_AZULADO = Color.parseColor("#4FD1A5")
    private val COLOR_AMBAR = Color.parseColor("#F5B544")
    private val COLOR_ROSA = Color.parseColor("#F0647E")
    private val COLOR_VERDE = Color.parseColor("#6FCF97")
    private val COLOR_AZUL = Color.parseColor("#7AA7FF")
    private val COLOR_GRIS = Color.parseColor("#8C8C93")

    // La caja del icono lleva el color del tipo al 18 % de opacidad.
    private const val ALPHA_FONDO_ICONO = 0.18f

    // Textos oficiales en espanol del repo de Proton Pass:
    // pass/features/item-create/src/main/res/values-es-rES/strings.xml
    //
    // Arriba van solo los seis tipos que se usan a diario y una fila "Más".
    // Antes estaban los quince seguidos: la hoja no cabía, siempre había una
    // fila cortada por el borde y había que desplazarla para llegar al final.
    // El resto vive dentro de "Más", como en Proton.
    val principales = listOf(
        Tipo("Inicio de sesión", "Añadir detalles de inicio de sesión para una aplicación o sitio web", R.drawable.ic_tipo_login, ClaveFormularioActivity.TIPO_LOGIN),
        Tipo("Alias", "Obtener un alias de correo electrónico para utilizarlo en nuevas aplicaciones", R.drawable.ic_tipo_alias, ClaveFormularioActivity.TIPO_ALIAS),
        Tipo("Nota", "Anota un PIN, un código o una nota para ti mismo", R.drawable.ic_tipo_nota, ClaveFormularioActivity.TIPO_NOTA),
        Tipo("Contraseña", "Genera una contraseña segura", R.drawable.ic_tipo_password, ClaveFormularioActivity.TIPO_PASSWORD),
        Tipo("Tarjeta de crédito", "Almacena de forma segura tu información de pago.", R.drawable.ic_tipo_tarjeta, ClaveFormularioActivity.TIPO_TARJETA),
        Tipo("Identidad", "Rellena tus datos personales.", R.drawable.ic_tipo_identidad, ClaveFormularioActivity.TIPO_IDENTIDAD),
        Tipo("Más", "Clave SSH, WiFi, banco y el resto", R.drawable.ic_tipo_mas, MAS)
    )

    // Lo que hay dentro de "Más", con sus encabezados, y al final lo libre.
    val secundarios = listOf(
        Tipo("Clave SSH", "Servidor, puerto y usuario para entrar por SSH", R.drawable.ic_tipo_ssh, ClaveFormularioActivity.TIPO_SSH, "Tecnología"),
        Tipo("Red WiFi", "El nombre de la red y su contraseña", R.drawable.ic_tipo_wifi, ClaveFormularioActivity.TIPO_WIFI, "Tecnología"),
        Tipo("Credencial API", "Clave y secreto de un servicio", R.drawable.ic_tipo_mas, ClaveFormularioActivity.TIPO_MAS, "Tecnología"),
        Tipo("Base de datos", "Servidor, usuario y contraseña", R.drawable.ic_tipo_mas, ClaveFormularioActivity.TIPO_MAS, "Tecnología"),
        Tipo("Servidor", "Datos de acceso a un servidor", R.drawable.ic_tipo_mas, ClaveFormularioActivity.TIPO_MAS, "Tecnología"),
        Tipo("Licencia de software", "Clave de activación y a quién pertenece", R.drawable.ic_tipo_mas, ClaveFormularioActivity.TIPO_MAS, "Tecnología"),
        Tipo("Cuenta bancaria", "Banco, cuenta y datos del titular", R.drawable.ic_tipo_mas, ClaveFormularioActivity.TIPO_MAS, "Finanzas"),
        Tipo("Cartera de criptomonedas", "La frase de recuperación o la clave", R.drawable.ic_tipo_mas, ClaveFormularioActivity.TIPO_MAS, "Finanzas"),
        // Lo libre, al final y sin grupo, como "Empezar desde cero".
        Tipo("Elemento personalizado", "Empezar desde cero y elegir los campos", R.drawable.ic_tipo_mas, ClaveFormularioActivity.TIPO_MAS)
    )

    fun show(context: Context, onTipo: (Tipo) -> Unit) {
        var quieroMas = false
        val dialogo = hoja(context, principales) { tipo ->
            if (tipo.clave == MAS) quieroMas = true else onTipo(tipo)
            dialogoDismiss?.invoke()
        }
        dialogoDismiss = { dialogo.dismiss() }
        dialogo.setOnDismissListener {
            dialogoDismiss = null
            if (quieroMas) showMas(context, onTipo)
        }
        dialogo.show()
    }

    /** Lo que hay dentro de "Más": el resto de tipos y el elemento libre. */
    fun showMas(context: Context, onTipo: (Tipo) -> Unit) {
        val dialogo = hoja(context, secundarios) { tipo ->
            onTipo(tipo)
            dialogoDismiss?.invoke()
        }
        dialogoDismiss = { dialogo.dismiss() }
        dialogo.setOnDismissListener { dialogoDismiss = null }
        dialogo.show()
    }

    /** El cierre de la hoja que esté abierta, para no repetir codigo. */
    private var dialogoDismiss: (() -> Unit)? = null

    /**
     * Arma una hoja con esos tipos: filas con encabezado cuando toca, el alto
     * justo para que se vea entera y, si no cabe, se desplaza dentro.
     */
    private fun hoja(
        context: Context,
        tipos: List<Tipo>,
        alElegir: (Tipo) -> Unit
    ): Dialog {
        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val content = LayoutInflater.from(context)
            .inflate(R.layout.sheet_nuevo_elemento, null)
        val lista = content.findViewById<LinearLayout>(R.id.hoja_lista)

        var grupoActual = ""
        tipos.forEachIndexed { indice, tipo ->
            if (tipo.grupo != grupoActual) {
                grupoActual = tipo.grupo
                if (grupoActual.isNotEmpty()) {
                    val encabezado = TextView(context)
                    encabezado.text = grupoActual
                    encabezado.setTextColor(
                        ContextCompat.getColor(context, R.color.clave_text2)
                    )
                    encabezado.textSize = 12f
                    val densidad = context.resources.displayMetrics.density
                    encabezado.setPadding(
                        (16 * densidad).toInt(),
                        (14 * densidad).toInt(),
                        (16 * densidad).toInt(),
                        (4 * densidad).toInt()
                    )
                    lista.addView(encabezado)
                }
            }
            val row = LayoutInflater.from(context)
                .inflate(R.layout.item_tipo_row, lista, false)
            val icono = row.findViewById<ImageView>(R.id.tipo_icono)
            icono.setImageResource(tipo.icono)
            // Cada tipo pinta su icono y su caja con su color.
            val color = colorDe(tipo)
            icono.setColorFilter(color)
            val caja = icono.parent as View
            // Se tiñe el fondo existente para conservar las esquinas redondeadas.
            caja.backgroundTintList = ColorStateList.valueOf(
                Color.argb(
                    (ALPHA_FONDO_ICONO * 255).toInt(),
                    Color.red(color),
                    Color.green(color),
                    Color.blue(color)
                )
            )
            row.findViewById<TextView>(R.id.tipo_titulo).text = tipo.titulo
            row.findViewById<TextView>(R.id.tipo_descripcion).text = tipo.descripcion
            // La linea separadora no se ve en la ultima fila.
            val separador = row.findViewById<View>(R.id.tipo_separador)
            separador.visibility = if (indice == tipos.lastIndex) View.GONE else View.VISIBLE
            row.setOnClickListener { alElegir(tipo) }
            lista.addView(row)
        }

        dialog.setContentView(content)
        // El alto de la hoja es el de su contenido, con un dedo de aire arriba
        // como mucho: con siete filas se ve entera y no hay ninguna cortada.
        val medidas = context.resources.displayMetrics
        val ancho = View.MeasureSpec.makeMeasureSpec(medidas.widthPixels, View.MeasureSpec.EXACTLY)
        val altoLibre = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        content.measure(ancho, altoLibre)
        val tope = medidas.heightPixels - (24 * medidas.density).toInt()
        val alto = content.measuredHeight.coerceAtMost(tope)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, alto)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setGravity(android.view.Gravity.BOTTOM)
        return dialog
    }

    /** El color propio de cada tipo según Proton Pass. */
    private fun colorDe(tipo: Tipo): Int {
        return when (tipo.clave) {
            ClaveFormularioActivity.TIPO_LOGIN -> COLOR_MORADO
            ClaveFormularioActivity.TIPO_ALIAS -> COLOR_VERDE_AZULADO
            ClaveFormularioActivity.TIPO_NOTA -> COLOR_AMBAR
            ClaveFormularioActivity.TIPO_PASSWORD -> COLOR_ROSA
            ClaveFormularioActivity.TIPO_TARJETA -> COLOR_VERDE
            ClaveFormularioActivity.TIPO_IDENTIDAD -> COLOR_AZUL
            else -> COLOR_GRIS
        }
    }

    /** La clave de la fila "Más", que no abre formulario: abre la otra hoja. */
    private const val MAS = "clave:mas"
}