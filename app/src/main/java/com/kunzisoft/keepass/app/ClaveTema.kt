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
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

/**
 * Tema de Clave: del sistema (lo normal), claro u oscuro.
 *
 * No se guarda un estilo de KeePassDX: solo se le dice a AppCompat que modo de
 * noche usar, y ClaveTheme resuelve los colores desde values / values-night.
 * Las barras del sistema salen del tema, no de tocar la ventana.
 */
object ClaveTema {

    const val CLAVE_PREFERENCIA = "clave_tema"

    const val SISTEMA = "sistema"
    const val CLARO = "claro"
    const val OSCURO = "oscuro"

    fun actual(context: Context): String {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        // Clave se ve como Proton Pass: oscuro por defecto.
        // El usuario puede seguir cambiando a claro o a sistema en Ajustes.
        return prefs.getString(CLAVE_PREFERENCIA, OSCURO) ?: OSCURO
    }

    fun guardar(context: Context, valor: String) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(CLAVE_PREFERENCIA, valor).apply()
    }

    fun aplicar(context: Context) {
        AppCompatDelegate.setDefaultNightMode(
            when (actual(context)) {
                CLARO -> AppCompatDelegate.MODE_NIGHT_NO
                OSCURO -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
