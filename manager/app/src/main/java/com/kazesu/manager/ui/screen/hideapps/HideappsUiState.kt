package com.kazesu.manager.ui.screen.hideapps

import androidx.compose.runtime.Immutable
import com.kazesu.manager.Natives
import com.kazesu.manager.data.model.AppInfo

enum class HideappsFilter {
    ALL,
    HIDDEN,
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
)

@Immutable
data class HideappsUiState(
    val isLoading: Boolean = true,
    val isSupported: Boolean = false,
    val isEnabled: Boolean = false,
    val flags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
    val autoForceStop: Boolean = true,
    val searchQuery: String = "",
    val filter: HideappsFilter = HideappsFilter.ALL,
    val showAdvancedLayers: Boolean = false,
    val allItems: List<HideappItem> = emptyList(),
    val visibleItems: List<HideappItem> = emptyList(),
    val hiddenCount: Int = 0,
    val pendingRootRevokeItem: HideappItem? = null,
)

@Immutable
data class HideappsActions(
    val onBack: () -> Unit,
    val onRefresh: () -> Unit,
    val onToggleEnabled: (Boolean) -> Unit,
    val onToggleAutoForceStop: (Boolean) -> Unit,
    val onToggleFlag: (Int, Boolean) -> Unit,
    val onToggleAdvancedLayers: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onFilterChange: (HideappsFilter) -> Unit,
    val onToggleApp: (HideappItem, Boolean) -> Unit,
    val onConfirmRootRevokeAndHide: () -> Unit,
    val onDismissRootRevokeDialog: () -> Unit,
    val onClearAll: () -> Unit,
    val onExportBackup: () -> Unit,
    val onImportBackup: () -> Unit,
)
