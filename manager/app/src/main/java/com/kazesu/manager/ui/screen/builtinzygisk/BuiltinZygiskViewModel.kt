package com.kazesu.manager.ui.screen.builtinzygisk

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kazesu.manager.data.repository.ModuleRepository
import com.kazesu.manager.data.repository.ModuleRepositoryImpl
import com.kazesu.manager.ui.util.clearZygiskGuard
import com.kazesu.manager.ui.util.createZygiskReport
import com.kazesu.manager.ui.util.getBuiltinZygiskConfig
import com.kazesu.manager.ui.util.getBuiltinZygiskStatus
import com.kazesu.manager.ui.util.getInjectedZygiskModules
import com.kazesu.manager.ui.util.getVaultState
import com.kazesu.manager.ui.util.getZygiskHealth
import com.kazesu.manager.ui.util.getZygiskImplementationInfo
import com.kazesu.manager.ui.util.getZygiskQuarantine
import com.kazesu.manager.ui.util.isolateVaultModule
import com.kazesu.manager.ui.util.restoreVaultModule
import com.kazesu.manager.ui.util.setBuiltinZygiskConfig
import com.kazesu.manager.ui.util.setVaultModuleEnabled
import com.kazesu.manager.ui.util.setVaultModulePolicy
import com.kazesu.manager.ui.util.setZygiskQuarantine
import com.kazesu.manager.ui.util.switchToZygisk
import com.kazesu.manager.ui.util.syncZygiskVault
import com.kazesu.manager.ui.util.uninstallVaultModule
import com.kazesu.manager.ui.util.verifyKazeZygisk
import com.kazesu.manager.ui.util.verifyZygiskVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BuiltinZygiskViewModel(
    private val moduleRepo: ModuleRepository = ModuleRepositoryImpl()
) : ViewModel() {

    private val _uiState = MutableStateFlow(BuiltinZygiskUiState())
    val uiState = _uiState.asStateFlow()

    fun load() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val status = withContext(Dispatchers.IO) { getBuiltinZygiskStatus() }
            val implementation = withContext(Dispatchers.IO) { getZygiskImplementationInfo() }
            val config = withContext(Dispatchers.IO) { getBuiltinZygiskConfig() }
            val health = withContext(Dispatchers.IO) { getZygiskHealth() }
            val quarantine = withContext(Dispatchers.IO) { getZygiskQuarantine() }
            val injectedModules = withContext(Dispatchers.IO) { getInjectedZygiskModules() }
            val vaultState = withContext(Dispatchers.IO) { getVaultState() }
            val vaultVerify = withContext(Dispatchers.IO) { verifyZygiskVault() }
            val modulesResult = moduleRepo.getModules()
            val zygiskModules = modulesResult.getOrDefault(emptyList()).filter {
                it.zygisk || it.suppressedByBuiltin
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    status = status,
                    implementation = implementation,
                    config = config,
                    health = health,
                    quarantine = quarantine,
                    injectedModules = injectedModules,
                    zygiskModules = zygiskModules,
                    vaultState = vaultState,
                    vaultVerify = vaultVerify,
                    expandedInjectedId = null
                )
            }
        }
    }

    /** Writes one option, then re-reads the file so the UI shows what ksud actually stored. */
    fun setOption(key: String, value: String, onFailure: () -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { setBuiltinZygiskConfig(key, value) }
            val config = withContext(Dispatchers.IO) { getBuiltinZygiskConfig() }
            _uiState.update { it.copy(config = config) }
            if (!ok) onFailure()
        }
    }

    /**
     * Hands Zygisk to `target` and leaves the panel to the caller.
     *
     * The switch runs in the background: selecting a provider closes this dashboard and
     * asks for a restart anyway, so waiting here would only keep a panel the user cannot
     * use any more on screen.
     */
    fun switchInBackground(target: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = switchToZygisk(target)
            // Toasts and Compose state belong to the main thread.
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    /** Opens or closes the process rows of an injected module. */
    fun toggleInjectedModule(id: String) {
        _uiState.update {
            it.copy(expandedInjectedId = if (it.expandedInjectedId == id) null else id)
        }
    }

    /** Opens or closes the served-module rows of the status card. */
    fun toggleInjectedGroup() {
        _uiState.update { it.copy(injectedGroupExpanded = !it.injectedGroupExpanded) }
    }

    /** Drops the boot guard latch and reloads the health receipt. */
    fun clearGuard(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { clearZygiskGuard() }
            val health = withContext(Dispatchers.IO) { getZygiskHealth() }
            _uiState.update { it.copy(health = health) }
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    /** Checks the staged payload against the manifest baked in at build time. */
    fun verifyPayload(onResult: (Boolean) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = verifyKazeZygisk()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    /** Writes a diagnostics ZIP on the device and hands its path back to the UI. */
    fun createReport(onResult: (String?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val path = createZygiskReport()
            withContext(Dispatchers.Main) { onResult(path) }
        }
    }

    /** Adds or removes one module from the quarantine, then re-reads the list. */
    fun setQuarantine(id: String, quarantined: Boolean, onFailure: () -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { setZygiskQuarantine(id, quarantined) }
            val list = withContext(Dispatchers.IO) { getZygiskQuarantine() }
            _uiState.update { it.copy(quarantine = list) }
            if (!ok) withContext(Dispatchers.Main) { onFailure() }
        }
    }

    // --- Built-in Zygisk Vault actions --------------------------------------

    private suspend fun refreshVaultOnly() {
        val vaultState = withContext(Dispatchers.IO) { getVaultState() }
        val vaultVerify = withContext(Dispatchers.IO) { verifyZygiskVault() }
        val injectedModules = withContext(Dispatchers.IO) { getInjectedZygiskModules() }
        _uiState.update {
            it.copy(
                vaultState = vaultState,
                vaultVerify = vaultVerify,
                injectedModules = injectedModules,
                vaultBusy = false,
            )
        }
    }

    fun toggleVaultModuleExpanded(id: String) {
        _uiState.update {
            it.copy(expandedVaultId = if (it.expandedVaultId == id) null else id)
        }
    }

    fun setVaultEnabled(enabled: Boolean, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val ok = withContext(Dispatchers.IO) {
                val setOk = setBuiltinZygiskConfig("vault_enabled", if (enabled) "1" else "0")
                if (setOk) syncZygiskVault()
                setOk
            }
            val config = withContext(Dispatchers.IO) { getBuiltinZygiskConfig() }
            _uiState.update { it.copy(config = config) }
            refreshVaultOnly()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun syncVault(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val ok = withContext(Dispatchers.IO) { syncZygiskVault() }
            refreshVaultOnly()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun verifyVault(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val res = withContext(Dispatchers.IO) { verifyZygiskVault() }
            _uiState.update { it.copy(vaultVerify = res, vaultBusy = false) }
            withContext(Dispatchers.Main) { onResult(res.ok) }
        }
    }

    fun isolateModule(id: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val ok = withContext(Dispatchers.IO) {
                isolateVaultModule(id) && syncZygiskVault()
            }
            refreshVaultOnly()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun restoreModule(id: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val ok = withContext(Dispatchers.IO) { restoreVaultModule(id) }
            refreshVaultOnly()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun setVaultPolicy(
        id: String,
        policy: String,
        allowUids: List<Int>? = null,
        denyUids: List<Int>? = null,
        onResult: (Boolean) -> Unit,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val ok = withContext(Dispatchers.IO) {
                setVaultModulePolicy(id, policy, allowUids, denyUids)
            }
            refreshVaultOnly()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun setVaultModuleEnabled(id: String, enabled: Boolean, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val ok = withContext(Dispatchers.IO) { setVaultModuleEnabled(id, enabled) }
            refreshVaultOnly()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun deleteVaultModule(id: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(vaultBusy = true) }
            val ok = withContext(Dispatchers.IO) { uninstallVaultModule(id) }
            load()
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }
}
