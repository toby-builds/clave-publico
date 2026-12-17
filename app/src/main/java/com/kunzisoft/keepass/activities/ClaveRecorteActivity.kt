package com.kunzisoft.keepass.activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.app.ClaveBarras
import java.io.ByteArrayOutputStream

/**
 * Recorte circular de la imagen que se pone como icono de una entrada.
 *
 * Antes se elegia la imagen y la app la estiraba a un cuadrado: lo que quedaba
 * fuera del circulo se perdia y no habia forma de moverla. Con una foto ancha
 * (el logo de la DIAN, por ejemplo) el dibujo salia mordido por los lados.
 *
 * Aqui se ve la imagen dentro del circulo del icono, se arrastra con el dedo y
 * se acerca con dos dedos, y lo que se guarda es exactamente lo que se ve: un
 * cuadrado de 192 px que es el que el circulo recorta despues en la lista.
 */
class ClaveRecorteActivity : AppCompatActivity() {

    private var vista: VistaRecorte? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val raiz = FrameLayout(this)
        raiz.id = R.id.clave_root
        raiz.setBackgroundColor(ContextCompat.getColor(this, R.color.clave_bg))
        ClaveBarras.preparar(this, raiz)
        setContentView(raiz)

        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        raiz.addView(
            columna,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val titulo = TextView(this)
        titulo.text = "Acomoda la imagen"
        titulo.setTextColor(ContextCompat.getColor(this, R.color.clave_text))
        titulo.textSize = 22f
        titulo.setPadding(dp(24), dp(56), dp(24), 0)
        columna.addView(titulo)

        val ayuda = TextView(this)
        ayuda.text = "Arrastra con un dedo para moverla y pellizca con dos para acercarla."
        ayuda.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        ayuda.textSize = 14f
        ayuda.setPadding(dp(24), dp(6), dp(24), dp(10))
        columna.addView(ayuda)

        val lienzo = VistaRecorte(this)
        lienzo.contentDescription = "Recorte de la imagen"
        columna.addView(
            lienzo,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        vista = lienzo

        val botones = LinearLayout(this)
        botones.orientation = LinearLayout.HORIZONTAL
        botones.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        botones.setPadding(dp(16), dp(8), dp(16), dp(32))

        val cancelar = TextView(this)
        cancelar.text = "Cancelar"
        cancelar.contentDescription = "Cancelar"
        cancelar.setTextColor(ContextCompat.getColor(this, R.color.clave_text2))
        cancelar.textSize = 16f
        cancelar.setPadding(dp(16), dp(14), dp(16), dp(14))
        cancelar.setOnClickListener {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }
        botones.addView(cancelar)

        val usar = TextView(this)
        usar.text = "Usar esta imagen"
        usar.contentDescription = "Usar esta imagen"
        usar.setTextColor(ContextCompat.getColor(this, R.color.clave_accent_soft))
        usar.textSize = 16f
        usar.setPadding(dp(16), dp(14), dp(16), dp(14))
        usar.setOnClickListener { recortarYDevolver() }
        botones.addView(usar)

        columna.addView(
            botones,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val mapa = leerImagen(intent.getStringExtra(EXTRA_URI))
        if (mapa == null) {
            android.widget.Toast.makeText(
                this, "No se pudo leer esa imagen", android.widget.Toast.LENGTH_LONG
            ).show()
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        lienzo.mapa = mapa
    }

    private fun recortarYDevolver() {
        val mapa = vista?.recortar(LADO_ICONO)
        if (mapa == null) {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        val bytes = ByteArrayOutputStream()
        mapa.compress(Bitmap.CompressFormat.PNG, 100, bytes)
        val salida = Intent()
        salida.putExtra(EXTRA_BYTES, bytes.toByteArray())
        setResult(Activity.RESULT_OK, salida)
        finish()
    }

    /** La imagen elegida, reducida a 1024 px de lado para no llenar la memoria. */
    private fun leerImagen(texto: String?): Bitmap? {
        val uri = texto?.let { Uri.parse(it) } ?: return null
        return try {
            val medidas = BitmapFactory.Options()
            medidas.inJustDecodeBounds = true
            contentResolver.openInputStream(uri)?.use { flujo ->
                BitmapFactory.decodeStream(flujo, null, medidas)
            }
            var muestra = 1
            while (medidas.outWidth / muestra > 1024 || medidas.outHeight / muestra > 1024) {
                muestra *= 2
            }
            val finales = BitmapFactory.Options()
            finales.inSampleSize = muestra
            contentResolver.openInputStream(uri)?.use { flujo ->
                BitmapFactory.decodeStream(flujo, null, finales)
            }
        } catch (e: Exception) {
            android.util.Log.e("ClaveRecorte", "No se pudo leer la imagen", e)
            null
        }
    }

    private fun dp(valor: Int): Int = (valor * resources.displayMetrics.density).toInt()

    /** El lienzo: la imagen, el circulo del icono y las dos manos encima. */
    private class VistaRecorte(contexto: Context) : View(contexto) {

        var mapa: Bitmap? = null
            set(valor) {
                field = valor
                base = 0f
                escala = 1f
                dx = 0f
                dy = 0f
                requestLayout()
                invalidate()
            }

        private var base = 0f
        private var escala = 1f
        private var dx = 0f
        private var dy = 0f
        private val matriz = Matrix()
        private val pincel = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val sombra = Paint(Paint.ANTI_ALIAS_FLAG)
        private val aro = Paint(Paint.ANTI_ALIAS_FLAG)
        private val detector: ScaleGestureDetector
        private var ultimoX = 0f
        private var ultimoY = 0f
        private var arrastrando = false

        init {
            sombra.color = 0xB3000000.toInt()
            aro.style = Paint.Style.STROKE
            aro.strokeWidth = 3f * contexto.resources.displayMetrics.density
            aro.color = Color.WHITE
            detector = ScaleGestureDetector(contexto, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(d: ScaleGestureDetector): Boolean {
                    val antes = floatArrayOf(d.focusX, d.focusY)
                    val inversa = Matrix()
                    if (matriz.invert(inversa)) inversa.mapPoints(antes)
                    escala = (escala * d.scaleFactor).coerceIn(1f, 8f)
                    aplicar()
                    val despues = floatArrayOf(antes[0], antes[1])
                    matriz.mapPoints(despues)
                    dx += d.focusX - despues[0]
                    dy += d.focusY - despues[1]
                    aplicar()
                    invalidate()
                    return true
                }
            })
        }

        private val centroX: Float get() = width / 2f
        private val centroY: Float get() = height / 2f
        private val radio: Float get() = (minOf(width, height) / 2f) - (12f * resources.displayMetrics.density)

        override fun onMeasure(ancho: Int, alto: Int) {
            val lado = minOf(ancho, alto)
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(lado, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(lado, MeasureSpec.EXACTLY)
            )
        }

        override fun onSizeChanged(ancho: Int, alto: Int, viejoAncho: Int, viejoAlto: Int) {
            super.onSizeChanged(ancho, alto, viejoAncho, viejoAlto)
            base = 0f
            aplicar()
        }

        /** Deja la imagen cubriendo el circulo y sin huecos en los bordes. */
        private fun aplicar() {
            val m = mapa ?: return
            if (width == 0 || height == 0) return
            if (base <= 0f) {
                val diametro = 2f * radio
                base = maxOf(diametro / m.width.toFloat(), diametro / m.height.toFloat())
            }
            val s = base * escala
            val ancho = m.width * s
            val alto = m.height * s
            val minimoX = centroX + radio - ancho
            val maximoX = centroX - radio
            val minimoY = centroY + radio - alto
            val maximoY = centroY - radio
            var izquierda = centroX - (ancho / 2f) + dx
            var arriba = centroY - (alto / 2f) + dy
            if (minimoX <= maximoX) izquierda = izquierda.coerceIn(minimoX, maximoX)
            if (minimoY <= maximoY) arriba = arriba.coerceIn(minimoY, maximoY)
            dx = izquierda - (centroX - (ancho / 2f))
            dy = arriba - (centroY - (alto / 2f))
            matriz.setScale(s, s)
            matriz.postTranslate(izquierda, arriba)
        }

        override fun onDraw(lienzo: Canvas) {
            super.onDraw(lienzo)
            lienzo.drawColor(ContextCompat.getColor(context, R.color.clave_bg))
            val m = mapa ?: return
            lienzo.drawBitmap(m, matriz, pincel)
            val fuera = Path()
            fuera.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            fuera.addCircle(centroX, centroY, radio, Path.Direction.CCW)
            lienzo.drawPath(fuera, sombra)
            lienzo.drawCircle(centroX, centroY, radio, aro)
        }

        override fun onTouchEvent(evento: MotionEvent): Boolean {
            detector.onTouchEvent(evento)
            when (evento.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    ultimoX = evento.x
                    ultimoY = evento.y
                    arrastrando = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (arrastrando && !detector.isInProgress && evento.pointerCount == 1) {
                        dx += evento.x - ultimoX
                        dy += evento.y - ultimoY
                        ultimoX = evento.x
                        ultimoY = evento.y
                        aplicar()
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> arrastrando = false
            }
            return true
        }

        /** Lo que se ve dentro del circulo, a 192 px: el icono tal cual queda. */
        fun recortar(lado: Int): Bitmap? {
            val m = mapa ?: return null
            if (radio <= 0f) return null
            val salida = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
            val lienzo = Canvas(salida)
            val factor = lado / (2f * radio)
            lienzo.scale(factor, factor)
            lienzo.translate(-(centroX - radio), -(centroY - radio))
            lienzo.drawBitmap(m, matriz, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            return salida
        }
    }

    companion object {
        const val EXTRA_URI = "clave_recorte_uri"
        const val EXTRA_BYTES = "clave_recorte_bytes"

        /** Lado del icono guardado, en pixeles: 48 dp en una pantalla de 4x. */
        const val LADO_ICONO = 192

        fun intent(contexto: Context, uri: Uri): Intent =
            Intent(contexto, ClaveRecorteActivity::class.java)
                .putExtra(EXTRA_URI, uri.toString())
    }
}
