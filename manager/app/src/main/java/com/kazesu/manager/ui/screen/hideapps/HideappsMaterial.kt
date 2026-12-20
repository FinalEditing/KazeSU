package com.kazesu.manager.ui.screen.hideapps

import com.kazesu.manager.Natives

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kazesu.manager.R
import com.kazesu.manager.data.hideapps.HideappKernelAudit
import com.kazesu.manager.data.hideapps.HideappProfile
import com.kazesu.manager.data.hideapps.HideappsSmartDetector
import com.kazesu.manager.ui.component.AppIconImage
import com.kazesu.manager.ui.component.material.ExpressiveScaffold
import com.kazesu.manager.ui.component.material.SegmentedColumn
import com.kazesu.manager.ui.component.material.SegmentedListItem
import com.kazesu.manager.ui.component.material.SegmentedSwitchItem
import com.kazesu.manager.ui.component.material.TonalCard
import com.kazesu.manager.ui.component.material.TopBarBackButton
import com.kazesu.manager.ui.component.material.expressiveTopAppBarColors
import com.kazesu.manager.ui.component.statustag.StatusTag
import com.kazesu.manager.ui.util.CustomTextKey
import com.kazesu.manager.ui.util.customText

private val HideappIconShape = RoundedCornerShape(14.dp)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun HideappsMaterial(
    state: HideappsUiState,
    actions: HideappsActions,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val colors = MaterialTheme.colorScheme

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(
                        if (state.isSelectionMode) {
                            stringResource(R.string.hideapps_batch_selected, state.selectedPackages.size)
                        } else {
                            customText(CustomTextKey.PAGE_HIDEAPPS)
                        }
                    )
                },
                navigationIcon = {
                    if (state.isSelectionMode) {
                        IconButton(onClick = actions.onClearSelection) {
                            Icon(Icons.Filled.Close, contentDescription = null)
                        }
                    } else {
                        TopBarBackButton(onClick = actions.onBack)
                    }
                },
                actions = {
                    if (!state.isSelectionMode) {
                        if (state.isSupported && state.hiddenCount > 0) {
                            IconButton(onClick = actions.onForceStopAllHidden) {
                                Icon(
                                    imageVector = Icons.Filled.PowerSettingsNew,
                                    contentDescription = stringResource(R.string.hideapps_force_stop_all),
                                )
                            }
                        }
                        IconButton(onClick = actions.onRefresh) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.hideapps_refresh),
                            )
                        }
                    }
                },
                colors = expressiveTopAppBarColors(),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "status_card") {
                TonalCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VisibilityOff,
                                contentDescription = null,
                                tint = if (state.isSupported && state.isEnabled) colors.primary else colors.onSurfaceVariant,
                                modifier = Modifier.size(28.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (!state.isSupported) {
                                        stringResource(R.string.hideapps_status_unsupported)
                                    } else if (state.isEnabled) {
                                        stringResource(R.string.hideapps_status_active, state.hiddenCount)
                                    } else {
                                        stringResource(R.string.hideapps_status_paused, state.hiddenCount)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = if (state.isSupported && state.uapiVersion >= 3) {
                                        val abiLabel = if ((state.supportedFlags and Natives.HIDEAPP_FLAG_ZYGISK_ISOLATE) != 0) {
                                            "3.1"
                                        } else {
                                            state.uapiVersion.toString()
                                        }
                                        stringResource(
                                            R.string.hideapps_status_meta_line,
                                            abiLabel,
                                            state.customPaths.size,
                                            state.cloakPackages.size,
                                            state.activeVfsInodes,
                                        )
                                    } else {
                                        stringResource(R.string.hideapps_summary)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }

                        if (state.isSupported) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                HideappsLayerBadgeSpec.ALL.forEach { spec ->
                                    val supported = (state.supportedFlags and spec.flag) != 0
                                    if (!supported) return@forEach
                                    val active = state.isEnabled && (state.flags and spec.flag) != 0
                                    StatusTag(
                                        label = stringResource(spec.shortLabelRes),
                                        backgroundColor = if (active) colors.primaryContainer else colors.surfaceVariant,
                                        contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = actions.onOpenSmartSuggestions,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (state.suggestedUnhiddenCount > 0) {
                                            "${stringResource(R.string.hideapps_smart_scan)} (${state.suggestedUnhiddenCount})"
                                        } else {
                                            stringResource(R.string.hideapps_smart_scan)
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OutlinedButton(
                                    onClick = actions.onOpenPathsAndCloakSheet,
                                    enabled = state.uapiVersion >= 3,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                ) {
                                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.hideapps_paths_cloak),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (state.isSelectionMode && state.isSupported) {
                item(key = "batch_bar") {
                    TonalCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(onClick = { actions.onBatchHideSelected(HideappProfile.BANKING) }) {
                                Text(stringResource(R.string.hideapps_batch_strict))
                            }
                            OutlinedButton(onClick = { actions.onBatchHideSelected(HideappProfile.GLOBAL) }) {
                                Text(stringResource(R.string.hideapps_batch_global))
                            }
                            OutlinedButton(onClick = actions.onBatchUnhideSelected) {
                                Text(stringResource(R.string.hideapps_batch_unhide))
                            }
                            OutlinedButton(onClick = actions.onBatchForceStopSelected) {
                                Text(stringResource(R.string.hideapps_force_stop_single))
                            }
                        }
                    }
                }
            }

            item(key = "controls") {
                SegmentedColumn(
                    content = listOf(
                        {
                            SegmentedSwitchItem(
                                icon = Icons.Filled.Shield,
                                title = stringResource(R.string.hideapps_master_switch),
                                summary = stringResource(R.string.hideapps_master_switch_summary),
                                enabled = state.isSupported,
                                checked = state.isEnabled,
                                onCheckedChange = actions.onToggleEnabled,
                            )
                        },
                        {
                            SegmentedSwitchItem(
                                icon = Icons.Filled.Security,
                                title = stringResource(R.string.hideapps_auto_force_stop),
                                summary = stringResource(R.string.hideapps_auto_force_stop_summary),
                                enabled = state.isSupported,
                                checked = state.autoForceStop,
                                onCheckedChange = actions.onToggleAutoForceStop,
                            )
                        },
                        {
                            SegmentedSwitchItem(
                                icon = Icons.Filled.AutoAwesome,
                                title = stringResource(R.string.hideapps_auto_hide_install),
                                summary = stringResource(R.string.hideapps_auto_hide_install_summary),
                                enabled = state.isSupported,
                                checked = state.autoHideOnInstall,
                                onCheckedChange = actions.onToggleAutoHideOnInstall,
                            )
                        },
                        {
                            SegmentedListItem(
                                onClick = actions.onToggleAdvancedLayers,
                                headlineContent = { Text(stringResource(R.string.hideapps_advanced_layers)) },
                                supportingContent = { Text(stringResource(R.string.hideapps_advanced_layers_summary)) },
                                trailingContent = {
                                    Icon(
                                        imageVector = if (state.showAdvancedLayers) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                    )
                                },
                            )
                        },
                    ),
                )
            }

            if (state.showAdvancedLayers && state.isSupported) {
                item(key = "layers") {
                    AnimatedVisibility(visible = true) {
                        SegmentedColumn(
                            content = HideappsLayerBadgeSpec.ALL
                                .filter { (state.supportedFlags and it.flag) != 0 }
                                .map { spec ->
                                    @Composable {
                                        SegmentedSwitchItem(
                                            icon = Icons.Filled.Security,
                                            title = stringResource(spec.titleRes),
                                            summary = stringResource(spec.descRes),
                                            enabled = state.isSupported,
                                            checked = (state.flags and spec.flag) != 0,
                                            onCheckedChange = { checked -> actions.onToggleFlag(spec.flag, checked) },
                                        )
                                    }
                                },
                        )
                    }
                }
            }

            item(key = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = actions.onSearchQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.hideapps_search_hint)) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = if (state.searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { actions.onSearchQueryChange("") }) {
                                    Icon(Icons.Filled.Clear, contentDescription = null)
                                }
                            }
                        } else null,
                        shape = RoundedCornerShape(16.dp),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            HideappsFilter.ALL to R.string.hideapps_filter_all,
                            HideappsFilter.HIDDEN to R.string.hideapps_filter_hidden,
                            HideappsFilter.SUGGESTED to R.string.hideapps_filter_suggested,
                            HideappsFilter.USER to R.string.hideapps_filter_user,
                            HideappsFilter.SYSTEM to R.string.hideapps_filter_system,
                        ).forEach { (filter, labelRes) ->
                            val label = when (filter) {
                                HideappsFilter.HIDDEN -> "${stringResource(labelRes)} (${state.hiddenCount})"
                                HideappsFilter.SUGGESTED -> "${stringResource(labelRes)} (${state.suggestedUnhiddenCount})"
                                else -> stringResource(labelRes)
                            }
                            FilterChip(
                                selected = state.filter == filter,
                                onClick = { actions.onFilterChange(filter) },
                                label = { Text(label) },
                                shape = CircleShape,
                                colors = FilterChipDefaults.filterChipColors(),
                            )
                        }
                    }

                    if (state.isSupported) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = actions.onExportBackup,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.hideapps_export), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = actions.onImportBackup,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.hideapps_import), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = actions.onClearAll,
                                enabled = state.hiddenCount > 0,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.hideapps_clear_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (state.isLoading) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (state.visibleItems.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.hideapps_empty_list),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(state.visibleItems, key = { it.packageName }) { item ->
                    HideappRowMaterial(
                        item = item,
                        enabled = state.isSupported,
                        selectionMode = state.isSelectionMode,
                        selected = item.packageName in state.selectedPackages,
                        onToggle = { checked -> actions.onToggleApp(item, checked) },
                        onClick = {
                            if (state.isSelectionMode) {
                                actions.onToggleSelectApp(item.packageName)
                            } else if (state.isSupported) {
                                actions.onInspectApp(item)
                            }
                        },
                        onLongClick = {
                            if (state.isSupported) actions.onToggleSelectApp(item.packageName)
                        },
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(24.dp))
            }
        }

        state.pendingRootRevokeItem?.let { target ->
            AlertDialog(
                onDismissRequest = actions.onDismissRootRevokeDialog,
                title = { Text(stringResource(R.string.hideapps_revoke_root_title)) },
                text = { Text(stringResource(R.string.hideapps_revoke_root_message, target.label)) },
                confirmButton = {
                    TextButton(onClick = actions.onConfirmRootRevokeAndHide) {
                        Text(stringResource(R.string.confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = actions.onDismissRootRevokeDialog) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        state.inspectedItem?.let { item ->
            PerAppPolicyDialogMaterial(
                item = item,
                supportedFlags = state.supportedFlags,
                globalFlags = state.flags,
                audit = state.inspectedAudit,
                isAuditing = state.isAuditing,
                onDismiss = actions.onDismissInspectSheet,
                onApplyPolicy = { profile, flags -> actions.onUpdateAppPolicy(item, profile, flags) },
                onReAudit = { actions.onRunLiveAudit(item) },
                onForceStop = { actions.onForceStopSingleApp(item) },
            )
        }

        if (state.showSmartSuggestionsDialog) {
            SmartSuggestionsDialogMaterial(
                items = state.allItems.filter { it.isSuggested && !it.isHidden && !it.hasRootAccess },
                onDismiss = actions.onDismissSmartSuggestions,
                onHideAll = actions.onHideAllSmartSuggestions,
                onHideOne = { item -> actions.onToggleApp(item, true) },
            )
        }

        if (state.showPathsAndCloakSheet) {
            PathsAndCloakDialogMaterial(
                customPaths = state.customPaths,
                cloakPackages = state.cloakPackages,
                companionCandidates = state.companionCandidates,
                onDismiss = actions.onDismissPathsAndCloakSheet,
                onAddPath = actions.onAddCustomPath,
                onRemovePath = actions.onRemoveCustomPath,
                onApplyPreset = actions.onApplyCustomPathPreset,
                onToggleCloak = actions.onToggleCloakPackage,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun HideappRowMaterial(
    item: HideappItem,
    enabled: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cardMod = if (selected) {
        Modifier
            .fillMaxWidth()
            .border(2.dp, colors.primary, RoundedCornerShape(16.dp))
    } else {
        Modifier.fillMaxWidth()
    }
    TonalCard(modifier = cardMod) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    enabled = enabled,
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (item.appInfo != null) {
                AppIconImage(
                    packageInfo = item.appInfo.packageInfo,
                    label = item.label,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(HideappIconShape),
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.VisibilityOff,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(44.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (item.uid > 0) "${item.packageName} · UID ${item.uid}" else item.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val catRes = item.smartCategory.labelRes()
                if (item.hasRootAccess || item.isHidden || item.appInfo == null || catRes != null || item.hasMultipleUsers) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        if (item.isHidden) {
                            val badgeText = if (item.profile != HideappProfile.GLOBAL) {
                                stringResource(item.profile.labelRes())
                            } else {
                                stringResource(R.string.hideapps_badge)
                            }
                            StatusTag(
                                label = badgeText,
                                backgroundColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                            )
                        }
                        if (catRes != null) {
                            StatusTag(
                                label = stringResource(catRes),
                                backgroundColor = colors.secondaryContainer,
                                contentColor = colors.onSecondaryContainer,
                            )
                        }
                        if (item.hasMultipleUsers) {
                            StatusTag(
                                label = "Users:${item.userIds.joinToString(",")}",
                                backgroundColor = colors.tertiaryContainer,
                                contentColor = colors.onTertiaryContainer,
                            )
                        }
                        if (item.hasRootAccess) {
                            StatusTag(
                                label = "ROOT",
                                backgroundColor = colors.errorContainer,
                                contentColor = colors.onErrorContainer,
                            )
                        }
                        if (item.appInfo == null) {
                            StatusTag(
                                label = stringResource(R.string.hideapps_uninstalled),
                                backgroundColor = colors.surfaceVariant,
                                contentColor = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (selectionMode) {
                Icon(
                    imageVector = if (selected) Icons.Filled.Check else Icons.Filled.Add,
                    contentDescription = null,
                    tint = if (selected) colors.primary else colors.onSurfaceVariant,
                )
            } else {
                Switch(
                    checked = item.isHidden,
                    enabled = enabled,
                    onCheckedChange = onToggle,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerAppPolicyDialogMaterial(
    item: HideappItem,
    supportedFlags: Int,
    globalFlags: Int,
    audit: HideappKernelAudit?,
    isAuditing: Boolean,
    onDismiss: () -> Unit,
    onApplyPolicy: (HideappProfile, Int) -> Unit,
    onReAudit: () -> Unit,
    onForceStop: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var selectedProfile by remember(item.packageName, item.profile) { mutableStateOf(item.profile) }
    var customFlags by remember(item.packageName, item.customFlags, item.effectiveFlags) {
        mutableIntStateOf(if (item.profile == HideappProfile.CUSTOM) item.customFlags else item.effectiveFlags)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = item.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = item.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                )

                Text(
                    text = stringResource(R.string.hideapps_per_app_profile),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HideappProfile.entries.forEach { prof ->
                        FilterChip(
                            selected = selectedProfile == prof,
                            onClick = {
                                selectedProfile = prof
                                val nextFlags = HideappProfile.resolveEffectiveFlags(prof, customFlags, globalFlags)
                                customFlags = nextFlags
                                onApplyPolicy(prof, nextFlags)
                            },
                            label = { Text(stringResource(prof.labelRes())) },
                        )
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.hideapps_live_audit),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = onReAudit, enabled = !isAuditing) {
                        Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.hideapps_run_audit))
                    }
                }

                if (isAuditing && audit == null) {
                    Text(
                        text = stringResource(R.string.hideapps_audit_running),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                } else if (audit != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val tags = listOf(
                            R.string.hideapps_audit_hidden to audit.hidden,
                            R.string.hideapps_audit_tif to audit.liveTaskTif,
                            R.string.hideapps_audit_nomount to audit.nomountBypass,
                            R.string.hideapps_audit_vfs to audit.vfsMarked,
                            R.string.hideapps_audit_cloak to audit.companionCloak,
                            R.string.hideapps_audit_zygisk_isolate to audit.zygiskIsolate,
                        )
                        tags.forEach { (resId, ok) ->
                            StatusTag(
                                label = stringResource(resId),
                                backgroundColor = if (ok) colors.primaryContainer else colors.surfaceVariant,
                                contentColor = if (ok) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (audit.doctorAvailable) {
                        Text(
                            text = stringResource(
                                R.string.hideapps_audit_pids,
                                if (audit.livePids.isEmpty()) "0" else audit.livePids.joinToString(","),
                                audit.leakedMounts.size,
                                audit.leakedMaps.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (audit.leakedMounts.isEmpty() && audit.leakedMaps.isEmpty()) {
                                colors.primary
                            } else {
                                colors.error
                            },
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.hideapps_per_app_layers),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                val previewFlags = HideappProfile.resolveEffectiveFlags(selectedProfile, customFlags, globalFlags)
                HideappsLayerBadgeSpec.ALL
                    .filter { (supportedFlags and it.flag) != 0 }
                    .forEach { spec ->
                        val checked = (previewFlags and spec.flag) != 0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(spec.titleRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = stringResource(spec.descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = checked,
                                onCheckedChange = { enable ->
                                    val base = HideappProfile.resolveEffectiveFlags(selectedProfile, customFlags, globalFlags)
                                    val next = if (enable) base or spec.flag else base and spec.flag.inv()
                                    selectedProfile = HideappProfile.CUSTOM
                                    customFlags = next
                                    onApplyPolicy(HideappProfile.CUSTOM, next)
                                },
                            )
                        }
                    }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onForceStop) {
                Text(stringResource(R.string.hideapps_force_stop_single))
            }
        },
    )
}

@Composable
private fun SmartSuggestionsDialogMaterial(
    items: List<HideappItem>,
    onDismiss: () -> Unit,
    onHideAll: () -> Unit,
    onHideOne: (HideappItem) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hideapps_smart_dialog_title, items.size)) },
        text = {
            if (items.isEmpty()) {
                Text(stringResource(R.string.hideapps_smart_dialog_empty))
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { it.packageName }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    item.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { onHideOne(item) }) {
                                Text(stringResource(R.string.hideapps_add))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (items.isNotEmpty()) {
                Button(onClick = onHideAll) {
                    Text(stringResource(R.string.hideapps_smart_dialog_action, items.size))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PathsAndCloakDialogMaterial(
    customPaths: List<String>,
    cloakPackages: List<String>,
    companionCandidates: List<HideappItem>,
    onDismiss: () -> Unit,
    onAddPath: (String) -> Unit,
    onRemovePath: (String) -> Unit,
    onApplyPreset: (List<String>) -> Unit,
    onToggleCloak: (String, Boolean) -> Unit,
) {
    var pathInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hideapps_paths_cloak_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.hideapps_custom_paths_header, customPaths.size),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = pathInput,
                        onValueChange = { pathInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.hideapps_add_path_hint)) },
                    )
                    Button(onClick = {
                        onAddPath(pathInput)
                        pathInput = ""
                    }) {
                        Text(stringResource(R.string.hideapps_add))
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(onClick = { onApplyPreset(HideappsSmartDetector.presetRecoveryPaths) }) {
                        Text(stringResource(R.string.hideapps_preset_recovery))
                    }
                    OutlinedButton(onClick = { onApplyPreset(HideappsSmartDetector.presetTmpProbePaths) }) {
                        Text(stringResource(R.string.hideapps_preset_tmp))
                    }
                }

                customPaths.forEach { path ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = path,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        IconButton(onClick = { onRemovePath(path) }) {
                            Icon(Icons.Filled.Delete, contentDescription = null)
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.hideapps_cloak_header, cloakPackages.size),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.hideapps_cloak_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                companionCandidates.take(64).forEach { app ->
                    val cloaked = app.packageName in cloakPackages
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = cloaked,
                            onCheckedChange = { checked -> onToggleCloak(app.packageName, checked) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
    )
}
