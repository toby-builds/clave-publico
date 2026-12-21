package com.kunzisoft.keepass.activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.app.ClaveAjustes
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveFiltradas
import com.kunzisoft.keepass.app.ClaveIconos

/**
 * La pantalla Seguridad, como la maqueta aprobada.
 *
 * Arriba, una fila por cosa que se puede arreglar, con su número: contraseñas
 * débiles, contraseñas repetidas e inicios de sesión sin código de dos pasos.
 * Al tocar una fila se abre su lista, con el logo de cada sitio y su cuenta.
 * Importar y Configuración viven aquí dentro, no en el cajón.
 *
 * Antes había además una fila "Sin revisar" con un botón para marcar, sitio por
 * sitio, si ofrecía código o no. Toby la quitó: no tenía utilidad. Con ella se
 * fue todo el código de marcas por dominio, y la fila de dos pasos ahora cuenta
 * lo que la app sí sabe: los inicios de sesión que no tienen código guardado.
 */
class ClaveSeguridadActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private lateinit var titulo: TextView
    private lateinit var cuenta: TextView

    /** Si se esta viendo una lista dentro de Pass Monitor o el resumen. */
    private var enLista = false

    private var debiles: List<String> = emptyList()
    private var repetidas: List<String> = emptyList()
    /** "titulo|cuenta|url" de los inicios de sesión sin código guardado. */
    private var sinCodigo: List<String> = emptyList()
    private var sinDatos: List<String> = emptyList()
    private var conCodigo: Int = 0
    /** "titulo|cuenta|url|sha1" de cada entrada con contraseña, para la revisión. */
    private var candidatas: List<String> = emptyList()
    /** Las que aparecen en filtraciones, ya con "N veces" al final. */
    private var filtradas: List<String> = emptyList()
    private lateinit var numeroFiltradas: TextView
    private lateinit var fraseFiltradas: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clave_seguridad)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))
        container = findViewById(R.id.seguridad_container)
        titulo = findViewById(R.id.seguridad_titulo)
        cuenta = findViewById(R.id.seguridad_cuenta)
        findViewById<View>(R.id.seguridad_volver).setOnClickListener { atras() }

        debiles = intent.getStringArrayExtra(EXTRA_DEBILES)?.toList().orEmpty()
        repetidas = intent.getStringArrayExtra(EXTRA_REPETIDAS)?.toList().orEmpty()
        sinCodigo = intent.getStringArrayExtra(EXTRA_SIN_CODIGO)?.toList().orEmpty()
        conCodigo = intent.getIntExtra(EXTRA_CON_CODIGO, 0)
        candidatas = intent.getStringArrayExtra(EXTRA_CANDIDATAS)?.toList().orEmpty()
        sinDatos = intent.getStringArrayExtra(EXTRA_SIN_DATOS)?.toList().orEmpty()

        pintarResumen()
        android.util.Log.i(
            "ClaveSeguridad",
            "debiles=" + debiles.size + " repetidas=" + repetidas.size +
                " sinCodigo=" + sinCodigo.size + " conCodigo=" + conCodigo
        )
    }

    override fun onResume() {
        super.onResume()
        // Si el aviso se toca estando ya en Seguridad, no hay nada que abrir.
        ClaveFiltradas.consumirPedidoDeSeguridad()
    }

    private fun atras() {
        // Se mira un estado, no el texto del titulo: cuando el titulo paso a
        // decir "Pass Monitor" la comparacion con "Seguridad" nunca acerto y la
        // pantalla no dejaba salir ni con la flecha ni con el atras del telefono.
        if (enLista) {
            pintarResumen()
        } else {
            finish()
        }
    }

    @Deprecated("El atras sube un nivel, igual que la flecha.")
    override fun onBackPressed() {
        atras()
    }

    // ---------------------------------------------------------------- resumen

    /**
     * Pregunta por las contraseñas filtradas sin frenar las otras tres filas: la
     * pantalla ya está pintada y esto llega después. Si no hay red, se dice y se
     * queda lo que hubiera de la caché.
     */
    private fun comprobarFiltradas() {
        if (!ClaveAjustes.filtradas(this)) return
        if (candidatas.isEmpty()) {
            numeroFiltradas.text = "0"
            fraseFiltradas.text = "Ninguna aparece en la colección expuesta de HIBP"
            return
        }
        val contexto = this
        Thread {
            var sinRed = false
            val encontradas = mutableListOf<String>()
            for (candidata in candidatas) {
                val partes = candidata.split("|")
                val sha = partes.getOrElse(3) { "" }
                if (sha.isEmpty()) continue
                // Aquí no se consulta nada: solo se lee lo que la pasada
                // automática ya dejó guardado.
                val guardado = ClaveFiltradas.vecesDeCache(contexto, sha)
                if (guardado == null) {
                    sinRed = true
                    break
                }
                val veces = guardado
                if (veces > 0) {
                    encontradas.add(
                        partes.getOrElse(0) { "" } + "|" + partes.getOrElse(1) { "" } + "|" +
                            partes.getOrElse(2) { "" } + "|" +
                            (if (veces == 1) "1 aparición" else "$veces apariciones") + "|" +
                            partes.getOrElse(4) { "" }
                    )
                }
            }
            android.util.Log.i(
                "ClaveFiltradas",
                "revisadas=" + candidatas.size + " encontradas=" + encontradas.size +
                    " sinRed=" + sinRed
            )
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                filtradas = encontradas
                numeroFiltradas.text = if (sinRed) "—" else encontradas.size.toString()
                fraseFiltradas.text = when {
                    sinRed -> "Sin revisar todavía: se revisa sola, poco a poco"
                    encontradas.isEmpty() -> "Ninguna aparece en la colección expuesta de HIBP"
                    else -> "Apariciones en la colección expuesta de HIBP, no filtraciones distintas"
                }
            }
        }.start()
    }

    private fun pintarResumen() {
        // Proton llama a esta pantalla Pass Monitor y la titula así, grande y a
        // la izquierda.
        enLista = false
        titulo.text = "Pass Monitor"
        titulo.visibility = View.VISIBLE
        cuenta.visibility = View.GONE
        container.removeAllViews()

        // Proton agrupa las cuatro revisiones bajo "Estado de la contraseña".
        val encabezadoEstado = TextView(this)
        encabezadoEstado.text = "Estado de la contraseña"
        encabezadoEstado.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        encabezadoEstado.textSize = 18f
        // W500, que es el "bold" de Proton (PassTypography.kt:88-97).
        encabezadoEstado.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
        encabezadoEstado.setPadding(dp(4), dp(6), dp(4), dp(12))
        container.addView(encabezadoEstado)

        filaResumen(
            "Contraseñas débiles", "Cambie sus contraseñas",
            debiles.size, R.drawable.ic_tipo_password, aviso = true
        ) { pintarLista("Contraseñas débiles", debiles) }

        filaResumen(
            "Contraseñas reusadas", "Genere contraseñas únicas",
            repetidas.size, R.drawable.ic_content_copy_white_24dp, aviso = true
        ) { pintarLista("Contraseñas reusadas", repetidas) }

        // La de filtradas se pinta aquí, en el orden de Proton, y se sigue
        // rellenando cuando llega la respuesta.
        val (numeroComprometidas, fraseComprometidas) = filaResumen(
            "Contraseñas comprometidas",
            "Colección expuesta de HIBP; el número no cuenta filtraciones distintas",
            0, R.drawable.ic_nav_shield
        ) {
            // Sin el "si hay algo": esa guarda dejaba la fila muerta al tocarla
            // cuando el contador estaba en cero. Proton siempre entra en la lista.
            pintarLista("Contraseñas comprometidas", filtradas)
        }
        numeroFiltradas = numeroComprometidas
        fraseFiltradas = fraseComprometidas
        numeroFiltradas.text = if (ClaveAjustes.filtradas(this)) "…" else "—"

        filaResumen(
            "2FA inactiva", "Configure 2FA para más seguridad",
            sinCodigo.size, R.drawable.ic_tipo_login
        ) { pintarLista("2FA inactiva", sinCodigo) }

        // No es un fallo: son sitios que no están en la lista de 2fa.directory, así
        // que no se sabe si ofrecen dos pasos. Van aparte y se dice así.
        filaResumen(
            "Sitios sin datos",
            "No sabemos si el sitio ofrece dos pasos",
            sinDatos.size, R.drawable.ic_nav_shield
        ) { pintarLista("Sitios sin datos", sinDatos) }

        val conCodigoFila = TextView(this)
        conCodigoFila.text = if (conCodigo == 1) {
            "1 inicio de sesión con código guardado"
        } else {
            "$conCodigo inicios de sesión con código guardado"
        }
        conCodigoFila.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        conCodigoFila.textSize = 13f
        conCodigoFila.setPadding(dp(4), dp(10), dp(4), dp(18))
        container.addView(conCodigoFila)

        val aviso = TextView(this)
        aviso.text = "HIBP cuenta las apariciones de una contraseña en su colección expuesta; " +
            "ese total no representa filtraciones distintas. La contraseña no sale del " +
            "teléfono: solo se envían los cinco primeros caracteres de su hash. " +
            "Se puede apagar en Configuración."
        aviso.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        aviso.textSize = 11f
        aviso.setPadding(dp(4), dp(2), dp(4), dp(14))
        container.addView(aviso)

        comprobarFiltradas()

        filaAccion("Importar contraseñas y códigos", "Proton, Ente, Enpass o KeePass") {
            setResult(RESULT_IMPORTAR)
            finish()
        }
        filaAccion("Configuración", "Bloqueo, tema, iconos, portapapeles") {
            setResult(RESULT_AJUSTES)
            finish()
        }
    }

    /**
     * Lo que Proton explica en cada lista, en el mismo tono que su telefono
     * (usted). La de debiles es la que se ve en su captura palabra por palabra.
     */
    private fun explicacionDe(encabezado: String): String = when (encabezado) {
        "Contraseñas débiles" ->
            "Las contraseñas débiles son fáciles de adivinar. Genere contraseñas " +
                "seguras para mantener sus cuentas seguras."
        "Contraseñas reusadas" ->
            "Genere contraseñas únicas para cada cuenta y mejore su seguridad."
        "Contraseñas comprometidas" ->
            "El número indica cuántas apariciones tuvo la contraseña en la colección de " +
                "contraseñas expuestas de HIBP. No indica cuántas filtraciones distintas " +
                "la incluyeron."
        "2FA inactiva" ->
            "Para añadir seguridad, configure la autenticación de dos factores en las " +
                "siguientes cuentas."
        "Sitios sin datos" ->
            "No sabemos si estos sitios ofrecen dos pasos: no están en la lista de " +
                "2fa.directory."
        else -> ""
    }

    /** Una fila de resumen: azulejo con el icono, titulo, frase y el numero. */
    private fun filaResumen(
        nombre: String,
        frase: String,
        cuantos: Int,
        icono: Int,
        aviso: Boolean = false,
        accion: () -> Unit
    ): Pair<TextView, TextView> {
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setBackgroundResource(R.drawable.bg_fila_pulsable)
        // Proton: 16 dp por los cuatro lados (PassItemDetailFieldRow.kt).
        fila.setPadding(dp(16), dp(16), dp(16), dp(16))
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(8)
        fila.layoutParams = parametros
        fila.isClickable = true
        fila.setOnClickListener { accion() }

        // El azulejo del icono. En Proton, las dos revisiones que son un aviso
        // llevan un cuadro naranja con una exclamacion en vez de un dibujo.
        val azulejo = LinearLayout(this)
        azulejo.orientation = LinearLayout.VERTICAL
        azulejo.gravity = Gravity.CENTER
        azulejo.setBackgroundResource(
            if (aviso) R.drawable.bg_icono_tipo else R.drawable.bg_clave_azulejo
        )
        if (aviso) {
            azulejo.backgroundTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.clave_tipo_nota_fondo)
            )
        }
        azulejo.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        if (aviso) {
            val admiracion = TextView(this)
            // Mismo caso que el numero: sin parametros se estira y la
            // exclamacion se pega al borde izquierdo del cuadro.
            admiracion.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            admiracion.gravity = Gravity.CENTER
            admiracion.text = "!"
            admiracion.setTextColor(
                ContextCompat.getColor(this, R.color.clave_tipo_nota_icono)
            )
            admiracion.textSize = 18f
            admiracion.setTypeface(admiracion.typeface, android.graphics.Typeface.BOLD)
            azulejo.addView(admiracion)
        } else {
            val dibujo = ImageView(this)
            dibujo.layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            dibujo.setImageResource(icono)
            dibujo.setColorFilter(ContextCompat.getColor(this, R.color.clave_text2))
            azulejo.addView(dibujo)
        }
        fila.addView(azulejo)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.setPadding(dp(16), 0, dp(8), 0)
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val nombreVista = TextView(this)
        nombreVista.text = nombre
        nombreVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        // Titulo de la fila: body1 de Proton (16 sp).
        nombreVista.textSize = 16f
        columna.addView(nombreVista)

        val fraseVista = TextView(this)
        fraseVista.text = frase
        fraseVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        // Frase de apoyo: body2 de Proton (14 sp).
        fraseVista.textSize = 14f
        columna.addView(fraseVista)
        fila.addView(columna)

        // Proton pone el numero dentro de un circulo, no suelto.
        val circulo = LinearLayout(this)
        circulo.orientation = LinearLayout.VERTICAL
        circulo.gravity = Gravity.CENTER
        circulo.setBackgroundResource(R.drawable.bg_vault_menu_circle)
        circulo.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        val numero = TextView(this)
        // Dentro de un LinearLayout vertical, un hijo sin parametros se estira a
        // todo el ancho del circulo y su texto queda a la izquierda. Con ancho de
        // su contenido y gravity centrado, el 0 y el 18 caen igual de centrados.
        numero.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        numero.gravity = Gravity.CENTER
        numero.text = cuantos.toString()
        numero.setTextColor(
            ContextCompat.getColor(
                this,
                if (cuantos == 0) R.color.clave_text2 else R.color.clave_text
            )
        )
        numero.textSize = 16f
        numero.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
        circulo.addView(numero)
        fila.addView(circulo)

        val flecha = TextView(this)
        flecha.text = "›"
        flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        flecha.textSize = 18f
        flecha.setPadding(dp(8), 0, 0, 0)
        fila.addView(flecha)

        container.addView(fila)
        return numero to fraseVista
    }

    /** Una fila que no cuenta nada: importar, configuracion. */
    private fun filaAccion(nombre: String, frase: String, accion: () -> Unit) {
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setBackgroundResource(R.drawable.bg_fila_pulsable)
        fila.setPadding(dp(16), dp(16), dp(16), dp(16))
        val parametros = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        parametros.bottomMargin = dp(8)
        fila.layoutParams = parametros
        fila.isClickable = true
        fila.setOnClickListener { accion() }

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        val nombreVista = TextView(this)
        nombreVista.text = nombre
        nombreVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        // Titulo de la fila: body1 de Proton (16 sp).
        nombreVista.textSize = 16f
        columna.addView(nombreVista)

        val fraseVista = TextView(this)
        fraseVista.text = frase
        fraseVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        // Frase de apoyo: body2 de Proton (14 sp).
        fraseVista.textSize = 14f
        columna.addView(fraseVista)
        fila.addView(columna)

        val flecha = TextView(this)
        flecha.text = "›"
        flecha.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        flecha.textSize = 18f
        fila.addView(flecha)

        container.addView(fila)
    }

    // ------------------------------------------------------------------ lista

    private fun pintarLista(encabezado: String, items: List<String>) {
        // Como Proton: en la lista el titulo de la barra se va y el nombre va
        // grande dentro, con la explicacion debajo.
        enLista = true
        titulo.visibility = View.GONE
        cuenta.visibility = View.GONE
        container.removeAllViews()

        val tituloGrande = TextView(this)
        tituloGrande.text = encabezado
        tituloGrande.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        tituloGrande.textSize = 28f
        tituloGrande.setTypeface(tituloGrande.typeface, android.graphics.Typeface.BOLD)
        tituloGrande.setPadding(dp(4), dp(12), dp(4), dp(12))
        container.addView(tituloGrande)

        val explicacion = TextView(this)
        explicacion.text = explicacionDe(encabezado)
        explicacion.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        explicacion.textSize = 16f
        explicacion.setLineSpacing(dp(4).toFloat(), 1f)
        explicacion.setPadding(dp(4), 0, dp(4), dp(18))
        container.addView(explicacion)

        if (items.isEmpty()) {
            val vacio = TextView(this)
            vacio.text = "No hay nada aquí."
            vacio.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            vacio.textSize = 14f
            vacio.setPadding(dp(4), dp(12), dp(4), dp(12))
            container.addView(vacio)
            return
        }

        items.forEach { item ->
            val partes = item.split("|")
            val nombre = partes.getOrElse(0) { "" }.ifEmpty { "(sin nombre)" }
            val usuario = partes.getOrElse(1) { "" }
            val url = partes.getOrElse(2) { "" }
            val detalle = partes.getOrElse(3) { "" }

            val fila = LinearLayout(this)
            fila.orientation = LinearLayout.HORIZONTAL
            fila.gravity = Gravity.CENTER_VERTICAL
            fila.setPadding(dp(4), dp(10), dp(4), dp(10))
            fila.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            // El uuid de la entrada va en el quinto trozo: asi la fila puede
            // pedir a la lista que la abra, que es donde esta la boveda.
            val entrada = partes.getOrElse(4) { "" }

            val semilla = url.ifEmpty { nombre }
            val logo = ImageView(this)
            logo.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            logo.setImageBitmap(
                ClaveIconos.letraBitmap(nombre.take(1).uppercase(), dp(44), ClaveIconos.color(semilla))
            )
            fila.addView(logo)

            val columna = LinearLayout(this)
            columna.orientation = LinearLayout.VERTICAL
            columna.setPadding(dp(16), 0, dp(8), 0)
            columna.layoutParams =
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

            val nombreVista = TextView(this)
            nombreVista.text = nombre
            nombreVista.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
            // Titulo de la fila, como el de la lista de Proton.
            nombreVista.textSize = 17f
            nombreVista.maxLines = 1
            nombreVista.ellipsize = android.text.TextUtils.TruncateAt.END
            columna.addView(nombreVista)

            val segunda = TextView(this)
            segunda.text = when {
                detalle.isNotEmpty() && usuario.isNotEmpty() -> usuario + " · " + detalle
                detalle.isNotEmpty() -> detalle
                usuario.isNotEmpty() -> usuario
                else -> dominio(url)
            }
            segunda.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            segunda.textSize = 15f
            segunda.maxLines = 1
            segunda.ellipsize = android.text.TextUtils.TruncateAt.END
            columna.addView(segunda)
            fila.addView(columna)

            if (entrada.isNotEmpty()) {
                fila.isClickable = true
                // Solo el brillo del toque: una fila de lista no lleva tarjeta.
                val brillo = android.util.TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, brillo, true)
                fila.setBackgroundResource(brillo.resourceId)
                fila.setOnClickListener {
                    setResult(
                        RESULT_ABRIR_ENTRADA,
                        android.content.Intent().putExtra(EXTRA_ENTRADA, entrada)
                    )
                    finish()
                }
            }

            container.addView(fila)
        }
    }

    /** El sitio sin protocolo ni camino, para poder enseñarlo en una linea. */
    private fun dominio(url: String): String {
        var texto = url.trim().lowercase()
        texto = texto.removePrefix("https://").removePrefix("http://")
        texto = texto.substringBefore('/')
        return texto.removePrefix("www.")
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_DEBILES = "seguridad_debiles"
        private const val EXTRA_REPETIDAS = "seguridad_repetidas"
        private const val EXTRA_SIN_CODIGO = "seguridad_sin_codigo"
        private const val EXTRA_CON_CODIGO = "seguridad_con_codigo"
        private const val EXTRA_CANDIDATAS = "seguridad_candidatas"
        private const val EXTRA_SIN_DATOS = "seguridad_sin_datos"

        const val RESULT_IMPORTAR = Activity.RESULT_FIRST_USER + 1
        const val RESULT_AJUSTES = Activity.RESULT_FIRST_USER + 2
        /** Se toco una entrada de una lista: la lista la abre y se recorre al volver. */
        const val RESULT_ABRIR_ENTRADA = Activity.RESULT_FIRST_USER + 3
        const val EXTRA_ENTRADA = "seguridad_entrada"

        fun intent(
            context: Context,
            debiles: Array<String>,
            repetidas: Array<String>,
            sinCodigo: Array<String>,
            conCodigo: Int,
            candidatas: Array<String>,
            sinDatos: Array<String>
        ): Intent = Intent(context, ClaveSeguridadActivity::class.java)
            .putExtra(EXTRA_DEBILES, debiles)
            .putExtra(EXTRA_REPETIDAS, repetidas)
            .putExtra(EXTRA_SIN_CODIGO, sinCodigo)
            .putExtra(EXTRA_CON_CODIGO, conCodigo)
            .putExtra(EXTRA_CANDIDATAS, candidatas)
            .putExtra(EXTRA_SIN_DATOS, sinDatos)
    }
}
