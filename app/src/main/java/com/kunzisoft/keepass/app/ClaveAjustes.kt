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

import android.content.Context
import androidx.preference.PreferenceManager
import com.kunzisoft.keepass.R

/** Lo que se elige en Ajustes y se lee en el resto de la app. */
object ClaveAjustes {

    const val BLOQUEO = "clave_bloqueo"
    const val BLOQUEO_NINGUNO = "ninguno"
    const val BLOQUEO_PIN = "pin"
    const val BLOQUEO_BIOMETRICO = "biometrico"

    const val PORTAPAPELES = "clave_portapapeles"
    const val ICONOS_WEB = "clave_iconos_web"
    const val FILTRADAS = "clave_filtradas"
    const val USUARIO_VISIBLE = "clave_usuario_visible"
    const val COMPLETADO_VISIBLE = "clave_completado_visible"

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun bloqueo(context: Context): String =
        prefs(context).getString(BLOQUEO, BLOQUEO_NINGUNO) ?: BLOQUEO_NINGUNO

    fun guardarBloqueo(context: Context, valor: String) {
        prefs(context).edit().putString(BLOQUEO, valor).apply()
    }

    /**
     * Minutos antes de cerrar la boveda sola. 0 = nunca, que es lo que pidio
     * Toby: la boveda no se cierra hasta que se cierre la sesion a mano.
     *
     * Se guarda en la misma llave que usa el motor (app_timeout_key, en
     * milisegundos) para que el ajuste mande de verdad y no haya dos verdades.
     */
    fun minutosCierre(context: Context): Int {
        val ms = try {
            PreferenceManager.getDefaultSharedPreferences(context)
                .getString(
                    context.getString(R.string.app_timeout_key),
                    context.getString(R.string.timeout_default)
                )?.toLong() ?: 0L
        } catch (_: NumberFormatException) {
            0L
        }
        return (ms / 60000L).toInt()
    }

    fun guardarMinutosCierre(context: Context, minutos: Int) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString(
                context.getString(R.string.app_timeout_key),
                (minutos.toLong() * 60000L).toString()
            )
            .apply()
    }

    /** Segundos antes de borrar el portapapeles. 0 = nunca. */
    fun segundosPortapapeles(context: Context): Int =
        prefs(context).getInt(PORTAPAPELES, 30)

    fun guardarPortapapeles(context: Context, segundos: Int) {
        prefs(context).edit().putInt(PORTAPAPELES, segundos).apply()
    }

    /** Si se revisan las contrasenas filtradas en internet. Viene encendido. */
    fun filtradas(context: Context): Boolean =
        prefs(context).getBoolean(FILTRADAS, true)

    fun guardarFiltradas(context: Context, valor: Boolean) {
        prefs(context).edit().putBoolean(FILTRADAS, valor).apply()
    }

    fun iconosWeb(context: Context): Boolean =
        prefs(context).getBoolean(ICONOS_WEB, true)

    fun guardarIconosWeb(context: Context, valor: Boolean) {
        prefs(context).edit().putBoolean(ICONOS_WEB, valor).apply()
    }

    fun usuarioVisible(context: Context): Boolean =
        prefs(context).getBoolean(USUARIO_VISIBLE, true)

    fun guardarUsuarioVisible(context: Context, valor: Boolean) {
        prefs(context).edit().putBoolean(USUARIO_VISIBLE, valor).apply()
    }

    fun completadoVisible(context: Context): Boolean =
        prefs(context).getBoolean(COMPLETADO_VISIBLE, true)

    fun guardarCompletadoVisible(context: Context, valor: Boolean) {
        prefs(context).edit().putBoolean(COMPLETADO_VISIBLE, valor).apply()
    }
}
