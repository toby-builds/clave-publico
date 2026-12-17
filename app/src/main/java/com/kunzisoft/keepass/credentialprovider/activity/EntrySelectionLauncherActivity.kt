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
package com.kunzisoft.keepass.credentialprovider.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.kunzisoft.keepass.activities.FileDatabaseSelectActivity
import com.kunzisoft.keepass.activities.GroupActivity
import com.kunzisoft.keepass.activities.legacy.DatabaseModeActivity
import com.kunzisoft.keepass.credentialprovider.EntrySelectionHelper.addSearchInfo
import com.kunzisoft.keepass.credentialprovider.EntrySelectionHelper.setActivityResult
import com.kunzisoft.keepass.credentialprovider.TypeMode
import com.kunzisoft.keepass.credentialprovider.magikeyboard.MagikeyboardService
import com.kunzisoft.keepass.credentialprovider.viewmodel.CredentialLauncherViewModel
import com.kunzisoft.keepass.credentialprovider.viewmodel.EntrySelectionViewModel
import com.kunzisoft.keepass.database.ContextualDatabase
import com.kunzisoft.keepass.model.SearchInfo
import com.kunzisoft.keepass.view.showAppPrivilegedDialog
import com.kunzisoft.keepass.view.toastError
import kotlinx.coroutines.launch

/**
 * Activity to search or select entry in database,
 * Commonly used with Magikeyboard
 */
class EntrySelectionLauncherActivity : DatabaseModeActivity() {

    private val entrySelectionViewModel: EntrySelectionViewModel by viewModels()

