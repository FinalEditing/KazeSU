package com.kazesu.manager.ui.viewmodel

import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kazesu.manager.Natives
import com.kazesu.manager.data.hideapps.HideappProfile
import com.kazesu.manager.data.hideapps.HideappsBackupEntry
import com.kazesu.manager.data.hideapps.HideappsBackupPayload
import com.kazesu.manager.data.hideapps.HideappsKernelEntry
import com.kazesu.manager.data.hideapps.HideappsRepository
import com.kazesu.manager.data.hideapps.HideappsRepositoryImpl
import com.kazesu.manager.data.hideapps.HideappsSmartDetector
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

    private val _uiState = MutableStateFlow(
        HideappsUiState(
            autoForceStop = repo.autoForceStop,
            autoHideOnInstall = repo.autoHideOnInstall,
        )
    )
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
                kernelEntries = kernelState.entries,
                globalFlags = kernelState.flags,
                selfPackage = ownPkg,
            )

            val cloakCandidates = items
                .filter {
                    val meta = it.appInfo?.packageInfo?.applicationInfo?.metaData
                    !it.isSystemApp ||
                        HideappsSmartDetector.isCompanionCandidate(it.packageName, meta) ||
                        it.packageName in kernelState.cloakPackages
                }
                .sortedWith(
                    compareByDescending<HideappItem> { it.packageName in kernelState.cloakPackages }
                        .thenByDescending {
                            HideappsSmartDetector.isCompanionCandidate(
                                it.packageName,
                                it.appInfo?.packageInfo?.applicationInfo?.metaData,
                            )
                        }
                        .thenByDescending { it.hasRootAccess }
                        .thenBy { it.label.lowercase() }
                )

            _uiState.update { current ->
                val filtered = filterAndSort(items, current.searchQuery, current.filter)
                val updatedInspected = current.inspectedItem?.let { insp ->
                    items.find { it.packageName == insp.packageName }
                }
                current.copy(
                    isLoading = false,
                    isSupported = kernelState.supported,
                    isEnabled = kernelState.enabled,
                    uapiVersion = kernelState.uapiVersion,
                    supportedFlags = kernelState.supportedFlags,
                    flags = kernelState.flags,
                    autoForceStop = repo.autoForceStop,
                    autoHideOnInstall = repo.autoHideOnInstall,
                    allItems = items,
                    visibleItems = filtered,
                    hiddenCount = kernelState.hiddenPackages.size,
                    suggestedUnhiddenCount = items.count { it.isSuggested && !it.isHidden },
                    activeVfsInodes = kernelState.activeVfsInodes,
                    customPaths = kernelState.customPaths,
                    cloakPackages = kernelState.cloakPackages,
                    companionCandidates = cloakCandidates,
                    inspectedItem = updatedInspected,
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

    fun setAutoHideOnInstall(enabled: Boolean) {
        repo.autoHideOnInstall = enabled
        _uiState.update { it.copy(autoHideOnInstall = enabled) }
    }

    fun toggleFlag(flagBit: Int, enabled: Boolean, onResult: (Boolean) -> Unit = {}) {
        val currentFlags = _uiState.value.flags
        val nextFlags = if (enabled) currentFlags or flagBit else currentFlags and flagBit.inv()
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) { repo.setFlags(nextFlags) }
            if (ok) {
                _uiState.update { current ->
                    val updatedAll = current.allItems.map { item ->
                        if (item.profile == HideappProfile.GLOBAL) {
                            item.copy(effectiveFlags = nextFlags)
                        } else {
                            item
                        }
                    }
                    val updatedInspected = current.inspectedItem?.let { insp ->
                        updatedAll.find { it.packageName == insp.packageName } ?: insp
                    }
                    current.copy(
                        flags = nextFlags,
                        allItems = updatedAll,
                        visibleItems = filterAndSort(updatedAll, current.searchQuery, current.filter),
                        inspectedItem = updatedInspected,
                    )
                }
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
        val globalFlags = _uiState.value.flags
        val targetProfile = if (hide && item.profile == HideappProfile.GLOBAL && item.isSuggested) {
            HideappsSmartDetector.recommendedProfile(item.smartCategory)
        } else {
            item.profile
        }
        val effective = HideappProfile.resolveEffectiveFlags(targetProfile, item.customFlags, globalFlags)
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) {
                if (hide) {
                    repo.addPackage(
                        packageName = item.packageName,
                        uid = item.uid,
                        revokeRootFirst = revokeRootFirst,
                        forceStop = forceStop,
                        profile = targetProfile,
                        customFlags = item.customFlags,
                        userIds = item.userIds,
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
                                profile = if (hide) targetProfile else existing.profile,
                                effectiveFlags = effective,
                            )
                        } else {
                            existing
                        }
                    }
                    val updatedInspected = current.inspectedItem?.let { insp ->
                        updatedAll.find { it.packageName == insp.packageName }
                    }
                    current.copy(
                        allItems = updatedAll,
                        visibleItems = filterAndSort(updatedAll, current.searchQuery, current.filter),
                        hiddenCount = updatedAll.count { it.isHidden },
                        suggestedUnhiddenCount = updatedAll.count { it.isSuggested && !it.isHidden },
                        inspectedItem = updatedInspected,
                    )
                }
            }
            onResult(ok)
        }
    }

    fun inspectApp(item: HideappItem) {
        _uiState.update {
            it.copy(
                inspectedItem = item,
                inspectedAudit = null,
                isAuditing = true,
            )
        }
        runLiveAudit(item)
    }

    fun dismissInspectSheet() {
        _uiState.update { it.copy(inspectedItem = null, inspectedAudit = null, isAuditing = false) }
    }

    fun runLiveAudit(item: HideappItem) {
        _uiState.update { it.copy(isAuditing = true) }
        viewModelScope.launch {
            val audit = withContext(ioDispatcher) {
                repo.auditPackage(item.packageName, item.uid)
            }
            _uiState.update { current ->
                if (current.inspectedItem?.packageName == item.packageName) {
                    current.copy(inspectedAudit = audit, isAuditing = false)
                } else {
                    current.copy(isAuditing = false)
                }
            }
        }
    }

    fun updateAppPolicy(item: HideappItem, profile: HideappProfile, customFlags: Int) {
        val globalFlags = _uiState.value.flags
        val eff = HideappProfile.resolveEffectiveFlags(profile, customFlags, globalFlags)
        val forceStop = _uiState.value.autoForceStop
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) {
                repo.setAppPolicy(
                    packageName = item.packageName,
                    uid = item.uid,
                    profile = profile,
                    customFlags = customFlags,
                    addIfMissing = true,
                    revokeRootFirst = item.hasRootAccess,
                    forceStop = forceStop,
                    userIds = item.userIds,
                )
            }
            if (ok) {
                _uiState.update { current ->
                    val updatedAll = current.allItems.map { existing ->
                        if (existing.packageName == item.packageName) {
                            existing.copy(
                                isHidden = true,
                                hasRootAccess = false,
                                profile = profile,
                                customFlags = customFlags,
                                effectiveFlags = eff,
                            )
                        } else {
                            existing
                        }
                    }
                    val updatedInsp = updatedAll.find { it.packageName == item.packageName }
                    current.copy(
                        allItems = updatedAll,
                        visibleItems = filterAndSort(updatedAll, current.searchQuery, current.filter),
                        hiddenCount = updatedAll.count { it.isHidden },
                        suggestedUnhiddenCount = updatedAll.count { it.isSuggested && !it.isHidden },
                        inspectedItem = updatedInsp ?: current.inspectedItem,
                    )
                }
                val refreshedItem = _uiState.value.allItems.find { it.packageName == item.packageName }
                if (refreshedItem != null) {
                    runLiveAudit(refreshedItem)
                }
            }
        }
    }

    fun forceStopSingleApp(item: HideappItem, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                repo.forceStopPackage(item.packageName, item.userIds)
            }
            onDone()
        }
    }

    fun forceStopAllHidden(onDone: (Int) -> Unit = {}) {
        val targets = _uiState.value.allItems.filter { it.isHidden }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                targets.forEach { repo.forceStopPackage(it.packageName, it.userIds) }
            }
            onDone(targets.size)
        }
    }

    fun openSmartSuggestions() {
        _uiState.update { it.copy(showSmartSuggestionsDialog = true) }
    }

    fun dismissSmartSuggestions() {
        _uiState.update { it.copy(showSmartSuggestionsDialog = false) }
    }

    fun hideAllSmartSuggestions(onDone: (Int) -> Unit = {}) {
        val state = _uiState.value
        val candidates = state.allItems.filter { it.isSuggested && !it.isHidden && !it.hasRootAccess }
        val forceStop = state.autoForceStop
        _uiState.update { it.copy(showSmartSuggestionsDialog = false) }
        if (candidates.isEmpty()) {
            onDone(0)
            return
        }
        viewModelScope.launch {
            var count = 0
            withContext(ioDispatcher) {
                for (item in candidates) {
                    val profile = HideappsSmartDetector.recommendedProfile(item.smartCategory)
                    if (repo.addPackage(
                            packageName = item.packageName,
                            uid = item.uid,
                            revokeRootFirst = false,
                            forceStop = forceStop,
                            profile = profile,
                            userIds = item.userIds,
                        )
                    ) {
                        count++
                    }
                }
            }
            refresh(forceRescanApps = false)
            onDone(count)
        }
    }

    fun openPathsAndCloakSheet() {
        _uiState.update { it.copy(showPathsAndCloakSheet = true) }
    }

    fun dismissPathsAndCloakSheet() {
        _uiState.update { it.copy(showPathsAndCloakSheet = false) }
    }

    fun addCustomPath(path: String, onResult: (Boolean) -> Unit = {}) {
        val clean = path.trim()
        if (!HideappsRepositoryImpl.isValidCustomPath(clean)) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) { repo.addCustomPath(clean) }
            if (ok) {
                _uiState.update { current ->
                    val next = (current.customPaths + clean).distinct()
                    current.copy(customPaths = next)
                }
            }
            onResult(ok)
        }
    }

    fun removeCustomPath(path: String) {
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) { repo.removeCustomPath(path) }
            if (ok) {
                _uiState.update { current ->
                    current.copy(customPaths = current.customPaths.filterNot { it == path })
                }
            }
        }
    }

    fun applyCustomPathPreset(paths: List<String>) {
        viewModelScope.launch {
            val merged = withContext(ioDispatcher) {
                val current = repo.readState().customPaths
                val next = (current + paths).distinct()
                if (repo.setCustomPaths(next)) next else current
            }
            _uiState.update { it.copy(customPaths = merged) }
        }
    }

    fun toggleCloakPackage(packageName: String, cloak: Boolean) {
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) {
                if (cloak) repo.addCloakPackage(packageName) else repo.removeCloakPackage(packageName)
            }
            if (ok) {
                _uiState.update { current ->
                    val next = if (cloak) {
                        (current.cloakPackages + packageName).distinct()
                    } else {
                        current.cloakPackages.filterNot { it == packageName }
                    }
                    current.copy(cloakPackages = next)
                }
            }
        }
    }

    fun toggleSelectApp(packageName: String) {
        _uiState.update { current ->
            val next = if (packageName in current.selectedPackages) {
                current.selectedPackages - packageName
            } else {
                current.selectedPackages + packageName
            }
            current.copy(selectedPackages = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPackages = emptySet()) }
    }

    fun batchSetHidden(hide: Boolean, profile: HideappProfile = HideappProfile.GLOBAL, onDone: () -> Unit = {}) {
        val state = _uiState.value
        val targets = state.allItems.filter { it.packageName in state.selectedPackages }
        val forceStop = state.autoForceStop
        _uiState.update { it.copy(selectedPackages = emptySet()) }
        if (targets.isEmpty()) {
            onDone()
            return
        }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                for (item in targets) {
                    if (hide) {
                        repo.addPackage(
                            packageName = item.packageName,
                            uid = item.uid,
                            revokeRootFirst = item.hasRootAccess,
                            forceStop = forceStop,
                            profile = profile,
                            userIds = item.userIds,
                        )
                    } else {
                        repo.removePackage(item.packageName)
                    }
                }
            }
            refresh(forceRescanApps = false)
            onDone()
        }
    }

    fun batchForceStopSelected(onDone: (Int) -> Unit = {}) {
        val state = _uiState.value
        val targets = state.allItems.filter { it.packageName in state.selectedPackages }
        _uiState.update { it.copy(selectedPackages = emptySet()) }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                targets.forEach { repo.forceStopPackage(it.packageName, it.userIds) }
            }
            onDone(targets.size)
        }
    }

    fun clearAll(onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) { repo.clearAll() }
            if (ok) {
                _uiState.update { current ->
                    val updatedAll = current.allItems.map {
                        it.copy(
                            isHidden = false,
                            profile = HideappProfile.GLOBAL,
                            customFlags = 0,
                            effectiveFlags = current.flags,
                        )
                    }.filter { it.appInfo != null }
                    current.copy(
                        allItems = updatedAll,
                        visibleItems = filterAndSort(updatedAll, current.searchQuery, current.filter),
                        hiddenCount = 0,
                        suggestedUnhiddenCount = updatedAll.count { it.isSuggested },
                    )
                }
            }
            onResult(ok)
        }
    }

    fun exportBackupText(): String {
        val state = _uiState.value
        val entries = state.allItems
            .filter { it.isHidden }
            .map { HideappsBackupEntry(it.packageName, it.profile, it.customFlags) }
        return HideappsRepositoryImpl.exportBackupJsonV2(
            HideappsBackupPayload(
                version = 2,
                flags = state.flags,
                enabled = state.isEnabled,
                entries = entries,
                customPaths = state.customPaths,
                cloakPackages = state.cloakPackages,
            )
        )
    }

    fun importBackupText(raw: String, onResult: (Int?) -> Unit = {}) {
        val ownPkg = selfPackageName()
        val payload = HideappsRepositoryImpl.parseBackupPayload(raw)
        val filteredEntries = payload.entries.filterNot { it.packageName == ownPkg }
        val forceStop = _uiState.value.autoForceStop
        viewModelScope.launch {
            val ok = withContext(ioDispatcher) {
                payload.flags?.let { repo.setFlags(it) }
                payload.enabled?.let { repo.setEnabled(it) }
                payload.customPaths?.let { repo.setCustomPaths(it) }
                payload.cloakPackages?.let { cloak ->
                    repo.setCloakPackages(cloak.filterNot { it == ownPkg })
                }
                repo.replacePackages(
                    packages = filteredEntries.map { it.packageName },
                    forceStop = forceStop,
                    entries = filteredEntries,
                )
            }
            if (ok) {
                refresh(forceRescanApps = false)
                onResult(filteredEntries.size)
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
            val entries = hiddenPackages.associateWith { HideappsKernelEntry(it) }
            return buildHideappItems(
                installedApps = installedApps,
                kernelEntries = entries,
                globalFlags = Natives.HIDEAPP_FLAGS_DEFAULT,
                selfPackage = selfPackage,
            )
        }

        internal fun buildHideappItems(
            installedApps: List<AppInfo>,
            kernelEntries: Map<String, HideappsKernelEntry>,
            globalFlags: Int,
            selfPackage: String,
        ): List<HideappItem> {
            val byPkg = LinkedHashMap<String, HideappItem>()
            val usersByPkg = HashMap<String, MutableList<Int>>()

            for (app in installedApps) {
                if (app.special || app.packageName == selfPackage) continue
                val userId = app.uid / 100_000
                val list = usersByPkg.getOrPut(app.packageName) { mutableListOf() }
                if (userId !in list) list.add(userId)

                val flags = app.packageInfo.applicationInfo?.flags ?: 0
                val isSystem = (flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val existing = byPkg[app.packageName]
                val kernelEntry = kernelEntries[app.packageName]
                val profile = kernelEntry?.profile ?: HideappProfile.GLOBAL
                val customFlags = kernelEntry?.customFlags ?: 0
                val eff = kernelEntry?.effectiveFlags
                    ?: HideappProfile.resolveEffectiveFlags(profile, customFlags, globalFlags)

                if (existing == null || app.uid < existing.uid) {
                    byPkg[app.packageName] = HideappItem(
                        packageName = app.packageName,
                        label = app.label,
                        uid = app.uid,
                        isSystemApp = isSystem,
                        hasRootAccess = app.allowSu,
                        isHidden = kernelEntry != null,
                        appInfo = app,
                        profile = profile,
                        customFlags = customFlags,
                        effectiveFlags = eff,
                        smartCategory = HideappsSmartDetector.classify(app.packageName, app.label),
                    )
                }
            }

            for ((pkg, item) in byPkg) {
                val uIds = usersByPkg[pkg]?.sorted() ?: emptyList()
                if (uIds != item.userIds) {
                    byPkg[pkg] = item.copy(userIds = uIds)
                }
            }

            for ((pkg, kernelEntry) in kernelEntries) {
                if (pkg == selfPackage || byPkg.containsKey(pkg)) continue
                byPkg[pkg] = HideappItem(
                    packageName = pkg,
                    label = pkg,
                    uid = kernelEntry.uid,
                    isSystemApp = false,
                    hasRootAccess = false,
                    isHidden = true,
                    appInfo = null,
                    profile = kernelEntry.profile,
                    customFlags = kernelEntry.customFlags,
                    effectiveFlags = kernelEntry.effectiveFlags,
                    smartCategory = HideappsSmartDetector.classify(pkg),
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
                        HideappsFilter.SUGGESTED -> item.isSuggested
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
                        .thenByDescending { it.isSuggested }
                        .thenBy(collator) { it.label }
                        .thenBy { it.packageName }
                )
                .toList()
        }
    }
}
