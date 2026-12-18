package com.kunzisoft.keepass.app

import android.content.Context
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.element.Field
import com.kunzisoft.keepass.database.element.Group
import com.kunzisoft.keepass.database.element.security.ProtectedString

/**
 * Los datos de mentira que trae la copia de prueba.
 *
 * La app es para comparar pantallas con Proton Pass, no para guardar nada de
 * verdad: si la boveda se abre vacia hay que crear las entradas a mano antes de
 * poder mirar nada. Esto siembra unas cuantas una sola vez, la primera vez que
 * se abre una boveda vacia, y no vuelve a hacerlo nunca mas (aunque Toby las
 * borre todas, que es lo que espera si las borra).
 *
 * Todo es inventado: nombres, correos, contrasenas y los codigos de dos pasos.
 */
object ClaveDemo {

    /** La marca de "ya se sembraron", para no repetirlo en cada apertura. */
    private const val SEMBRADA = "clave_demo_sembrada"

    fun yaSembrada(context: Context): Boolean =
        context.getSharedPreferences("clave_demo", Context.MODE_PRIVATE)
            .getBoolean(SEMBRADA, false)

    fun marcarSembrada(context: Context) {
        context.getSharedPreferences("clave_demo", Context.MODE_PRIVATE)
            .edit().putBoolean(SEMBRADA, true).apply()
    }

    /**
     * Una boveda sin nada del usuario: ni entradas ni bovedas. La papelera y las
     * plantillas no cuentan, que esas las crea el motor solo.
     */
    fun vacia(database: ContextualDatabase): Boolean = try {
        val raiz = database.rootGroup ?: return false
        val papelera = try { database.recycleBin } catch (e: Exception) { null }
        val plantillas = try { database.templatesGroup } catch (e: Exception) { null }
        val sinEntradas = raiz.getChildEntries().isEmpty()
        val grupos = raiz.getChildGroups().filter { it != papelera && it != plantillas }
        sinEntradas && grupos.isEmpty()
    } catch (e: Exception) {
        false
    }

    /**
     * Llena la boveda con las bovedas y entradas de ejemplo. Devuelve true si
     * hubo algo que anadir.
     */
    fun sembrar(database: ContextualDatabase): Boolean {
        val raiz = database.rootGroup ?: return false
        return try {
            val personal = grupo(database, raiz, "Personal")
            val trabajo = grupo(database, raiz, "Trabajo")
            val compras = grupo(database, raiz, "Compras")

            entrada(
                database, personal, "Gmail", "toby.ejemplo@gmail.com", "Clave-Falsa-2026!",
                "https://mail.google.com", "clave:login", otp = "JBSWY3DPEHPK3PXP"
            )
            entrada(
                database, personal, "Netflix", "toby.ejemplo@gmail.com", "series-falsas-123",
                "https://www.netflix.com", "clave:login"
            )
            entrada(
                database, personal, "Banco de prueba", "12345678", "banco-falso-2026",
                "https://www.bancoejemplo.com", "clave:login"
            )
            entrada(
                database, personal, "Spotify", "toby.ejemplo@gmail.com", "musica-falsa-9",
                "https://open.spotify.com", "clave:login"
            )
            entrada(
                database, personal, "Ideas para el viaje", "", "",
                "", "clave:nota",
                nota = "Llevar cargador y el libro. Mirar vuelos el martes."
            )

            entrada(
                database, trabajo, "GitHub", "toby-ejemplo", "gh-Falsa-2026!",
                "https://github.com", "clave:login", otp = "KRSXG5CTMVRXEZLU"
            )
            entrada(
                database, trabajo, "Slack", "toby@empresa.ejemplo", "slack-falsa-2026",
                "https://empresa.slack.com", "clave:login"
            )
            entrada(
                database, trabajo, "Notion", "toby@empresa.ejemplo", "notion-falsa-2026",
                "https://www.notion.so", "clave:login"
            )

            entrada(
                database, compras, "Mercado Libre", "toby.ejemplo@gmail.com", "compra-falsa-1",
                "https://www.mercadolibre.com.co", "clave:login"
            )
            entrada(
                database, compras, "Tarjeta de prueba", "", "",
                "", "clave:tarjeta",
                nota = "Titular: Toby Ejemplo\nNúmero: 4111 1111 1111 1111\nCaduca: 12/29\nCVV: 123"
            )
            entrada(
                database, compras, "Rappi", "toby.ejemplo@gmail.com", "rappi-falsa-77",
                "https://www.rappi.com.co", "clave:login"
            )
            true
        } catch (e: Exception) {
            android.util.Log.e("ClaveDemo", "No se pudieron sembrar los datos", e)
            false
        }
    }

    private fun grupo(database: ContextualDatabase, raiz: Group, nombre: String): Group? {
        return try {
            val grupo = database.createGroup() ?: return null
            grupo.title = nombre
            database.addGroupTo(grupo, raiz)
            grupo
        } catch (e: Exception) {
            android.util.Log.e("ClaveDemo", "No se pudo crear la boveda $nombre", e)
            null
        }
    }

    private fun entrada(
        database: ContextualDatabase,
        destino: Group?,
        titulo: String,
        usuario: String,
        contrasena: String,
        url: String,
        tipo: String,
        nota: String = "",
        otp: String = ""
    ) {
        val entrada = database.createEntry() ?: return
        entrada.title = titulo
        entrada.username = usuario
        if (contrasena.isNotEmpty()) entrada.password = contrasena.toCharArray()
        if (url.isNotEmpty()) entrada.url = url
        if (nota.isNotEmpty()) entrada.notes = nota
        try {
            entrada.tags.put(tipo)
        } catch (e: Exception) {
        }
        if (otp.isNotEmpty()) {
            try {
                ClaveDosPasos.campo(otp, titulo, usuario)?.let { entrada.putExtraField(it) }
                entrada.tags.put(com.kunzisoft.keepass.otp.OtpEntryFields.OTP_TAG)
            } catch (e: Exception) {
                android.util.Log.w("ClaveDemo", "Sin dos pasos para $titulo", e)
            }
        }
        try {
            // Un campo libre para que la ficha tenga algo mas que enseñar.
            if (titulo == "Gmail") {
                entrada.putExtraField(Field("Correo de respaldo", ProtectedString(true, "respaldo@ejemplo.com")))
            }
        } catch (e: Exception) {
        }
        val donde = destino ?: database.rootGroup ?: return
        try {
            database.addEntryTo(entrada, donde)
        } catch (e: Exception) {
            android.util.Log.e("ClaveDemo", "No se pudo anadir $titulo", e)
        }
    }
}
