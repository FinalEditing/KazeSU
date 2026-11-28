package com.kazesu.manager.ui.viewmodel

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kazesu.manager.data.hideapps.HideappsRepository
import com.kazesu.manager.data.hideapps.HideappsRepositoryImpl
import com.kazesu.manager.data.model.AppInfo
import com.kazesu.manager.ksuApp
import com.kazesu.manager.ui.screen.hideapps.HideappItem
import com.kazesu.manager.ui.screen.hideapps.HideappsFilter
import com.kazesu.manager.ui.screen.hideapps.HideappsUiState
import com.kazesu.manager.ui.util.PinyinUtil
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

class HideappsViewModel(
    private val repo: HideappsRepository = HideappsRepositoryImpl(),
    private val appLoader: suspend (Boolean) -> List<AppInfo> = { useCache ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            SuperUserViewModel.loadApps(useCache = useCache).getOrNull()?.first.orEmpty()
        } else {
            emptyList()
        }
    },
    private val selfPackageName: () -> String = { ksuApp.packageName },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HideappsUiState(autoForceStop = repo.autoForceStop))
    val uiState: StateFlow<HideappsUiState> = _uiState.asStateFlow()

    fun refresh(forceRescanApps: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val (kernelState, installedApps) = withContext(ioDispatcher) {
                val state = repo.readState()
                val apps = appLoader(!forceRescanApps)
                state to apps
            }

            val ownPkg = selfPackageName()
            val items = buildHideappItems(
                installedApps = installedApps,
                hiddenPackages = kernelState.hiddenPackages,
                selfPackage = ownPkg,
            )

            _uiState.update { current ->
                val filtered = filterAndSort(items, current.searchQuery, current.filter)
                current.copy(
                    isLoading = false,
                    isSupported = kernelState.supported,
                    isEnabled = kernelState.enabled,
                    flags = kernelState.flags,
                    autoForceStop = repo.autoForceStop,
                    allItems = items,
                    visibleItems = filtered,
                    hiddenCount = kernelState.hiddenPackages.size,
                )
            }
        }
    }

    fun setEnabled(enabled: Boolean, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) { repo.setEnabled(enabled) }
            if (ok) {
                _uiState.update { it.copy(isEnabled = enabled) }
            }
            onResult(ok)
        }
    }

    fun setAutoForceStop(enabled: Boolean) {
        repo.autoForceStop = enabled
        _uiState.update { it.copy(autoForceStop = enabled) }
    }

    fun toggleFlag(flagBit: Int, enabled: Boolean, onResult: (Boolean) -> Unit = {}) {
        val currentFlags = _uiState.value.flags
        val nextFlags = if (enabled) currentFlags or flagBit else currentFlags and flagBit.inv()
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) { repo.setFlags(nextFlags) }
            if (ok) {
                _uiState.update { it.copy(flags = nextFlags) }
            }
            onResult(ok)
        }
    }

    fun toggleAdvancedLayers() {
        _uiState.update { it.copy(showAdvancedLayers = !it.showAdvancedLayers) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { current ->
            current.copy(
                searchQuery = query,
                visibleItems = filterAndSort(current.allItems, query, current.filter),
            )
        }
    }

    fun updateFilter(filter: HideappsFilter) {
        _uiState.update { current ->
            current.copy(
                filter = filter,
                visibleItems = filterAndSort(current.allItems, current.searchQuery, filter),
            )
        }
    }

    fun requestToggleApp(item: HideappItem, hide: Boolean, onResult: (Boolean) -> Unit = {}) {
        if (hide && item.hasRootAccess) {
            _uiState.update { it.copy(pendingRootRevokeItem = item) }
            return
        }
        applyToggleApp(item, hide, revokeRootFirst = false, onResult = onResult)
    }

    fun confirmRootRevokeAndHide(onResult: (Boolean) -> Unit = {}) {
        val target = _uiState.value.pendingRootRevokeItem ?: return
        _uiState.update { it.copy(pendingRootRevokeItem = null) }
        applyToggleApp(target, hide = true, revokeRootFirst = true, onResult = onResult)
    }

    fun dismissRootRevokeDialog() {
        _uiState.update { it.copy(pendingRootRevokeItem = null) }
    }

    private fun applyToggleApp(
        item: HideappItem,
        hide: Boolean,
        revokeRootFirst: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        val forceStop = _uiState.value.autoForceStop
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) {
                if (hide) {
                    repo.addPackage(
                        packageName = item.packageName,
                        uid = item.uid,
                        revokeRootFirst = revokeRootFirst,
                        forceStop = forceStop,
                    )
                } else {
                    repo.removePackage(item.packageName)
                }
            }
            if (ok) {
                _uiState.update { current ->
                    val updatedAll = current.allItems.map { existing ->
                        if (existing.packageName == item.packageName) {
                            existing.copy(
                                isHidden = hide,
                                hasRootAccess = if (hide && revokeRootFirst) false else existing.hasRootAccess,
                            )
                        } else {
                            existing
                        }
                    }
                    val hiddenCount = updatedAll.count { it.isHidden }
                    current.copy(
                        allItems = updatedAll,
                        visibleItems = filterAndSort(updatedAll, current.searchQuery, current.filter),
                        hiddenCount = hiddenCount,
                    )
                }
            }
            onResult(ok)
        }
    }

    fun clearAll(onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) { repo.clearAll() }
            if (ok) {
                _uiState.update { current ->
                    val updatedAll = current.allItems.map { it.copy(isHidden = false) }
                        .filter { it.appInfo != null }
                    current.copy(
                        allItems = updatedAll,
                        visibleItems = filterAndSort(updatedAll, current.searchQuery, current.filter),
                        hiddenCount = 0,
                    )
                }
            }
            onResult(ok)
        }
    }

    fun exportBackupText(): String {
        val state = _uiState.value
        val hidden = state.allItems.filter { it.isHidden }.map { it.packageName }
        return HideappsRepositoryImpl.exportListJson(hidden, state.flags)
    }

    fun importBackupText(raw: String, onResult: (Int?) -> Unit = {}) {
        val ownPkg = selfPackageName()
        val parsed = HideappsRepositoryImpl.parseImportedPackages(raw)
            .filterNot { it == ownPkg }
        val forceStop = _uiState.value.autoForceStop
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) {
                repo.replacePackages(parsed, forceStop = forceStop)
            }
            if (ok) {
                refresh(forceRescanApps = false)
                onResult(parsed.size)
            } else {
                onResult(null)
            }
        }
    }

    companion object {
        internal fun buildHideappItems(
            installedApps: List<AppInfo>,
            hiddenPackages: Set<String>,
            selfPackage: String,
        ): List<HideappItem> {
            val byPkg = LinkedHashMap<String, HideappItem>()
            for (app in installedApps) {
                if (app.special || app.packageName == selfPackage) continue
                val flags = app.packageInfo.applicationInfo?.flags ?: 0
                val isSystem = (flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val existing = byPkg[app.packageName]
                if (existing == null || app.uid < existing.uid) {
                    byPkg[app.packageName] = HideappItem(
                        packageName = app.packageName,
                        label = app.label,
                        uid = app.uid,
                        isSystemApp = isSystem,
                        hasRootAccess = app.allowSu,
                        isHidden = app.packageName in hiddenPackages,
                        appInfo = app,
                    )
                }
            }
            // Keep persisted packages that are temporarily uninstalled visible so the user
            // can inspect or remove them cleanly.
            for (pkg in hiddenPackages) {
                if (pkg == selfPackage || byPkg.containsKey(pkg)) continue
                byPkg[pkg] = HideappItem(
                    packageName = pkg,
                    label = pkg,
                    uid = 0,
                    isSystemApp = false,
                    hasRootAccess = false,
                    isHidden = true,
                    appInfo = null,
                )
            }
            return byPkg.values.toList()
        }

        internal fun filterAndSort(
            items: List<HideappItem>,
            query: String,
            filter: HideappsFilter,
        ): List<HideappItem> {
            val trimmed = query.trim()
            val collator = Collator.getInstance(Locale.getDefault())
            return items
                .asSequence()
                .filter { item ->
                    when (filter) {
                        HideappsFilter.ALL -> !item.isSystemApp || item.isHidden || trimmed.isNotEmpty()
                        HideappsFilter.HIDDEN -> item.isHidden
                        HideappsFilter.USER -> !item.isSystemApp
                        HideappsFilter.SYSTEM -> item.isSystemApp
                    }
                }
                .filter { item ->
                    if (trimmed.isEmpty()) {
                        true
                    } else {
                        item.label.contains(trimmed, ignoreCase = true) ||
                            item.packageName.contains(trimmed, ignoreCase = true) ||
                            runCatching {
                                PinyinUtil.toPinyin(item.label).contains(trimmed, ignoreCase = true)
                            }.getOrDefault(false)
                    }
                }
                .sortedWith(
                    compareByDescending<HideappItem> { it.isHidden }
                        .thenBy(collator) { it.label }
                        .thenBy { it.packageName }
                )
                .toList()
        }
    }
}
