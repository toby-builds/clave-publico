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
package com.kunzisoft.keepass.database.action

import android.content.Context
import android.net.Uri
import android.util.Log
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.database.MainCredential
import com.kunzisoft.keepass.database.element.MasterCredential
import com.kunzisoft.keepass.database.exception.DatabaseException
import com.kunzisoft.keepass.hardware.HardwareKey
import com.kunzisoft.keepass.tasks.ActionRunnable
import com.kunzisoft.keepass.tasks.ProgressTaskUpdater
import com.kunzisoft.keepass.utils.AppUtil.getLimits
import com.kunzisoft.keepass.utils.clear
import com.kunzisoft.keepass.utils.getUriOutputStream
import java.io.File

open class SaveDatabaseRunnable(
    protected var context: Context,
    protected var database: ContextualDatabase,
    private var save: Boolean,
    private var mainCredential: MainCredential?, // If null, uses composite Key
    protected var challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    private var databaseCopyUri: Uri? = null,
    private var dataModified: Boolean = !save,
    protected var progressTaskUpdater: ProgressTaskUpdater? = null
) : ActionRunnable() {

    private var mMasterCredential: MasterCredential? = null
    var afterSaveDatabase: ((Result) -> Unit)? = null

    private var cachedHardwareResponse: ByteArray? = null
    protected val cachingRetriever: (HardwareKey, ByteArray?) -> ByteArray = { hardwareKey, seed ->
        cachedHardwareResponse ?: challengeResponseRetriever(hardwareKey, seed).also {
            cachedHardwareResponse = it
        }
    }

    override fun onStartRun() {}

    override fun onActionRun() {
        database.checkVersion()
        // Save database in all cases if it's a copy
        if ((databaseCopyUri != null || save) && result.isSuccess) {
            try {
                val contentResolver = context.contentResolver
                mMasterCredential = mainCredential?.toMasterCredential(contentResolver)
                val destino = databaseCopyUri ?: database.fileUri
                val rutaLocal = if (databaseCopyUri == null) {
                    database.fileUri?.takeIf { it.scheme == "file" }?.path
                } else null
                if (!rutaLocal.isNullOrEmpty()) {
                    // Los guardados del servicio y los de ClaveGuardado comparten
                    // mutex y reemplazo atómico para no cruzarse sobre el mismo archivo.
                    ClaveGuardado.conEscrituraBloqueada {
                        ClaveGuardado.serializarAbrirYReemplazar(
                            context = context,
                            database = database,
                            archivo = File(rutaLocal!!),
                            masterCredential = mMasterCredential,
                            challengeResponseRetriever = cachingRetriever
                        )
                    }
                } else {
                    // A otras URI se les conserva el flujo estándar del proveedor.
                    database.saveData(
                        cacheFile = File.createTempFile("db_", ".tmp", context.cacheDir),
                        databaseOutputStream = {
                            contentResolver.getUriOutputStream(destino)
                        },
                        masterCredential = mMasterCredential,
                        challengeResponseRetriever = cachingRetriever,
                        limits = context.getLimits()
                    )
                }
                // Indicate data was saved only if it's not a new location
                if (databaseCopyUri == null) {
                    database.indicateUpToDateData()
                }
                // TRAZA DE DIAGNOSTICO (0.5.25): este es el guardado del servicio.
                val uriFinal = databaseCopyUri ?: database.fileUri
                val tamano = uriFinal?.path?.let { File(it).length() } ?: -1L
                Log.i("ClaveGuardado", "SaveDatabaseRunnable: save=$save uri=$uriFinal " +
                    "entradasEnRaiz=${database.rootGroup?.getChildEntries()?.size ?: -1} bytes=$tamano")
            } catch (e: DatabaseException) {
                setError(e)
            }
        } else if (dataModified) {
            database.indicateNotSavedData()
        }
    }

    override fun onFinishRun() {
        // Need to call super.onFinishRun() in child class
        mMasterCredential?.clear()
        cachedHardwareResponse?.clear()
        afterSaveDatabase?.invoke(result)
    }
}
