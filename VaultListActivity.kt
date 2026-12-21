package com.kunzisoft.keepass.activities

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.credentialprovider.autofill.KeeAutofillService.Companion.showAutofillDeviceSettings
import com.kunzisoft.keepass.credentialprovider.autofill.isCredentialProviderActivated
import com.kunzisoft.keepass.activities.legacy.DatabaseActivity
import com.kunzisoft.keepass.app.ClaveAdjuntos
import com.kunzisoft.keepass.app.ClaveExportar
import com.kunzisoft.keepass.app.ClaveGenerador
import com.kunzisoft.keepass.app.ClaveAjustes
import com.kunzisoft.keepass.app.ClaveCriterio
import com.kunzisoft.keepass.app.ClaveBarras
import com.kunzisoft.keepass.app.ClaveDemo
import com.kunzisoft.keepass.app.ClaveDosPasos
import com.kunzisoft.keepass.app.ClaveEnte
import com.kunzisoft.keepass.app.ClaveFavicon
import com.kunzisoft.keepass.app.ClaveIconos
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.app.ClaveImportar
import com.kunzisoft.keepass.app.ClaveQr
import com.kunzisoft.keepass.app.ClaveTema
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.element.Group
import com.kunzisoft.keepass.tasks.ActionRunnable
import com.kunzisoft.keepass.utils.closeDatabase
import org.joda.time.DateTime
import java.util.Calendar

/**
 * Lista de la bóveda con la cara nueva: buscador fijo arriba, elementos
 * agrupados por antigüedad y cajón de bóvedas a la izquierda.
 *
 * Las medidas salen del código de Proton Pass: alto de barra inferior 56 dp e
 * iconos de 24 dp (heredados de Material en PassHomeBottomBar.kt), buscador de
 * 48 dp con radio 16 (SearchTextField.kt:75-76), márgenes laterales 16 dp
 * (ItemsList.kt:321-323) y relleno de fila 14/20 (ItemRow.kt:78).
 */
class VaultListActivity : DatabaseActivity() {

    private lateinit var listView: RecyclerView
    private lateinit var searchView: EditText
    private lateinit var buscarLimpiar: android.widget.ImageView
    private lateinit var avisoRelleno: android.view.View
    /** Ya hay una recarga pedida para este paso del hilo principal. */
    private var recargaPendiente = false

    private lateinit var titleView: TextView
    private lateinit var drawerPanel: View
    private lateinit var drawerScrim: View
    private lateinit var drawerVaults: LinearLayout
    private lateinit var accionesCajon: LinearLayout

    private val adapter = VaultAdapter(
        onLongPress = { row -> editar(row) },
        onOpen = { row -> abrirFicha(row) }
    )
    private val allRows = mutableListOf<VaultRow>()
    private var selectedVault: String? = null

    /**
     * La categoría elegida en la pantalla de categorías (inicios de sesión,
     * notas, tarjetas…). Null quiere decir "todas".
     */
    private var filtroTipo: Tipo? = null

    /** La fila del tema en el cajon, para cambiar su segunda linea sin rehacerlo. */
    private var temaDetalle: TextView? = null

    // La boveda se recorre una vez. Solo se vuelve a recorrer si se creo o se
    // edito algo, para que entrar y salir de una entrada no cueste nada.
    private var hayQueRecargar = true

    /** Sin cartel de "cargando": la lista se pinta con lo que haya. */
    override val mostrarProgreso: Boolean = false

    /**
     * Verdadero mientras se esta recargando porque la copia del portal cambio
     * el archivo. Sirve para no preguntarle al usuario por un cambio que ya
     * estamos resolviendo nosotros.
     */
    private var copiaDelPortalEnCurso = false

    /** Verdadero mientras se estan juntando las dos copias (la del portal y la del telefono). */
    private var fusionEnCurso = false
    private var fusionPortalOperationId: String? = null
    private var fusionFallidaPendiente = false

    /** Verdadero mientras una recarga/fusión de portal sostiene el candado común. */
    private var bloqueoRespaldoPantalla = false

    /** Cuando se puso el candado, para soltarlo si la tarea no llega a avisar. */
    private var copiaDelPortalDesde = 0L

    /** Hay que juntar la copia del telefono en cuanto termine la recarga y el repintado. */
    private var fusionTrasRecarga = false

    /** Si la tarea no avisa en este tiempo, el candado se suelta y se reintenta. */
    private val CANDADO_MAX_MS = 30_000L

    /** La nota de pendiente se queda puesta: falta juntar la copia del telefono. */
    private var notaSeQueda = false

    /** Ya hay un reintento armado para esta copia del portal. */
    private var reintentoArmado = false

    /**
     * El tema lo pone ClaveTheme (values y values-night), que sigue el tema del
     * telefono. Si devolviera true, StylishActivity pisaria ese tema con el
     * estilo de KeePassDX y la app iria a dos aguas con las barras del sistema.
     */
    override fun applyCustomStyle(): Boolean = false

