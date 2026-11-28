package com.kazesu.manager.ui.screen.hideapps

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kazesu.manager.Natives
import com.kazesu.manager.R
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

@OptIn(ExperimentalLayoutApi::class)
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
                title = { Text(customText(CustomTextKey.PAGE_HIDEAPPS)) },
                navigationIcon = { TopBarBackButton(onClick = actions.onBack) },
                actions = {
                    IconButton(onClick = actions.onRefresh) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.hideapps_refresh),
                        )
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
                                    text = stringResource(R.string.hideapps_summary),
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
                                    val active = state.isEnabled && (state.flags and spec.flag) != 0
                                    StatusTag(
                                        label = stringResource(spec.shortLabelRes),
                                        backgroundColor = if (active) colors.primaryContainer else colors.surfaceVariant,
                                        contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    )
                                }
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
                            content = HideappsLayerBadgeSpec.ALL.map { spec ->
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
                            HideappsFilter.USER to R.string.hideapps_filter_user,
                            HideappsFilter.SYSTEM to R.string.hideapps_filter_system,
                        ).forEach { (filter, labelRes) ->
                            val label = if (filter == HideappsFilter.HIDDEN) {
                                "${stringResource(labelRes)} (${state.hiddenCount})"
                            } else {
                                stringResource(labelRes)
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
                        onToggle = { checked -> actions.onToggleApp(item, checked) },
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
    }
}

@Composable
private fun HideappRowMaterial(
    item: HideappItem,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
                if (item.hasRootAccess || item.isHidden || item.appInfo == null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        if (item.isHidden) {
                            StatusTag(
                                label = stringResource(R.string.hideapps_badge),
                                backgroundColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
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

            Switch(
                checked = item.isHidden,
                enabled = enabled,
                onCheckedChange = onToggle,
            )
        }
    }
}

internal data class HideappsLayerBadgeSpec(
    val flag: Int,
    val shortLabelRes: Int,
    val titleRes: Int,
    val descRes: Int,
) {
    companion object {
        val ALL = listOf(
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_SUPERCALL_BLACKOUT,
                shortLabelRes = R.string.hideapps_layer_supercall_short,
                titleRes = R.string.hideapps_layer_supercall_title,
                descRes = R.string.hideapps_layer_supercall_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_VFS_AUTO_HIDE,
                shortLabelRes = R.string.hideapps_layer_vfs_short,
                titleRes = R.string.hideapps_layer_vfs_title,
                descRes = R.string.hideapps_layer_vfs_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_MOUNT_FORCE_HIDE,
                shortLabelRes = R.string.hideapps_layer_mount_short,
                titleRes = R.string.hideapps_layer_mount_title,
                descRes = R.string.hideapps_layer_mount_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_SELINUX_MASK,
                shortLabelRes = R.string.hideapps_layer_selinux_short,
                titleRes = R.string.hideapps_layer_selinux_title,
                descRes = R.string.hideapps_layer_selinux_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_PROC_UID_HIDE,
                shortLabelRes = R.string.hideapps_layer_proc_short,
                titleRes = R.string.hideapps_layer_proc_title,
                descRes = R.string.hideapps_layer_proc_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_CMDLINE_SANITIZE,
                shortLabelRes = R.string.hideapps_layer_cmdline_short,
                titleRes = R.string.hideapps_layer_cmdline_title,
                descRes = R.string.hideapps_layer_cmdline_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_COVER_ISOLATED,
                shortLabelRes = R.string.hideapps_layer_isolated_short,
                titleRes = R.string.hideapps_layer_isolated_title,
                descRes = R.string.hideapps_layer_isolated_desc,
            ),
        )
    }
}
