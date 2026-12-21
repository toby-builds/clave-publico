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
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.database.exception.DatabaseException
import com.kunzisoft.keepass.database.exception.DatabaseOutputException
import com.kunzisoft.keepass.database.element.Group
import com.kunzisoft.keepass.utils.AppUtil.getLimits
import com.kunzisoft.keepass.utils.getBinaryDir
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import java.io.FilterOutputStream
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Escribe la bóveda en su archivo, directamente.
 *
 * El camino normal de KeePassDX pasa por el servicio de tareas, que necesita el
 * ViewModel de la pantalla, el estado de la acción y un aviso al sistema; en un
 * archivo local (file://) además intenta pedir un permiso persistente que ese
 * esquema no admite (FileDatabaseInfo.kt:52-56). Si algo de esa cadena falla, la
 * bóveda se queda sin escribir y sin decir nada.
 *
 * Aquí se escribe igual que lo hace SaveDatabaseRunnable (Database.kt:785-855):
 * primero a un archivo temporal y luego se copia al de la bóveda, para no
 * dejarla a medias si hay un error. Sin servicio, sin permisos y sin estado de
 * pantalla: si devuelve true, el archivo está escrito.
 */
object ClaveGuardado {

    private val candadoEscritura = ReentrantLock(true)

    /** Comparte el mismo candado con los ciclos de sincronización y restauración. */
    fun intentarBloquearEscritura(): Boolean = candadoEscritura.tryLock()

    fun desbloquearEscritura() = candadoEscritura.unlock()

    fun <T> conEscrituraBloqueada(accion: () -> T): T = candadoEscritura.withLock(accion)

    /** Sufijo del archivo de copia que se deja antes de cambiar la contraseña. */
    private const val SUFIJO_COPIA = ".antes"

    fun guardar(context: Context, database: ContextualDatabase): Boolean =
        conEscrituraBloqueada { guardarBloqueado(context, database) }

    private fun guardarBloqueado(context: Context, database: ContextualDatabase): Boolean {
        val ruta = database.fileUri?.path
        if (ruta.isNullOrEmpty()) {
            android.util.Log.e("ClaveGuardado", "La boveda no tiene archivo")
            return false
        }
        val archivo = File(ruta)
        return try {
            serializarAbrirYReemplazar(
                context = context,
                database = database,
                archivo = archivo,
                masterCredential = null
            )
            val entradas = database.rootGroup?.getChildEntries()?.size ?: -1
            android.util.Log.i(
                "ClaveGuardado",
                "Serializada base id=${System.identityHashCode(database)} uri=${database.fileUri} " +
                    "entradasEnRaiz=$entradas bytes=${archivo.length()}"
            )
            android.util.Log.i("ClaveGuardado", "Escrita: ${describir(archivo)}")
            database.indicateUpToDateData()
            // Decirle a KeePassDX que este cambio es suyo: refresca la huella del
            // archivo (fecha y tamaño) para que su comprobacion periodica no vea
            // un cambio de fuera y no saque el aviso en ingles de "modificado
            // fuera de la app". Lo mismo hace el guardado interno del servicio
            // (DatabaseTaskNotificationService.kt:443 y :451).
            database.saveDatabaseInfo(context)
            // Si algo escribe la boveda entre estas dos lineas, los dos tamanos no coinciden.
            android.util.Log.i("ClaveGuardado", "Despues de la huella: ${describir(archivo)}")
            android.util.Log.i("ClaveGuardado", "Boveda escrita: ${archivo.length()} bytes")
            // Un guardado correcto pide la copia en el acto. Antes solo se
            // pedia al entrar o salir de la lista, asi que crear o editar una
            // entrada no pedia nada y la copia esperaba al dia siguiente.
            try {
                ClaveRespaldoAuto.pedirSubidaTrasCambio(context)
            } catch (e: Exception) {
                android.util.Log.w("ClaveGuardado", "no se pudo pedir la copia", e)
            }
            true
        } catch (e: Exception) {
            android.util.Log.e("ClaveGuardado", "No se pudo escribir la boveda", e)
            false
        }
    }

    /**
     * Escribe la bóveda cifrada con una contraseña nueva.
     *
     * Es el mismo camino que [guardar] (archivo temporal y luego copia al de la
     * bóveda), pero pasando la credencial nueva: con ella el motor deriva la
     * clave otra vez y deja el archivo cifrado con esa. Devuelve true solo si el
     * archivo quedó escrito.
     */
    fun guardarConContrasena(
        context: Context,
        database: ContextualDatabase,
        contrasena: CharArray
    ): Boolean = conEscrituraBloqueada {
        guardarConContrasenaBloqueado(context, database, contrasena)
    }

    private fun guardarConContrasenaBloqueado(
        context: Context,
        database: ContextualDatabase,
        contrasena: CharArray
    ): Boolean {
        val ruta = database.fileUri?.path
        if (ruta.isNullOrEmpty()) {
            android.util.Log.e("ClaveGuardado", "La boveda no tiene archivo")
            return false
        }
        val archivo = File(ruta)
        return try {
            val credencial = com.kunzisoft.keepass.database.MainCredential(
                password = contrasena.copyOf()
            ).toMasterCredential(context.contentResolver)
            try {
                serializarAbrirYReemplazar(
                    context = context,
                    database = database,
                    archivo = archivo,
                    masterCredential = credencial
                )
            } finally {
                credencial.clear()
            }
            android.util.Log.i("ClaveGuardado", "Escrita con contrasena nueva: ${describir(archivo)}")
            database.indicateUpToDateData()
            database.saveDatabaseInfo(context)
            true
        } catch (e: Exception) {
            android.util.Log.e("ClaveGuardado", "No se pudo escribir con la contrasena nueva", e)
            false
        }
    }

    /**
     * Serializa a un temporal hermano, fuerza sus bytes a disco, vuelve a abrir
     * ese KDBX con la clave que ya tiene la base cargada y solo entonces lo
     * renombra sobre el archivo bueno. Si guardar o abrir falla, el anterior
     * queda intacto.
     */
    fun serializarAbrirYReemplazar(
        context: Context,
        database: ContextualDatabase,
        archivo: File,
        masterCredential: com.kunzisoft.keepass.database.element.MasterCredential?,
        challengeResponseRetriever: (com.kunzisoft.keepass.hardware.HardwareKey, ByteArray?) -> ByteArray =
            { _, _ -> ByteArray(0) }
    ) {
        val directorio = archivo.parentFile ?: throw java.io.IOException("la bóveda no tiene carpeta")
        val temporal = File.createTempFile(".clave-", ".tmp", directorio)
        val respaldo = if (archivo.exists()) File.createTempFile(".clave-original-", ".bak", directorio) else null
        var salida: FileOutputStream? = null
        var archivoReemplazado = false
        var conservarRespaldo = false
        val llaveAnterior = database.masterKey.copyOf()
        var llaveNueva = llaveAnterior.copyOf()
        try {
            if (respaldo != null) {
                FileOutputStream(respaldo).use { destino ->
                    FileInputStream(archivo).use { origen -> origen.copyTo(destino) }
                    destino.fd.sync()
                }
            }

            val archivoSalida = FileOutputStream(temporal)
            salida = archivoSalida
            val salidaSinCerrar = object : FilterOutputStream(archivoSalida) {
                override fun close() {
                    flush()
                    archivoSalida.fd.sync()
                }
            }
            database.saveData(
                cacheFile = File.createTempFile("clave_", ".tmp", context.cacheDir),
                databaseOutputStream = { salidaSinCerrar },
                masterCredential = masterCredential,
                challengeResponseRetriever = challengeResponseRetriever,
                limits = context.getLimits()
            )
            archivoSalida.fd.sync()
            archivoSalida.close()
            salida = null
            if (!temporal.isFile || temporal.length() == 0L) {
                throw java.io.IOException("el archivo temporal de la bóveda quedó vacío")
            }

            // saveData puede cambiar la clave en memoria al guardar una contraseña nueva.
            // Mantén la clave activa anterior hasta que el archivo nuevo ya esté instalado.
            llaveNueva = database.masterKey.copyOf()
            database.masterKey = llaveAnterior.copyOf()
            if (!temporal.renameTo(archivo)) {
                throw java.io.IOException("no se pudo reemplazar la bóveda de forma atómica")
            }
            archivoReemplazado = true

            // Solo ahora se cambia la clave activa y se abre el archivo ya instalado.
            database.masterKey = llaveNueva.copyOf()
            FileInputStream(archivo).use { flujo ->
                database.reloadData(flujo, context.getLimits(), null)
            }
            archivoReemplazado = false
        } catch (e: Exception) {
            if (archivoReemplazado) {
                if (respaldo != null && respaldo.exists()) {
                    if (!respaldo.renameTo(archivo)) {
                        conservarRespaldo = true
                        e.addSuppressed(java.io.IOException("la copia anterior queda en " + respaldo.name))
                        throw DatabaseOutputException("no se pudo restaurar la bóveda anterior", e)
                    }
                } else {
                    archivo.delete()
                }
            }
            try {
                database.masterKey = llaveAnterior.copyOf()
                if (archivo.isFile) {
                    FileInputStream(archivo).use { flujo ->
                        database.reloadData(flujo, context.getLimits(), null)
                    }
                }
            } catch (restaurar: Exception) {
                conservarRespaldo = respaldo?.exists() == true
                e.addSuppressed(restaurar)
                throw DatabaseOutputException("falló el guardado y no se pudo reabrir la copia anterior", e)
            }
            if (e is DatabaseException) throw e
            throw DatabaseOutputException(e)
        } finally {
            try { salida?.close() } catch (_: Exception) {}
            if (temporal.exists()) temporal.delete()
            if (!conservarRespaldo && respaldo?.exists() == true) respaldo.delete()
            llaveAnterior.fill(0)
            llaveNueva.fill(0)
        }
    }

    /**
     * Deja una copia del archivo tal como está (cifrado con la contraseña de
     * ahora) al lado de la bóveda. Sirve para volver si el cambio falla a mitad.
     */
    fun copiarCopiaAnterior(database: ContextualDatabase): File? = conEscrituraBloqueada {
        val ruta = database.fileUri?.path
        if (ruta.isNullOrEmpty()) return@conEscrituraBloqueada null
        val archivo = File(ruta)
        if (!archivo.exists() || archivo.length() == 0L) return@conEscrituraBloqueada null
        val copia = File(archivo.parentFile, archivo.name + SUFIJO_COPIA)
        try {
            archivo.inputStream().use { entrada ->
                copia.outputStream().use { salida -> entrada.copyTo(salida) }
            }
            android.util.Log.i("ClaveGuardado", "Copia anterior: ${describir(copia)}")
            if (copia.length() != archivo.length()) null else copia
        } catch (e: Exception) {
            android.util.Log.e("ClaveGuardado", "No se pudo copiar la boveda", e)
            null
        }
    }

    /** Devuelve la copia a su sitio. Solo se llama cuando el cambio falló. */
    fun restaurarCopiaAnterior(database: ContextualDatabase): Boolean = conEscrituraBloqueada {
        val ruta = database.fileUri?.path ?: return@conEscrituraBloqueada false
        val archivo = File(ruta)
        val copia = File(archivo.parentFile, archivo.name + SUFIJO_COPIA)
        if (!copia.exists()) return@conEscrituraBloqueada false
        val temporal = File.createTempFile(".clave-restore-", ".tmp", archivo.parentFile)
        try {
            FileOutputStream(temporal).use { salida ->
                copia.inputStream().use { entrada -> entrada.copyTo(salida) }
                salida.fd.sync()
            }
            if (!temporal.renameTo(archivo)) throw java.io.IOException("no se pudo reemplazar la bóveda")
            android.util.Log.i("ClaveGuardado", "Vuelta a la copia: ${describir(archivo)}")
            true
        } catch (e: Exception) {
            android.util.Log.e("ClaveGuardado", "No se pudo volver a la copia", e)
            false
        } finally {
            if (temporal.exists()) temporal.delete()
        }
    }

    /** La copia se borra en cuanto la contraseña nueva está probada. */
    fun borrarCopiaAnterior(database: ContextualDatabase) = conEscrituraBloqueada {
        val ruta = database.fileUri?.path ?: return@conEscrituraBloqueada
        val archivo = File(ruta)
        val copia = File(archivo.parentFile, archivo.name + SUFIJO_COPIA)
        if (copia.exists()) {
            android.util.Log.i("ClaveGuardado", "Se borra la copia anterior: borrada=" + copia.delete())
        }
    }

    /**
     * Abre el archivo con esa contraseña, desde cero y en una bóveda aparte, sin
     * tocar la que está abierta. Es la prueba de que la contraseña nueva sirve:
     * no basta con que el guardado no diera error.
     */
    fun abreCon(context: Context, archivo: File, contrasena: CharArray): Boolean {
        val prueba = com.kunzisoft.keepass.database.ContextualDatabase()
        val directorio = context.getBinaryDir()
        return try {
            val credencial = com.kunzisoft.keepass.database.MainCredential(
                password = contrasena.copyOf()
            ).toMasterCredential(context.contentResolver)
            try {
                prueba.fileUri = android.net.Uri.fromFile(archivo)
                prueba.loadData(
                    databaseStream = java.io.FileInputStream(archivo),
                    masterCredential = credencial,
                    challengeResponseRetriever = { _, _ -> ByteArray(0) },
                    readOnly = true,
                    allowUserVerification = false,
                    cacheDirectory = directorio,
                    limits = context.getLimits(),
                    fixDuplicateUUID = false,
                    progressTaskUpdater = null
                )
                prueba.indicateUpToDateData()
            } finally {
                credencial.clear()
            }
            android.util.Log.i("ClaveGuardado", "La contrasena nueva abre la boveda: entradas=" +
                contarEntradas(prueba))
            true
        } catch (e: Exception) {
            android.util.Log.e("ClaveGuardado", "La contrasena nueva NO abre la boveda", e)
            false
        } finally {
            try {
                prueba.clearAndClose(directorio)
            } catch (_: Exception) {
            }
        }
    }

    /** Tamano, fecha y huella del archivo, para comparar dos momentos sin volcar su contenido. */
    fun describir(archivo: File): String {
        val existe = archivo.exists()
        return "existe=$existe bytes=${archivo.length()} fecha=${archivo.lastModified()} " +
            "sha=${sha256(archivo)}"
    }

    private fun sha256(archivo: File): String = try {
        val resumen = java.security.MessageDigest.getInstance("SHA-256")
        archivo.inputStream().use { entrada ->
            val buffer = ByteArray(8192)
            while (true) {
                val leidos = entrada.read(buffer)
                if (leidos <= 0) break
                resumen.update(buffer, 0, leidos)
            }
        }
        resumen.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    } catch (e: Exception) {
        "error"
    }

    /**
     * Arbol de la boveda en una linea: cada grupo con los titulos de sus entradas.
     * Sirve para saber en que grupo quedo lo que se guardo y que son las entradas
     * que se cuentan (las plantillas de KeePassDX, por ejemplo, no son del usuario).
     */
    fun describirArbol(database: ContextualDatabase): String {
        fun recorrer(grupo: Group?, fondo: StringBuilder) {
            if (grupo == null) {
                fondo.append("(sin raiz)")
                return
            }
            val titulos = try {
                grupo.getChildEntries().joinToString(",") { it.title.ifEmpty { "(sin titulo)" } }
            } catch (e: Exception) {
                "error"
            }
            fondo.append("grupo[").append(grupo.title.ifEmpty { "(sin nombre)" }).append("]=(")
                .append(titulos).append(") ")
            try {
                grupo.getChildGroups().forEach { hijo -> recorrer(hijo, fondo) }
            } catch (e: Exception) {
                fondo.append("errorEnGrupos ")
            }
        }
        val fondo = StringBuilder()
        try {
            recorrer(database.rootGroup, fondo)
        } catch (e: Exception) {
            fondo.append("error")
        }
        return fondo.toString()
    }

    /** Entradas que hay de verdad en la boveda abierta, contando grupos hijos. */
    fun contarEntradas(database: ContextualDatabase): Int {
        fun contar(grupo: Group?): Int {
            if (grupo == null) return 0
            var total = grupo.getChildEntries().size
            grupo.getChildGroups().forEach { hijo -> total += contar(hijo) }
            return total
        }
        return try {
            contar(database.rootGroup)
        } catch (e: Exception) {
            -1
        }
    }
}
