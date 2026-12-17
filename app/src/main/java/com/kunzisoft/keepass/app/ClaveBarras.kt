/*
 * Copyright 2019 Jeremy Jamet / Kunzisoft.
 *
 * This file is part of KeePassDX.
 *
 *  KeePassDX is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  KeePassDX is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with KeePassDX.  If not, see <http://www.gnu.org/licenses/>.
 *
 */
package com.kunzisoft.keepass.app

import android.app.Activity
import android.graphics.Color
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.kunzisoft.keepass.R

/**
 * Las dos barras del sistema, del mismo color que el fondo de la pantalla.
 *
 * Copiado del calendario (EdgeToEdgeActivity.kt:42-50 y
 * BaseSimpleActivity.kt:280-282): las barras se ponen transparentes y se apaga
 * el contraste que dibuja la raya, la ventana entera se pinta con el color de
 * fondo, y los iconos del sistema se aclaran u oscurecen segun ese fondo. El
 * contenido se aparta con los insets reales, sumados al relleno que ya tuviera.
 */
object ClaveBarras {

    fun preparar(activity: Activity, raiz: View) {
        val ventana = activity.window
        // Lo mismo que WindowCompat.enableEdgeToEdge: barras transparentes,
        // contraste del sistema apagado y contenido detras de las barras.
        WindowCompat.setDecorFitsSystemWindows(ventana, false)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            ventana.attributes.layoutInDisplayCutoutMode =
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            ventana.isStatusBarContrastEnforced = false
            ventana.isNavigationBarContrastEnforced = false
        }
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ventana.statusBarColor = Color.TRANSPARENT
            ventana.navigationBarColor = Color.TRANSPARENT
        }
        val fondo = ContextCompat.getColor(activity, R.color.clave_bg)
        activity.window.decorView.setBackgroundColor(fondo)
        val controlador = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val fondoClaro = luminancia(fondo) > 0.5
        controlador.isAppearanceLightStatusBars = fondoClaro
        controlador.isAppearanceLightNavigationBars = fondoClaro

        val base = intArrayOf(raiz.paddingLeft, raiz.paddingTop, raiz.paddingRight, raiz.paddingBottom)
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { vista, insets ->
            val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            // El teclado también cuenta como borde de abajo. Con las barras
            // transparentes (decorFitsSystemWindows en falso) la ventana NO se
            // encoge sola, así que sin esto el teclado tapaba media pantalla y
            // lo que quedaba debajo (las etiquetas, los adjuntos) no se podía
            // ni ver ni alcanzar: la lista no tenía por dónde bajar.
            val teclado = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val abajo = if (teclado > barras.bottom) teclado else barras.bottom
            vista.setPadding(base[0], base[1] + barras.top, base[2], base[3] + abajo)
            insets
        }
        ViewCompat.requestApplyInsets(raiz)
    }

    /** 0 = negro, 1 = blanco. Sirve para saber de que color van los iconos. */
    fun luminancia(color: Int): Double {
        fun canal(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * canal(Color.red(color)) +
                0.7152 * canal(Color.green(color)) +
                0.0722 * canal(Color.blue(color))
    }
}
