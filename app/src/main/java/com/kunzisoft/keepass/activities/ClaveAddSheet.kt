package com.kunzisoft.keepass.activities

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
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
     * Arma una hoja con esos tipos: bloques con encabezado y tarjeta cuando
     * toca, el alto justo para que se vea entera y, si no cabe, se desplaza.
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
        val densidad = context.resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        // Separar por grupos conservando el orden original
        val grupos = mutableListOf<Pair<String, MutableList<Tipo>>>()
        tipos.forEach { tipo ->
            val actual = grupos.lastOrNull()
            if (actual != null && actual.first == tipo.grupo) {
                actual.second.add(tipo)
            } else {
                grupos.add(tipo.grupo to mutableListOf(tipo))
            }
        }

        grupos.forEachIndexed { indiceGrupo, (nombreGrupo, listaGrupo) ->
            if (nombreGrupo.isNotEmpty()) {
                val encabezado = TextView(context)
                encabezado.text = nombreGrupo
                encabezado.setTextColor(
                    ContextCompat.getColor(context, R.color.clave_text2)
                )
                encabezado.textSize = 13f
                encabezado.letterSpacing = 0.02f
                encabezado.setPadding(dp(20), dp(16), dp(20), dp(6))
                lista.addView(encabezado)
            }

            // Tarjeta del bloque (cada tipo en su tarjeta individual como en Proton)
            listaGrupo.forEachIndexed { indiceTipo, tipo ->
                val row = LayoutInflater.from(context)
                    .inflate(R.layout.item_tipo_row, lista, false)
                val icono = row.findViewById<ImageView>(R.id.tipo_icono)
                icono.setImageResource(tipo.icono)
                // Cada tipo pinta su icono y su caja con los recursos del tema actual.
                val colorIcono = ContextCompat.getColor(context, colorIconoDe(tipo))
                val colorCaja = ContextCompat.getColor(context, colorCajaDe(tipo))
                icono.setColorFilter(colorIcono)
                val caja = icono.parent as View
                // La caja lleva su color entero, no el icono con transparencia.
                caja.backgroundTintList = ColorStateList.valueOf(colorCaja)
                row.findViewById<TextView>(R.id.tipo_titulo).text = tipo.titulo
                row.findViewById<TextView>(R.id.tipo_descripcion).text = tipo.descripcion
                // La linea separadora no se ve en la ultima fila del bloque.
                val separador = row.findViewById<View>(R.id.tipo_separador)
                separador.visibility =
                    if (indiceTipo == listaGrupo.lastIndex) View.GONE else View.VISIBLE
                row.setOnClickListener { alElegir(tipo) }
                lista.addView(row)
            }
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

    /** El recurso de color del icono según el tipo de elemento. */
    private fun colorIconoDe(tipo: Tipo): Int {
        return when (tipo.clave) {
            ClaveFormularioActivity.TIPO_LOGIN -> R.color.clave_tipo_login_icono
            ClaveFormularioActivity.TIPO_ALIAS -> R.color.clave_tipo_alias_icono
            ClaveFormularioActivity.TIPO_NOTA -> R.color.clave_tipo_nota_icono
            ClaveFormularioActivity.TIPO_PASSWORD -> R.color.clave_tipo_password_icono
            ClaveFormularioActivity.TIPO_TARJETA -> R.color.clave_tipo_tarjeta_icono
            ClaveFormularioActivity.TIPO_IDENTIDAD -> R.color.clave_tipo_identidad_icono
            else -> R.color.clave_tipo_resto_icono
        }
    }

    /** El recurso de color de la caja del icono según el tipo de elemento. */
    private fun colorCajaDe(tipo: Tipo): Int {
        return when (tipo.clave) {
            ClaveFormularioActivity.TIPO_LOGIN -> R.color.clave_tipo_login_caja
            ClaveFormularioActivity.TIPO_ALIAS -> R.color.clave_tipo_alias_caja
            ClaveFormularioActivity.TIPO_NOTA -> R.color.clave_tipo_nota_caja
            ClaveFormularioActivity.TIPO_PASSWORD -> R.color.clave_tipo_password_caja
            ClaveFormularioActivity.TIPO_TARJETA -> R.color.clave_tipo_tarjeta_caja
            ClaveFormularioActivity.TIPO_IDENTIDAD -> R.color.clave_tipo_identidad_caja
            else -> R.color.clave_tipo_resto_caja
        }
    }

    /** La clave de la fila "Más", que no abre formulario: abre la otra hoja. */
    private const val MAS = "clave:mas"
}