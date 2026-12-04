package com.kazesu.manager.ui.screen.susfs

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.kazesu.manager.R
import com.kazesu.manager.ui.screen.susfs.component.*
import com.kazesu.manager.ui.screen.susfs.content.*
import com.kazesu.manager.ui.screen.susfs.util.SuSFSManager
import com.kazesu.manager.ui.screen.susfs.viewmodel.SuSFSViewModel

@RequiresApi(Build.VERSION_CODES.Q)
@Composable
internal fun SuSFSDialogs(uiState: SuSFSUiState, viewModel: SuSFSViewModel) {
    val context = LocalContext.current
    PriorityUidFilterDialog(
        showDialog = uiState.showPriorityAppsDialog && uiState.selectedTab == SuSFSTab.PRIORITY_UID_FILTER,
        onDismiss = { viewModel.showPriorityAppsDialog(false) },
        onConfirm = { viewModel.applyPriorityUidFilter(context, it.toSet()) },
        isLoading = uiState.isLoading,
        apps = uiState.priorityApps,
        isLoadingApps = uiState.isLoadingPriorityApps,
        selectedPackages = uiState.priorityUidFilter,
    )
    PriorityUidFilterDialog(
        showDialog = uiState.showSusPathUidFilterDialog && uiState.selectedTab == SuSFSTab.SUS_PATH_UID_FILTER,
        onDismiss = { viewModel.showSusPathUidFilterDialog(false) },
        onConfirm = { viewModel.applySusPathUidFilter(context, it.toSet()) },
        isLoading = uiState.isLoading,
        apps = uiState.susPathUidFilterApps,
        isLoadingApps = uiState.isLoadingSusPathUidFilterApps,
        selectedPackages = uiState.susPathUidFilter,
        titleRes = R.string.susfs_sus_path_uid_filter,
    )
    SlotInfoDialog(
        showDialog = uiState.showSlotInfoDialog,
        onDismiss = { viewModel.showSlotInfoDialog(false) },
        slotInfoList = uiState.slotInfoList,
        currentActiveSlot = uiState.currentActiveSlot,
        isLoadingSlotInfo = uiState.isLoadingSlotInfo,
        error = uiState.slotInfoError,
        onRefresh = { viewModel.loadSlotInfo(context) },
        onUseUname = { uname ->
            viewModel.updateUname(uname)
        },
        onUseBuildTime = { buildTime ->
            viewModel.updateBuildTime(buildTime)
        }
    )

    AddPathDialog(
        showDialog = uiState.showAddPathDialog,
        onDismiss = { viewModel.closeAddPathDialog() },
        onConfirm = { path ->
            viewModel.saveSusPath(context, uiState.editingPath, path)
        },
        isLoading = uiState.isLoading,
        titleRes = if (uiState.editingPath != null) R.string.susfs_edit_sus_path else R.string.susfs_add_sus_path,
        labelRes = R.string.susfs_path_label,
        initialValue = uiState.editingPath ?: ""
    )

    AddPathDialog(
        showDialog = uiState.showAddLoopPathDialog,
        onDismiss = { viewModel.closeAddLoopPathDialog() },
        onConfirm = { path ->
            viewModel.saveSusLoopPath(context, uiState.editingLoopPath, path)
        },
        isLoading = uiState.isLoading,
        titleRes = if (uiState.editingLoopPath != null) R.string.susfs_edit_sus_loop_path else R.string.susfs_add_sus_loop_path,
        labelRes = R.string.susfs_loop_path_label,
        initialValue = uiState.editingLoopPath ?: ""
    )

    AddPathDialog(
        showDialog = uiState.showAddSusMapDialog,
        onDismiss = { viewModel.closeAddSusMapDialog() },
        onConfirm = { path ->
            viewModel.saveSusMap(context, uiState.editingSusMap, path)
        },
        isLoading = uiState.isLoading,
        titleRes = if (uiState.editingSusMap != null) R.string.susfs_edit_sus_map else R.string.susfs_add_sus_map,
        labelRes = R.string.susfs_sus_map_label,
        initialValue = uiState.editingSusMap ?: ""
    )

    AddAppPathDialog(
        showDialog = uiState.showAddAppPathDialog,
        onDismiss = { viewModel.closeAddAppPathDialog() },
        onConfirm = { packageNames ->
            viewModel.addAppPaths(context, packageNames.toList())
        },
        isLoading = uiState.isLoading,
        apps = uiState.installedApps,
        isLoadingApps = uiState.isLoadingApps,
        onLoadApps = { viewModel.loadInstalledApps() },
        existingSusPaths = uiState.susPaths
    )

    AddKstatStaticallyDialog(
        showDialog = uiState.showAddKstatStaticallyDialog,
        onDismiss = { viewModel.closeAddKstatStaticallyDialog() },
        onConfirm = { path, ino, dev, nlink, size, atime, atimeNsec, mtime, mtimeNsec, ctime, ctimeNsec, blocks, blksize ->
            viewModel.saveKstatStatically(
                context, uiState.editingKstatConfig, path, ino, dev, nlink, size,
                atime, atimeNsec, mtime, mtimeNsec, ctime, ctimeNsec, blocks, blksize
            )
        },
        isLoading = uiState.isLoading,
        initialConfig = uiState.editingKstatConfig ?: ""
    )

    AddPathDialog(
        showDialog = uiState.showAddKstatDialog,
        onDismiss = { viewModel.closeAddKstatDialog() },
        onConfirm = { path ->
            viewModel.saveKstatPath(context, uiState.editingKstatPath, path)
        },
        isLoading = uiState.isLoading,
        titleRes = if (uiState.editingKstatPath != null) R.string.edit_kstat_path_title else R.string.add_kstat_path_title,
        labelRes = R.string.file_or_directory_path_label,
        initialValue = uiState.editingKstatPath ?: ""
    )

    ConfirmDialog(
        showDialog = uiState.showConfirmReset,
        onDismiss = { viewModel.toggleConfirmReset(false) },
        onConfirm = { viewModel.resetAll(context) },
        titleRes = R.string.susfs_reset_confirm_title,
        messageRes = R.string.susfs_reset_confirm_title,
        isLoading = uiState.isLoading
    )

    ConfirmDialog(
        showDialog = uiState.showResetPathsDialog,
        onDismiss = { viewModel.toggleResetPathsDialog(false) },
        onConfirm = {
            viewModel.runRebootRequiredUpdate(
                context = context,
                name = context.getString(R.string.susfs_reset_paths_title),
                action = {
                    SuSFSManager.saveSusPaths(emptySet())
                    if (SuSFSManager.isAutoStartEnabled()) SuSFSManager.configureAutoStart(context, true)
                    true
                },
                onComplete = { viewModel.toggleResetPathsDialog(false) },
            )
        },
        titleRes = R.string.susfs_reset_paths_title,
        messageRes = R.string.susfs_reset_paths_message,
        isLoading = uiState.isLoading
    )

    ConfirmDialog(
        showDialog = uiState.showResetLoopPathsDialog,
        onDismiss = { viewModel.toggleResetLoopPathsDialog(false) },
        onConfirm = {
            viewModel.runRebootRequiredUpdate(
                context = context,
                name = context.getString(R.string.susfs_reset_loop_paths_title),
                action = {
                    SuSFSManager.saveSusLoopPaths(emptySet())
                    if (SuSFSManager.isAutoStartEnabled()) SuSFSManager.configureAutoStart(context, true)
                    true
                },
                onComplete = { viewModel.toggleResetLoopPathsDialog(false) },
            )
        },
        titleRes = R.string.susfs_reset_loop_paths_title,
        messageRes = R.string.susfs_reset_loop_paths_message,
        isLoading = uiState.isLoading
    )

    ConfirmDialog(
        showDialog = uiState.showResetSusMapsDialog,
        onDismiss = { viewModel.toggleResetSusMapsDialog(false) },
        onConfirm = {
            viewModel.runRebootRequiredUpdate(
                context = context,
                name = context.getString(R.string.susfs_reset_sus_maps_title),
                action = {
                    SuSFSManager.saveSusMaps(emptySet())
                    if (SuSFSManager.isAutoStartEnabled()) SuSFSManager.configureAutoStart(context, true)
                    true
                },
                onComplete = { viewModel.toggleResetSusMapsDialog(false) },
            )
        },
        titleRes = R.string.susfs_reset_sus_maps_title,
        messageRes = R.string.susfs_reset_sus_maps_message,
        isLoading = uiState.isLoading
    )

    ConfirmDialog(
        showDialog = uiState.showResetKstatDialog,
        onDismiss = { viewModel.toggleResetKstatDialog(false) },
        onConfirm = {
            viewModel.runRebootRequiredUpdate(
                context = context,
                name = context.getString(R.string.reset_kstat_config_title),
                action = {
                    SuSFSManager.saveKstatConfigs(emptySet())
                    SuSFSManager.saveAddKstatPaths(emptySet())
                    if (SuSFSManager.isAutoStartEnabled()) SuSFSManager.configureAutoStart(context, true)
                    true
                },
                onComplete = { viewModel.toggleResetKstatDialog(false) },
            )
        },
        titleRes = R.string.reset_kstat_config_title,
        messageRes = R.string.reset_kstat_config_message,
        isLoading = uiState.isLoading
    )

}

