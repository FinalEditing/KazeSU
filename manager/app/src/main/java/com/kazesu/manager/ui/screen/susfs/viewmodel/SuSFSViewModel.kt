package com.kazesu.manager.ui.screen.susfs.viewmodel

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.kazesu.manager.R
import com.kazesu.manager.ui.component.ConfigResult
import com.kazesu.manager.ui.component.ConfigRuntimeStatus
import com.kazesu.manager.ui.screen.susfs.util.SuSFSPathManager
import com.kazesu.manager.ui.screen.susfs.util.SuSFSCommands
import com.kazesu.manager.ui.screen.susfs.util.SuSFSRepository
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kazesu.manager.ui.screen.susfs.SuSFSTab
import com.kazesu.manager.ui.screen.susfs.SuSFSUiState
import com.kazesu.manager.ui.screen.susfs.SuSFSRuntimeInfo
import com.kazesu.manager.ui.util.getSuSFSVersion
import com.kazesu.manager.ui.util.getSuSFSVariant
import com.kazesu.manager.ui.util.getSuSFSImplementation
import com.kazesu.manager.ui.screen.susfs.repository.SuSFSRepositoryInterface
import com.kazesu.manager.ui.screen.susfs.repository.SuSFSRepositoryImpl
import com.kazesu.manager.ui.screen.susfs.util.SuSFSManager
import com.kazesu.manager.ui.screen.susfs.util.SuSFSRuntimeState
import com.kazesu.manager.ui.screen.susfs.util.SuSFSRuntimeVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SuSFSViewModel(
    private val repo: SuSFSRepositoryInterface = SuSFSRepositoryImpl()
) : ViewModel() {

    private val _uiState = MutableStateFlow(SuSFSUiState())
    val uiState: StateFlow<SuSFSUiState> = _uiState.asStateFlow()

    fun setSelectedTab(tab: SuSFSTab) {
        _uiState.update {
            it.copy(
                selectedTab = tab,
                showPriorityAppsDialog = it.showPriorityAppsDialog && tab == SuSFSTab.PRIORITY_UID_FILTER,
                showSusPathUidFilterDialog =
                    it.showSusPathUidFilterDialog && tab == SuSFSTab.SUS_PATH_UID_FILTER,
            )
        }
    }

    private var loaded = false
    private var appContext: Context? = null

    fun loadInitial(context: Context) {
        if (loaded) return
        loaded = true
        appContext = context.applicationContext
        loadRuntimeInfo()
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
            repo.loadInitialConfig(context).onSuccess { config ->
                val canEnableAutoStart = SuSFSManager.hasConfigurationForAutoStart(context, config)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        unameValue = config.unameValue,
                        buildTimeValue = config.buildTimeValue,
                        autoStartEnabled = config.autoStartEnabled,
                        executeInPostFsData = config.executeInPostFsData,
                        susPaths = config.susPaths,
                        susLoopPaths = config.susLoopPaths,
                        susMaps = config.susMaps,
                        priorityUidFilter = config.priorityUidFilter,
                        susPathUidFilter = config.susPathUidFilter,
                        kstatConfigs = config.kstatConfigs,
                        addKstatPaths = config.addKstatPaths,
                        hideSusMountsForAllProcs = config.hideSusMountsForAllProcs,
                        enableHideBl = config.enableHideBl,
                        enableLog = config.enableLog,
                        enableCleanupResidue = config.enableCleanupResidue,
                        enableAvcLogSpoofing = config.enableAvcLogSpoofing,
                        cmdlineOrBootconfigPath = config.cmdlineOrBootconfigPath,
                        canEnableAutoStart = canEnableAutoStart
                    )
                }
            }.onFailure { e ->
                loaded = false
                _uiState.update { it.copy(error = e) }
            }
            } catch (e: CancellationException) {
                loaded = false
                throw e
            } catch (e: Exception) {
                loaded = false
                _uiState.update { it.copy(error = e) }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun loadRuntimeInfo() {
        viewModelScope.launch(Dispatchers.IO) {
            fun readValue(query: () -> String): String? {
                return try {
                    query().trim().takeIf {
                        it.isNotBlank() && !it.equals("unsupport", true) &&
                            !it.equals("unsupported", true) && !it.equals("unknown", true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            // Read independently: a missing optional query must not hide version/variant.
            val version = readValue(::getSuSFSVersion)
            val variant = readValue(::getSuSFSVariant)
            val implementation = when (readValue(::getSuSFSImplementation)?.lowercase()) {
                "lkm" -> "LKM"
                "builtin", "built-in" -> "Built-in"
                else -> null
            }
            val runtimeVerificationSupported = try {
                SuSFSCommands.getRuntimeState() != null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            _uiState.update {
                it.copy(
                    runtimeInfo = SuSFSRuntimeInfo(
                        version = version,
                        variant = variant,
                        implementation = implementation,
                        runtimeVerificationSupported = runtimeVerificationSupported,
                    )
                )
            }
        }
    }

    fun loadEnabledFeatures(context: Context) {
        if (_uiState.value.isLoadingFeatures) return
        _uiState.update { it.copy(isLoadingFeatures = true, error = null) }
        viewModelScope.launch {
            repo.getEnabledFeatures(context).onSuccess { features ->
                _uiState.update { it.copy(enabledFeatures = features, isLoadingFeatures = false) }
            }.onFailure { e ->
                _uiState.update { it.copy(isLoadingFeatures = false, error = e) }
            }
        }
    }

    private var loadingApps = false

    fun loadInstalledApps() {
        if (loadingApps || _uiState.value.installedApps.isNotEmpty()) return
        loadingApps = true
        _uiState.update { it.copy(isLoadingApps = true) }
        viewModelScope.launch {
            repo.getInstalledApps().onSuccess { apps ->
                _uiState.update { it.copy(installedApps = apps) }
            }.onFailure { e ->
                _uiState.update { it.copy(error = e) }
            }
            loadingApps = false
            _uiState.update { it.copy(isLoadingApps = false) }
        }
    }

    fun showPriorityAppsDialog(show: Boolean) {
        _uiState.update { it.copy(showPriorityAppsDialog = show) }
        if (show) loadPriorityApps()
    }

    private fun loadPriorityApps() {
        if (_uiState.value.isLoadingPriorityApps) return
        _uiState.update { it.copy(isLoadingPriorityApps = true) }
        viewModelScope.launch {
            try {
                val apps = fetchEligibleApps()
                _uiState.update { it.copy(priorityApps = apps) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e) }
            } finally {
                _uiState.update { it.copy(isLoadingPriorityApps = false) }
            }
        }
    }

    fun showSusPathUidFilterDialog(show: Boolean) {
        _uiState.update { it.copy(showSusPathUidFilterDialog = show) }
        if (show) loadSusPathUidFilterApps()
    }

    private fun loadSusPathUidFilterApps() {
        if (_uiState.value.isLoadingSusPathUidFilterApps) return
        _uiState.update { it.copy(isLoadingSusPathUidFilterApps = true) }
        viewModelScope.launch {
            try {
                val apps = fetchEligibleApps()
                _uiState.update { it.copy(susPathUidFilterApps = apps) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e) }
            } finally {
                _uiState.update { it.copy(isLoadingSusPathUidFilterApps = false) }
            }
        }
    }

    private suspend fun fetchEligibleApps(): List<com.kazesu.manager.ui.screen.susfs.util.AppInfo> =
        withContext(Dispatchers.IO) {
            com.kazesu.manager.data.repository.SuperUserRepositoryImpl().getAppList()
                .getOrThrow().first.mapNotNull { app ->
                    val info = app.packageInfo.applicationInfo ?: return@mapNotNull null
                    if (info.uid !in 10000..19999) return@mapNotNull null
                    com.kazesu.manager.ui.screen.susfs.util.AppInfo(
                        app.packageName, app.label, app.packageInfo,
                        info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
                    )
                }.distinctBy { it.packageName }.sortedBy { it.appName.lowercase() }
        }

    private suspend fun verifyAutoStartRefresh(context: Context): ConfigResult {
        val updated = SuSFSManager.configureAutoStart(context, true)
        val status = if (updated) {
            SuSFSRuntimeVerifier.verifyAutoStartModule(true, SuSFSCommands.isMagiskModuleInstalled())
        } else {
            ConfigRuntimeStatus.FAILED
        }
        return ConfigResult(context.getString(R.string.susfs_autostart_title), updated, status)
    }

    fun applyPriorityUidFilter(context: Context, packages: Set<String>) = performOperation {
        _uiState.update { it.copy(priorityUidFilterResults = emptyList()) }
        val name = context.getString(R.string.susfs_priority_uid_filter)
        try {
            val value = packages.sorted().joinToString(",")
            val result = SuSFSCommands.executeSusfsCommandWithOutput(
                "set-priority-uid-filter ${com.kazesu.manager.ui.screen.susfs.util.SuSFSConfig.shellQuote(value.ifEmpty { "," })}")
            check(result.isSuccess) { result.errorOutput.ifBlank { result.output }.ifBlank {
                context.getString(R.string.config_command_rejected)
            } }
            check(com.kazesu.manager.ui.screen.susfs.util.SuSFSConfig.set(
                com.kazesu.manager.ui.screen.susfs.util.SuSFSConfig.KEY_PRIORITY_UID_FILTER, value)) {
                "Filter applied, but failed to save the configuration"
            }
            val runtimeStatus = SuSFSRuntimeVerifier.verifyPriorityUidFilter(
                SuSFSCommands.getRuntimeState(),
                packages,
            )
            _uiState.update { it.copy(priorityUidFilterResults = listOf(
                ConfigResult(name, true, runtimeStatus)
            )) }
            if (SuSFSManager.isAutoStartEnabled()) {
                val autoStartResult = verifyAutoStartRefresh(context)
                _uiState.update { it.copy(priorityUidFilterResults = it.priorityUidFilterResults + autoStartResult) }
            }
            refreshConfig()
            _uiState.update { it.copy(showPriorityAppsDialog = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { it.copy(priorityUidFilterResults = it.priorityUidFilterResults + ConfigResult(
                name, null, ConfigRuntimeStatus.FAILED, e.localizedMessage
            )) }
        }
    }

    fun applySusPathUidFilter(context: Context, packages: Set<String>) = performOperation {
        _uiState.update { it.copy(susPathUidFilterResults = emptyList()) }
        val name = context.getString(R.string.susfs_sus_path_uid_filter)
        try {
            val value = packages.sorted().joinToString(",")
            val result = SuSFSCommands.executeSusfsCommandWithOutput(
                "set-sus-path-uid-filter ${com.kazesu.manager.ui.screen.susfs.util.SuSFSConfig.shellQuote(value.ifEmpty { "," })}")
            check(result.isSuccess) { result.errorOutput.ifBlank { result.output }.ifBlank {
                context.getString(R.string.config_command_rejected)
            } }
            SuSFSManager.saveSusPathUidFilter(packages)
            val runtimeStatus = SuSFSRuntimeVerifier.verifySusPathUidFilter(
                SuSFSCommands.getRuntimeState(),
                packages,
            )
            _uiState.update { it.copy(susPathUidFilterResults = listOf(
                ConfigResult(name, true, runtimeStatus)
            )) }
            if (SuSFSManager.isAutoStartEnabled()) {
                val autoStartResult = verifyAutoStartRefresh(context)
                _uiState.update { it.copy(susPathUidFilterResults = it.susPathUidFilterResults + autoStartResult) }
            }
            refreshConfig()
            _uiState.update { it.copy(showSusPathUidFilterDialog = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { it.copy(susPathUidFilterResults = it.susPathUidFilterResults + ConfigResult(
                name, null, ConfigRuntimeStatus.FAILED, e.localizedMessage
            )) }
        }
    }

    fun loadSlotInfo(context: Context) {
        if (_uiState.value.isLoadingSlotInfo) return
        _uiState.update { it.copy(isLoadingSlotInfo = true, slotInfoError = null) }
        viewModelScope.launch {
            repo.getSlotInfo(context = context).onSuccess { (list, current) ->
                _uiState.update {
                    it.copy(
                        slotInfoList = list,
                        currentActiveSlot = current,
                        isLoadingSlotInfo = false
                    )
                }
            }.onFailure { e ->
                _uiState.update { it.copy(isLoadingSlotInfo = false, slotInfoError = e.localizedMessage) }
            }
        }
    }

    fun updateUname(value: String) {
        _uiState.update { it.copy(unameValue = value) }
    }

    fun updateBuildTime(value: String) {
        _uiState.update { it.copy(buildTimeValue = value) }
    }

    fun setExecuteInPostFsData(value: Boolean) {
        _uiState.update { it.copy(executeInPostFsData = value) }
    }

    fun toggleConfirmReset(show: Boolean) {
        _uiState.update { it.copy(showConfirmReset = show) }
    }

    fun showSlotInfoDialog(show: Boolean) {
        _uiState.update { it.copy(showSlotInfoDialog = show) }
    }

    fun openAddPathDialog(editing: String? = null) {
        _uiState.update { it.copy(showAddPathDialog = true, editingPath = editing) }
    }

    fun closeAddPathDialog() {
        _uiState.update { it.copy(showAddPathDialog = false, editingPath = null) }
    }

    fun openAddLoopPathDialog(editing: String? = null) {
        _uiState.update { it.copy(showAddLoopPathDialog = true, editingLoopPath = editing) }
    }

    fun closeAddLoopPathDialog() {
        _uiState.update { it.copy(showAddLoopPathDialog = false, editingLoopPath = null) }
    }

    fun openAddSusMapDialog(editing: String? = null) {
        _uiState.update { it.copy(showAddSusMapDialog = true, editingSusMap = editing) }
    }

    fun closeAddSusMapDialog() {
        _uiState.update { it.copy(showAddSusMapDialog = false, editingSusMap = null) }
    }

    fun openAddAppPathDialog() {
        _uiState.update { it.copy(showAddAppPathDialog = true) }
    }

    fun closeAddAppPathDialog() {
        _uiState.update { it.copy(showAddAppPathDialog = false) }
    }

    fun openAddKstatStaticallyDialog(editing: String? = null) {
        _uiState.update {
            it.copy(
                showAddKstatStaticallyDialog = true,
                editingKstatConfig = editing
            )
        }
    }

    fun closeAddKstatStaticallyDialog() {
        _uiState.update {
            it.copy(
                showAddKstatStaticallyDialog = false,
                editingKstatConfig = null
            )
        }
    }

    fun openAddKstatDialog(editing: String? = null) {
        _uiState.update {
            it.copy(
                showAddKstatDialog = true,
                editingKstatPath = editing
            )
        }
    }

    fun closeAddKstatDialog() {
        _uiState.update {
            it.copy(
                showAddKstatDialog = false,
                editingKstatPath = null
            )
        }
    }

    fun toggleResetPathsDialog(show: Boolean) {
        _uiState.update { it.copy(showResetPathsDialog = show) }
    }

    fun toggleResetLoopPathsDialog(show: Boolean) {
        _uiState.update { it.copy(showResetLoopPathsDialog = show) }
    }

    fun toggleResetSusMapsDialog(show: Boolean) {
        _uiState.update { it.copy(showResetSusMapsDialog = show) }
    }

    fun toggleResetKstatDialog(show: Boolean) {
        _uiState.update { it.copy(showResetKstatDialog = show) }
    }

    private fun appendResult(result: ConfigResult) {
        _uiState.update { it.copy(operationResults = it.operationResults + result) }
    }

    private suspend fun reportVerified(
        context: Context,
        name: String,
        operation: suspend () -> Boolean,
        verify: suspend () -> ConfigRuntimeStatus,
    ) {
        val result = try {
            if (operation()) ConfigResult(name, true, verify())
            else ConfigResult(
                name,
                null,
                ConfigRuntimeStatus.FAILED,
                context.getString(R.string.config_command_rejected),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConfigResult(
                name,
                null,
                ConfigRuntimeStatus.FAILED,
                e.localizedMessage ?: context.getString(R.string.config_command_rejected),
            )
        }
        appendResult(result)
    }

    private fun beginResults() {
        _uiState.update { it.copy(operationResults = emptyList()) }
    }

    fun applyBasicSettings(context: Context) = performOperation {
        beginResults()
        val current = _uiState.value
        val uname = current.unameValue.trim()
        val buildTime = current.buildTimeValue.trim()
        reportVerified(
            context = context,
            name = context.getString(R.string.susfs_tab_basic_settings),
            operation = { SuSFSManager.setUname(context, uname, buildTime) },
            verify = { SuSFSRuntimeVerifier.verifyUname(SuSFSCommands.getRuntimeState(), uname, buildTime) },
        )
        val autoStart = SuSFSManager.isAutoStartEnabled()
        val postFsSaved = try {
            SuSFSManager.saveExecuteInPostFsData(current.executeInPostFsData)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appendResult(
                ConfigResult(
                    "post-fs-data",
                    false,
                    ConfigRuntimeStatus.FAILED,
                    e.localizedMessage ?: context.getString(R.string.config_command_rejected),
                )
            )
            false
        }
        if (postFsSaved) {
            if (autoStart) {
                val autoStartResult = verifyAutoStartRefresh(context)
                val scheduled = autoStartResult.runtime == ConfigRuntimeStatus.APPLIED
                appendResult(
                    ConfigResult(
                        "post-fs-data",
                        true,
                        if (scheduled) ConfigRuntimeStatus.REBOOT_REQUIRED else ConfigRuntimeStatus.FAILED,
                        if (scheduled) null else context.getString(R.string.config_command_rejected),
                    )
                )
                appendResult(autoStartResult)
            } else {
                appendResult(
                    ConfigResult(
                        "post-fs-data",
                        true,
                        ConfigRuntimeStatus.REBOOT_REQUIRED,
                        context.getString(R.string.config_autostart_required),
                    )
                )
            }
        }
        refreshConfig()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    fun addAppPaths(context: Context, packages: List<String>) = performOperation {
        beginResults()
        packages.forEach { packageName ->
            val entries = SuSFSPathManager.getAppPathEntries(context, packageName)
            if (entries.isEmpty()) {
                appendResult(
                    ConfigResult(
                        packageName,
                        null,
                        ConfigRuntimeStatus.FAILED,
                        context.getString(R.string.config_command_rejected),
                    )
                )
            } else {
                entries.forEach { entry ->
                    reportVerified(
                        context = context,
                        name = entry.path,
                        operation = {
                            val result = if (entry.isLoopPath) {
                                SuSFSPathManager.addSusLoopPathWithResult(entry.path, flagIfPresent = true)
                            } else {
                                SuSFSPathManager.addSusPathWithResult(entry.path)
                            }
                            check(result.isSuccess) {
                                result.errorOutput.ifBlank { result.output }.ifBlank {
                                    context.getString(R.string.config_command_rejected)
                                }
                            }
                            true
                        },
                        verify = {
                            SuSFSRuntimeVerifier.verifyPath(
                                supported = true,
                                active = SuSFSCommands.verifyPathState(
                                    if (entry.isLoopPath) "sus-path-loop" else "sus-path",
                                    entry.path,
                                ),
                            )
                        },
                    )
                }
            }
        }
        refreshConfig()
        closeAddAppPathDialog()
    }

    fun saveSusPath(context: Context, oldPath: String?, newPath: String) = performOperation {
        beginResults()
        reportVerified(
            context = context,
            name = newPath,
            operation = {
                if (oldPath != null) SuSFSManager.editSusPath(context, oldPath, newPath)
                else SuSFSManager.addSusPath(context, newPath)
            },
            verify = {
                SuSFSRuntimeVerifier.verifyPath(
                    supported = true,
                    active = SuSFSCommands.verifyPathState("sus-path", newPath),
                )
            },
        )
        refreshConfig()
        closeAddPathDialog()
    }

    fun saveSusLoopPath(context: Context, oldPath: String?, newPath: String) = performOperation {
        beginResults()
        reportVerified(
            context = context,
            name = newPath,
            operation = {
                if (oldPath != null) SuSFSManager.editSusLoopPath(context, oldPath, newPath)
                else SuSFSManager.addSusLoopPath(context, newPath)
            },
            verify = {
                SuSFSRuntimeVerifier.verifyPath(
                    supported = true,
                    active = SuSFSCommands.verifyPathState("sus-path-loop", newPath),
                )
            },
        )
        refreshConfig()
        closeAddLoopPathDialog()
    }

    fun saveSusMap(context: Context, oldMap: String?, newMap: String) = performOperation {
        beginResults()
        reportVerified(
            context = context,
            name = newMap,
            operation = {
                if (oldMap != null) SuSFSManager.editSusMap(context, oldMap, newMap)
                else SuSFSManager.addSusMap(context, newMap)
            },
            verify = {
                SuSFSRuntimeVerifier.verifyPath(
                    supported = true,
                    active = SuSFSCommands.verifyPathState("sus-map", newMap),
                )
            },
        )
        refreshConfig()
        closeAddSusMapDialog()
    }

    fun saveKstatStatically(
        context: Context,
        oldConfig: String?,
        path: String,
        ino: String,
        dev: String,
        nlink: String,
        size: String,
        atime: String,
        atimeNsec: String,
        mtime: String,
        mtimeNsec: String,
        ctime: String,
        ctimeNsec: String,
        blocks: String,
        blksize: String,
    ) = performOperation {
        beginResults()
        reportVerified(
            context = context,
            name = path,
            operation = {
                if (oldConfig != null) {
                    SuSFSManager.editKstatConfig(
                        context, oldConfig, path, ino, dev, nlink, size,
                        atime, atimeNsec, mtime, mtimeNsec, ctime, ctimeNsec, blocks, blksize
                    )
                } else {
                    SuSFSManager.addKstatStatically(
                        context, path, ino, dev, nlink, size,
                        atime, atimeNsec, mtime, mtimeNsec, ctime, ctimeNsec, blocks, blksize
                    )
                }
            },
            verify = {
                SuSFSRuntimeVerifier.verifyPath(
                    supported = true,
                    active = SuSFSCommands.verifyPathState("sus-kstat", path),
                )
            },
        )
        refreshConfig()
        closeAddKstatStaticallyDialog()
    }

    fun saveKstatPath(context: Context, oldPath: String?, newPath: String) = performOperation {
        beginResults()
        reportVerified(
            context = context,
            name = newPath,
            operation = {
                if (oldPath != null) SuSFSManager.editAddKstat(context, oldPath, newPath)
                else SuSFSManager.addKstat(context, newPath)
            },
            verify = {
                SuSFSRuntimeVerifier.verifyPath(
                    supported = true,
                    active = SuSFSCommands.verifyPathState("sus-kstat", newPath),
                )
            },
        )
        refreshConfig()
        closeAddKstatDialog()
    }

    fun updateKstatPath(context: Context, path: String, fullClone: Boolean) = performOperation {
        beginResults()
        reportVerified(
            context = context,
            name = path,
            operation = {
                if (fullClone) SuSFSManager.updateKstatFullClone(context, path)
                else SuSFSManager.updateKstat(context, path)
            },
            verify = {
                SuSFSRuntimeVerifier.verifyPath(
                    supported = true,
                    active = SuSFSCommands.verifyPathState("sus-kstat", path),
                )
            },
        )
    }

    fun runRebootRequiredUpdate(
        context: Context,
        name: String,
        action: suspend () -> Boolean,
        onComplete: () -> Unit = {},
    ) = performOperation {
        beginResults()
        val ok = try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appendResult(
                ConfigResult(
                    name,
                    false,
                    ConfigRuntimeStatus.FAILED,
                    e.localizedMessage ?: context.getString(R.string.config_command_rejected),
                )
            )
            false
        }
        if (ok) {
            appendResult(ConfigResult(name, true, ConfigRuntimeStatus.REBOOT_REQUIRED))
            refreshConfig()
            onComplete()
        } else if (_uiState.value.operationResults.isEmpty()) {
            appendResult(
                ConfigResult(
                    name,
                    false,
                    ConfigRuntimeStatus.FAILED,
                    context.getString(R.string.config_command_rejected),
                )
            )
        }
    }

    fun performOperation(operation: suspend () -> Unit) {
        if (_uiState.value.isLoading) return
        _uiState.update {
            it.copy(
                isLoading = true,
                error = null,
                operationResults = emptyList(),
            )
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { operation() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e) }
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun resetAll(context: Context) = performOperation {
        beginResults()
        reportVerified(
            context = context,
            name = context.getString(R.string.susfs_reset_confirm_title),
            operation = { SuSFSManager.resetToDefault(context) },
            verify = {
                SuSFSRuntimeVerifier.verifyUname(
                    SuSFSCommands.getRuntimeState(),
                    com.kazesu.manager.ui.screen.susfs.util.SuSFSConfig.DEFAULT_UNAME,
                    com.kazesu.manager.ui.screen.susfs.util.SuSFSConfig.DEFAULT_BUILD_TIME,
                )
            },
        )
        _uiState.update { it.copy(showConfirmReset = false) }
        refreshConfig()
    }

    fun configureAutoStart(context: Context, enabled: Boolean) = performOperation {
        if (enabled && !_uiState.value.canEnableAutoStart) return@performOperation
        beginResults()
        reportVerified(
            context = context,
            name = context.getString(R.string.susfs_autostart_title),
            operation = { SuSFSManager.configureAutoStart(context, enabled) },
            verify = {
                SuSFSRuntimeVerifier.verifyAutoStartModule(
                    expectedInstalled = enabled,
                    actualInstalled = SuSFSCommands.isMagiskModuleInstalled(),
                )
            },
        )
        if (_uiState.value.operationResults.lastOrNull()?.saved == true) {
            _uiState.update { it.copy(autoStartEnabled = enabled) }
        }
    }

    private fun setRuntimeToggle(
        context: Context,
        title: Int,
        command: String,
        enabled: Boolean,
        save: suspend (Boolean) -> Unit,
        verify: (SuSFSRuntimeState?) -> ConfigRuntimeStatus,
    ) = performOperation {
        beginResults()
        val label = context.getString(title)
        val result = SuSFSCommands.executeSusfsCommandWithOutput("$command ${if (enabled) 1 else 0}")
        if (!result.isSuccess) {
            _uiState.update { it.copy(operationResults = listOf(ConfigResult(
                label, null, ConfigRuntimeStatus.FAILED,
                result.errorOutput.ifBlank { result.output }.ifBlank {
                    context.getString(R.string.config_command_rejected)
                }
            ))) }
            return@performOperation
        }
        reportVerified(
            context = context,
            name = label,
            operation = {
                save(enabled)
                true
            },
            verify = { verify(SuSFSCommands.getRuntimeState()) },
        )
        if (SuSFSManager.isAutoStartEnabled()) {
            appendResult(verifyAutoStartRefresh(context))
        }
        refreshConfig()
    }

    fun setEnableLog(context: Context, enabled: Boolean) = setRuntimeToggle(
        context,
        R.string.susfs_enable_log_label,
        "enable-log",
        enabled,
        SuSFSRepository::saveEnableLogState,
    ) { rt ->
        SuSFSRuntimeVerifier.verifyToggle(rt, rt?.capabilities?.enableLog, enabled, rt?.enableLog)
    }

    private fun saveBootToggle(
        context: Context,
        title: Int,
        enabled: Boolean,
        save: suspend (Boolean) -> Unit,
    ) = performOperation {
        beginResults()
        val label = context.getString(title)
        val autoStart = SuSFSManager.isAutoStartEnabled()
        val saved = try {
            save(enabled)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appendResult(
                ConfigResult(
                    label,
                    false,
                    ConfigRuntimeStatus.FAILED,
                    e.localizedMessage ?: context.getString(R.string.config_command_rejected),
                )
            )
            false
        }
        if (saved) {
            if (autoStart) {
                val autoStartResult = verifyAutoStartRefresh(context)
                val scheduled = autoStartResult.runtime == ConfigRuntimeStatus.APPLIED
                appendResult(
                    ConfigResult(
                        label,
                        true,
                        if (scheduled) ConfigRuntimeStatus.REBOOT_REQUIRED else ConfigRuntimeStatus.FAILED,
                        if (scheduled) null else context.getString(R.string.config_command_rejected),
                    )
                )
            } else {
                appendResult(
                    ConfigResult(
                        label,
                        true,
                        ConfigRuntimeStatus.REBOOT_REQUIRED,
                        context.getString(R.string.config_autostart_required),
                    )
                )
            }
        }
        refreshConfig()
    }

    fun setEnableHideBl(context: Context, enabled: Boolean) = saveBootToggle(
        context, R.string.hide_bl_script, enabled, SuSFSRepository::saveEnableHideBl
    )

    fun setEnableCleanupResidue(context: Context, enabled: Boolean) = saveBootToggle(
        context, R.string.cleanup_residue, enabled, SuSFSRepository::saveEnableCleanupResidue
    )

    fun setEnableAvcLogSpoofing(context: Context, enabled: Boolean) = setRuntimeToggle(
        context,
        R.string.avc_log_spoofing,
        "enable-avc-log-spoofing",
        enabled,
        SuSFSRepository::saveEnableAvcLogSpoofing,
    ) { rt ->
        SuSFSRuntimeVerifier.verifyToggle(
            rt,
            rt?.capabilities?.avcLogSpoofing,
            enabled,
            rt?.avcLogSpoofing,
        )
    }

    fun setHideSusMountsForAllProcs(context: Context, hideForAll: Boolean) = setRuntimeToggle(
        context,
        R.string.susfs_hide_mounts_for_all_procs_label,
        "hide-sus-mnts-for-non-su-procs",
        hideForAll,
        SuSFSRepository::saveHideSusMountsForAllProcs,
    ) { rt ->
        SuSFSRuntimeVerifier.verifyToggle(
            rt,
            rt?.capabilities?.hideSusMnts,
            hideForAll,
            rt?.hideSusMntsForNonSuProcs,
        )
    }

    fun reloadConfig() {
        viewModelScope.launch {
            try {
                refreshConfig()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e) }
            }
        }
    }

    internal suspend fun refreshConfig() {
        val config = SuSFSManager.getCurrentModuleConfig()
        val canEnable = appContext?.let { SuSFSManager.hasConfigurationForAutoStart(it, config) } ?: false
        _uiState.update {
            it.copy(
                unameValue = config.unameValue,
                buildTimeValue = config.buildTimeValue,
                autoStartEnabled = config.autoStartEnabled,
                executeInPostFsData = config.executeInPostFsData,
                susPaths = config.susPaths,
                susLoopPaths = config.susLoopPaths,
                susMaps = config.susMaps,
                priorityUidFilter = config.priorityUidFilter,
                susPathUidFilter = config.susPathUidFilter,
                kstatConfigs = config.kstatConfigs,
                addKstatPaths = config.addKstatPaths,
                hideSusMountsForAllProcs = config.hideSusMountsForAllProcs,
                enableHideBl = config.enableHideBl,
                        enableLog = config.enableLog,
                enableCleanupResidue = config.enableCleanupResidue,
                enableAvcLogSpoofing = config.enableAvcLogSpoofing,
                cmdlineOrBootconfigPath = config.cmdlineOrBootconfigPath,
                canEnableAutoStart = canEnable
            )
        }
    }


    fun applyCmdlineOrBootconfig(context: Context, sourceUri: String) = performOperation {
        beginResults()
        val label = context.getString(R.string.susfs_cmdline_or_bootconfig_title)
        val bytes = SuSFSManager.setCmdlineOrBootconfigFileWithBytes(context, sourceUri)
        if (bytes == null) {
            appendResult(
                ConfigResult(
                    label,
                    false,
                    ConfigRuntimeStatus.FAILED,
                    context.getString(R.string.config_command_rejected),
                )
            )
            return@performOperation
        }
        val status = SuSFSRuntimeVerifier.verifyCmdline(SuSFSCommands.getRuntimeState(), bytes)
        appendResult(ConfigResult(label, true, status))
        val path = SuSFSManager.getCmdlineOrBootconfigPath()
        _uiState.update { it.copy(cmdlineOrBootconfigPath = path, cmdlineOrBootconfigError = null) }
        refreshConfig()
    }
}
