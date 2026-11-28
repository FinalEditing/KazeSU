package com.kazesu.manager.ui.screen.hideapps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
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

@OptIn(ExperimentalLayoutApi::class)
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
                    title = customText(CustomTextKey.PAGE_HIDEAPPS),
                    color = barColor,
                    navigationIcon = {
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
                    },
                    actions = {
                        IconButton(onClick = actions.onRefresh) {
                            Icon(
                                imageVector = MiuixIcons.Refresh,
                                contentDescription = stringResource(R.string.hideapps_refresh),
                                tint = colorScheme.onBackground,
                            )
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
                                    text = stringResource(R.string.hideapps_summary),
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
                                    val active = state.isEnabled && (state.flags and spec.flag) != 0
                                    StatusTag(
                                        label = stringResource(spec.shortLabelRes),
                                        backgroundColor = if (active) colorScheme.primaryContainer else colorScheme.secondaryContainer,
                                        contentColor = if (active) colorScheme.onPrimaryContainer else colorScheme.onSecondaryContainer,
                                    )
                                }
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
                        HideappsLayerBadgeSpec.ALL.forEach { spec ->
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
                            HideappsFilter.USER to R.string.hideapps_filter_user,
                            HideappsFilter.SYSTEM to R.string.hideapps_filter_system,
                        ).forEach { (filter, labelRes) ->
                            val selected = state.filter == filter
                            val label = if (filter == HideappsFilter.HIDDEN) {
                                "${stringResource(labelRes)} (${state.hiddenCount})"
                            } else {
                                stringResource(labelRes)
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
                        onToggle = { checked -> actions.onToggleApp(item, checked) },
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
    }
}

@Composable
private fun HideappRowMiuix(
    item: HideappItem,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        colors = backgroundAwareCardColors(),
        onClick = if (enabled) {
            { onToggle(!item.isHidden) }
        } else null,
        showIndication = enabled,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
                if (item.hasRootAccess || item.isHidden || item.appInfo == null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        if (item.isHidden) {
                            StatusTag(
                                label = stringResource(R.string.hideapps_badge),
                                backgroundColor = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer,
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

            Switch(
                checked = item.isHidden,
                enabled = enabled,
                onCheckedChange = onToggle,
            )
        }
    }
}