@Composable
internal fun SuSFSTabContent(uiState: SuSFSUiState, viewModel: SuSFSViewModel) {
    val context = LocalContext.current
    com.kazesu.manager.ui.component.ConfigResults(uiState.operationResults)
    when (uiState.selectedTab) {
        SuSFSTab.BASIC_SETTINGS -> {
            RuntimeInfoContent(uiState.runtimeInfo)
            BasicSettingsContent(
                unameValue = uiState.unameValue,
                onUnameValueChange = { viewModel.updateUname(it) },
                buildTimeValue = uiState.buildTimeValue,
                onBuildTimeValueChange = { viewModel.updateBuildTime(it) },
                executeInPostFsData = uiState.executeInPostFsData,
                onExecuteInPostFsDataChange = { viewModel.setExecuteInPostFsData(it) },
                isLoading = uiState.isLoading,
                onShowSlotInfo = {
                    viewModel.showSlotInfoDialog(true)
                    viewModel.loadSlotInfo(context)
                },
                cmdlineOrBootconfigPath = uiState.cmdlineOrBootconfigPath,
                onCmdlineOrBootconfigApply = { uri -> viewModel.applyCmdlineOrBootconfig(context, uri) },
                onReset = { viewModel.toggleConfirmReset(true) },
                onApply = { viewModel.applyBasicSettings(context) },
                onConfigReload = { viewModel.reloadConfig() }
            )
        }
        SuSFSTab.FEATURE_TOGGLES -> {
            FeatureTogglesContent(
                enableLog = uiState.enableLog,
                onEnableLogChange = { viewModel.setEnableLog(context, it) },
                autoStartEnabled = uiState.autoStartEnabled,
                canEnableAutoStart = uiState.canEnableAutoStart,
                isLoading = uiState.isLoading,
                onAutoStartToggle = { viewModel.configureAutoStart(context, it) },
                enableHideBl = uiState.enableHideBl,
                onEnableHideBlChange = { viewModel.setEnableHideBl(context, it) },
                enableCleanupResidue = uiState.enableCleanupResidue,
                onEnableCleanupResidueChange = { viewModel.setEnableCleanupResidue(context, it) },
                enableAvcLogSpoofing = uiState.enableAvcLogSpoofing,
                onEnableAvcLogSpoofingChange = { viewModel.setEnableAvcLogSpoofing(context, it) },
                hideSusMountsForAllProcs = uiState.hideSusMountsForAllProcs,
                onHideSusMountsForAllProcsChange = { viewModel.setHideSusMountsForAllProcs(context, it) },
                runtimeVerificationSupported = uiState.runtimeInfo?.runtimeVerificationSupported == true,
            )
        }
        SuSFSTab.SUS_PATHS -> {
            SusPathsContent(
                susPaths = uiState.susPaths,
                isLoading = uiState.isLoading,
                onAddPath = { viewModel.openAddPathDialog() },
                onAddAppPath = {
                    viewModel.openAddAppPathDialog()
                    viewModel.loadInstalledApps()
                },
                onRemovePath = { path ->
                    viewModel.runRebootRequiredUpdate(
                        context = context,
                        name = path,
                        action = { SuSFSManager.removeSusPath(path) },
                    )
                },
                onEditPath = { viewModel.openAddPathDialog(it) },
                onReset = { viewModel.toggleResetPathsDialog(true) }
            )
        }
        SuSFSTab.SUS_PATH_UID_FILTER -> {
            com.kazesu.manager.ui.component.ConfigResults(uiState.susPathUidFilterResults)
            SusPathUidFilterContent(
                packages = uiState.susPathUidFilter,
                isLoading = uiState.isLoading,
                onSelectApps = { viewModel.showSusPathUidFilterDialog(true) },
                onApply = { viewModel.applySusPathUidFilter(context, uiState.susPathUidFilter) },
                onClear = { viewModel.applySusPathUidFilter(context, emptySet()) },
            )
        }
        SuSFSTab.SUS_LOOP_PATHS -> {
            SusLoopPathsContent(
                susLoopPaths = uiState.susLoopPaths,
                isLoading = uiState.isLoading,
                onAddLoopPath = { viewModel.openAddLoopPathDialog() },
                onRemoveLoopPath = { path ->
                    viewModel.runRebootRequiredUpdate(
                        context = context,
                        name = path,
                        action = { SuSFSManager.removeSusLoopPath(path) },
                    )
                },
                onEditLoopPath = { viewModel.openAddLoopPathDialog(it) },
                onReset = { viewModel.toggleResetLoopPathsDialog(true) }
            )
        }
        SuSFSTab.SUS_MAPS -> {
            SusMapsContent(
                susMaps = uiState.susMaps,
                isLoading = uiState.isLoading,
                onAddSusMap = { viewModel.openAddSusMapDialog() },
                onRemoveSusMap = { map ->
                    viewModel.runRebootRequiredUpdate(
                        context = context,
                        name = map,
                        action = { SuSFSManager.removeSusMap(map) },
                    )
                },
                onEditSusMap = { viewModel.openAddSusMapDialog(it) },
                onReset = { viewModel.toggleResetSusMapsDialog(true) }
            )
        }
        SuSFSTab.KSTAT_CONFIG -> {
            KstatConfigContent(
                kstatConfigs = uiState.kstatConfigs,
                addKstatPaths = uiState.addKstatPaths,
                isLoading = uiState.isLoading,
                onAddKstatStatically = { viewModel.openAddKstatStaticallyDialog() },
                onAddKstat = { viewModel.openAddKstatDialog() },
                onRemoveKstatConfig = { config ->
                    viewModel.runRebootRequiredUpdate(
                        context = context,
                        name = config.substringBefore('|'),
                        action = { SuSFSManager.removeKstatConfig(config) },
                    )
                },
                onEditKstatConfig = { viewModel.openAddKstatStaticallyDialog(it) },
                onRemoveAddKstat = { path ->
                    viewModel.runRebootRequiredUpdate(
                        context = context,
                        name = path,
                        action = { SuSFSManager.removeAddKstat(path) },
                    )
                },
                onEditAddKstat = { viewModel.openAddKstatDialog(it) },
                onUpdateKstat = { path -> viewModel.updateKstatPath(context, path, fullClone = false) },
                onUpdateKstatFullClone = { path -> viewModel.updateKstatPath(context, path, fullClone = true) }
            )
        }
        SuSFSTab.PRIORITY_UID_FILTER -> {
            com.kazesu.manager.ui.component.ConfigResults(uiState.priorityUidFilterResults)
            PriorityUidFilterContent(
                packages = uiState.priorityUidFilter,
                isLoading = uiState.isLoading,
                onSelectApps = { viewModel.showPriorityAppsDialog(true) },
                onApply = { viewModel.applyPriorityUidFilter(context, uiState.priorityUidFilter) },
                onClear = { viewModel.applyPriorityUidFilter(context, emptySet()) },
            )
        }
        SuSFSTab.ENABLED_FEATURES -> {
            EnabledFeaturesContent(
                enabledFeatures = uiState.enabledFeatures,
                isLoading = uiState.isLoadingFeatures,
                onRefresh = { viewModel.loadEnabledFeatures(context) }
            )
        }
    }
}
