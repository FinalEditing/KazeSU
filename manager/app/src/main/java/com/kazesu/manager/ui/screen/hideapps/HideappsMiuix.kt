package com.kazesu.manager.ui.screen.hideapps

import com.kazesu.manager.Natives

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kazesu.manager.R
import com.kazesu.manager.data.hideapps.HideappKernelAudit
import com.kazesu.manager.data.hideapps.HideappProfile
import com.kazesu.manager.data.hideapps.HideappsSmartDetector
import com.kazesu.manager.ui.component.AppIconImage
import com.kazesu.manager.ui.component.miuix.AppCard
import com.kazesu.manager.ui.component.miuix.AppScaffold
import com.kazesu.manager.ui.component.statustag.StatusTag
import com.kazesu.manager.ui.theme.LocalBackgroundImagePath
import com.kazesu.manager.ui.theme.LocalEnableBlur
import com.kazesu.manager.ui.theme.backgroundAwareCardColors
import com.kazesu.manager.ui.util.BlurredBar
import com.kazesu.manager.ui.util.CustomTextKey
import com.kazesu.manager.ui.util.customText
import com.kazesu.manager.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private val MiuixHideappIconShape = RoundedCornerShape(14.dp)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun HideappsMiuix(
    state: HideappsUiState,
    actions: HideappsActions,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val barColor = if (blurActive || hasCustomBackground) Color.Transparent else colorScheme.surface

    AppScaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    title = if (state.isSelectionMode) {
                        stringResource(R.string.hideapps_batch_selected, state.selectedPackages.size)
                    } else {
                        customText(CustomTextKey.PAGE_HIDEAPPS)
                    },
                    color = barColor,
                    navigationIcon = {
                        if (state.isSelectionMode) {
                            IconButton(onClick = actions.onClearSelection) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = colorScheme.onBackground,
                                )
                            }
                        } else {
                            IconButton(onClick = actions.onBack) {
                                val layoutDirection = LocalLayoutDirection.current
                                Icon(
                                    modifier = Modifier.graphicsLayer {
                                        if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                    },
                                    imageVector = MiuixIcons.Back,
                                    contentDescription = null,
                                    tint = colorScheme.onBackground,
                                )
                            }
                        }
                    },
                    actions = {
                        if (!state.isSelectionMode) {
                            if (state.isSupported && state.hiddenCount > 0) {
                                IconButton(onClick = actions.onForceStopAllHidden) {
                                    Icon(
                                        imageVector = Icons.Rounded.PowerSettingsNew,
                                        contentDescription = stringResource(R.string.hideapps_force_stop_all),
                                        tint = colorScheme.onBackground,
                                    )
                                }
                            }
                            IconButton(onClick = actions.onRefresh) {
                                Icon(
                                    imageVector = MiuixIcons.Refresh,
                                    contentDescription = stringResource(R.string.hideapps_refresh),
                                    tint = colorScheme.onBackground,
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 12.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "status_card") {
                AppCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = backgroundAwareCardColors(),
                ) {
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
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = if (state.isSupported && state.isEnabled) colorScheme.primary else colorScheme.onSurfaceVariantSummary,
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
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colorScheme.onSurface,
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
                                    fontSize = 12.sp,
                                    color = colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }

                        if (state.isSupported) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                HideappsLayerBadgeSpec.ALL.forEach { spec ->
                                    if ((state.supportedFlags and spec.flag) == 0) return@forEach
                                    val active = state.isEnabled && (state.flags and spec.flag) != 0
                                    StatusTag(
                                        label = stringResource(spec.shortLabelRes),
                                        backgroundColor = if (active) colorScheme.primaryContainer else colorScheme.secondaryContainer,
                                        contentColor = if (active) colorScheme.onPrimaryContainer else colorScheme.onSecondaryContainer,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = actions.onOpenSmartSuggestions,
                                    modifier = Modifier.weight(1f),
                                ) {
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
                                Button(
                                    onClick = actions.onOpenPathsAndCloakSheet,
                                    enabled = state.uapiVersion >= 3,
                                    modifier = Modifier.weight(1f),
                                ) {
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
                    AppCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = backgroundAwareCardColors(),
                    ) {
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
                            Button(onClick = { actions.onBatchHideSelected(HideappProfile.GLOBAL) }) {
                                Text(stringResource(R.string.hideapps_batch_global))
                            }
                            Button(onClick = actions.onBatchUnhideSelected) {
                                Text(stringResource(R.string.hideapps_batch_unhide))
                            }
                            Button(onClick = actions.onBatchForceStopSelected) {
                                Text(stringResource(R.string.hideapps_force_stop_single))
                            }
                        }
                    }
                }
            }

            item(key = "controls") {
                AppCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = backgroundAwareCardColors(),
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.hideapps_master_switch),
                        summary = stringResource(R.string.hideapps_master_switch_summary),
                        startAction = {
                            Icon(
                                Icons.Rounded.Shield,
                                modifier = Modifier.padding(end = 6.dp),
                                contentDescription = null,
                                tint = colorScheme.onBackground,
                            )
                        },
                        enabled = state.isSupported,
                        checked = state.isEnabled,
                        onCheckedChange = actions.onToggleEnabled,
                    )

                    SwitchPreference(
                        title = stringResource(R.string.hideapps_auto_force_stop),
                        summary = stringResource(R.string.hideapps_auto_force_stop_summary),
                        startAction = {
                            Icon(
                                Icons.Rounded.Security,
                                modifier = Modifier.padding(end = 6.dp),
                                contentDescription = null,
                                tint = colorScheme.onBackground,
                            )
                        },
                        enabled = state.isSupported,
                        checked = state.autoForceStop,
                        onCheckedChange = actions.onToggleAutoForceStop,
                    )

                    SwitchPreference(
                        title = stringResource(R.string.hideapps_auto_hide_install),
                        summary = stringResource(R.string.hideapps_auto_hide_install_summary),
                        startAction = {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                modifier = Modifier.padding(end = 6.dp),
                                contentDescription = null,
                                tint = colorScheme.onBackground,
                            )
                        },
                        enabled = state.isSupported,
                        checked = state.autoHideOnInstall,
                        onCheckedChange = actions.onToggleAutoHideOnInstall,
                    )

                    ArrowPreference(
                        title = stringResource(R.string.hideapps_advanced_layers),
                        summary = stringResource(R.string.hideapps_advanced_layers_summary),
                        startAction = {
                            Icon(
                                imageVector = if (state.showAdvancedLayers) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                modifier = Modifier.padding(end = 6.dp),
                                contentDescription = null,
                                tint = colorScheme.onBackground,
                            )
                        },
                        onClick = actions.onToggleAdvancedLayers,
                    )
                }
            }

            if (state.showAdvancedLayers && state.isSupported) {
                item(key = "layers") {
                    AppCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = backgroundAwareCardColors(),
                    ) {
                        HideappsLayerBadgeSpec.ALL
                            .filter { (state.supportedFlags and it.flag) != 0 }
                            .forEach { spec ->
                                SwitchPreference(
                                    title = stringResource(spec.titleRes),
                                    summary = stringResource(spec.descRes),
                                    enabled = state.isSupported,
                                    checked = (state.flags and spec.flag) != 0,
                                    onCheckedChange = { checked -> actions.onToggleFlag(spec.flag, checked) },
                                )
                            }
                    }
                }
            }

            item(key = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextField(
                        value = state.searchQuery,
                        onValueChange = actions.onSearchQueryChange,
                        label = stringResource(R.string.hideapps_search_hint),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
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
                            val selected = state.filter == filter
                            val label = when (filter) {
                                HideappsFilter.HIDDEN -> "${stringResource(labelRes)} (${state.hiddenCount})"
                                HideappsFilter.SUGGESTED -> "${stringResource(labelRes)} (${state.suggestedUnhiddenCount})"
                                else -> stringResource(labelRes)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) colorScheme.primary else colorScheme.secondaryContainer)
                                    .clickable { actions.onFilterChange(filter) }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    color = if (selected) colorScheme.onPrimary else colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }

                    if (state.isSupported) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = actions.onExportBackup,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.hideapps_export), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = actions.onImportBackup,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.hideapps_import), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = actions.onClearAll,
                                enabled = state.hiddenCount > 0,
                                modifier = Modifier.weight(1f),
                            ) {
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
                            color = colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                items(state.visibleItems, key = { it.packageName }) { item ->
                    HideappRowMiuix(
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
        }

        state.pendingRootRevokeItem?.let { target ->
            OverlayDialog(
                show = true,
                title = stringResource(R.string.hideapps_revoke_root_title),
                summary = stringResource(R.string.hideapps_revoke_root_message, target.label),
                onDismissRequest = actions.onDismissRootRevokeDialog,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        text = stringResource(android.R.string.cancel),
                        onClick = actions.onDismissRootRevokeDialog,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = stringResource(R.string.confirm),
                        onClick = actions.onConfirmRootRevokeAndHide,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        state.inspectedItem?.let { item ->
            PerAppPolicyDialogMiuix(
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
            SmartSuggestionsDialogMiuix(
                items = state.allItems.filter { it.isSuggested && !it.isHidden && !it.hasRootAccess },
                onDismiss = actions.onDismissSmartSuggestions,
                onHideAll = actions.onHideAllSmartSuggestions,
                onHideOne = { item -> actions.onToggleApp(item, true) },
            )
        }

        if (state.showPathsAndCloakSheet) {
            PathsAndCloakDialogMiuix(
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
private fun HideappRowMiuix(
    item: HideappItem,
    enabled: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val mod = if (selected) {
        Modifier
            .fillMaxWidth()
            .border(2.dp, colorScheme.primary, RoundedCornerShape(16.dp))
    } else {
        Modifier.fillMaxWidth()
    }
    AppCard(
        modifier = mod,
        colors = backgroundAwareCardColors(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    enabled = enabled,
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (item.appInfo != null) {
                AppIconImage(
                    packageInfo = item.appInfo.packageInfo,
                    label = item.label,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(MiuixHideappIconShape),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.VisibilityOff,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(44.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (item.uid > 0) "${item.packageName} · UID ${item.uid}" else item.packageName,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colorScheme.onSurfaceVariantSummary,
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
                                backgroundColor = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer,
                            )
                        }
                        if (catRes != null) {
                            StatusTag(
                                label = stringResource(catRes),
                                backgroundColor = colorScheme.secondaryContainer,
                                contentColor = colorScheme.onSecondaryContainer,
                            )
                        }
                        if (item.hasMultipleUsers) {
                            StatusTag(
                                label = "Users:${item.userIds.joinToString(",")}",
                                backgroundColor = colorScheme.tertiaryContainer,
                                contentColor = colorScheme.onTertiaryContainer,
                            )
                        }
                        if (item.hasRootAccess) {
                            StatusTag(
                                label = "ROOT",
                                backgroundColor = colorScheme.tertiaryContainer,
                                contentColor = colorScheme.onTertiaryContainer,
                            )
                        }
                        if (item.appInfo == null) {
                            StatusTag(
                                label = stringResource(R.string.hideapps_uninstalled),
                                backgroundColor = colorScheme.secondaryContainer,
                                contentColor = colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            if (selectionMode) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = if (selected) colorScheme.primary else colorScheme.onSurfaceVariantSummary,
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
private fun PerAppPolicyDialogMiuix(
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
    var selectedProfile by remember(item.packageName, item.profile) { mutableStateOf(item.profile) }
    var customFlags by remember(item.packageName, item.customFlags, item.effectiveFlags) {
        mutableIntStateOf(if (item.profile == HideappProfile.CUSTOM) item.customFlags else item.effectiveFlags)
    }

    OverlayDialog(
        show = true,
        title = item.label,
        summary = item.packageName,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.hideapps_per_app_profile),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HideappProfile.entries.forEach { prof ->
                    val sel = selectedProfile == prof
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (sel) colorScheme.primary else colorScheme.secondaryContainer)
                            .clickable {
                                selectedProfile = prof
                                val nextFlags = HideappProfile.resolveEffectiveFlags(prof, customFlags, globalFlags)
                                customFlags = nextFlags
                                onApplyPolicy(prof, nextFlags)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(prof.labelRes()),
                            fontSize = 12.sp,
                            color = if (sel) colorScheme.onPrimary else colorScheme.onSecondaryContainer,
                        )
                    }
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
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                )
                TextButton(
                    text = stringResource(R.string.hideapps_run_audit),
                    onClick = onReAudit,
                    enabled = !isAuditing,
                )
            }

            if (isAuditing && audit == null) {
                Text(
                    text = stringResource(R.string.hideapps_audit_running),
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                )
            } else if (audit != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        R.string.hideapps_audit_hidden to audit.hidden,
                        R.string.hideapps_audit_tif to audit.liveTaskTif,
                        R.string.hideapps_audit_nomount to audit.nomountBypass,
                        R.string.hideapps_audit_vfs to audit.vfsMarked,
                        R.string.hideapps_audit_cloak to audit.companionCloak,
                        R.string.hideapps_audit_zygisk_isolate to audit.zygiskIsolate,
                    ).forEach { (resId, ok) ->
                        StatusTag(
                            label = stringResource(resId),
                            backgroundColor = if (ok) colorScheme.primaryContainer else colorScheme.secondaryContainer,
                            contentColor = if (ok) colorScheme.onPrimaryContainer else colorScheme.onSecondaryContainer,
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
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colorScheme.primary,
                    )
                }
            }

            HorizontalDivider()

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
                            Text(stringResource(spec.titleRes), fontSize = 13.sp, color = colorScheme.onSurface)
                            Text(
                                stringResource(spec.descRes),
                                fontSize = 11.sp,
                                color = colorScheme.onSurfaceVariantSummary,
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    text = stringResource(R.string.hideapps_force_stop_single),
                    onClick = onForceStop,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(android.R.string.ok),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SmartSuggestionsDialogMiuix(
    items: List<HideappItem>,
    onDismiss: () -> Unit,
    onHideAll: () -> Unit,
    onHideOne: (HideappItem) -> Unit,
) {
    OverlayDialog(
        show = true,
        title = stringResource(R.string.hideapps_smart_dialog_title, items.size),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (items.isEmpty()) {
                Text(
                    text = stringResource(R.string.hideapps_smart_dialog_empty),
                    fontSize = 13.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { it.packageName }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    item.packageName,
                                    fontSize = 11.sp,
                                    color = colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(
                                text = stringResource(R.string.hideapps_add),
                                onClick = { onHideOne(item) },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                if (items.isNotEmpty()) {
                    TextButton(
                        text = stringResource(R.string.hideapps_smart_dialog_action, items.size),
                        onClick = onHideAll,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PathsAndCloakDialogMiuix(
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
    OverlayDialog(
        show = true,
        title = stringResource(R.string.hideapps_paths_cloak_title),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.hideapps_custom_paths_header, customPaths.size),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            TextField(
                value = pathInput,
                onValueChange = { pathInput = it },
                label = stringResource(R.string.hideapps_add_path_hint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    onAddPath(pathInput)
                    pathInput = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.hideapps_add))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(onClick = { onApplyPreset(HideappsSmartDetector.presetRecoveryPaths) }) {
                    Text(stringResource(R.string.hideapps_preset_recovery), fontSize = 12.sp)
                }
                Button(onClick = { onApplyPreset(HideappsSmartDetector.presetTmpProbePaths) }) {
                    Text(stringResource(R.string.hideapps_preset_tmp), fontSize = 12.sp)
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
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    IconButton(onClick = { onRemovePath(path) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = null)
                    }
                }
            }

            HorizontalDivider()

            Text(
                text = stringResource(R.string.hideapps_cloak_header, cloakPackages.size),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.hideapps_cloak_desc),
                fontSize = 12.sp,
                color = colorScheme.onSurfaceVariantSummary,
            )

            companionCandidates.take(64).forEach { app ->
                val cloaked = app.packageName in cloakPackages
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            app.packageName,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colorScheme.onSurfaceVariantSummary,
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

            TextButton(
                text = stringResource(android.R.string.ok),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