    private val mEntryEditLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            // Solo se recorre la boveda si la ficha dice que la entrada cambio.
            if (resultado.resultCode == android.app.Activity.RESULT_OK) {
                recargarLista()
            }
        }

    /** La pantalla de categorías: si se elige una, la lista se queda con esas. */
    private val categoriasLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            val eleccion = resultado.data?.getStringExtra(ClaveCategoriasActivity.EXTRA_ELECCION)
                .orEmpty()
            if (resultado.resultCode != android.app.Activity.RESULT_OK || eleccion.isEmpty()) {
                return@registerForActivityResult
            }
            when {
                eleccion == "codigos" -> {
                    abrirCodigos()
                    return@registerForActivityResult
                }
                eleccion == "generador" -> {
                    ClaveGenerador.mostrar(this) { }
                    return@registerForActivityResult
                }
                eleccion == "duplicados" -> {
                    duplicadosLauncher.launch(ClaveDuplicadosActivity.intent(this))
                    return@registerForActivityResult
                }
                eleccion == "qr2fa" -> {
                    elegirOrigenQr(paraDosPasos = true)
                    return@registerForActivityResult
                }
                eleccion == "qrweb" -> {
                    elegirOrigenQr(paraDosPasos = false)
                    return@registerForActivityResult
                }
                eleccion.startsWith("tipo:") -> {
                    val tipo = try {
                        Tipo.valueOf(eleccion.removePrefix("tipo:"))
                    } catch (e: Exception) {
                        null
                    }
                    filtroTipo = tipo
                    selectedVault = null
                    titleView.text = tipo?.let { nombreDeTipo(it) } ?: "Todos los elementos"
                }
                eleccion.startsWith("boveda:") -> {
                    filtroTipo = null
                    selectedVault = eleccion.removePrefix("boveda:")
                    titleView.text = selectedVault
                }
                else -> return@registerForActivityResult
            }
            applyFilter()
        }

    /** La pantalla de Duplicados: si manda algo a la Papelera, la lista se rehace. */
    private val duplicadosLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            if (resultado.resultCode == android.app.Activity.RESULT_OK) {
                recargarLista()
            }
        }

    /** Elegir dónde guardar la copia de la bóveda: Descargas, Drive, Dropbox... */
    private val exportarLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { destino ->
            if (destino == null) return@registerForActivityResult
            val base = mDatabase
            if (base == null) {
                aviso("La bóveda no está abierta")
                return@registerForActivityResult
            }
            // Se escribe la bóveda primero, para que la copia lleve lo último.
            val guardada = ClaveGuardado.guardar(this, base)
            val copiada = ClaveExportar.copiar(this, base, destino)
            android.util.Log.i(
                "ClaveExportar",
                "copia terminada=" + copiada + " bovedaEscrita=" + guardada
            )
            aviso(if (copiada) "Copia guardada" else "No se pudo guardar la copia")
        }

    private val importLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) leerArchivoEImportar(uri)
        }

    /**
     * Seguridad. La pantalla no toca la boveda: solo ensena lo que se conto
     * aqui. Cuando se elige Importar o Configuracion desde dentro, vuelve con
     * ese aviso y se abre lo que toca desde aqui, que es donde ya estaba.
     */
    private val seguridadLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            when (resultado.resultCode) {
                ClaveSeguridadActivity.RESULT_IMPORTAR -> pedirArchivo()
                ClaveSeguridadActivity.RESULT_AJUSTES ->
                    startActivity(ClaveAjustesActivity.intent(this))
                ClaveSeguridadActivity.RESULT_ABRIR_ENTRADA -> {
                    // Se toco una entrada dentro del monitor: se abre aqui, que es
                    // donde esta la boveda, y al volver la lista se recorre. La
                    // proxima vez que se entre al monitor los numeros son nuevos.
                    val buscada = resultado.data
                        ?.getStringExtra(ClaveSeguridadActivity.EXTRA_ENTRADA).orEmpty()
                    val fila = allRows.firstOrNull { it.entrada() == buscada }
                    if (fila != null) abrirFicha(fila)
                }
            }
        }

    /**
     * Vuelve de una pantalla que puede haber cambiado la boveda (crear, editar,
     * borrar). Antes se ponia la marca ANTES de salir y se gastaba en el primer
     * onResume, asi que la entrada se guardaba y la lista seguia igual hasta que
     * otra cosa la recargaba. Ahora se recorre al volver, como ya hacian los
     * otros dos lanzadores.
     */
    private val pantallaLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // Si se venia buscando algo, el filtro dejaba fuera justo lo que se
            // acaba de guardar: la entrada existia y la lista parecia vacia.
            // Al volver se limpia la busqueda, como cuando Proton cierra el
            // buscador al cambiar de pantalla.
            if (!searchView.text.isNullOrEmpty()) searchView.text.clear()
            recargarLista()
        }

    private val enteLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) leerEnte(uri)
        }

    /**
     * La imagen del codigo QR. Se elige del gestor de archivos (no del selector
     * de fotos) porque asi se ve el nombre del archivo y no hay que adivinar
     * cual es la miniatura.
     */
    private val qrImagenLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) leerQr(uri)
        }

    /** La foto hecha con la camara para leer el codigo QR. */
    private val qrCamaraLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            val uri = qrFotoUri
            if (resultado.resultCode == android.app.Activity.RESULT_OK && uri != null) {
                leerQr(uri)
            } else {
                aviso("No se hizo la foto")
            }
            qrFotoUri = null
        }

    /**
     * El formulario que se abre desde un QR de sitio. La marca de recargar se
     * pone al volver, no antes: puesta antes se gastaba en el primer onResume y
     * la entrada se guardaba sin aparecer en la lista.
     */
    private val qrFormularioLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            hayQueRecargar = true
            val base = mDatabase
            if (base != null && base.loaded) onDatabaseRetrieved(base)
        }

    /** El permiso de la camara: sin el no se puede abrir. */
    private val permisoCamara: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
            if (concedido) {
                abrirCamara()
            } else {
                aviso("Sin permiso de camara no se puede usar la camara. " +
                    "Puedes leer el codigo desde una imagen.")
            }
        }

    /** Donde se guarda la foto que hace la camara mientras se lee el QR. */
    private var qrFotoUri: android.net.Uri? = null

    /** Para qué se está leyendo el QR: el de dos pasos o el del sitio. */
    private var qrParaDosPasos = true

    /** La boveda a la que se le esta poniendo icono. */
    private var bovedaParaIcono: Group? = null

    private val elegirIconoBoveda: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    recortarIconoBoveda.launch(ClaveRecorteActivity.intent(this, uri))
                } catch (e: Exception) {
                    android.util.Log.e("ClaveBoveda", "No se pudo abrir el recorte", e)
                    aviso("No se pudo abrir la imagen")
                }
            }
        }

    private val recortarIconoBoveda: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
            val bytes = if (resultado.resultCode == android.app.Activity.RESULT_OK) {
                @Suppress("DEPRECATION")
                resultado.data?.getByteArrayExtra(ClaveRecorteActivity.EXTRA_BYTES)
            } else {
                null
            }
            if (bytes != null && bytes.isNotEmpty()) aplicarIconoBoveda(bytes)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vault_list)
        ClaveBarras.preparar(this, findViewById(R.id.clave_root))

        listView = findViewById(R.id.vault_list)
        searchView = findViewById(R.id.vault_search_input)
        buscarLimpiar = findViewById(R.id.vault_search_clear)
        avisoRelleno = findViewById(R.id.aviso_relleno)
        // El boton del aviso lleva a la pantalla de Android donde se elige Clave
        // como servicio de relleno: es la misma que ya usaban los ajustes.
        findViewById<View>(R.id.aviso_relleno_boton).setOnClickListener {
            this@VaultListActivity.showAutofillDeviceSettings()
        }
        titleView = findViewById(R.id.vault_list_title)
        // El nombre de arriba abre la lista de bovedas, como el selector de
        // Proton, y "Crear" hace lo mismo que el "+".
        titleView.setOnClickListener { openDrawer() }
        drawerPanel = findViewById(R.id.drawer_panel)
        drawerScrim = findViewById(R.id.drawer_scrim)
        drawerVaults = findViewById(R.id.drawer_vaults)
        accionesCajon = findViewById(R.id.drawer_acciones)

        listView.layoutManager = LinearLayoutManager(this)
        listView.adapter = adapter

        searchView.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                // El aspa solo esta cuando hay algo que borrar.
                buscarLimpiar.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                applyFilter()
            }
        })
        buscarLimpiar.setOnClickListener {
            // Vaciar de una vez: el foco se queda en el buscador para seguir escribiendo.
            searchView.text.clear()
        }

        findViewById<View>(R.id.vault_menu).setOnClickListener { openDrawer() }
        drawerScrim.setOnClickListener { closeDrawer() }

        // Las acciones del cajon se arman en buildDrawer, junto con las bovedas:
        // asi todas las filas tienen la misma forma de dos lineas.

        findViewById<View>(R.id.nav_list).setOnClickListener {
            selectedVault = null
            filtroTipo = null
            titleView.text = "Todos los elementos"
            if (!searchView.text.isNullOrEmpty()) searchView.text.clear()
            closeDrawer()
            applyFilter()
        }
        findViewById<View>(R.id.nav_shield).setOnClickListener { abrirSeguridad() }
        findViewById<View>(R.id.nav_grid).setOnClickListener { abrirCategorias() }
        findViewById<View>(R.id.nav_profile).setOnClickListener {
            startActivity(ClaveAjustesActivity.intent(this))
        }
        findViewById<View>(R.id.nav_add).setOnClickListener { showAddMenu() }

        // Como Proton (PassHomeBottomBar.kt): el puesto de la barra que estas
        // viendo va en el morado de accion y los demas en el color del texto.
        // Esta pantalla es la de la lista, asi que el puesto encendido es ese.
        listOf(
            R.id.nav_list to true,
            R.id.nav_shield to false,
            R.id.nav_add to false,
            R.id.nav_grid to false,
            R.id.nav_profile to false
        ).forEach { (id, activo) ->
            findViewById<ImageView>(id).setColorFilter(
                ContextCompat.getColor(
                    this,
                    if (activo) R.color.clave_accent else R.color.clave_text
                )
            )
        }
        // El "+" de dentro de una boveda: la entrada nueva entra en esa boveda.
        // El "+" de la cabecera se fue: el de la barra de abajo ya abre lo mismo.

        // Con "Bloquear con: Ninguno" el atras no cierra la boveda: la app se va
        // al fondo y al volver sigue abierta. Antes el atras la cerraba aunque el
        // ajuste dijera que no se cerrara nunca.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Atras sube un nivel, no cierra: ficha -> lista -> cajon -> salir.
                // Antes, con el bloqueo en "Ninguno", atras mandaba la app al fondo
                // desde cualquier pantalla y parecia que la cerraba.
                if (drawerPanel.visibility == View.VISIBLE) {
                    // El cajon es una pantalla mas: atras lo cierra y vuelve a
                    // la lista. Antes salia de la app desde aqui.
                    closeDrawer()
                    return
                }
                if (selectedVault != null) {
                    // Una boveda, las notas, la papelera o "Sin clasificar": se
                    // vuelve a todos los elementos.
                    selectedVault = null
                    titleView.text = "Todos los elementos"
                    applyFilter()
                    return
                }
                // Ya en la lista sin filtro: este es el ultimo nivel.
                salir()
            }

            /** El ultimo nivel: con el bloqueo en "Ninguno" la app se va al fondo. */
            private fun salir() {
                if (ClaveAjustes.bloqueo(this@VaultListActivity) == ClaveAjustes.BLOQUEO_NINGUNO) {
                    moveTaskToBack(true)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun pintarEtiquetaTema() {
        val nombre = when (ClaveTema.actual(this)) {
            ClaveTema.CLARO -> "claro"
            ClaveTema.OSCURO -> "oscuro"
            else -> "del sistema"
        }
        temaDetalle?.text = "Ahora: $nombre"
    }

    private fun elegirTema() {
        closeDrawer()
        val valores = arrayOf(ClaveTema.SISTEMA, ClaveTema.CLARO, ClaveTema.OSCURO)
        val etiquetas = arrayOf("Del sistema", "Claro", "Oscuro")
        val actual = valores.indexOf(ClaveTema.actual(this)).coerceAtLeast(0)
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Tema")
            .setSingleChoiceItems(etiquetas, actual) { dialogo, cual ->
                ClaveTema.guardar(this, valores[cual])
                dialogo.dismiss()
                ClaveTema.aplicar(this)
                pintarEtiquetaTema()
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        // El respaldo automático se pone al día al abrir la bóveda: si hoy
        // todavía no hay copia, se sube sola en segundo plano. Va en su propio
        // hilo porque dentro se abre la llave guardada con el chip de seguridad
        // del teléfono, y eso puede tardar: en el hilo principal se notaba como
        // un tirón al entrar.
        val paraElRespaldo = applicationContext
        Thread {
            // Al abrir la app se pregunta al servidor aunque la boveda no haya
            // cambiado: si lo ultimo se edito en el navegador, la copia del
            // portal es mas nueva y se pone aqui sin tocar nada.
            com.kunzisoft.keepass.app.ClaveRespaldoAuto.preguntarAlServidor(paraElRespaldo)
            // Y la cola de ordenes, ya: antes solo la miraba el trabajo de cada
            // 15 minutos, asi que una entrada que mandaba Instinct se quedaba
            // esperando un ciclo entero (o mas, si Android tenia la app
            // dormida). Primero la copia del portal y despues la orden, para
            // que la orden no se pierda si el portal trae algo mas nuevo.
            com.kunzisoft.keepass.app.ClaveOrdenesAuto.revisarAhora(paraElRespaldo)
        }.start()
        // Android 13 y siguientes no enseñan ni un aviso si la app no pide el
        // permiso. Se pide una vez, la primera vez que se abre la bóveda.
        pedirPermisoDeAvisos()
        // Relleno: el aviso solo esta mientras Clave no sea el servicio elegido
        // en Android. Al volver de esa pantalla se comprueba otra vez y se va.
        avisoRelleno.visibility = if (
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            !isCredentialProviderActivated()
        ) View.VISIBLE else View.GONE
        // Si el respaldo puso la copia del portal mientras la app estaba en
        // segundo plano, se aplica ahora en la boveda abierta.
        fusionFallidaPendiente = false
        revisarCopiaDelPortal()
        // Si el telefono ya tenia su identificador de avisos de una sesion
        // anterior, se manda al servidor en cuanto hay permiso de respaldo.
        com.kunzisoft.keepass.app.ClaveAvisos.asegurarSuscripcion(paraElRespaldo)
        // Viniendo de un aviso de contraseña filtrada, se abre Seguridad.
        if (com.kunzisoft.keepass.app.ClaveFiltradas.consumirPedidoDeSeguridad()) {
            com.kunzisoft.keepass.app.ClaveFiltradas.olvidarPendientes(this)
            abrirSeguridad()
        }
        // La revisión de filtradas va poco a poco y por detrás: como mucho 10
        // prefijos nuevos por pasada, sin frenar nada, y avisa solo de lo nuevo.
        if (allRows.isNotEmpty()) {
            com.kunzisoft.keepass.app.ClaveFiltradas.revisarSiToca(this, entradasParaFiltradas())
        }
        if (allRows.isNotEmpty()) abrirEntradaFiltradaPendiente()
        // Solo se recorre la boveda si se ha creado o editado algo, o si la ultima vez
        // se pinto vacia porque la boveda aun no habia cargado.
        if (!hayQueRecargar && allRows.isNotEmpty()) return
        val database = mDatabase ?: return
        onDatabaseRetrieved(database)
    }

    /**
     * Al irse la app a segundo plano se sube lo que haya cambiado: si añade una
     * contraseña y cierra, la copia sube sin esperar al día siguiente.
     */
    /**
     * Cuando el respaldo pone en el telefono la copia del portal, se recarga la
     * boveda abierta para que se vea lo nuevo sin cerrar sesion. Si la recarga
     * no puede, la app lo dice y la boveda se queda como estaba.
     */
    private val receptorRespaldo = object : android.content.BroadcastReceiver() {
        override fun onReceive(contexto: android.content.Context, intencion: android.content.Intent) {
            if (intencion.action != com.kunzisoft.keepass.utils.RESPALDO_APLICADO_ACTION) return
            runOnUiThread {
                fusionFallidaPendiente = false
                revisarCopiaDelPortal()
            }
        }
    }

    /**
     * Si el respaldo dejo la copia del portal en el archivo, se pone en la
     * boveda abierta sin cerrar sesion. La llave ya esta en memoria, asi que no
     * se pide la contrasena otra vez.
     *
     * Se mira al volver a la lista y tambien cuando el respaldo avisa. Dos
     * senales: la nota que deja el respaldo al aplicar la copia, y la fecha del
     * archivo, por si lo escribio otro camino (el trabajo diario, por ejemplo).
     */
    private fun revisarCopiaDelPortal() {
        val respaldo = com.kunzisoft.keepass.app.ClaveRespaldoAuto
        if (respaldo.sincronizacionPausada()) return
        if (fusionFallidaPendiente) return
        // El candado no puede quedarse puesto para siempre: si la tarea de
        // juntar no llega a avisar (se cae el servicio, la app se va a segundo
        // plano a mitad, se cancela), antes se quedaba cerrado y desde ahi la
        // lista no volvia a mirar el archivo hasta reiniciar la app. Esa era la
        // grieta por la que lo de ayer dejo de cubrirlo.
        if (copiaDelPortalEnCurso) {
            if (System.currentTimeMillis() - copiaDelPortalDesde < CANDADO_MAX_MS) return
            android.util.Log.w("ClaveRespaldoAuto", "el candado llevaba puesto demasiado: se suelta")
            copiaDelPortalEnCurso = false
            fusionEnCurso = false
            fusionTrasRecarga = false
            fusionPortalOperationId = null
            liberarBloqueoRespaldoPantalla()
        }
        val ruta = respaldo.rutaDeLaBoveda(this)
        if (ruta.isEmpty()) return
        val archivo = java.io.File(ruta)
        val cuando = if (archivo.exists()) archivo.lastModified() else 0L
        val pendiente = respaldo.hayPendienteDeRecargar(this)
        val visto = respaldo.bovedaVista(this)

        val base = mDatabase
        // Si la boveda abierta es otro archivo, este no es su asunto.
        val nombreAbierto = base?.fileUri?.lastPathSegment.orEmpty()
        if (nombreAbierto.isNotEmpty() && nombreAbierto != archivo.name) return
        // Sin boveda abierta no hay nada que recargar: al abrirla se lee el
        // archivo, que ya tiene la copia nueva.
        if (base == null || !base.loaded) {
            respaldo.marcarBovedaVista(this, cuando)
            return
        }

        val cambioEnElArchivo = visto > 0L && cuando > 0L && cuando > visto
        if (!pendiente && !cambioEnElArchivo) {
            if (visto == 0L) respaldo.marcarBovedaVista(this, cuando)
            return
        }
        // Una versión distinta del portal queda aparte; la copia del teléfono
        // sigue en su sitio hasta que la bóveda abierta termine la fusión.
        if (!pendiente && base.dataModifiedSinceLastLoading) return

        // Si el respaldo aplico la copia del portal, la boveda abierta sigue
        // teniendo lo del telefono. Se juntan las dos: se baja la copia del
        // portal y se fusiona con la que esta abierta, asi lo que se creo en el
        // portal y lo que se borro o cambio en el telefono quedan juntos. No se
        // pide la contrasena: la llave ya esta en memoria.
        // La pantalla y el Worker comparten este candado hasta acabar la
        // recarga o fusión del archivo.
        if (!respaldo.intentarBloquearCiclo()) return
        bloqueoRespaldoPantalla = true

        val aparte = respaldo.apartePendiente(this)
        if (aparte.isNotEmpty()) {
            copiaDelPortalEnCurso = true
            copiaDelPortalDesde = System.currentTimeMillis()
            fusionEnCurso = true
            respaldo.marcarBovedaVista(this, cuando)
            val contexto = applicationContext
            Thread {
                val bajada = try {
                    com.kunzisoft.keepass.app.ClaveRespaldoAuto.bajarUltimaSinBloqueo(contexto)
                } catch (e: Exception) {
                    android.util.Log.w("ClaveRespaldoAuto", "no se pudo bajar para juntar", e)
                    null
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) {
                        liberarBloqueoRespaldoPantalla()
                        return@runOnUiThread
                    }
                    if (bajada == null) {
                        // La copia local queda intacta y el conflicto sigue
                        // pendiente para volver a intentarlo al recuperar red.
                        fusionEnCurso = false
                        fusionPortalOperationId = null
                        copiaDelPortalEnCurso = false
                        aviso("No pude bajar la copia del portal. La bóveda del teléfono sigue intacta; volveré a intentarlo.")
                        liberarBloqueoRespaldoPantalla()
                        return@runOnUiThread
                    }
                    val operacion = respaldo.idFusionPendiente(this)
                    if (operacion.isEmpty()) {
                        fusionEnCurso = false
                        copiaDelPortalEnCurso = false
                        aviso("La copia del portal quedó pendiente, pero no pude asociar la fusión. No la subiré todavía.")
                        liberarBloqueoRespaldoPantalla()
                        return@runOnUiThread
                    }
                    fusionPortalOperationId = operacion
                    android.util.Log.i(
                        "ClaveRespaldoAuto",
                        "juntando la copia del portal (" + bajada.second + ") con la del telefono; operación=" + operacion
                    )
                    // El MergeDatabaseRunnable toma el mutex en su hilo de servicio;
                    // soltarlo aquí evita bloquearlo mientras espera este callback.
                    liberarBloqueoRespaldoPantalla()
                    mDatabaseViewModel.mergeDatabase(
                        save = true,
                        fromDatabaseUri = android.net.Uri.fromFile(bajada.first),
                        mainCredential = null,
                        operationId = operacion
                    )
                }
            }.start()
            return
        }

        // Sin nada que perder, lo primero es releer el archivo y repintar: es lo
        // mismo que cerrar y abrir la boveda, pero sin cerrarla. La copia del
        // telefono, si la hay, se junta despues de repintar.
        fusionTrasRecarga = aparte.isNotEmpty()
        copiaDelPortalEnCurso = true
        copiaDelPortalDesde = System.currentTimeMillis()
        android.util.Log.i("ClaveRespaldoAuto", "recargando la boveda: copia del portal en el archivo")
        mDatabaseViewModel.reloadDatabase(fixDuplicateUuid = false, forceReload = true)
        armarReintento()
    }

    /**
     * Si la tarea no avisa (se cae el servicio, se cancela), esto vuelve a
     * mirar el archivo pasado el tiempo del candado. Sin esto, con la pantalla
     * abierta y la tarea perdida, la lista se quedaba vieja hasta reiniciar.
     */
    private fun armarReintento() {
        if (reintentoArmado) return
        reintentoArmado = true
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            reintentoArmado = false
            if (!isFinishing && !isDestroyed) revisarCopiaDelPortal()
        }, CANDADO_MAX_MS + 1_000L)
    }

    /**
     * Baja la copia del portal y la junta con la boveda abierta. Es el camino de
     * cuando el telefono tiene cambios sin guardar: la fusion conserva los dos
     * lados. El candado se suelta al terminar, salga bien o mal.
     */
    private fun juntarCopiaDelPortal(aparte: String) {
        copiaDelPortalEnCurso = true
        copiaDelPortalDesde = System.currentTimeMillis()
        fusionTrasRecarga = false
        if (aparte.isEmpty()) {
            // Sin copia del telefono aparte no hay nada que juntar: se relee el
            // archivo, que ya es la copia del portal.
            mDatabaseViewModel.reloadDatabase(fixDuplicateUuid = false, forceReload = true)
            armarReintento()
            return
        }
        fusionEnCurso = true
        val contexto = applicationContext
        Thread {
            val bajada = try {
                com.kunzisoft.keepass.app.ClaveRespaldoAuto.bajarUltima(contexto)
            } catch (e: Exception) {
                android.util.Log.w("ClaveRespaldoAuto", "no se pudo bajar para juntar", e)
                null
            }
            runOnUiThread {
                if (bajada == null) {
                    // Sin copia del portal a mano, se relee el archivo, que ya
                    // la tiene.
                    fusionEnCurso = false
                    copiaDelPortalDesde = System.currentTimeMillis()
                    mDatabaseViewModel.reloadDatabase(fixDuplicateUuid = false, forceReload = true)
                    armarReintento()
                    return@runOnUiThread
                }
                android.util.Log.i(
                    "ClaveRespaldoAuto",
                    "juntando la copia del portal (" + bajada.second + ") con la del telefono"
                )
                mDatabaseViewModel.mergeDatabase(
                    save = true,
                    fromDatabaseUri = android.net.Uri.fromFile(bajada.first),
                    mainCredential = null
                )
                armarReintento()
            }
        }.start()
    }

    private fun liberarBloqueoRespaldoPantalla() {
        if (!bloqueoRespaldoPantalla) return
        bloqueoRespaldoPantalla = false
        com.kunzisoft.keepass.app.ClaveRespaldoAuto.desbloquearCiclo()
    }

    override fun onStart() {
        super.onStart()
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            receptorRespaldo,
            android.content.IntentFilter(com.kunzisoft.keepass.utils.RESPALDO_APLICADO_ACTION),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(receptorRespaldo)
        } catch (_: Exception) {
        }
        val paraElRespaldo = applicationContext
        Thread { com.kunzisoft.keepass.app.ClaveRespaldoAuto.subirSiToca(paraElRespaldo) }.start()
    }

    override fun onDestroy() {
        liberarBloqueoRespaldoPantalla()
        super.onDestroy()
    }

    private fun openDrawer() {
        // Se rearma al abrirlo: si algo cambio mientras estaba cerrado (una
        // papelera nueva, una boveda, una importacion), el cajon lo enseña.
        mDatabase?.let { base -> buildDrawer(base) }
        drawerScrim.visibility = View.VISIBLE
        drawerPanel.visibility = View.VISIBLE
        drawerPanel.translationX = -drawerPanel.width.toFloat()
        drawerPanel.animate().translationX(0f).setDuration(180).start()
    }

    private fun closeDrawer() {
        drawerPanel.animate().translationX(-drawerPanel.width.toFloat()).setDuration(150)
            .withEndAction {
                drawerPanel.visibility = View.GONE
                drawerScrim.visibility = View.GONE
            }.start()
    }

    override fun onDatabaseRetrieved(database: ContextualDatabase) {
        // Una boveda que aun no esta cargada no gasta la carga: se rearma cuando termine.
        // Antes se gastaba aqui y la lista se quedaba en cero filas para siempre, porque
        // nadie vuelve a avisar: DatabaseViewModel solo emite cuando cambia la instancia
        // (DatabaseViewModel.kt:68-77) y la instancia es el singleton de siempre.
        if (!database.loaded || database.rootGroup == null) {
            hayQueRecargar = true
            return
        }
        // La copia de prueba es para comparar pantallas con Proton: si la boveda
        // se abre vacia hay que crear las entradas a mano antes de poder mirar
        // nada. Se siembra una vez, y solo se mira la marca: da igual lo que
        // Toby tenga ya guardado, no tiene que borrar nada para verlas.
        if (!ClaveDemo.yaSembrada(this)) {
            ClaveDemo.marcarSembrada(this)
            if (ClaveDemo.sembrar(database)) {
                android.util.Log.i("ClaveDemo", "datos de ejemplo sembrados")
                try {
                    ClaveGuardado.guardar(this, database)
                } catch (e: Exception) {
                    android.util.Log.e("ClaveDemo", "No se pudo escribir la boveda", e)
                }
            }
        }
        if (!hayQueRecargar) return
        recargarLista(database)
    }

    /**
     * La única puerta de recarga de la lista. La llaman el aviso de la base de
     * datos, los lanzadores que vuelven de otra pantalla y el respaldo.
     *
     * Si en el mismo momento llegan dos peticiones (al volver de la ficha avisa a
     * la vez el lanzador y la base de datos), se recorre una sola vez: la
     * petición se anota y el recorrido se hace en el siguiente paso del hilo
     * principal. Antes se recorría la bóveda entera dos y tres veces por la misma
     * vuelta.
     */
    private fun recargarLista(base: ContextualDatabase? = null) {
        // Se usa la base que llega del aviso: en la primera carga mDatabase puede
        // no estar puesta todavía.
        val database = base ?: mDatabase ?: return
        if (!database.loaded || database.rootGroup == null) {
            hayQueRecargar = true
            return
        }
        if (recargaPendiente) return
        recargaPendiente = true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            recargaPendiente = false
            if (isFinishing || isDestroyed) return@post
            val actual = mDatabase ?: return@post
            if (!actual.loaded || actual.rootGroup == null) {
                hayQueRecargar = true
                return@post
            }
            recorrerYPublicar(actual)
        }
    }

    /** Recorre la bóveda y la pinta. En el hilo principal, como siempre. */
    private fun recorrerYPublicar(database: ContextualDatabase) {
        hayQueRecargar = false
        val inicio = System.nanoTime()
        val rows = mutableListOf<VaultRow>()
        try {
            val templates = try {
                database.templatesGroup
            } catch (e: Exception) {
                null
            }
            val papelera = try {
                database.recycleBin
            } catch (e: Exception) {
                null
            }
            database.rootGroup?.let { collect(it, rows, templates, papelera, null, false, database, true) }
        } catch (e: Exception) {
            android.util.Log.e("VaultListActivity", "No se pudo leer la boveda", e)
        }
        val msRecorrido = (System.nanoTime() - inicio) / 1_000_000
        android.util.Log.i("ClaveTiempos", "Recorrer la boveda: $msRecorrido ms, ${rows.size} entradas")
        allRows.clear()
        allRows.addAll(rows)
        buildDrawer(database)
        applyFilter()
        abrirEntradaFiltradaPendiente()

        // Con la bóveda ya leída se puede hacer la pasada de filtradas, que va por
        // detrás y no frena la lista.
        com.kunzisoft.keepass.app.ClaveFiltradas.revisarSiToca(this, entradasParaFiltradas())

        // Si se llegó tocando un aviso de contraseña filtrada, se abre Seguridad
        // de una vez. El extra se gasta para que no vuelva a saltar al girar.
        if (intent.getBooleanExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD, false)) {
            intent.removeExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD)
            // Ya lo vio: no se vuelve a poner al cerrar la bóveda.
            com.kunzisoft.keepass.app.ClaveFiltradas.olvidarPendientes(this)
            abrirSeguridad()
        }
        // Un conflicto que llegó mientras la bóveda estaba cerrada se puede
        // fusionar ahora que esta instancia ya abrió con la clave correcta.
        if (!fusionFallidaPendiente &&
            com.kunzisoft.keepass.app.ClaveRespaldoAuto.hayPendienteDeRecargar(this)
        ) {
            revisarCopiaDelPortal()
        }
    }

    /**
     * Si la app ya estaba abierta y se llega tocando el aviso, Android trae el
     * extra por aquí, no por onCreate: sin esto, tocar el aviso con la app
     * abierta no hacía nada.
     */
    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        if (intent == null) return
        setIntent(intent)
        if (!intent.getBooleanExtra(
                com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD, false
            )
        ) {
            return
        }
        intent.removeExtra(com.kunzisoft.keepass.app.ClaveFiltradas.ABRIR_SEGURIDAD)
        com.kunzisoft.keepass.app.ClaveFiltradas.olvidarPendientes(this)
        abrirSeguridad()
    }

    /**
     * Pide el permiso de avisos (Android 13 o más). Una sola vez: si se niega,
     * no se vuelve a preguntar en cada apertura; el interruptor de Ajustes y los
     * ajustes del teléfono siguen mandando.
     */
    private fun pedirPermisoDeAvisos() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val permiso = android.Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permiso) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return
        }
        val prefs = getSharedPreferences("clave_filtradas", MODE_PRIVATE)
        if (prefs.getBoolean("permiso_avisos_pedido", false)) return
        prefs.edit().putBoolean("permiso_avisos_pedido", true).apply()
        try {
            requestPermissions(arrayOf(permiso), 4321)
        } catch (e: Exception) {
            android.util.Log.i("ClaveFiltradas", "no se pudo pedir el permiso: " + e.message)
        }
    }

    /** Nombre y contraseña de cada entrada viva, para la revisión de filtradas. */
    private fun entradasParaFiltradas(): List<com.kunzisoft.keepass.app.ClaveFiltradas.Entrada> =
        allRows.filter { !it.enPapelera }
            .map {
                com.kunzisoft.keepass.app.ClaveFiltradas.Entrada(
                    it.entrada(), it.title, it.username, it.password
                )
            }

    /** Abre desde un aviso la fila exacta identificada por el UUID de KeePass. */
    private fun abrirEntradaFiltradaPendiente() {
        val uuid = com.kunzisoft.keepass.app.ClaveFiltradas.consumirPedidoDeEntrada()
        if (uuid.isEmpty()) return
        val fila = allRows.firstOrNull { !it.enPapelera && it.entrada() == uuid }
        if (fila == null) {
            android.widget.Toast.makeText(
                this, "La entrada del aviso ya no está en esta bóveda.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        abrirFicha(fila)
    }

    /**
     * KeePassDX pregunta "la base de datos cambio fuera de la app" cuando ve el
     * archivo tocado. Si el que lo toco fue nuestra copia del portal, no se
     * pregunta nada: se recarga solo y en silencio.
     */
    override fun manageDatabaseInfo(): Boolean {
        val respaldo = com.kunzisoft.keepass.app.ClaveRespaldoAuto
        return !copiaDelPortalEnCurso && !respaldo.hayPendienteDeRecargar(this)
    }

    override fun onDatabaseActionFinished(
        database: ContextualDatabase,
        actionTask: String,
        result: ActionRunnable.Result
    ) {
        // Aqui si llega el aviso de que una accion termino, incluida la carga. Si la boveda
        // ya esta cargada y la lista se quedo sin filas, se rearma en este momento.
        // La recarga trae entradas nuevas: se rehace la lista aunque ya tenga
        // filas, que es justo el caso de la copia del portal.
        val recarga = actionTask ==
            com.kunzisoft.keepass.services.DatabaseTaskNotificationService.ACTION_DATABASE_RELOAD_TASK
        if (recarga && result.isSuccess && database.loaded && database.rootGroup != null) {
            // Se apunta la foto del archivo para que el aviso de KeePassDX no
            // vuelva a salir en la siguiente vuelta.
            mDatabaseViewModel.onDatabaseChangeValidated()
            hayQueRecargar = true
            onDatabaseRetrieved(database)
            val ruta = com.kunzisoft.keepass.app.ClaveRespaldoAuto.rutaDeLaBoveda(this)
            if (ruta.isNotEmpty()) {
                com.kunzisoft.keepass.app.ClaveRespaldoAuto.marcarBovedaVista(
                    this, java.io.File(ruta).lastModified()
                )
            }
            liberarBloqueoRespaldoPantalla()
            return
        }
        if (recarga && !result.isSuccess) {
            // No se pudo releer el archivo. La nota se queda puesta para
            // reintentar al volver, y el candado se suelta: si no, se queda
            // cerrado y la lista no vuelve a mirar el archivo nunca mas.
            android.util.Log.w("ClaveRespaldoAuto", "no se pudo recargar la boveda: se reintenta al volver")
            copiaDelPortalEnCurso = false
            liberarBloqueoRespaldoPantalla()
        }
        // Fusion terminada: la boveda ya tiene lo de los dos lados. Se sube el
        // resultado para que el servidor tenga exactamente lo mismo.
        if (actionTask ==
            com.kunzisoft.keepass.services.DatabaseTaskNotificationService.ACTION_DATABASE_MERGE_TASK &&
            fusionEnCurso
        ) {
            val completedOperationId = result.data?.getString(
                com.kunzisoft.keepass.database.action.MergeDatabaseRunnable.MERGE_OPERATION_ID_KEY
            ).orEmpty()
            val expectedOperationId = fusionPortalOperationId
            if (expectedOperationId.isNullOrEmpty() || completedOperationId != expectedOperationId) {
                android.util.Log.i(
                    "ClaveRespaldoAuto",
                    "se ignora un resultado de fusión que no corresponde a la operación pendiente"
                )
                return
            }
            fusionEnCurso = false
            fusionPortalOperationId = null
            copiaDelPortalEnCurso = false
            if (result.isSuccess) {
                val portalAceptado =
                    com.kunzisoft.keepass.app.ClaveRespaldoAuto.confirmarFusionDelPortal(
                        this, completedOperationId
                    )
                if (!portalAceptado) {
                    fusionFallidaPendiente = true
                    aviso("La bóveda se fusionó, pero no pude confirmar la versión del portal. No subiré hasta volver a verificarla.")
                    hayQueRecargar = true
                    onDatabaseRetrieved(database)
                    liberarBloqueoRespaldoPantalla()
                    return
                }
                mDatabaseViewModel.onDatabaseChangeValidated()
                hayQueRecargar = true
                onDatabaseRetrieved(database)
                // La lista ya tiene las dos copias: ahora si se borra la nota.
                com.kunzisoft.keepass.app.ClaveRespaldoAuto.olvidarPendienteDeRecargar(this)
                reintentoArmado = false
                val ruta = com.kunzisoft.keepass.app.ClaveRespaldoAuto.rutaDeLaBoveda(this)
                if (ruta.isNotEmpty()) {
                    com.kunzisoft.keepass.app.ClaveRespaldoAuto.marcarBovedaVista(
                        this, java.io.File(ruta).lastModified()
                    )
                }
                android.util.Log.i("ClaveRespaldoAuto", "fusion hecha: se sube el resultado")
                aviso("Choque resuelto: se fusionaron las copias del teléfono y del portal.")
                val contexto = applicationContext
                Thread { com.kunzisoft.keepass.app.ClaveRespaldoAuto.subir(contexto) }.start()
            } else {
                // No se acepta la versión del portal si no abrió durante la
                // fusión. Las dos copias siguen guardadas y el aviso queda visible.
                fusionFallidaPendiente = true
                android.util.Log.w("ClaveRespaldoAuto", "no se pudo juntar: se conservan las dos copias")
                aviso("No pude abrir y fusionar la copia del portal. Conservé ambas copias aparte.")
                hayQueRecargar = true
                onDatabaseRetrieved(database)
            }
            liberarBloqueoRespaldoPantalla()
            return
        }
        // Un guardado cambia la fecha del archivo sin traer nada nuevo: se
        // apunta para no confundirlo con una copia del portal.
        if (actionTask ==
            com.kunzisoft.keepass.services.DatabaseTaskNotificationService.ACTION_DATABASE_SAVE &&
            result.isSuccess
        ) {
            val ruta = com.kunzisoft.keepass.app.ClaveRespaldoAuto.rutaDeLaBoveda(this)
            if (ruta.isNotEmpty()) {
                com.kunzisoft.keepass.app.ClaveRespaldoAuto.marcarBovedaVista(
                    this, java.io.File(ruta).lastModified()
                )
            }
        }
        if (database.loaded && database.rootGroup != null && allRows.isEmpty()) {
            hayQueRecargar = true
            onDatabaseRetrieved(database)
        }
    }

    /** Como Proton: las bovedas y, debajo, la papelera cuando tiene algo. Sin plantillas. */
    private fun buildDrawer(database: ContextualDatabase) {
        drawerVaults.removeAllViews()
        accionesCajon.removeAllViews()
        val plantillas = try {
            database.templatesGroup
        } catch (e: Exception) {
            null
        }
        val papelera = try {
            database.recycleBin
        } catch (e: Exception) {
            null
        }
        // Como Proton: "Todos los elementos" es la primera fila del cajon, con
        // su cuenta, y debajo vienen las bovedas.
        val vivas = allRows.count { !it.enPapelera }
        addDrawerRow(
            "Todos los elementos", vivas, null,
            detalle = if (vivas == 1) "1 elemento" else "$vivas elementos",
            icono = R.drawable.ic_current_folder_white_24dp,
            esAccion = false,
            accion = {
                selectedVault = null
                titleView.text = "Todos los elementos"
                closeDrawer()
                applyFilter()
            }
        )
        database.rootGroup?.getChildGroups()?.forEach { group ->
            if ((plantillas != null && group == plantillas) ||
                (papelera != null && group == papelera)
            ) {
                return@forEach
            }
            val name = group.title.ifEmpty { "(sin nombre)" }
            val count = allRows.count { it.vault == name }
            addDrawerRow(
                name, count, name,
                detalle = if (count == 1) "1 elemento" else "$count elementos",
                inicial = name,
                flecha = true,
                bitmap = iconoDeBoveda(database, group),
                grupo = group
            )
        }
        // Proton no tiene fila "sin boveda": una entrada suelta se ve en "Todos
        // los elementos", que es donde aparece todo. Aqui igual: la fila se va y
        // esas entradas se siguen viendo en Todos los elementos.
        if (selectedVault == SIN_BOVEDA) {
            selectedVault = null
            titleView.text = "Todos los elementos"
        }
        // Como en Proton (HomeDrawerList.kt, lineas 318-328): la papelera va
        // debajo de las bovedas SIEMPRE, con su contador aunque sea cero. Antes
        // se escondia cuando estaba vacia, y por eso no habia forma de encontrarla.
        val enPapelera = allRows.count { it.enPapelera }
        addDrawerRow(
            "Papelera", enPapelera, PAPELERA,
            detalle = if (enPapelera == 1) "1 elemento" else "$enPapelera elementos",
            icono = R.drawable.ic_content_delete_white_24dp
        )

        // Como Proton, aqui solo van las bovedas: los codigos de dos pasos viven
        // en Explorar > Herramientas > Codigos (PassHomeBottomBar.kt y
        // ExploreContent.kt) y las notas no tienen seccion propia, son entradas
        // del tipo Nota que se crean con el "+" y se ven en la lista.

        // Proton, en su cajon, solo tiene: Todos los elementos, las bovedas y la
        // papelera. Lo que estaba aqui de mas se fue a donde Proton lo tiene:
        //   - Nueva boveda -> el boton "Organizar bovedas", abajo del cajon.
        //   - Generar una contrasena -> Explorar > Herramientas.
        //   - Duplicados y los QR -> Explorar > Herramientas.
        //   - Guardar copia y Respaldo automatico -> Ajustes > La boveda.
        //   - Tema y Cerrar la boveda -> ya estaban en Ajustes; aqui sobraban.
        val organizar = TextView(this)
        organizar.text = "Organizar bóvedas"
        organizar.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_accent_soft)
        )
        organizar.textSize = 16f
        organizar.gravity = android.view.Gravity.CENTER
        organizar.setBackgroundResource(R.drawable.bg_fila_pulsable)
        organizar.setPadding(0, dp(14), 0, dp(14))
        organizar.isClickable = true
        organizar.setOnClickListener {
            closeDrawer()
            hojaOrganizarBovedas()
        }
        accionesCajon.addView(organizar)
    }

    /**
     * "Organizar bovedas", como el boton de abajo del cajon de Proton: la lista
     * de bovedas, cada una se puede editar, y la de crear una nueva.
     *
     * En Proton es una pantalla entera. Aqui es una hoja porque el trabajo con
     * la base ya vive en esta pantalla; lo que se ve y lo que se puede hacer es
     * lo mismo.
     */
    private fun hojaOrganizarBovedas() {
        val database = mDatabase ?: return
        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_hoja)
        caja.setPadding(dp(16), dp(16), dp(16), dp(32))

        val titulo = TextView(this)
        titulo.text = "Organizar bóvedas"
        titulo.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_text)
        )
        titulo.textSize = 20f
        titulo.setTypeface(titulo.typeface, android.graphics.Typeface.BOLD)
        titulo.gravity = android.view.Gravity.CENTER_HORIZONTAL
        titulo.setPadding(0, dp(4), 0, dp(14))
        caja.addView(titulo)

        val lista = LinearLayout(this)
        lista.orientation = LinearLayout.VERTICAL
        lista.setBackgroundResource(R.drawable.bg_field_clave)
        caja.addView(lista)

        val plantillas = try {
            database.templatesGroup
        } catch (e: Exception) {
            null
        }
        val papelera = try {
            database.recycleBin
        } catch (e: Exception) {
            null
        }
        database.rootGroup?.getChildGroups()?.forEach { grupo ->
            if ((plantillas != null && grupo == plantillas) ||
                (papelera != null && grupo == papelera)
            ) {
                return@forEach
            }
            val nombre = grupo.title.ifEmpty { "(sin nombre)" }
            val cuantos = allRows.count { it.vault == nombre }
            if (lista.childCount > 0) {
                val raya = View(this)
                raya.setBackgroundColor(
                    androidx.core.content.ContextCompat.getColor(this, R.color.clave_border)
                )
                raya.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
                )
                lista.addView(raya)
            }
            val fila = TextView(this)
            fila.text = nombre + "  ·  " + cuantos
            fila.setTextColor(
                androidx.core.content.ContextCompat.getColor(this, R.color.clave_text)
            )
            fila.textSize = 17f
            fila.setPadding(dp(16), dp(16), dp(16), dp(16))
            fila.isClickable = true
            fila.setOnClickListener {
                dialogoOrganizar?.dismiss()
                editarBoveda(grupo)
            }
            lista.addView(fila)
        }

        val nueva = TextView(this)
        nueva.text = "Nueva bóveda"
        nueva.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_accent_soft)
        )
        nueva.textSize = 17f
        nueva.setTypeface(nueva.typeface, android.graphics.Typeface.BOLD)
        nueva.setPadding(dp(4), dp(16), dp(4), dp(4))
        nueva.isClickable = true
        nueva.setOnClickListener {
            dialogoOrganizar?.dismiss()
            nuevaBoveda()
        }
        caja.addView(nueva)

        val dialogo = android.app.Dialog(
            this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar
        )
        dialogoOrganizar = dialogo
        dialogo.setContentView(caja)
        dialogo.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialogo.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogo.window?.setGravity(android.view.Gravity.BOTTOM)
        dialogo.show()
    }

    private var dialogoOrganizar: android.app.Dialog? = null

    private fun addDrawerSeccion(titulo: String) {
        val texto = TextView(this)
        texto.text = titulo
        texto.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        texto.textSize = 12f
        texto.letterSpacing = 0.06f
        texto.setPadding(dp(4), dp(16), 0, dp(4))
        accionesCajon.addView(texto)
    }

    /**
     * Una fila del cajon: el nombre arriba y lo que hay dentro (o lo que hace)
     * abajo, con una linea fina que la separa de la siguiente. Antes era una
     * sola linea con el numero entre parentesis y las acciones se confundian
     * con las bovedas.
     */
    private fun addDrawerRow(
        label: String,
        count: Int,
        vault: String?,
        enabled: Boolean = true,
        detalle: String? = null,
        peligro: Boolean = false,
        icono: Int = 0,
        /** La inicial del nombre en un circulo de color, como el avatar de Proton. */
        inicial: String? = null,
        /** El icono propio de la boveda, si tiene uno. */
        bitmap: android.graphics.Bitmap? = null,
        /** La boveda a la que pertenece la fila, para su menu. */
        grupo: Group? = null,
        /** La flecha de la izquierda: la tienen las bovedas, no las acciones. */
        flecha: Boolean = false,
        accion: (() -> Unit)? = null,
        /** Si es una accion va abajo, con las demas acciones, y en color de acento. */
        esAccion: Boolean = accion != null
    ): TextView {
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = android.view.Gravity.CENTER_VERTICAL
        // 50 dp de alto con las dos lineas dentro: lo que se aprobo.
        // Proton (HomeDrawerRow.kt:79-82): 16 dp a la izquierda y 12 arriba y
        // abajo; el icono de 40 y 12 dp hasta el texto (VaultIcon.kt:49-56, que
        // lo dibuja en un circulo de 40).
        fila.minimumHeight = dp(68)
        fila.setPadding(dp(16), dp(12), dp(16), dp(12))

        // La flecha de las bovedas, como en Proton.
        if (flecha) {
            val punto = TextView(this)
            punto.text = "›"
            punto.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
            punto.textSize = 18f
            punto.setPadding(0, 0, dp(8), 0)
            fila.addView(punto)
        }

        // El hueco del icono va siempre, con icono o sin el, para que los
        // nombres queden alineados en toda la columna.
        val marco = android.widget.FrameLayout(this)
        marco.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        if (bitmap != null) {
            val vista = android.widget.ImageView(this)
            vista.layoutParams = android.widget.FrameLayout.LayoutParams(dp(40), dp(40))
                .apply { gravity = android.view.Gravity.CENTER }
            vista.setImageBitmap(
                ClaveIconos.iconoRedondo(
                    bitmap, dp(40),
                    ContextCompat.getColor(this, R.color.clave_logo_box),
                    "boveda|" + label
                )
            )
            vista.contentDescription = label
            marco.addView(vista)
        } else if (inicial != null) {
            val vista = android.widget.ImageView(this)
            vista.layoutParams = android.widget.FrameLayout.LayoutParams(dp(40), dp(40))
                .apply { gravity = android.view.Gravity.CENTER }
            vista.setImageBitmap(
                ClaveIconos.letraBitmap(inicial, dp(40), ClaveIconos.color(inicial))
            )
            vista.contentDescription = label
            marco.addView(vista)
        } else if (icono != 0) {
            val fondo = android.widget.ImageView(this)
            fondo.layoutParams = android.widget.FrameLayout.LayoutParams(dp(40), dp(40))
                .apply { gravity = android.view.Gravity.CENTER }
            fondo.setImageBitmap(
                ClaveIconos.circuloBitmap(
                    dp(40), ContextCompat.getColor(this, R.color.clave_logo_box)
                )
            )
            marco.addView(fondo)
            val vista = android.widget.ImageView(this)
            vista.layoutParams = android.widget.FrameLayout.LayoutParams(dp(24), dp(24))
                .apply { gravity = android.view.Gravity.CENTER }
            vista.setImageResource(icono)
            vista.setColorFilter(
                ContextCompat.getColor(this, if (peligro) R.color.clave_peligro else R.color.clave_text2)
            )
            vista.contentDescription = label
            marco.addView(vista)
        }
        fila.addView(marco)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        columna.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        columna.setPadding(dp(12), 0, 0, 0)
        fila.addView(columna)

        val titulo = TextView(this)
        titulo.text = label
        titulo.setTextColor(
            ContextCompat.getColor(
                this,
                when {
                    peligro -> R.color.clave_peligro
                    esAccion -> R.color.clave_accent_soft
                    enabled -> R.color.clave_text
                    else -> R.color.clave_text2
                }
            )
        )
        titulo.textSize = 16f
        columna.addView(titulo)

        val sub = TextView(this)
        val texto = detalle ?: if (count >= 0) {
            if (count == 1) "1 elemento" else "$count elementos"
        } else {
            ""
        }
        sub.text = texto
        sub.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        sub.textSize = 14f
        sub.setPadding(0, dp(4), 0, 0)
        columna.addView(sub)

        if (grupo != null) {
            // Pulsacion larga en una boveda: cambiarle el nombre, el icono o quitarla.
            fila.setOnLongClickListener {
                menuBoveda(grupo)
                true
            }
        }
        when {
            accion != null -> fila.setOnClickListener { accion.invoke() }
            enabled && vault != null -> fila.setOnClickListener {
                selectedVault = vault
                titleView.text = vault
                // Cambiar de sitio con una busqueda puesta dejaba la boveda nueva
                // filtrada por la palabra de antes, y parecia vacia.
                if (!searchView.text.isNullOrEmpty()) searchView.text.clear()
                closeDrawer()
                applyFilter()
            }
        }
        // Las bovedas arriba y las acciones abajo, cada una con su separador.
        val destino = if (esAccion) accionesCajon else drawerVaults
        destino.addView(fila)
        destino.addView(separadorCajon())
        // Se devuelve la segunda linea: la del tema la cambia sin tocar el nombre.
        return sub
    }

    /** La linea fina que separa una fila del cajon de la siguiente. */
    private fun separadorCajon(): View {
        val linea = View(this)
        linea.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 1
        )
        linea.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_border))
        return linea
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()


    /**
     * La cabecera de la papelera, como Proton: el icono del bote en el circulo,
     * el titulo "Papelera" y el buscador diciendo que busca ahi dentro. Fuera de
     * la papelera todo queda como estaba.
     */
    private fun pintarCabecera(enPapelera: Boolean) {
        if (enPapelera) {
            titleView.text = "Papelera"
            findViewById<ImageView>(R.id.vault_menu)?.setImageResource(
                R.drawable.ic_content_delete_white_24dp
            )
            searchView.hint = "Buscar en la papelera…"
        } else {
            // Al salir de la papelera, el icono y el buscador vuelven a lo suyo.
            findViewById<ImageView>(R.id.vault_menu)?.setImageResource(
                R.drawable.ic_nav_list
            )
            searchView.hint = "Buscar en todos los elementos"
        }
    }

    private fun applyFilter() {
        val query = searchView.text?.toString()?.trim()?.lowercase().orEmpty()
        val verPapelera = selectedVault == PAPELERA
        pintarCabecera(verPapelera)
        // El "+" de la cabecera ya no existe: se crea con el boton del centro de
        // la barra de abajo, como en Proton.
        val tipoPedido = filtroTipo
        val filtered = allRows.filter { row ->
            val enSuSitio = if (verPapelera) {
                row.enPapelera
            } else if (selectedVault == SIN_BOVEDA) {
                !row.enPapelera && row.vault == null
            } else if (selectedVault == NOTAS) {
                !row.enPapelera && row.tipo == Tipo.NOTA
            } else if (selectedVault == null) {
                // "Todos los elementos" si lleva las notas: es la vista completa.
                !row.enPapelera
            } else {
                // Dentro de una boveda se ven sus entradas; las notas tienen su
                // propia fila en el cajon y no se mezclan.
                !row.enPapelera && row.tipo != Tipo.NOTA && row.vault == selectedVault
            }
            enSuSitio && (tipoPedido == null || row.tipo == tipoPedido) && (query.isEmpty() ||
                row.title.lowercase().contains(query) ||
                row.username.lowercase().contains(query) ||
                row.url.lowercase().contains(query) ||
                row.note.lowercase().contains(query) ||
                row.subtitle.lowercase().contains(query) ||
                row.etiquetas.any { it.lowercase().contains(query) })
        }
        if (verPapelera) {
            // La papelera se lista tal cual, sin grupos por antiguedad.
            val items = mutableListOf<ListItem>()
            if (filtered.isEmpty()) {
                items.add(ListItem.Header("La papelera esta vacia"))
            } else {
                items.add(ListItem.Header("En la papelera"))
                filtered.sortedBy { it.title.lowercase() }.forEach { items.add(ListItem.Row(it)) }
            }
            adapter.submit(items)
            return
        }
        adapter.submit(groupByAge(filtered))
    }

    /** Agrupa como Proton Pass: hoy, esta semana, últimas dos semanas y anteriores. */
    private fun groupByAge(rows: List<VaultRow>): List<ListItem> {
        val out = mutableListOf<ListItem>()
        val now = Calendar.getInstance()
        val startOfToday = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val weekAgo = startOfToday - 6L * 24 * 60 * 60 * 1000
        val twoWeeksAgo = startOfToday - 13L * 24 * 60 * 60 * 1000

        val today = mutableListOf<VaultRow>()
        val ayer = mutableListOf<VaultRow>()
        val yesterday = startOfToday - 24 * 60 * 60 * 1000L
        val week = mutableListOf<VaultRow>()
        val older = mutableListOf<VaultRow>()
        rows.forEach { row ->
            if (row.anclado) return@forEach
            when {
                row.lastModified >= startOfToday -> today.add(row)
                // "Ayer" va aparte, como en Proton: no es lo mismo lo de hoy que
                // lo de ayer y lo de esta semana.
                row.lastModified >= yesterday -> ayer.add(row)
                row.lastModified >= weekAgo -> week.add(row)
                else -> older.add(row)
            }
        }
        val anclados = rows.filter { it.anclado }
        if (anclados.isNotEmpty()) {
            out.add(ListItem.Header("Anclados"))
            anclados.sortedBy { it.title.lowercase() }.forEach { out.add(ListItem.Row(it)) }
        }
        fun add(label: String, list: List<VaultRow>) {
            if (list.isEmpty()) return
            out.add(ListItem.Header(label))
            list.sortedByDescending { it.lastModified }.forEach { out.add(ListItem.Row(it)) }
        }
        add("Hoy", today)
        add("Ayer", ayer)
        add("Esta semana", week)
        add("Anteriores", older)
        return out
    }

    private fun collect(
        group: Group,
        out: MutableList<VaultRow>,
        templates: Group?,
        papelera: Group?,
        vault: String?,
        dentroDePapelera: Boolean = false,
        database: ContextualDatabase,
        esRaiz: Boolean = false
    ) {
        // Igualdad, no identidad: el motor crea una instancia nueva cada vez
        // (asi lo hace DefaultNodeFilter.kt:43). Con === se colaban las plantillas.
        if (templates != null && group == templates) return
        // La papelera se recorre como un grupo mas, pero lo que hay dentro se marca
        // para que solo salga cuando se pide la papelera. Antes se saltaba entera y
        // "Mover a la papelera" parecia un borrado sin vuelta.
        val enPapelera = dentroDePapelera || (papelera != null && group == papelera)
        // Las bovedas son los grupos de primer nivel: cada una lleva SU nombre.
        // Antes los hijos heredaban el nombre de la raiz (Database), asi que
        // ninguna fila contaba para su boveda y todos los contadores daban 0.
        val vaultName = if (enPapelera || esRaiz) null else (vault ?: group.title.ifEmpty { null })
        group.getChildEntries().forEach { entry ->
            val title = entry.title
            val subtitle = entry.username.ifEmpty { entry.url }
            val icono = iconoDeLaEntrada(database, entry)
            val tipoFila = tipoGuardado(entry) ?: inferirTipo(
                title, entry.username, String(entry.password), entry.url, entry.notes
            )
            out.add(
                VaultRow(
                    logo = title.take(1).uppercase().ifEmpty { "?" },
                    otpSecret = try {
                        entry.getOtpElement()?.getBase32Secret()?.concatToString().orEmpty()
                    } catch (e: Exception) {
                        ""
                    },
                    nodeId = entry.nodeId,
                    entry = entry,
                    etiquetas = try {
                        (0 until entry.tags.size())
                            .map { entry.tags.get(it).name }
                            .filter { it.isNotBlank() && !it.startsWith("clave:") }
                    } catch (e: Exception) {
                        emptyList()
                    },
                    anclado = try {
                        entry.tags.contains(ETIQUETA_ANCLADO)
                    } catch (e: Exception) {
                        false
                    },
                    tipo = tipoFila,
                    title = title.ifEmpty { "(sin título)" },
                    subtitle = subtitle,
                    username = entry.username,
                    password = String(entry.password),
                    url = entry.url,
                    note = entry.notes,
                    vault = vaultName,
                    enPapelera = enPapelera,
                    otp = try {
                        entry.getExtraFields()
                            .firstOrNull { it.name == ClaveDosPasos.CAMPO }
                            ?.protectedValue?.toString().orEmpty()
                    } catch (e: Exception) {
                        ""
                    },
                    extras = extrasDe(entry),
                    iconoPropio = icono.first,
                    iconoBytes = icono.second,
                    lastModified = try {
                        entry.lastModificationTime.instant.millis
                    } catch (e: Exception) {
                        0L
                    }
                )
            )
        }
        group.getChildGroups().forEach {
            collect(it, out, templates, papelera, vaultName, enPapelera, database, false)
        }
    }

    /** Los campos propios del tipo que se ensenan en la ficha. El 2FA va aparte. */
    private fun extrasDe(entry: com.kunzisoft.keepass.database.element.Entry): Array<String> {
        return try {
            entry.getExtraFields()
                .filter { it.protectedValue.length() > 0 }
                .filter { campo ->
                    campo.name != ClaveDosPasos.CAMPO &&
                        campo.name != "TOTP Seed" &&
                        campo.name != "TOTP Settings" &&
                        !campo.name.startsWith("HmacOtp-") &&
                        !campo.name.startsWith("TimeOtp-")
                }
                .map { it.name + "|" + it.protectedValue.toString() }
                .toTypedArray()
        } catch (e: Exception) {
            arrayOf<String>()
        }
    }

    /** La imagen propia de la entrada (la que eligio el usuario), si tiene una. */
    private fun iconoDeLaEntrada(
        database: ContextualDatabase,
        entry: com.kunzisoft.keepass.database.element.Entry
    ): Pair<Bitmap?, ByteArray?> {
        return try {
            val propio = entry.icon.custom
            if (propio.isUnknown) {
                Pair(null, null)
            } else {
                val binario = database.getBinaryForCustomIcon(propio.uuid)
                if (binario == null || !binario.dataExists()) {
                    Pair(null, null)
                } else {
                    val bytes = binario.getInputDataStream(database.binaryCache).use { it.readBytes() }
                    val mapa = try {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } catch (e: Exception) {
                        null
                    }
                    Pair(mapa, bytes)
                }
            }
        } catch (e: Exception) {
            Pair(null, null)
        }
    }

    /** Abre la ficha y se entera si la entrada cambio alli dentro. */
    private fun abrirFicha(row: VaultRow) {
        mEntryEditLauncher.launch(
            VaultEntryActivity.intent(
                context = this,
                title = row.title,
                username = row.username,
                password = row.password,
                url = row.url,
                note = row.note,
                otpSecret = row.otp.ifEmpty { row.otpSecret },
                extras = row.extras,
                nodeId = row.nodeId,
                tipo = claveDeFila(row),
                icono = row.iconoBytes,
                boveda = row.vault.orEmpty(),
                creado = try {
                    row.entry?.creationTime?.toMilliseconds() ?: 0L
                } catch (e: Exception) {
                    0L
                },
                modificado = row.lastModified,
                adjuntos = try {
                    val base = mDatabase
                    val entrada = row.entry
                    if (base != null && entrada != null) {
                        ClaveAdjuntos.volcar(this, base, entrada)
                    } else {
                        arrayListOf()
                    }
                } catch (e: Exception) {
                    android.util.Log.e("ClaveAdjuntos", "No se pudo preparar la ficha", e)
                    arrayListOf()
                }
            )
        )
    }

    /** Debil: menos de 12 caracteres o hecha de uno o dos simbolos distintos. */
    private fun esDebil(password: String): Boolean =
        password.isNotEmpty() && (password.length < 12 || password.toSet().size <= 2)

    /**
     * Abre Seguridad con lo que hay contado. Se manda el detalle de cada cosa
     * que se puede arreglar, para que al tocar una fila se vea su lista sin
     * volver a abrir la boveda.
     */
    /**
     * Lo que identifica la entrada en las listas del monitor. Es el nodeId, que
     * en una boveda KDBX es el uuid de la entrada y se escribe igual siempre
     * (NodeIdUUID.toString), aunque la lista se recorra de nuevo.
     */
    private fun VaultRow.entrada(): String = nodeId?.toString().orEmpty()

    private fun abrirSeguridad() {
        val vivas = allRows.filter { !it.enPapelera }
        val debiles = vivas.filter { esDebil(it.password) }.take(300).map {
            it.title + "|" + it.subtitle + "|" + it.url + "|" +
                it.password.length + " caracteres|" + it.entrada()
        }
        val repetidas = vivas.filter { it.password.isNotEmpty() }
            .groupBy { it.password }
            .filterValues { it.size > 1 }
            .values.take(300)
            .map { lista ->
                val primera = lista.first()
                primera.title + "|" + primera.subtitle + "|" + primera.url + "|" +
                    "en " + lista.size + " elementos|" + primera.entrada()
            }
        // Solo cuentas de verdad: un inicio de sesión con usuario o dirección.
        // Antes entraba cualquier cosa sin el campo de dos pasos, notas incluidas,
        // y salían como si fueran un fallo.
        val cuentas = vivas.filter {
            it.tipo == Tipo.LOGIN && (it.subtitle.isNotBlank() || it.url.isNotBlank())
        }
        val sinCodigoTodas = cuentas.filter { it.otpSecret.isBlank() && it.otp.isBlank() }
        // Y solo se avisa de las que son de un sitio que de verdad ofrece dos pasos.
        val sitiosConDosPasos = com.kunzisoft.keepass.app.ClaveDosPasos.lista(this)
        val sinCodigo = sinCodigoTodas
            .filter { com.kunzisoft.keepass.app.ClaveDosPasos.ofrece(sitiosConDosPasos, it.url) }
            .take(300)
            .map { it.title + "|" + it.subtitle + "|" + it.url + "|" + it.entrada() }
        // Las de sitios que no están en la lista no son un fallo: van aparte.
        val sinDatos = sinCodigoTodas
            .filter { !com.kunzisoft.keepass.app.ClaveDosPasos.ofrece(sitiosConDosPasos, it.url) }
            .take(300)
            .map { it.title + "|" + it.subtitle + "|" + it.url + "|" + it.entrada() }
        val conCodigo = cuentas.count { it.otpSecret.isNotBlank() || it.otp.isNotBlank() }
        com.kunzisoft.keepass.app.ClaveDosPasos.refrescarSiToca(this)
        // Para la revisión de filtraciones: el SHA-1 se saca aquí y solo sale del
        // teléfono el prefijo, ya en la pantalla de Seguridad.
        val candidatas = vivas.filter { it.password.isNotEmpty() }.take(500).map {
            it.title + "|" + it.subtitle + "|" + it.url + "|" +
                com.kunzisoft.keepass.app.ClaveFiltradas.sha1(it.password) + "|" + it.entrada()
        }
        android.util.Log.i(
            "ClaveSeguridad",
            "abrir debiles=" + debiles.size + " repetidas=" + repetidas.size +
                " sinCodigo=" + sinCodigo.size + " conCodigo=" + conCodigo
        )
        seguridadLauncher.launch(
            ClaveSeguridadActivity.intent(
                this,
                debiles.toTypedArray(),
                repetidas.toTypedArray(),
                sinCodigo.toTypedArray(),
                conCodigo,
                candidatas.toTypedArray(),
                sinDatos.toTypedArray()
            )
        )
    }

    /** Los códigos de dos pasos, en su pantalla. Lo usan el cajón y categorías. */
    private fun abrirCodigos() {
        val conCodigo = allRows.filter {
            !it.enPapelera && (it.otp.isNotBlank() || it.otpSecret.isNotBlank())
        }
        startActivity(
            ClaveCodigosActivity.intent(
                this,
                conCodigo.map {
                    it.title + "|" + it.subtitle + "|" + it.otp.ifEmpty { it.otpSecret }
                }.toTypedArray()
            )
        )
    }

    /** Cómo se llama cada tipo en la pantalla de categorías. */
    private fun nombreDeTipo(tipo: Tipo): String = when (tipo) {
        Tipo.LOGIN -> "Inicios de sesión"
        Tipo.NOTA -> "Notas"
        Tipo.TARJETA -> "Tarjetas"
        Tipo.IDENTIDAD -> "Identidades"
        Tipo.ALIAS -> "Alias"
        Tipo.PASSWORD -> "Contraseñas"
        Tipo.SSH -> "Claves SSH"
        Tipo.WIFI -> "Redes WiFi"
        else -> tipo.name
    }

    /**
     * La pantalla de categorías: por tipo, que es lo que la app ya distingue, y
     * por bóveda. Cada fila lleva su icono, su nombre y cuántas entradas tiene,
     * y al tocarla la lista se queda con solo esas.
     */
    private fun abrirCategorias() {
        val vivas = allRows.filter { !it.enPapelera }
        val tipos = listOf(
            Tipo.LOGIN, Tipo.NOTA, Tipo.TARJETA, Tipo.IDENTIDAD,
            Tipo.ALIAS, Tipo.PASSWORD, Tipo.SSH, Tipo.WIFI
        )
        val filas = mutableListOf<String>()
        val iconos = mutableListOf<Int>()
        tipos.forEach { tipo ->
            val cuantos = vivas.count { it.tipo == tipo }
            filas.add("Por tipo|" + nombreDeTipo(tipo) + "||" + cuantos + "|tipo:" + tipo.name)
            iconos.add(tipo.icono)
        }
        // Como Proton: los codigos de dos pasos van en Herramientas, arriba del
        // todo de Explorar, no mezclados con los tipos de elemento
        // (ExploreContent.kt y ExploreToolsSection.kt).
        val conCodigo = vivas.count { it.otp.isNotBlank() || it.otpSecret.isNotBlank() }
        filas.add("Herramientas|Códigos||" + conCodigo + "|codigos")
        iconos.add(R.drawable.ic_nav_shield)
        // Lo que salio del cajon porque Proton no lo tiene ahi y su sitio es
        // Explorar > Herramientas (ExploreToolsSection.kt): el generador y los
        // duplicados. Los dos QR van aqui porque son herramientas de escaneo.
        filas.add("Herramientas|Generador de contraseñas||0|generador")
        iconos.add(R.drawable.ic_tipo_password)
        filas.add("Herramientas|Duplicados||0|duplicados")
        iconos.add(R.drawable.ic_content_copy_white_24dp)
        filas.add("Herramientas|Escanear un QR de dos pasos||0|qr2fa")
        iconos.add(R.drawable.ic_shield_white_24dp)
        filas.add("Herramientas|Escanear un QR de un sitio||0|qrweb")
        iconos.add(R.drawable.ic_add_clave)

        val bovedas = vivas.mapNotNull { it.vault }.distinct()
        if (bovedas.size > 1) {
            bovedas.forEach { boveda ->
                val cuantos = vivas.count { it.vault == boveda }
                filas.add("Por bóveda|" + boveda + "||" + cuantos + "|boveda:" + boveda)
                iconos.add(R.drawable.ic_current_folder_white_24dp)
            }
        }
        categoriasLauncher.launch(
            ClaveCategoriasActivity.intent(this, filas.toTypedArray(), iconos.toIntArray())
        )
    }

    /** Cuenta lo que hay de verdad en la bóveda y lo manda a la pantalla. */
    private fun openStats(mode: String) {
        // La papelera no cuenta: son elementos que ya se sacaron de la lista.
        val vivas = allRows.filter { !it.enPapelera }
        val passwords = vivas.map { it.password }.filter { it.isNotEmpty() }
        val repeated = passwords.groupingBy { it }.eachCount().count { it.value > 1 }
        val short = passwords.count { it.length < 8 }
        val withUrl = vivas.count { it.url.isNotEmpty() }
        val withoutUrl = vivas.count { it.url.isEmpty() }
        val vaults = vivas.mapNotNull { it.vault }.distinct().size

        val title: String
        val rows: Array<String>
        when (mode) {
            SHIELD -> {
                title = "Seguridad"
                val debiles = vivas.filter { esDebil(it.password) }
                val repetidas = vivas.filter { it.password.isNotEmpty() }
                    .groupBy { it.password }
                    .filter { it.value.size > 1 }
                val sin2fa = vivas.filter {
                    it.tipo == Tipo.LOGIN && it.otpSecret.isEmpty()
                }
                val filas = mutableListOf(
                    "Contraseñas débiles|${debiles.size}",
                    "Contraseñas repetidas|${repetidas.size}",
                    "Inicios de sesión sin 2FA|${sin2fa.size}"
                )
                if (debiles.isNotEmpty()) {
                    filas.add("|")
                    filas.add("Débiles|")
                    debiles.take(20).forEach {
                        filas.add("· ${it.title}|${it.password.length} caracteres")
                    }
                }
                if (repetidas.isNotEmpty()) {
                    filas.add("|")
                    filas.add("Repetidas|")
                    repetidas.values.take(20).forEach { lista ->
                        filas.add("· ${lista.first().title}|en ${lista.size} elementos")
                    }
                }
                if (sin2fa.isNotEmpty()) {
                    filas.add("|")
                    filas.add("Sin 2FA|")
                    sin2fa.take(20).forEach { filas.add("· ${it.title}|${it.url}") }
                }
                rows = filas.toTypedArray()
            }
            GRID -> {
                // Las categorías tienen su pantalla propia (ClaveCategoriasActivity);
                // esto queda solo por si algo antiguo pide el modo.
                title = "Categorías"
                rows = emptyArray()
            }
            else -> {
                // Como el perfil de Proton: cada cosa que hay, contada.
                title = "Perfil"
                val notas = vivas.count { it.tipo == Tipo.NOTA }
                val tarjetas = vivas.count { it.tipo == Tipo.TARJETA }
                val identidades = vivas.count { it.tipo == Tipo.IDENTIDAD }
                val alias = vivas.count { it.tipo == Tipo.ALIAS }
                val claves = vivas.count { it.tipo == Tipo.PASSWORD }
                val ssh = vivas.count { it.tipo == Tipo.SSH }
                val wifi = vivas.count { it.tipo == Tipo.WIFI }
                val codigos = vivas.count { it.otp.isNotBlank() || it.otpSecret.isNotBlank() }
                rows = arrayOf(
                    "Elementos|${vivas.size}",
                    "Bóvedas|$vaults",
                    "|",
                    "Inicios de sesión|$withUrl",
                    "Notas|$notas",
                    "Tarjetas|$tarjetas",
                    "Identidades|$identidades",
                    "Alias|$alias",
                    "Contraseñas|$claves",
                    "Claves SSH|$ssh",
                    "Redes WiFi|$wifi",
                    "Códigos de dos pasos|$codigos",
                    "|",
                    "Contraseñas repetidas|$repeated"
                )
            }
        }
        startActivity(ClaveStatsActivity.intent(this, title, rows))
    }

    /** El tipo que se guardo al crear la entrada, si esta. */
    private fun tipoGuardado(entry: com.kunzisoft.keepass.database.element.Entry): Tipo? {
        return try {
            when {
                entry.tags.contains(ETIQUETA_TIPO + "login") -> Tipo.LOGIN
                entry.tags.contains(ETIQUETA_TIPO + "nota") -> Tipo.NOTA
                entry.tags.contains(ETIQUETA_TIPO + "password") -> Tipo.PASSWORD
                entry.tags.contains(ETIQUETA_TIPO + "tarjeta") -> Tipo.TARJETA
                entry.tags.contains(ETIQUETA_TIPO + "identidad") -> Tipo.IDENTIDAD
                entry.tags.contains(ETIQUETA_TIPO + "alias") -> Tipo.ALIAS
                entry.tags.contains(ETIQUETA_TIPO + "mas") -> Tipo.CUSTOM
                entry.tags.contains(ETIQUETA_TIPO + "ssh") -> Tipo.SSH
                entry.tags.contains(ETIQUETA_TIPO + "wifi") -> Tipo.WIFI
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Traduce el titulo de la hoja al tipo interno. */
    private fun tipoDeLaHoja(titulo: String): Tipo = when (titulo) {
        "Inicio de sesión" -> Tipo.LOGIN
        "Alias" -> Tipo.ALIAS
        "Nota" -> Tipo.NOTA
        "Contraseña" -> Tipo.PASSWORD
        "Tarjeta de crédito" -> Tipo.TARJETA
        "Identidad" -> Tipo.IDENTIDAD
        else -> Tipo.CUSTOM
    }

    /** Deduce el tipo mirando el contenido. Es una red de seguridad, no una verdad. */
    private fun inferirTipo(
        title: String,
        username: String,
        password: String,
        url: String,
        notes: String
    ): Tipo {
        val t = title.lowercase()
        if (url.isNotEmpty()) return Tipo.LOGIN
        if (t.contains("tarjeta") || t.contains("credit") || t.contains("debit") ||
            t.contains("card") || notes.count { it.isDigit() } >= 12
        ) return Tipo.TARJETA
        if (t.contains("identidad") || t.contains("identity") || t.contains("pasaporte") ||
            t.contains("passport")
        ) return Tipo.IDENTIDAD
        if (t.contains("alias")) return Tipo.ALIAS
        if (t.contains("wifi") || t.contains("wi-fi") || t.contains("ssh")) return Tipo.CUSTOM
        if (username.isEmpty() && password.isEmpty() && notes.isNotEmpty()) return Tipo.NOTA
        if (password.isNotEmpty() && username.isEmpty()) return Tipo.PASSWORD
        return Tipo.CUSTOM
    }

    /** Tres puntos (y pulsacion larga): las acciones de Proton, sin "excluir del monitoreo". */
    private fun editar(row: VaultRow) {
        val id = row.nodeId ?: return
        // Lo que esta en la papelera solo se puede sacar de ahi.
        if (row.enPapelera) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setItems(arrayOf("Restaurar", "Borrar para siempre")) { _, cual ->
                    if (cual == 0) restaurar(row) else confirmarBorradoDefinitivo(row)
                }
                .show()
            return
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setItems(
                arrayOf(
                    "Copiar la contraseña",
                    "Editar",
                    if (row.anclado) "Quitar anclaje" else "Anclar",
                    "Duplicar",
                    "Mover a bóveda",
                    "Mover a la papelera"
                )
            ) { _, which ->
                when (which) {
                    0 -> copiar("Contraseña", row.password)
                    1 -> {
                        hayQueRecargar = true
                        pantallaLauncher.launch(ClaveFormularioActivity.intent(this, claveDeFila(row), id))
                    }
                    2 -> anclar(row, !row.anclado)
                    3 -> duplicar(row)
                    4 -> elegirBoveda(row)
                    5 -> confirmarPapelera(row)
                }
            }
            .show()
    }

    /** Copia un dato al portapapeles, para no tener que abrir la ficha. */
    private fun copiar(etiqueta: String, valor: String) {
        if (valor.isEmpty()) {
            android.widget.Toast.makeText(
                this, "No hay " + etiqueta.lowercase() + " que copiar",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        try {
            val portapapeles = getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            portapapeles.setPrimaryClip(android.content.ClipData.newPlainText(etiqueta, valor))
            android.widget.Toast.makeText(
                this, etiqueta + " copiada", android.widget.Toast.LENGTH_SHORT
            ).show()
            android.util.Log.i("ClaveCopiar", "copiado=" + etiqueta + " desde la lista")
        } catch (e: Exception) {
            android.util.Log.e("ClaveCopiar", "No se pudo copiar", e)
        }
    }

    private fun claveDeFila(row: VaultRow): String = when (row.tipo) {
        Tipo.NOTA -> ClaveFormularioActivity.TIPO_NOTA
        Tipo.PASSWORD -> ClaveFormularioActivity.TIPO_PASSWORD
        Tipo.TARJETA -> ClaveFormularioActivity.TIPO_TARJETA
        Tipo.IDENTIDAD -> ClaveFormularioActivity.TIPO_IDENTIDAD
        Tipo.ALIAS -> ClaveFormularioActivity.TIPO_ALIAS
        Tipo.CUSTOM -> ClaveFormularioActivity.TIPO_MAS
        Tipo.SSH -> ClaveFormularioActivity.TIPO_SSH
        Tipo.WIFI -> ClaveFormularioActivity.TIPO_WIFI
        else -> ClaveFormularioActivity.TIPO_LOGIN
    }

    /** Las bovedas de verdad: los grupos de primer nivel, sin plantillas ni papelera. */
    private fun bovedas(database: ContextualDatabase): List<Group> {
        val raiz = database.rootGroup ?: return emptyList()
        val plantillas = try {
            database.templatesGroup
        } catch (e: Exception) {
            null
        }
        val papelera = try {
            database.recycleBin
        } catch (e: Exception) {
            null
        }
        return raiz.getChildGroups().filter { grupo ->
            !(plantillas != null && grupo == plantillas) && !(papelera != null && grupo == papelera)
        }
    }

    /** Crea una boveda (un grupo de primer nivel) con el nombre que se escriba. */
    private fun nuevaBoveda() {
        closeDrawer()
        val database = mDatabase ?: return
        val raiz = database.rootGroup ?: return
        val campo = EditText(this)
        campo.hint = "Nombre de la bóveda"
        campo.contentDescription = "Nombre de la bóveda"
        campo.setSingleLine(true)
        val caja = LinearLayout(this)
        caja.setPadding(48, 24, 48, 0)
        caja.addView(campo)
        val constructor = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Nueva bóveda")
            .setView(caja)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Crear") { _, _ ->
                val nombre = campo.text.toString().trim()
                if (nombre.isEmpty()) return@setPositiveButton
                try {
                    val grupo = database.createGroup() ?: return@setPositiveButton
                    grupo.title = nombre
                    database.addGroupTo(grupo, raiz)
                    val escrito = ClaveGuardado.guardar(this, database)
                    android.util.Log.i("ClaveBoveda", "nueva boveda=$nombre escrito=$escrito")
                    hayQueRecargar = true
                    onDatabaseRetrieved(database)
                    android.widget.Toast.makeText(
                        this,
                        if (escrito) "Bóveda $nombre creada" else "No se pudo escribir la bóveda",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                } catch (e: Exception) {
                    android.util.Log.e("ClaveBoveda", "No se pudo crear la boveda", e)
                }
            }
        val dialogo = constructor.create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Elegir boveda y confirmar antes de mover. */
    private fun elegirBoveda(row: VaultRow) {
        val database = mDatabase ?: return
        val grupos = bovedas(database)
        if (grupos.isEmpty()) {
            android.widget.Toast.makeText(
                this,
                "Todavía no hay bóvedas. Crea una carpeta dentro de la bóveda y vuelve.",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        val etiquetas = grupos.map { it.title.ifEmpty { "(sin nombre)" } } + "La raíz (sin bóveda)"
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Mover a bóveda")
            .setItems(etiquetas.toTypedArray()) { _, cual ->
                val destino = if (cual < grupos.size) grupos[cual] else database.rootGroup
                if (destino == null) return@setItems
                val nombre = etiquetas[cual]
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("¿Mover a $nombre?")
                    .setMessage(row.title)
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Mover") { _, _ -> mover(row, destino, nombre) }
                    .show()
            }
            .show()
    }

    /**
     * Mueve la entrada a la boveda elegida y lo comprueba.
     *
     * Antes decia "Movido" pasara lo que pasara: si el motor no movia nada, o si
     * el archivo no se llegaba a escribir, el aviso salia igual y la entrada
     * seguia donde estaba (Toby lo vio con PayPal: "Movido" y Personal en 0).
     * Ahora se mira que la entrada este de verdad dentro de la boveda y que la
     * boveda se haya escrito; si algo falla se dice y se deja como estaba.
     */
    private fun mover(row: VaultRow, destino: Group, nombre: String) {
        val database = mDatabase ?: return
        val viva = entradaViva(database, row) ?: row.entry ?: return
        val antes = viva.parent
        val arbolAntes = ClaveGuardado.describirArbol(database)
        try {
            database.moveEntryTo(viva, destino)
            var dentro = contiene(destino, viva)
            if (!dentro) {
                // Segundo intento, quitando del padre a mano: lo mismo que hace el
                // motor, pero con la entrada que cuelga del arbol abierto.
                antes?.let { database.removeEntryFrom(viva, it) }
                database.addEntryTo(viva, destino)
                dentro = contiene(destino, viva)
            }
            val escrito = ClaveGuardado.guardar(this, database)
            android.util.Log.i(
                "ClaveBoveda",
                "mover titulo=${row.title} destino=$nombre dentro=$dentro escrito=$escrito " +
                    "antes=[$arbolAntes] despues=[${ClaveGuardado.describirArbol(database)}]"
            )
            if (!dentro || !escrito) {
                // Se devuelve a donde estaba: mas vale no mover que decir que se movio.
                if (dentro && antes != null) {
                    database.moveEntryTo(viva, antes)
                    ClaveGuardado.guardar(this, database)
                }
                hayQueRecargar = true
                onDatabaseRetrieved(database)
                android.widget.Toast.makeText(
                    this,
                    if (!dentro) "No se pudo mover a $nombre" else "No se pudo escribir la bóveda",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                return
            }
            hayQueRecargar = true
            onDatabaseRetrieved(database)
            android.widget.Toast.makeText(
                this, "Movido a $nombre", android.widget.Toast.LENGTH_SHORT
            ).show()
        } catch (e: Exception) {
            android.util.Log.e("ClaveBoveda", "No se pudo mover a la boveda", e)
            android.widget.Toast.makeText(
                this, "No se pudo mover", android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** Si la entrada (por su id) cuelga de ese grupo. */
    private fun contiene(grupo: Group, entrada: com.kunzisoft.keepass.database.element.Entry): Boolean =
        try {
            grupo.getChildEntries().any { it.nodeId == entrada.nodeId }
        } catch (e: Exception) {
            false
        }

    /**
     * La instancia de la entrada que cuelga del arbol abierto, buscada por su id.
     * La fila guarda la que se leyo al pintar la lista; el motor crea instancias
     * nuevas al recorrer, asi que se busca la de ahora antes de tocar nada.
     */
    private fun entradaViva(
        database: ContextualDatabase,
        row: VaultRow
    ): com.kunzisoft.keepass.database.element.Entry? {
        val buscado = row.nodeId ?: return row.entry
        fun buscar(grupo: Group?): com.kunzisoft.keepass.database.element.Entry? {
            if (grupo == null) return null
            grupo.getChildEntries().firstOrNull { it.nodeId == buscado }?.let { return it }
            grupo.getChildGroups().forEach { hijo ->
                buscar(hijo)?.let { return it }
            }
            return null
        }
        return try {
            buscar(database.rootGroup) ?: row.entry
        } catch (e: Exception) {
            row.entry
        }
    }

    private fun anclar(row: VaultRow, valor: Boolean) {
        val database = mDatabase ?: return
        val entrada = row.entry ?: return
        try {
            if (valor) {
                entrada.tags.put(ETIQUETA_ANCLADO)
            } else {
                entrada.tags.remove(com.kunzisoft.keepass.database.element.Tag(ETIQUETA_ANCLADO))
            }
            database.updateEntry(entrada)
            ClaveGuardado.guardar(this, database)
            hayQueRecargar = true
            onDatabaseRetrieved(database)
        } catch (e: Exception) {
            android.util.Log.e("VaultListActivity", "No se pudo anclar", e)
        }
    }

    private fun duplicar(row: VaultRow) {
        val database = mDatabase ?: return
        val original = row.entry ?: return
        try {
            val copia = database.createEntry() ?: return
            copia.title = original.title + " (copia)"
            copia.username = original.username
            copia.password = original.password
            copia.url = original.url
            copia.notes = original.notes
            original.getExtraFields().forEach { campo ->
                copia.putExtraField(
                    com.kunzisoft.keepass.database.element.Field(
                        campo.name,
                        com.kunzisoft.keepass.database.element.security.ProtectedString(
                            false,
                            campo.protectedValue.toString()
                        )
                    )
                )
            }
            copia.tags.replaceAll(original.tags)
            val destino = original.parent ?: database.rootGroup ?: return
            database.addEntryTo(copia, destino)
            ClaveGuardado.guardar(this, database)
            hayQueRecargar = true
            onDatabaseRetrieved(database)
        } catch (e: Exception) {
            android.util.Log.e("VaultListActivity", "No se pudo duplicar", e)
        }
    }

    /** Saca la entrada de la papelera, la deja en la raiz y guarda. */
    private fun restaurar(row: VaultRow) {
        val database = mDatabase ?: return
        val entry = row.entry ?: return
        val destino = database.rootGroup ?: return
        try {
            // moveEntryTo quita la entrada de su padre de verdad (la papelera) y la
            // pone en la raiz. undoRecycle depende de que recycleBin resuelva bien.
            database.moveEntryTo(entry, destino)
            ClaveGuardado.guardar(this, database)
            hayQueRecargar = true
            onDatabaseRetrieved(database)
            android.widget.Toast.makeText(
                this, "Restaurado en la raiz", android.widget.Toast.LENGTH_SHORT
            ).show()
        } catch (e: Exception) {
            android.util.Log.e("VaultListActivity", "No se pudo restaurar", e)
            android.widget.Toast.makeText(
                this, "No se pudo restaurar", android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun confirmarPapelera(row: VaultRow) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("¿Mover a la papelera?")
            .setMessage(row.title)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Mover") { _, _ ->
                val database = mDatabase ?: return@setPositiveButton
                val entry = row.entry ?: return@setPositiveButton
                try {
                    database.recycle(entry, "Papelera")
                    ClaveGuardado.guardar(this, database)
                    hayQueRecargar = true
                    onDatabaseRetrieved(database)
                    android.widget.Toast.makeText(
                        this,
                        "Movido a la papelera. Puedes recuperarlo en Papelera.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                } catch (e: Exception) {
                    android.util.Log.e("VaultListActivity", "No se pudo mover a la papelera", e)
                }
            }
            .show()
    }

    /** Elige el archivo que se va a importar: el formato se reconoce solo. */
    private fun pedirArchivo() {
        closeDrawer()
        try {
            // Cualquier archivo: muchos gestores entregan el CSV como binario y
            // con un filtro estricto ni siquiera se podria elegir.
            importLauncher.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            android.util.Log.e("VaultListActivity", "No hay app para elegir archivos", e)
            aviso("No hay app para elegir archivos")
        }
    }

    /** Lee los bytes del archivo elegido, o avisa y devuelve null. */
    private fun leerBytes(uri: android.net.Uri): ByteArray? {
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { flujo -> flujo.readBytes() }
        } catch (e: Exception) {
            android.util.Log.e("VaultListActivity", "No se pudo leer el archivo", e)
            null
        }
        if (bytes == null || bytes.isEmpty()) {
            aviso("No se pudo leer el archivo")
            return null
        }
        return bytes
    }

    /**
     * Abre el archivo elegido y pregunta antes de tocar la boveda. Los codigos
     * de Ente van por su propio camino (no son una lista de contrasenas); todo
     * lo demas lo reconoce ClaveImportar: Proton, Enpass y KeePass.
     */
    private fun leerArchivoEImportar(uri: android.net.Uri) {
        val bytes = leerBytes(uri) ?: return
        val texto = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        val lineasOtp = texto.lineSequence().count {
            it.trimStart().startsWith("otpauth://", ignoreCase = true)
        }
        if (texto.contains("\"encryptedData\"") || (lineasOtp > 0 && !texto.contains(","))) {
            leerEnte(uri)
            return
        }
        val lectura = ClaveImportar.leerArchivo(bytes)
        val motivo = lectura.error
        if (motivo != null || lectura.filas.isEmpty()) {
            aviso(motivo ?: "El archivo no trae elementos")
            return
        }
        val fuera = lectura.filas.count { !it.enPapelera }
        val conCodigo = lectura.filas.count { it.totp.isNotBlank() }
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Importar")
            .setMessage(
                "Formato: " + lectura.formato + ".\n" +
                    "Elementos en el archivo: " + lectura.filas.size +
                    " (" + fuera + " fuera de la papelera).\n" +
                    "Con código de dos pasos: " + conCodigo + ".\n" +
                    "Lo que ya esté en la bóveda no se repite: si el código ya está, " +
                    "no entra; si el sitio ya está y el código no, el código se pega " +
                    "en esa entrada."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Importar") { _, _ -> importarTodo(lectura.filas, lectura.formato) }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Lo que ya hay en la boveda, en la forma que entiende el criterio unico. */
    private fun criterioActual(): ClaveCriterio.Existentes {
        val secretos = mutableSetOf<String>()
        val entradas = mutableListOf<ClaveCriterio.Entrada>()
        allRows.forEachIndexed { indice, fila ->
            if (fila.otpSecret.isNotBlank()) secretos.add(ClaveCriterio.secreto(fila.otpSecret))
            entradas.add(
                ClaveCriterio.Entrada(
                    titulo = fila.title,
                    usuario = fila.username,
                    url = fila.url,
                    tieneCodigo = fila.otpSecret.isNotBlank() || fila.otp.isNotBlank(),
                    enPapelera = fila.enPapelera,
                    indice = indice
                )
            )
        }
        return ClaveCriterio.Existentes(secretos, entradas)
    }

    /** El secreto Base32 de lo que traiga la fila, venga como enlace o suelto. */
    private fun secretoDe(fila: ClaveImportar.Fila): String {
        if (fila.totp.isBlank()) return ""
        val base = ClaveDosPasos.secretoBase32(fila.totp)
        return ClaveCriterio.secreto(base.ifEmpty { fila.totp })
    }

    /**
     * Crea las entradas del archivo en la boveda con el criterio unico: lo que
     * ya esta no se repite, y un codigo de dos pasos que traiga una fila
     * repetida se pega en la entrada que ya existe en vez de perderse.
     */
    private fun importarTodo(filas: List<ClaveImportar.Fila>, formato: String) {
        val database = mDatabase ?: return
        val raiz = database.rootGroup ?: return
        val criterio = criterioActual()
        val grupos = mutableMapOf<String, Group>()
        var creadas = 0
        var conCodigo = 0
        var repetidas = 0
        var codigosPegados = 0
        var enPapelera = 0
        var sinDatos = 0
        var errores = 0
        val fallos = mutableListOf<String>()
        filas.forEach { fila ->
            try {
                if (fila.enPapelera) {
                    enPapelera++
                    return@forEach
                }
                val nombre = fila.nombre.ifEmpty {
                    ClaveImportar.primeraUrl(fila.url).ifEmpty { fila.usuario }
                }
                if (nombre.isEmpty()) {
                    sinDatos++
                    return@forEach
                }
                val usuario = ClaveImportar.usuario(fila)
                val secreto = secretoDe(fila)
                // El mismo codigo ya esta en la boveda: no entra nada de esta fila.
                if (secreto.isNotEmpty() && criterio.secretos.contains(secreto)) {
                    repetidas++
                    return@forEach
                }
                // La misma entrada ya esta: mismo titulo y usuario, o mismo sitio
                // y usuario aunque el titulo no coincida (PayPal con paypal.com).
                val yaEsta = criterio.porTitulo(nombre, usuario)
                    ?: criterio.porDominio(nombre, fila.email.ifEmpty { usuario }, usuario)
                if (yaEsta != null) {
                    repetidas++
                    if (secreto.isNotEmpty() && !yaEsta.tieneCodigo) {
                        val viva = allRows.getOrNull(yaEsta.indice)?.let { entradaViva(database, it) }
                        val campo = ClaveDosPasos.campo(fila.totp, yaEsta.titulo, yaEsta.usuario)
                        if (viva != null && campo != null) {
                            viva.putExtraField(campo)
                            database.updateEntry(viva)
                            codigosPegados++
                            android.util.Log.i(
                                "ClaveImportar",
                                "codigo pegado en entrada existente titulo=" + yaEsta.titulo
                            )
                        }
                    }
                    return@forEach
                }
                val destino = grupoDe(database, raiz, fila.boveda, grupos)
                val entrada = database.createEntry()
                if (entrada == null) {
                    errores++
                    return@forEach
                }
                entrada.title = nombre
                entrada.username = usuario
                entrada.password = fila.password.toCharArray()
                entrada.url = ClaveImportar.primeraUrl(fila.url)
                entrada.notes = ClaveImportar.nota(fila)
                if (fila.totp.isNotEmpty()) {
                    // Mismo campo que lee el motor para el codigo de un solo uso.
                    val campo = ClaveDosPasos.campo(fila.totp, nombre, usuario)
                    if (campo != null) {
                        entrada.putExtraField(campo)
                        conCodigo++
                    }
                }
                // Los campos propios que trae el JSON (los que el CSV no lleva).
                fila.campos.forEach { campo ->
                    val etiqueta = campo.first
                    val valor = campo.second
                    if (etiqueta.isNotBlank() && valor.isNotBlank() && etiqueta != "otp") {
                        entrada.putExtraField(
                            com.kunzisoft.keepass.database.element.Field(
                                etiqueta,
                                com.kunzisoft.keepass.database.element.security.ProtectedString(
                                    false, valor
                                )
                            )
                        )
                    }
                }
                entrada.tags.put(ETIQUETA_TIPO + fila.tipo)
                database.addEntryTo(entrada, destino)
                if (secreto.isNotEmpty()) criterio.secretos.add(secreto)
                criterio.anotar(nombre, usuario, entrada.url, secreto.isNotEmpty())
                creadas++
            } catch (e: Exception) {
                errores++
                if (fallos.size < 5) fallos.add(fila.nombre.ifEmpty { "(sin nombre)" })
                android.util.Log.e("ClaveImportar", "No se pudo importar " + fila.nombre, e)
            }
        }
        val escrito = if (creadas + codigosPegados > 0) ClaveGuardado.guardar(this, database) else true
        hayQueRecargar = true
        onDatabaseRetrieved(database)
        val lineas = mutableListOf(
            "Entraron: " + creadas,
            "Con su código de dos pasos: " + conCodigo,
            "Ya estaban: " + repetidas,
            "Códigos pegados en entradas que ya estaban: " + codigosPegados,
            "En la papelera del archivo: " + enPapelera,
            "Sin datos: " + sinDatos,
            "Con error: " + errores
        )
        if (fallos.isNotEmpty()) lineas.add("Con error: " + fallos.joinToString(", "))
        if (!escrito) lineas.add("Ojo: la bóveda no se pudo escribir en el archivo.")
        android.util.Log.i(
            "ClaveImportar",
            "formato=" + formato + " resumen " + lineas.joinToString(" | ")
        )
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Importación terminada")
            .setMessage(lineas.joinToString("\n"))
            .setPositiveButton("Listo", null)
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** El archivo de Ente elegido: si viene cifrado, se pide la contrasena del export. */
    private fun leerEnte(uri: android.net.Uri) {
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { flujo -> flujo.readBytes() }
        } catch (e: Exception) {
            android.util.Log.e("VaultListActivity", "No se pudo leer el archivo de Ente", e)
            null
        }
        if (bytes == null || bytes.isEmpty()) {
            aviso("No se pudo leer el archivo")
            return
        }
        val texto = String(bytes, Charsets.UTF_8)
        if (!texto.trimStart().startsWith("{")) {
            // Texto plano: una linea otpauth:// por codigo.
            entregarCodigos(ClaveEnte.leerArchivo(bytes, null))
            return
        }
        // Cifrado: la contrasena que se eligio al exportar (no es la de la cuenta).
        val campo = EditText(this)
        campo.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        campo.hint = "Contrasena del export"
        campo.contentDescription = "Contrasena del export"
        val caja = LinearLayout(this)
        caja.setPadding(48, 24, 48, 0)
        caja.addView(campo)
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Export cifrado de Ente")
            .setMessage("Escribe la contrasena que pusiste al exportar los codigos.")
            .setView(caja)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Abrir") { _, _ ->
                entregarCodigos(ClaveEnte.leerArchivo(bytes, campo.text.toString()))
            }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Enseña cuantos codigos trae el archivo antes de tocar la boveda. */
    private fun entregarCodigos(lectura: ClaveEnte.Lectura) {
        val motivo = lectura.error
        if (motivo != null || lectura.codigos.isEmpty()) {
            aviso(motivo ?: "El archivo no trae codigos")
            return
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Importar códigos de Ente Auth")
            .setMessage(
                "Formato: " + lectura.formato + ".\n" +
                    "Códigos en el archivo: " + lectura.codigos.size + ".\n" +
                    "Los que ya estén en la bóveda no se repiten."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Importar") { _, _ -> importarEnte(lectura.codigos) }
            .show()
    }

    /**
     * Mete los codigos en la boveda: si hay una entrada del mismo sitio sin
     * codigo, se lo pone; si no, crea la entrada con el nombre del emisor y la
     * cuenta. Al final dice cuantos entraron, cuantos ya estaban y cuantos no.
     */
    private fun importarEnte(codigos: List<ClaveEnte.Codigo>) {
        val database = mDatabase ?: return
        val raiz = database.rootGroup ?: return
        val criterio = criterioActual()
        var nuevos = 0
        var enEntradas = 0
        var repetidos = 0
        var errores = 0
        val fallos = mutableListOf<String>()
        codigos.forEach { codigo ->
            try {
                val secreto = ClaveCriterio.secreto(codigo.secreto)
                if (secreto.isEmpty() || criterio.secretos.contains(secreto)) {
                    repetidos++
                    return@forEach
                }
                val enlace = ClaveDosPasos.aTextoParaGuardar(
                    "otpauth://totp/" + codigo.titulo() + "?secret=" + secreto +
                        "&issuer=" + codigo.emisor + "&digits=" + codigo.digitos +
                        "&period=" + codigo.periodo,
                    codigo.emisor.ifEmpty { codigo.cuenta },
                    codigo.cuenta
                ) ?: ""
                // El sitio se compara por dominio, no por titulo: el emisor
                // "PayPal" es la entrada de "www.paypal.com" aunque se llamen
                // distinto. Si no hay sitio que valga, se mira el usuario.
                val candidata = criterio.sinCodigoPara(codigo.emisor, codigo.cuenta)
                    ?: criterio.entradas.firstOrNull { entrada ->
                        !entrada.enPapelera && !entrada.tieneCodigo &&
                            codigo.cuenta.isNotEmpty() &&
                            ClaveCriterio.normalizar(entrada.usuario) ==
                            ClaveCriterio.normalizar(codigo.cuenta)
                    }
                if (candidata != null) {
                    val viva = allRows.getOrNull(candidata.indice)?.let { entradaViva(database, it) }
                    val campo = ClaveDosPasos.campo(enlace, candidata.titulo, candidata.usuario)
                    if (viva != null && campo != null) {
                        viva.putExtraField(campo)
                        database.updateEntry(viva)
                        criterio.secretos.add(secreto)
                        enEntradas++
                        android.util.Log.i(
                            "ClaveEnte",
                            "codigo puesto en la entrada del sitio titulo=" + candidata.titulo +
                                " emisor=" + codigo.emisor
                        )
                        return@forEach
                    }
                }
                val entrada = database.createEntry()
                if (entrada == null) {
                    errores++
                    return@forEach
                }
                entrada.title = codigo.titulo()
                entrada.username = codigo.cuenta
                val campo = ClaveDosPasos.campo(enlace, codigo.titulo(), codigo.cuenta)
                if (campo != null) entrada.putExtraField(campo) else entrada.putExtraField(campoOtp(secreto))
                entrada.tags.put(ETIQUETA_TIPO + "login")
                database.addEntryTo(entrada, raiz)
                criterio.secretos.add(secreto)
                criterio.anotar(codigo.titulo(), codigo.cuenta, "", true)
                nuevos++
            } catch (e: Exception) {
                errores++
                if (fallos.size < 5) fallos.add(codigo.titulo())
                android.util.Log.e("ClaveEnte", "No se pudo importar " + codigo.titulo(), e)
            }
        }
        val escrito = if (nuevos + enEntradas > 0) ClaveGuardado.guardar(this, database) else true
        hayQueRecargar = true
        onDatabaseRetrieved(database)
        val lineas = mutableListOf(
            "Entradas nuevas con su código: " + nuevos,
            "Códigos puestos en entradas que ya estaban: " + enEntradas,
            "Ya estaban en la bóveda: " + repetidos,
            "Con error: " + errores
        )
        if (fallos.isNotEmpty()) lineas.add("Con error: " + fallos.joinToString(", "))
        if (!escrito) lineas.add("Ojo: la bóveda no se pudo escribir en el archivo.")
        android.util.Log.i("ClaveEnte", "resumen " + lineas.joinToString(" | "))
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Importación terminada")
            .setMessage(lineas.joinToString("\n"))
            .setPositiveButton("Listo", null)
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Elige de donde sale el codigo QR: una imagen de la galeria o la camara. */
    /**
     * De dónde se lee el QR: de la cámara o de una imagen que ya esté en el
     * teléfono. En los dos casos acaba en el mismo lector.
     */
    private fun elegirOrigenQr(paraDosPasos: Boolean) {
        closeDrawer()
        qrParaDosPasos = paraDosPasos
        val opciones = arrayOf("Con la cámara", "Elegir una imagen")
        val dialogo = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(
                if (paraDosPasos) "Escanear el QR de dos pasos" else "Escanear el QR del sitio"
            )
            .setItems(opciones) { _, cual ->
                if (cual == 0) {
                    // La camara pide su permiso la primera vez: sin el no abre.
                    permisoCamara.launch(android.Manifest.permission.CAMERA)
                } else {
                    try {
                        qrImagenLauncher.launch(arrayOf("image/*"))
                    } catch (e: Exception) {
                        android.util.Log.e("ClaveQr", "No hay app para elegir imagenes", e)
                        aviso("No hay app para elegir imágenes")
                    }
                }
            }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Abre la camara del telefono para hacerle la foto al codigo. */
    private fun abrirCamara() {
        try {
            val carpeta = java.io.File(cacheDir, "qr")
            if (!carpeta.exists()) carpeta.mkdirs()
            val archivo = java.io.File(carpeta, "qr-" + System.currentTimeMillis() + ".jpg")
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this, packageName + ".clavearchivos", archivo
            )
            qrFotoUri = uri
            val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            qrCamaraLauncher.launch(intent)
            android.util.Log.i("ClaveQr", "camara abierta")
        } catch (e: Exception) {
            android.util.Log.e("ClaveQr", "No se pudo abrir la camara", e)
            aviso("No se pudo abrir la cámara. Prueba con una imagen.")
        }
    }

    /**
     * Lee el QR de la imagen elegida. Si es de dos pasos, pregunta antes de
     * crear; si es una dirección de sitio, abre la entrada nueva ya puesta.
     */
    private fun leerQr(uri: android.net.Uri) {
        val texto = ClaveQr.leerUri(this, uri)
        if (texto == null) {
            aviso("No se encontró un código QR legible en esa imagen")
            return
        }
        val codigo = ClaveQr.codigo(texto)
        if (codigo != null) {
            confirmarCodigoQr(codigo)
            return
        }
        if (qrParaDosPasos) {
            aviso(
                "Ese QR no es de dos pasos. Para una entrada con la dirección del sitio, " +
                    "usa \"Escanear QR para una entrada nueva\"."
            )
            return
        }
        val direccion = ClaveQr.direccion(texto)
        if (direccion != null) {
            nuevaEntradaDesdeQr(direccion)
            return
        }
        aviso("Ese QR no trae ni una dirección de sitio ni un código de dos pasos.")
    }

    /** Un QR con la dirección de un sitio: el formulario abierto y ya puesto. */
    private fun nuevaEntradaDesdeQr(url: String) {
        val sitio = url.removePrefix("https://").removePrefix("http://")
            .substringBefore('/').removePrefix("www.")
        android.util.Log.i("ClaveQr", "entrada nueva desde QR sitio=" + sitio)
        qrFormularioLauncher.launch(
            ClaveFormularioActivity.intent(
                this,
                ClaveFormularioActivity.TIPO_LOGIN,
                titulo = sitio,
                sitio = url
            )
        )
    }

    /** Pregunta antes de crear la entrada con el código leído. */
    private fun confirmarCodigoQr(codigo: ClaveQr.Codigo) {
        android.util.Log.i(
            "ClaveQr",
            "codigo leido emisor=" + codigo.emisor + " cuenta=" + codigo.cuenta
        )
        val boveda = selectedVault?.takeIf {
            it != PAPELERA && it != SIN_BOVEDA && it != NOTAS
        } ?: "Sin clasificar"
        val secreto = codigo.secreto
        val muestra = if (secreto.length > 8) {
            secreto.take(4) + "..." + secreto.takeLast(4)
        } else {
            secreto
        }
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Código leído")
            .setMessage(
                "Sitio: " + codigo.emisor.ifEmpty { "(sin sitio)" } + "\n" +
                    "Cuenta: " + codigo.cuenta.ifEmpty { "(sin cuenta)" } + "\n" +
                    "Secreto: " + muestra + " (" + secreto.length + " caracteres)\n\n" +
                    "Se creará una entrada en: " + boveda + ".\n" +
                    "Si ese sitio ya está en la bóveda y no tiene código, el código se " +
                    "pega en esa entrada en vez de crear otra."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Crear entrada") { _, _ -> crearEntradaQr(codigo) }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Crea la entrada de dos pasos con lo que se leyo del QR. */
    private fun crearEntradaQr(codigo: ClaveQr.Codigo) {
        val database = mDatabase ?: return
        val raiz = database.rootGroup ?: return
        try {
            val criterio = criterioActual()
            // El sitio ya esta y no tiene codigo: se le pega, no se duplica.
            val existente = criterio.sinCodigoPara(codigo.emisor, codigo.cuenta)
            if (existente != null) {
                val viva = allRows.getOrNull(existente.indice)?.let { entradaViva(database, it) }
                val campo = ClaveDosPasos.campo(codigo.enlace, existente.titulo, existente.usuario)
                if (viva != null && campo != null) {
                    viva.putExtraField(campo)
                    database.updateEntry(viva)
                    ClaveGuardado.guardar(this, database)
                    hayQueRecargar = true
                    onDatabaseRetrieved(database)
                    android.util.Log.i(
                        "ClaveQr", "codigo pegado en entrada existente titulo=" + existente.titulo
                    )
                    aviso("Código añadido a " + existente.titulo)
                    return
                }
            }
            val entrada = database.createEntry() ?: return
            entrada.title = codigo.titulo()
            entrada.username = codigo.cuenta
            val campo = ClaveDosPasos.campo(codigo.enlace, codigo.titulo(), codigo.cuenta)
            if (campo == null) {
                aviso("El código leído no se pudo guardar")
                return
            }
            entrada.putExtraField(campo)
            entrada.tags.put(ETIQUETA_TIPO + "login")
            // A la boveda elegida en el cajon; si no hay, a la raiz.
            val destino = grupoDe(database, raiz, selectedVault ?: "", mutableMapOf()) ?: raiz
            database.addEntryTo(entrada, destino)
            ClaveGuardado.guardar(this, database)
            hayQueRecargar = true
            onDatabaseRetrieved(database)
            android.util.Log.i(
                "ClaveQr", "entrada creada titulo=" + entrada.title + " boveda=" + destino.title
            )
            aviso("Entrada creada con su código de dos pasos")
        } catch (e: Exception) {
            android.util.Log.e("ClaveQr", "No se pudo crear la entrada", e)
            aviso("No se pudo crear la entrada")
        }
    }

    /** El campo que lee el motor para el codigo de un solo uso. */
    private fun campoOtp(secreto: String): com.kunzisoft.keepass.database.element.Field =
        com.kunzisoft.keepass.database.element.Field(
            "otp",
            com.kunzisoft.keepass.database.element.security.ProtectedString(false, secreto)
        )

    /** El secreto sin espacios y en mayusculas, para comparar dos codigos. */
    private fun limpiarSecreto(secreto: String): String =
        secreto.replace(" ", "").replace("-", "").trim().uppercase()

    private fun aviso(texto: String) {
        android.widget.Toast.makeText(this, texto, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun claveDe(titulo: String, usuario: String): String =
        titulo.trim().lowercase() + "|" + usuario.trim().lowercase()

    /** El grupo de la boveda de Proton, creado la primera vez que aparece. */
    private fun grupoDe(
        database: ContextualDatabase,
        raiz: Group,
        nombre: String,
        cache: MutableMap<String, Group>
    ): Group {
        if (nombre.isEmpty()) return raiz
        cache[nombre]?.let { return it }
        raiz.getChildGroups().firstOrNull { it.title == nombre }?.let {
            cache[nombre] = it
            return it
        }
        val grupo = database.createGroup() ?: return raiz
        grupo.title = nombre
        database.addGroupTo(grupo, raiz)
        cache[nombre] = grupo
        return grupo
    }

    /** Cada tipo del mas abre su propio formulario. */
    private fun showAddMenu() {
        val database = mDatabase
        val boveda = if (database != null && selectedVault != null && selectedVault != PAPELERA &&
            selectedVault != SIN_BOVEDA
        ) {
            bovedas(database).firstOrNull { it.title == selectedVault }
        } else {
            null
        }
        ClaveAddSheet.show(this, { tipo ->
            pantallaLauncher.launch(
                ClaveFormularioActivity.intent(
                    this,
                    tipo.clave,
                    null,
                    boveda?.nodeId
                )
            )
        }, {
            // "Más" abre la pantalla de tipos, como Proton, y esa pantalla ya
            // abre el formulario del tipo que se elija.
            pantallaLauncher.launch(ClaveTiposActivity.intent(this, boveda?.nodeId))
        })
    }

    /** Abre el editor de una nota nueva, en la boveda que este elegida. */
    private fun nuevaNota() {
        closeDrawer()
        val database = mDatabase
        val boveda = if (database != null && selectedVault != null &&
            selectedVault != PAPELERA && selectedVault != SIN_BOVEDA &&
            selectedVault != NOTAS
        ) {
            bovedas(database).firstOrNull { it.title == selectedVault }
        } else {
            null
        }
        // Al volver hay que recorrer la boveda otra vez: si no, la nota se
        // guarda pero la lista sigue enseñando lo de antes.
        pantallaLauncher.launch(
            ClaveFormularioActivity.intent(
                this, ClaveFormularioActivity.TIPO_NOTA, null, boveda?.nodeId
            )
        )
    }

    /** El icono propio de una boveda, si le pusieron uno. */
    private fun iconoDeBoveda(database: ContextualDatabase, grupo: Group): android.graphics.Bitmap? {
        return try {
            val propio = grupo.icon.custom
            if (propio.isUnknown) {
                null
            } else {
                val binario = database.getBinaryForCustomIcon(propio.uuid)
                if (binario == null || !binario.dataExists()) {
                    null
                } else {
                    android.graphics.BitmapFactory.decodeStream(
                        binario.getInputDataStream(database.binaryCache)
                    )
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("ClaveBoveda", "No se pudo leer el icono de la boveda", e)
            null
        }
    }

    /** Lo que se puede hacer con una boveda: nombre, icono y quitarla. */
    private fun menuBoveda(grupo: Group) {
        editarBoveda(grupo)
    }

    /**
     * Editar una boveda, como Proton: arriba el icono y el nombre en una
     * tarjeta con su "Titulo", y debajo lo que se puede hacer con ella.
     *
     * Proton tiene ademas una fila de colores y una rejilla de dibujos para la
     * boveda. Aqui no estan: la base de datos de la app no tiene donde guardar
     * el color de una boveda, y el icono se pone con una imagen, no con un
     * dibujo de una lista.
     */
    private fun editarBoveda(grupo: Group) {
        val densidad = resources.displayMetrics.density
        fun dp(valor: Int) = (valor * densidad).toInt()

        val caja = LinearLayout(this)
        caja.orientation = LinearLayout.VERTICAL
        caja.setBackgroundResource(R.drawable.bg_hoja)
        // Proton (PassDimens.kt:33-37): 16 a los lados y 32 abajo.
        caja.setPadding(dp(16), dp(16), dp(16), dp(32))

        // La barra: cerrar a la izquierda y Guardar a la derecha.
        val barra = LinearLayout(this)
        barra.orientation = LinearLayout.HORIZONTAL
        barra.gravity = android.view.Gravity.CENTER_VERTICAL
        val cerrar = ImageView(this)
        cerrar.layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        cerrar.setBackgroundResource(R.drawable.bg_vault_menu_circle)
        cerrar.setImageResource(R.drawable.ic_close_white_24dp)
        cerrar.setColorFilter(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_text)
        )
        cerrar.setPadding(dp(14), dp(14), dp(14), dp(14))
        cerrar.contentDescription = "Cerrar"
        barra.addView(cerrar)

        val hueco = View(this)
        hueco.layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        barra.addView(hueco)

        val guardar = TextView(this)
        guardar.text = "Guardar"
        guardar.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_accent_text)
        )
        guardar.textSize = 15f
        guardar.setTypeface(guardar.typeface, android.graphics.Typeface.BOLD)
        guardar.setBackgroundResource(R.drawable.bg_pildora_acento)
        guardar.setPadding(dp(20), dp(10), dp(20), dp(10))
        barra.addView(guardar)
        caja.addView(barra)

        // El icono de la boveda y, a su lado, la tarjeta del nombre.
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = android.view.Gravity.CENTER_VERTICAL
        fila.setPadding(0, dp(16), 0, dp(16))

        val icono = ImageView(this)
        icono.layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        val dibujo = iconoDeBoveda(mDatabase ?: return, grupo)
        if (dibujo != null) {
            icono.setImageBitmap(
                ClaveIconos.iconoRedondo(
                    dibujo, dp(40),
                    androidx.core.content.ContextCompat.getColor(this, R.color.clave_logo_box),
                    "boveda|" + grupo.title
                )
            )
        } else {
            icono.setImageBitmap(
                ClaveIconos.letraBitmap(
                    grupo.title.take(1).uppercase(), dp(40),
                    ClaveIconos.color(grupo.title)
                )
            )
        }
        fila.addView(icono)

        val tarjeta = LinearLayout(this)
        tarjeta.orientation = LinearLayout.VERTICAL
        tarjeta.setBackgroundResource(R.drawable.bg_fila_pulsable)
        tarjeta.setPadding(dp(16), dp(10), dp(12), dp(10))
        tarjeta.layoutParams = LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ).apply { marginStart = dp(12) }

        val etiqueta = TextView(this)
        etiqueta.text = "Título"
        etiqueta.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_text2)
        )
        etiqueta.textSize = 13f
        tarjeta.addView(etiqueta)

        val campo = EditText(this)
        campo.setText(grupo.title)
        campo.hint = "Sin título"
        campo.contentDescription = "Nombre de la bóveda"
        campo.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_text)
        )
        campo.setHintTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_text2)
        )
        campo.textSize = 24f
        campo.setTypeface(campo.typeface, android.graphics.Typeface.BOLD)
        campo.setBackgroundResource(0)
        campo.setPadding(0, dp(2), 0, dp(2))
        campo.setSingleLine(true)
        tarjeta.addView(campo)
        fila.addView(tarjeta)
        caja.addView(fila)

        // Las dos cosas que se pueden hacer con la boveda.
        val acciones = LinearLayout(this)
        acciones.orientation = LinearLayout.VERTICAL
        acciones.setBackgroundResource(R.drawable.bg_fila_pulsable)

        val ponerIcono = TextView(this)
        ponerIcono.text = "Poner icono"
        ponerIcono.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_text)
        )
        ponerIcono.textSize = 17f
        ponerIcono.setPadding(dp(16), dp(16), dp(16), dp(16))
        ponerIcono.isClickable = true
        acciones.addView(ponerIcono)

        val eliminar = TextView(this)
        eliminar.text = "Eliminar bóveda"
        eliminar.setTextColor(
            androidx.core.content.ContextCompat.getColor(this, R.color.clave_peligro)
        )
        eliminar.textSize = 17f
        eliminar.setPadding(dp(16), dp(16), dp(16), dp(16))
        eliminar.isClickable = true
        acciones.addView(eliminar)
        caja.addView(acciones)

        val dialogo = android.app.Dialog(
            this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar
        )
        dialogo.setContentView(caja)
        dialogo.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialogo.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialogo.window?.setGravity(android.view.Gravity.BOTTOM)

        cerrar.setOnClickListener { dialogo.dismiss() }
        ponerIcono.setOnClickListener {
            bovedaParaIcono = grupo
            dialogo.dismiss()
            try {
                elegirIconoBoveda.launch(arrayOf("image/*"))
            } catch (e: Exception) {
                aviso("No hay app para elegir imágenes")
            }
        }
        eliminar.setOnClickListener {
            dialogo.dismiss()
            confirmarBorrarBoveda(grupo)
        }
        guardar.setOnClickListener {
            val nombre = campo.text.toString().trim()
            if (nombre.isEmpty()) {
                campo.error = "Ponle un nombre"
                return@setOnClickListener
            }
            dialogo.dismiss()
            if (nombre != grupo.title) renombrarBoveda(grupo, nombre)
        }
        dialogo.show()
    }

    /** El cambio de nombre, que antes vivia dentro de su propio dialogo. */
    private fun renombrarBoveda(grupo: Group, nombre: String) {
        val database = mDatabase ?: return
        try {
            val anterior = grupo.title
            grupo.title = nombre
            val escrito = ClaveGuardado.guardar(this, database)
            android.util.Log.i(
                "ClaveBoveda", "renombrada de=$anterior a=$nombre escrito=$escrito"
            )
            // Si estaba elegida, el titulo de la lista tambien cambia.
            if (selectedVault == anterior) selectedVault = nombre
            hayQueRecargar = true
            onDatabaseRetrieved(database)
            if (selectedVault != null) titleView.text = selectedVault
            aviso(if (escrito) "Bóveda $nombre" else "No se pudo escribir la bóveda")
        } catch (e: Exception) {
            android.util.Log.e("ClaveBoveda", "No se pudo cambiar el nombre", e)
            aviso("No se pudo cambiar el nombre")
        }
    }



    /** Le cambia el nombre a la boveda y lo guarda en el archivo. */
    private fun cambiarNombreBoveda(grupo: Group) {
        val database = mDatabase ?: return
        val campo = EditText(this)
        campo.setText(grupo.title)
        campo.hint = "Nombre de la bóveda"
        campo.contentDescription = "Nombre de la bóveda"
        campo.setSingleLine(true)
        val caja = LinearLayout(this)
        caja.setPadding(48, 24, 48, 0)
        caja.addView(campo)
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("Cambiar el nombre")
            .setView(caja)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val nombre = campo.text.toString().trim()
                if (nombre.isEmpty()) return@setPositiveButton
                try {
                    val anterior = grupo.title
                    grupo.title = nombre
                    val escrito = ClaveGuardado.guardar(this, database)
                    android.util.Log.i(
                        "ClaveBoveda", "renombrada de=$anterior a=$nombre escrito=$escrito"
                    )
                    // Si estaba elegida, el titulo de la lista tambien cambia.
                    if (selectedVault == anterior) selectedVault = nombre
                    hayQueRecargar = true
                    onDatabaseRetrieved(database)
                    if (selectedVault != null) titleView.text = selectedVault
                    aviso(if (escrito) "Bóveda $nombre" else "No se pudo escribir la bóveda")
                } catch (e: Exception) {
                    android.util.Log.e("ClaveBoveda", "No se pudo cambiar el nombre", e)
                    aviso("No se pudo cambiar el nombre")
                }
            }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Guarda el recorte elegido como icono de la boveda. */
    private fun aplicarIconoBoveda(bytes: ByteArray) {
        val database = mDatabase ?: return
        val grupo = bovedaParaIcono ?: return
        try {
            var nuevo: com.kunzisoft.keepass.database.element.icon.IconImageCustom? = null
            database.buildNewCustomIcon { icono, binario ->
                if (icono != null && binario != null) {
                    com.kunzisoft.keepass.tasks.BinaryDatabaseManager.storeBytesInBinary(
                        database.binaryCache, bytes, binario
                    )
                    if (binario.getSize() > 0L) nuevo = icono else database.removeCustomIcon(icono)
                }
            }
            val creado = nuevo
            if (creado != null) {
                grupo.icon = com.kunzisoft.keepass.database.element.icon.IconImage(
                    grupo.icon.standard, creado
                )
                val escrito = ClaveGuardado.guardar(this, database)
                android.util.Log.i(
                    "ClaveBoveda", "icono puesto en boveda=" + grupo.title + " escrito=" + escrito
                )
                ClaveIconos.limpiar()
                hayQueRecargar = true
                onDatabaseRetrieved(database)
                aviso(if (escrito) "Icono guardado" else "No se pudo guardar el icono")
            } else {
                aviso("No se pudo guardar esa imagen")
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveBoveda", "No se pudo poner el icono", e)
            aviso("No se pudo guardar la imagen")
        } finally {
            bovedaParaIcono = null
        }
    }

    /**
     * Quita la boveda. Lo que tiene dentro no se pierde: pasa a "Sin clasificar"
     * y se dice antes de tocar nada.
     */
    private fun confirmarBorrarBoveda(grupo: Group) {
        val database = mDatabase ?: return
        val dentro = try {
            grupo.getChildEntries().size
        } catch (e: Exception) {
            0
        }
        val mensaje = if (dentro == 0) {
            "La bóveda está vacía. Se borra y ya está."
        } else {
            "La bóveda tiene $dentro " + (if (dentro == 1) "elemento" else "elementos") +
                ". Se van a Sin clasificar (no se borran) y la bóveda se borra."
        }
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("¿Eliminar la bóveda?")
            .setMessage(mensaje)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Eliminar") { _, _ ->
                try {
                    val raiz = database.rootGroup ?: return@setPositiveButton
                    // Primero salen las entradas y los grupos de dentro, para no
                    // llevarse por delante lo que el usuario guardo.
                    grupo.getChildEntries().toList().forEach { entrada ->
                        database.moveEntryTo(entrada, raiz)
                    }
                    grupo.getChildGroups().toList().forEach { hijo ->
                        database.moveGroupTo(hijo, raiz)
                    }
                    database.deleteGroup(grupo)
                    val escrito = ClaveGuardado.guardar(this, database)
                    android.util.Log.i(
                        "ClaveBoveda",
                        "boveda eliminada=" + grupo.title + " dentro=" + dentro + " escrito=" + escrito
                    )
                    if (selectedVault == grupo.title) {
                        selectedVault = null
                        titleView.text = "Todos los elementos"
                    }
                    hayQueRecargar = true
                    onDatabaseRetrieved(database)
                    aviso(
                        if (escrito) "Bóveda eliminada" else "No se pudo escribir la bóveda"
                    )
                } catch (e: Exception) {
                    android.util.Log.e("ClaveBoveda", "No se pudo eliminar la boveda", e)
                    aviso("No se pudo eliminar la bóveda")
                }
            }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    /** Borra la entrada del todo, sin pasar por los 30 dias de la papelera. */
    private fun confirmarBorradoDefinitivo(row: VaultRow) {
        val database = mDatabase ?: return
        val entry = row.entry ?: return
        val dialogo = com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.ClaveDialog)
            .setTitle("¿Borrar para siempre?")
            .setMessage(
                row.title + "\n\nEsto no se puede deshacer: no va a la papelera ni se puede " +
                    "recuperar. Si no estás seguro, ciérralo y espera los 30 días."
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Borrar para siempre") { _, _ ->
                try {
                    database.deleteEntry(entry)
                    val escrito = ClaveGuardado.guardar(this, database)
                    android.util.Log.i(
                        "ClavePapelera",
                        "borrada para siempre=" + row.title + " escrito=" + escrito
                    )
                    hayQueRecargar = true
                    onDatabaseRetrieved(database)
                    aviso(if (escrito) "Borrado" else "No se pudo escribir la bóveda")
                } catch (e: Exception) {
                    android.util.Log.e("ClavePapelera", "No se pudo borrar", e)
                    aviso("No se pudo borrar")
                }
            }
            .create()
        dialogo.window?.setBackgroundDrawableResource(R.drawable.clave_dialog_fondo)
        dialogo.show()
    }

    private fun claveDeTipo(titulo: String): String = when (titulo) {
        "Nota" -> ClaveFormularioActivity.TIPO_NOTA
        "Contraseña" -> ClaveFormularioActivity.TIPO_PASSWORD
        "Tarjeta de crédito" -> ClaveFormularioActivity.TIPO_TARJETA
        "Identidad" -> ClaveFormularioActivity.TIPO_IDENTIDAD
        "Alias" -> ClaveFormularioActivity.TIPO_ALIAS
        "Más" -> ClaveFormularioActivity.TIPO_MAS
        "Clave SSH" -> ClaveFormularioActivity.TIPO_SSH
        "Red WiFi" -> ClaveFormularioActivity.TIPO_WIFI
        else -> ClaveFormularioActivity.TIPO_LOGIN
    }

    companion object {
        private const val ETIQUETA_TIPO = "clave:"
        private const val ETIQUETA_ANCLADO = "clave:anclado"
        private const val PAPELERA = "Papelera"
        // Antes decia "Sin boveda" y no se entendia: son las entradas que no
        // estan en ninguna boveda.
        private const val SIN_BOVEDA = "Sin clasificar"
        private const val NOTAS = "Notas"
        private const val SHIELD = "shield"
        private const val GRID = "grid"
        private const val PROFILE = "profile"
    }

    data class VaultRow(
        val logo: String,
        val title: String,
        val subtitle: String,
        val anclado: Boolean = false,
        val username: String = "",
        val password: String = "",
        val url: String = "",
        val note: String = "",
        val vault: String? = null,
        val lastModified: Long = 0L,
        val tipo: Tipo = Tipo.LOGIN,
        val nodeId: com.kunzisoft.keepass.database.element.node.NodeId<*>? = null,
        val entry: com.kunzisoft.keepass.database.element.Entry? = null,
        val otpSecret: String = "",
        val otp: String = "",
        val extras: Array<String> = emptyArray(),
        val iconoPropio: Bitmap? = null,
        val iconoBytes: ByteArray? = null,
        val enPapelera: Boolean = false,
        /** Etiquetas del usuario (las de la app, "clave:", no cuentan). */
        val etiquetas: List<String> = emptyList()
    )

    /**
     * Tipos de Proton Pass (ItemCategory) traducidos a lo que se puede deducir
     * de una entrada de este contenedor, que no guarda el tipo.
     * Lo dudoso va a CUSTOM, que es el icono de llave inglesa de Proton.
     */
    enum class Tipo(val icono: Int) {
        LOGIN(R.drawable.ic_tipo_login),
        ALIAS(R.drawable.ic_tipo_alias),
        NOTA(R.drawable.ic_tipo_nota),
        PASSWORD(R.drawable.ic_tipo_password),
        TARJETA(R.drawable.ic_tipo_tarjeta),
        IDENTIDAD(R.drawable.ic_tipo_identidad),
        CUSTOM(R.drawable.ic_tipo_mas),
        SSH(R.drawable.ic_tipo_ssh),
        WIFI(R.drawable.ic_tipo_wifi)
    }

    sealed class ListItem {
        data class Header(val label: String) : ListItem()
        data class Row(val row: VaultRow) : ListItem()
    }

    private class VaultAdapter(
        private val onLongPress: (VaultRow) -> Unit,
        private val onOpen: (VaultRow) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val items = mutableListOf<ListItem>()

        fun submit(newItems: List<ListItem>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int =
            if (items[position] is ListItem.Header) TYPE_HEADER else TYPE_ROW

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_HEADER) {
                HeaderHolder(inflater.inflate(R.layout.item_vault_header, parent, false))
            } else {
                RowHolder(
                    inflater.inflate(R.layout.item_vault_row, parent, false),
                    onLongPress,
                    onOpen
                )
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is ListItem.Header -> (holder as HeaderHolder).label.text = item.label
                is ListItem.Row -> (holder as RowHolder).bind(item.row)
            }
        }

        override fun getItemCount(): Int = items.size

        class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
            val label: TextView = view.findViewById(R.id.header_label)
        }

        class RowHolder(
            view: View,
            private val onLongPress: (VaultRow) -> Unit,
            private val onOpen: (VaultRow) -> Unit
        ) : RecyclerView.ViewHolder(view) {
            private val logo: android.widget.ImageView = view.findViewById(R.id.row_logo)
            private val title: TextView = view.findViewById(R.id.row_title)
            private val subtitle: TextView = view.findViewById(R.id.row_subtitle)
            private val otpIcono: android.widget.ImageView = view.findViewById(R.id.row_otp)

            fun bind(row: VaultRow) {
                val contexto = itemView.context
                val lado = (48 * itemView.resources.displayMetrics.density).toInt()
                val semilla = row.url.ifEmpty { row.title }

                val relleno = androidx.core.content.ContextCompat.getColor(
                    contexto, R.color.clave_logo_box
                )
                val propio = row.iconoPropio
                if (propio != null) {
                    // La imagen que eligio el usuario manda sobre todo lo demas.
                    // La llave lleva los bytes del icono: si se cambia la imagen,
                    // la llave cambia y no se sirve la que estaba dibujada antes.
                    logo.setImageBitmap(
                        ClaveIconos.iconoRedondo(
                            propio, lado, relleno,
                            "propio|" + semilla + "|" +
                                (row.iconoBytes?.contentHashCode() ?: 0)
                        )
                    )
                    logo.tag = null
                } else {
                    // Como la lista de Proton: el logo del sitio si lo hay y, si
                    // no, un circulo de color con la inicial de la entrada. El
                    // azulejo con el icono de la categoria se queda en la hoja de
                    // "nuevo elemento", que es donde Proton lo usa.
                    logo.setImageBitmap(
                        ClaveIconos.letraBitmap(row.logo, lado, ClaveIconos.color(semilla))
                    )
                    logo.tag = semilla
                    if (row.url.isNotEmpty() && ClaveAjustes.iconosWeb(contexto)) {
                        ClaveFavicon.cargar(contexto, row.url) { mapa ->
                            // Si la fila se reciclo, el icono que llega tarde ya no vale.
                            if (mapa != null && logo.tag == semilla &&
                                !ClaveIconos.sinColor(mapa)
                            ) {
                                logo.setImageBitmap(
                                    ClaveIconos.iconoRedondo(mapa, lado, relleno, semilla)
                                )
                            }
                        }
                    }
                }

                title.text = row.title
                // Como Proton (LoginRow.kt): debajo del titulo solo va lo que
                // identifica la entrada, sin las etiquetas. Las etiquetas siguen
                // en la entrada y siguen sirviendo para buscar.
                subtitle.text = row.subtitle
                // La marca de dos pasos vive al lado del titulo; el codigo no se
                // ensena en la lista.
                otpIcono.visibility = if (row.otpSecret.isNotBlank() || row.otp.isNotBlank()) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
                itemView.setOnLongClickListener {
                    onLongPress(row)
                    true
                }
                itemView.setOnClickListener { onOpen(row) }
            }
        }

        companion object {
            private const val TYPE_HEADER = 0
            private const val TYPE_ROW = 1
        }
    }
}
