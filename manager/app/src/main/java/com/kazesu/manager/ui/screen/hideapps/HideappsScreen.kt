package com.kazesu.manager.ui.screen.hideapps

import android.annotation.SuppressLint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kazesu.manager.R
import com.kazesu.manager.ui.LocalUiMode
import com.kazesu.manager.ui.UiMode
import com.kazesu.manager.ui.component.dialog.ConfirmResult
import com.kazesu.manager.ui.component.dialog.rememberConfirmDialog
import com.kazesu.manager.ui.navigation3.LocalNavigator
import com.kazesu.manager.ui.viewmodel.HideappsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun HideappsScreen(
    viewModel: HideappsViewModel = viewModel(),
) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val confirmDialog = rememberConfirmDialog()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val operationFailedText = stringResource(R.string.operation_failed)
    val clearedText = stringResource(R.string.hideapps_cleared)
    val confirmClearTitle = stringResource(R.string.hideapps_clear_all)
    val confirmClearMessage = stringResource(R.string.hideapps_clear_all_confirm)
    val exportSuccessText = stringResource(R.string.hideapps_export_success)
    val exportFailedText = stringResource(R.string.hideapps_export_failed)
    val importFailedText = stringResource(R.string.hideapps_import_failed)

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val payload = viewModel.exportBackupText()
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open output stream")
            }.isSuccess
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    if (ok) exportSuccessText else exportFailedText,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (content.isNullOrBlank()) {
                    Toast.makeText(context, importFailedText, Toast.LENGTH_SHORT).show()
                } else {
                    viewModel.importBackupText(content) { count ->
                        val msg = if (count != null) {
                            context.getString(R.string.hideapps_import_success, count)
                        } else {
                            importFailedText
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refresh(forceRescanApps = false)
    }

    val actions = HideappsActions(
        onBack = { navigator.pop() },
        onRefresh = { viewModel.refresh(forceRescanApps = true) },
        onToggleEnabled = { enabled ->
            viewModel.setEnabled(enabled) { ok ->
                if (!ok) Toast.makeText(context, operationFailedText, Toast.LENGTH_SHORT).show()
            }
        },
        onToggleAutoForceStop = viewModel::setAutoForceStop,
        onToggleAutoHideOnInstall = viewModel::setAutoHideOnInstall,
        onToggleFlag = { flagBit, enabled ->
            viewModel.toggleFlag(flagBit, enabled) { ok ->
                if (!ok) Toast.makeText(context, operationFailedText, Toast.LENGTH_SHORT).show()
            }
        },
        onToggleAdvancedLayers = viewModel::toggleAdvancedLayers,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onFilterChange = viewModel::updateFilter,
        onToggleApp = { item, hide ->
            viewModel.requestToggleApp(item, hide) { ok ->
                if (!ok) Toast.makeText(context, operationFailedText, Toast.LENGTH_SHORT).show()
            }
        },
        onConfirmRootRevokeAndHide = {
            viewModel.confirmRootRevokeAndHide { ok ->
                if (!ok) Toast.makeText(context, operationFailedText, Toast.LENGTH_SHORT).show()
            }
        },
        onDismissRootRevokeDialog = viewModel::dismissRootRevokeDialog,
        onClearAll = {
            scope.launch {
                if (confirmDialog.awaitConfirm(
                        title = confirmClearTitle,
                        content = confirmClearMessage,
                    ) == ConfirmResult.Confirmed
                ) {
                    viewModel.clearAll { ok ->
                        Toast.makeText(
                            context,
                            if (ok) clearedText else operationFailedText,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        },
        onForceStopAllHidden = {
            viewModel.forceStopAllHidden { count ->
                Toast.makeText(
                    context,
                    context.getString(R.string.hideapps_force_stop_done, count),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        onExportBackup = { exportLauncher.launch("hideapps-su-backup-v2.json") },
        onImportBackup = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
        onInspectApp = viewModel::inspectApp,
        onDismissInspectSheet = viewModel::dismissInspectSheet,
        onUpdateAppPolicy = viewModel::updateAppPolicy,
        onRunLiveAudit = viewModel::runLiveAudit,
        onForceStopSingleApp = { item ->
            viewModel.forceStopSingleApp(item) {
                Toast.makeText(
                    context,
                    context.getString(R.string.hideapps_force_stop_done, 1),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        onOpenSmartSuggestions = viewModel::openSmartSuggestions,
        onDismissSmartSuggestions = viewModel::dismissSmartSuggestions,
        onHideAllSmartSuggestions = {
            viewModel.hideAllSmartSuggestions { count ->
                Toast.makeText(
                    context,
                    context.getString(R.string.hideapps_smart_done, count),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        onOpenPathsAndCloakSheet = viewModel::openPathsAndCloakSheet,
        onDismissPathsAndCloakSheet = viewModel::dismissPathsAndCloakSheet,
        onAddCustomPath = { path ->
            viewModel.addCustomPath(path) { ok ->
                if (!ok) Toast.makeText(context, operationFailedText, Toast.LENGTH_SHORT).show()
            }
        },
        onRemoveCustomPath = viewModel::removeCustomPath,
        onApplyCustomPathPreset = viewModel::applyCustomPathPreset,
        onToggleCloakPackage = viewModel::toggleCloakPackage,
        onToggleSelectApp = viewModel::toggleSelectApp,
        onClearSelection = viewModel::clearSelection,
        onBatchHideSelected = { profile -> viewModel.batchSetHidden(true, profile) },
        onBatchUnhideSelected = { viewModel.batchSetHidden(false) },
        onBatchForceStopSelected = {
            viewModel.batchForceStopSelected { count ->
                Toast.makeText(
                    context,
                    context.getString(R.string.hideapps_force_stop_done, count),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> HideappsMiuix(state = state, actions = actions)
        UiMode.Material -> HideappsMaterial(state = state, actions = actions)
    }
}
