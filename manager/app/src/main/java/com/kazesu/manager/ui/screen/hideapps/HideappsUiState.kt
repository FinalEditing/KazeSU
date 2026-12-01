package com.kazesu.manager.ui.screen.hideapps

import androidx.compose.runtime.Immutable
import com.kazesu.manager.Natives
import com.kazesu.manager.data.hideapps.HideappKernelAudit
import com.kazesu.manager.data.hideapps.HideappProfile
import com.kazesu.manager.data.hideapps.HideappSmartCategory
import com.kazesu.manager.data.model.AppInfo

enum class HideappsFilter {
    ALL,
    HIDDEN,
    SUGGESTED,
    USER,
    SYSTEM,
}

@Immutable
data class HideappItem(
    val packageName: String,
    val label: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val hasRootAccess: Boolean,
    val isHidden: Boolean,
    val appInfo: AppInfo? = null,
    val profile: HideappProfile = HideappProfile.GLOBAL,
    val customFlags: Int = 0,
    val effectiveFlags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
    val smartCategory: HideappSmartCategory = HideappSmartCategory.NONE,
    val userIds: List<Int> = emptyList(),
) {
    val isSuggested: Boolean
        get() = smartCategory != HideappSmartCategory.NONE

    val hasMultipleUsers: Boolean
        get() = userIds.size > 1 || userIds.any { it != 0 }
}

@Immutable
data class HideappsUiState(
    val isLoading: Boolean = true,
    val isSupported: Boolean = false,
    val isEnabled: Boolean = false,
    val uapiVersion: Int = 0,
    val supportedFlags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
    val flags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
    val autoForceStop: Boolean = true,
    val autoHideOnInstall: Boolean = false,
    val searchQuery: String = "",
    val filter: HideappsFilter = HideappsFilter.ALL,
    val showAdvancedLayers: Boolean = false,
    val allItems: List<HideappItem> = emptyList(),
    val visibleItems: List<HideappItem> = emptyList(),
    val hiddenCount: Int = 0,
    val suggestedUnhiddenCount: Int = 0,
    val activeVfsInodes: Int = 0,
    val customPaths: List<String> = emptyList(),
    val cloakPackages: List<String> = emptyList(),
    val companionCandidates: List<HideappItem> = emptyList(),
    val selectedPackages: Set<String> = emptySet(),
    val pendingRootRevokeItem: HideappItem? = null,
    val inspectedItem: HideappItem? = null,
    val inspectedAudit: HideappKernelAudit? = null,
    val isAuditing: Boolean = false,
    val showSmartSuggestionsDialog: Boolean = false,
    val showPathsAndCloakSheet: Boolean = false,
) {
    val isSelectionMode: Boolean
        get() = selectedPackages.isNotEmpty()
}

@Immutable
data class HideappsActions(
    val onBack: () -> Unit,
    val onRefresh: () -> Unit,
    val onToggleEnabled: (Boolean) -> Unit,
    val onToggleAutoForceStop: (Boolean) -> Unit,
    val onToggleAutoHideOnInstall: (Boolean) -> Unit,
    val onToggleFlag: (Int, Boolean) -> Unit,
    val onToggleAdvancedLayers: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onFilterChange: (HideappsFilter) -> Unit,
    val onToggleApp: (HideappItem, Boolean) -> Unit,
    val onConfirmRootRevokeAndHide: () -> Unit,
    val onDismissRootRevokeDialog: () -> Unit,
    val onClearAll: () -> Unit,
    val onForceStopAllHidden: () -> Unit,
    val onExportBackup: () -> Unit,
    val onImportBackup: () -> Unit,
    // Per-app details & Live Audit
    val onInspectApp: (HideappItem) -> Unit,
    val onDismissInspectSheet: () -> Unit,
    val onUpdateAppPolicy: (HideappItem, HideappProfile, Int) -> Unit,
    val onRunLiveAudit: (HideappItem) -> Unit,
    val onForceStopSingleApp: (HideappItem) -> Unit,
    // Smart Auto-Detect & Companion Cloaking & Custom Paths
    val onOpenSmartSuggestions: () -> Unit,
    val onDismissSmartSuggestions: () -> Unit,
    val onHideAllSmartSuggestions: () -> Unit,
    val onOpenPathsAndCloakSheet: () -> Unit,
    val onDismissPathsAndCloakSheet: () -> Unit,
    val onAddCustomPath: (String) -> Unit,
    val onRemoveCustomPath: (String) -> Unit,
    val onApplyCustomPathPreset: (List<String>) -> Unit,
    val onToggleCloakPackage: (String, Boolean) -> Unit,
    // Multi-Select Batch Operations
    val onToggleSelectApp: (String) -> Unit,
    val onClearSelection: () -> Unit,
    val onBatchHideSelected: (HideappProfile) -> Unit,
    val onBatchUnhideSelected: () -> Unit,
    val onBatchForceStopSelected: () -> Unit,
)
