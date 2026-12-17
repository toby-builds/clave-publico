package com.kunzisoft.keepass.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R

/**
 * El anillo del tiempo que le queda al codigo de dos pasos.
 *
 * Se va vaciando a medida que pasan los segundos, con los segundos en el
 * centro, y cambia de color cuando quedan pocos para que el codigo cambie.
 */
class ClaveAnillo @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0f
        color = ContextCompat.getColor(context, R.color.clave_border)
    }
    private val arco = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val caja = RectF()

    private var restantes = 0
    private var total = 30

    /** Cuantos segundos quedan y de cuantos, para vaciar el anillo. */
    fun pintar(restantes: Int, total: Int) {
        this.restantes = restantes.coerceAtLeast(0)
        this.total = if (total > 0) total else 30
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val lado = minOf(width, height).toFloat()
        if (lado <= 0f) return
        val grosor = lado * 0.10f
        val margen = grosor / 2f + lado * 0.04f
        caja.set(margen, margen, lado - margen, lado - margen)

        fondo.strokeWidth = grosor
        canvas.drawArc(caja, 0f, 360f, false, fondo)

        // El arco empieza arriba y se va acortando: lo que queda de tiempo.
        val fraccion = (restantes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        arco.strokeWidth = grosor
        arco.color = ContextCompat.getColor(
            context,
            if (restantes in 1..5) R.color.clave_peligro else R.color.clave_accent
        )
        canvas.drawArc(caja, -90f, 360f * fraccion, false, arco)

        // El numero va al lado del arco, no dentro: asi lo hace Proton.
    }
}