    private var mEntrySelectionActivityResultLauncher: ActivityResultLauncher<Intent>? =
        this.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            entrySelectionViewModel.manageSelectionResult(it)
        }

    override fun applyCustomStyle(): Boolean = false

    override fun finishActivityIfReloadRequested(): Boolean = false

    override fun manageDatabaseInfo(): Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        entrySelectionViewModel.initialize()
        atenderConLaBovedaDeClave()
        lifecycleScope.launch {
            // Initialize the parameters
            entrySelectionViewModel.uiState.collect { uiState ->
                when (uiState) {
                    is EntrySelectionViewModel.UIState.Loading -> {}
                    is EntrySelectionViewModel.UIState.PopulateKeyboard -> {
                        MagikeyboardService.addEntries(
                            context = this@EntrySelectionLauncherActivity,
                            entryList = uiState.entryInfoList,
                            autoSwitchKeyboard = true,
                            from = TypeMode.MAGIKEYBOARD
                        )
                    }
                    is EntrySelectionViewModel.UIState.LaunchFileDatabaseSelectForSearch -> {
                        FileDatabaseSelectActivity.launchForSearch(
                            context = this@EntrySelectionLauncherActivity,
                            searchInfo = uiState.searchInfo
                        )
                        finish()
                    }
                    is EntrySelectionViewModel.UIState.LaunchGroupActivityForSearch -> {
                        GroupActivity.launchForSearch(
                            context = this@EntrySelectionLauncherActivity,
                            database = uiState.database,
                            searchInfo = uiState.searchInfo
                        )
                        finish()
                    }
                    is EntrySelectionViewModel.UIState.ShowAppPrivilegedDialog -> {
                        showAppPrivilegedDialog(
                            temptingApp = uiState.temptingApp,
                            onAccept = {
                                entrySelectionViewModel.addCustomPrivilegedApp(
                                    intent = intent,
                                    specialMode = mSpecialMode,
                                    database = mDatabase,
                                    temptingApp = uiState.temptingApp
                                )
                            },
                            onCancel = {
                                entrySelectionViewModel.cancelResult()
                            }
                        )
                    }
                }
            }
        }
        lifecycleScope.launch {
            // Retrieve the UI
            entrySelectionViewModel.credentialUiState.collect { uiState ->
                when (uiState) {
                    is CredentialLauncherViewModel.CredentialState.Loading -> {}
                    is CredentialLauncherViewModel.CredentialState.LaunchGroupActivityForSelection -> {
                        GroupActivity.launchForSelection(
                            context = this@EntrySelectionLauncherActivity,
                            database = uiState.database,
                            searchInfo = uiState.searchInfo,
                            typeMode = uiState.typeMode,
                            activityResultLauncher = mEntrySelectionActivityResultLauncher
                        )
                    }
                    is CredentialLauncherViewModel.CredentialState.LaunchGroupActivityForRegistration -> {
                        GroupActivity.launchForRegistration(
                            context = this@EntrySelectionLauncherActivity,
                            database = uiState.database,
                            registerInfo = uiState.registerInfo,
                            typeMode = uiState.typeMode,
                            activityResultLauncher = null // Null to not get any callback
                        )
                        finish()
                    }
                    is CredentialLauncherViewModel.CredentialState.LaunchFileDatabaseSelectActivityForSelection -> {
                        FileDatabaseSelectActivity.launchForSelection(
                            context = this@EntrySelectionLauncherActivity,
                            searchInfo = uiState.searchInfo,
                            typeMode = uiState.typeMode,
                            activityResultLauncher = mEntrySelectionActivityResultLauncher
                        )
                    }
                    is CredentialLauncherViewModel.CredentialState.LaunchFileDatabaseSelectActivityForRegistration -> {
                        FileDatabaseSelectActivity.launchForRegistration(
                            context = this@EntrySelectionLauncherActivity,
                            registerInfo = uiState.registerInfo,
                            typeMode = uiState.typeMode,
                            activityResultLauncher = null // Null to not get any callback
                        )
                        finish()
                    }
                    is CredentialLauncherViewModel.CredentialState.SetActivityResult -> {
                        setActivityResult(
                            lockDatabase = uiState.lockDatabase,
                            resultCode = uiState.resultCode,
                            data = uiState.data
                        )
                    }
                    is CredentialLauncherViewModel.CredentialState.ShowError -> {
                        toastError(uiState.error)
                        entrySelectionViewModel.cancelResult()
                    }
                }
            }
        }
    }

    /** Para no lanzar la acción dos veces si ya se lanzó al ver la bóveda abierta. */
    private var yaLanzado = false

    override fun onUnknownDatabaseRetrieved(database: ContextualDatabase?) {
        super.onUnknownDatabaseRetrieved(database)
        if (yaLanzado) return
        yaLanzado = true
        entrySelectionViewModel.launchActionIfNeeded(intent, mSpecialMode, database)
    }

    /**
     * Con la bóveda ya abierta en la app no se pide nada: se sigue con la acción.
     * Cerrada, se abre con la pantalla de Clave (huella primero) y se vuelve aquí.
     */
    private fun atenderConLaBovedaDeClave() {
        val abierta = com.kunzisoft.keepass.database.ContextualDatabase.getInstance()
        if (abierta != null && abierta.loaded) {
            yaLanzado = true
            entrySelectionViewModel.launchActionIfNeeded(intent, mSpecialMode, abierta)
            return
        }
        if (!com.kunzisoft.keepass.activities.ClaveBiometric.hasSavedSecret(this)) return
        ClaveVolverA.guardar(intent)
        startActivity(
            com.kunzisoft.keepass.activities.ClaveUnlockActivity.intent(this, create = false)
                .putExtra(
                    com.kunzisoft.keepass.activities.ClaveUnlockActivity.EXTRA_VOLVER_AL_PASSKEY,
                    true
                )
        )
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    companion object {

        fun launch(
            context: Context,
            searchInfo: SearchInfo? = null
        ) {
            context.startActivity(Intent(
                context,
                EntrySelectionLauncherActivity::class.java
            ).apply {
                addSearchInfo(searchInfo)
                // New task needed because don't launch from an Activity context
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
        }
    }
}
