/*
 * Copyright 2021 Jeremy Jamet / Kunzisoft.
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
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.app.ClaveGuardado
import com.kunzisoft.keepass.database.MainCredential
import com.kunzisoft.keepass.database.element.MasterCredential
import com.kunzisoft.keepass.database.exception.UnknownDatabaseLocationException
import com.kunzisoft.keepass.hardware.HardwareKey
import com.kunzisoft.keepass.tasks.ProgressTaskUpdater
import com.kunzisoft.keepass.utils.AppUtil.getLimits
import com.kunzisoft.keepass.utils.getUriInputStream

class MergeDatabaseRunnable(
    context: Context,
    private val mDatabaseToMergeUri: Uri?,
    private val mDatabaseToMergeMainCredential: MainCredential?,
    private val mDatabaseToMergeChallengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    private val mergeOperationId: String? = null,
    database: ContextualDatabase,
    save: Boolean,
    challengeResponseRetriever: (HardwareKey, ByteArray?) -> ByteArray,
    progressTaskUpdater: ProgressTaskUpdater?
) : SaveDatabaseRunnable(
    context,
    database,
    save,
    mainCredential = null,
    challengeResponseRetriever,
    progressTaskUpdater = progressTaskUpdater
) {

    private var mergeMasterCredential: MasterCredential? = null

    override fun onActionRun() = ClaveGuardado.conEscrituraBloqueada {
        try {
            val contentResolver = context.contentResolver
            val mergeStream = contentResolver.getUriInputStream(
                mDatabaseToMergeUri ?: database.fileUri
            ) ?: throw UnknownDatabaseLocationException()
            mergeMasterCredential = mDatabaseToMergeMainCredential?.toMasterCredential(contentResolver)
            database.apply {
                mergeData(
                    databaseToMergeStream = mergeStream,
                    databaseToMergeMasterCredential = mergeMasterCredential,
                    databaseToMergeChallengeResponseRetriever = mDatabaseToMergeChallengeResponseRetriever,
                    limits = context.getLimits(),
                    progressTaskUpdater = progressTaskUpdater
                )
                wasReloaded = true
            }
        } catch (e: Exception) {
            setError(e)
        }
        // Save the database
        super.onActionRun()
    }

    override fun onFinishRun() {
        mergeMasterCredential?.clear()
        super.onFinishRun()
        // The service's afterSave callback resets result.data, so attach this
        // correlation id after the superclass callback has finished.
        mergeOperationId?.let { operation ->
            val data = result.data ?: android.os.Bundle()
            data.putString(MERGE_OPERATION_ID_KEY, operation)
            result.data = data
        }
    }

    companion object {
        const val MERGE_OPERATION_ID_KEY = "clave_respaldo_merge_operation_id"
    }
}
