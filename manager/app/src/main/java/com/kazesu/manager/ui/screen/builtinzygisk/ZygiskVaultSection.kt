package com.kazesu.manager.ui.screen.builtinzygisk

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kazesu.manager.R
import com.kazesu.manager.data.model.Module
import com.kazesu.manager.ui.component.material.SegmentedColumn
import com.kazesu.manager.ui.component.material.SegmentedListItem
import com.kazesu.manager.ui.component.material.SegmentedSwitchItem
import com.kazesu.manager.ui.component.miuix.AppCard
import com.kazesu.manager.ui.util.VaultModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixHorizontalDivider
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme as miuixColors
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles as miuixTextStyles

data class VaultCallbacks(
    val onToggleVaultEnabled: (Boolean) -> Unit,
    val onSyncVault: () -> Unit,
    val onVerifyVault: () -> Unit,
    val onAddModuleZip: () -> Unit,
    val onOpenHideapps: () -> Unit,
    val onToggleExpand: (String) -> Unit,
    val onToggleModuleEnabled: (String, Boolean) -> Unit,
    val onSetPolicy: (String, String, List<Int>?, List<Int>?) -> Unit,
    val onIsolateModule: (String) -> Unit,
    val onRestoreModule: (String) -> Unit,
    val onDeleteModule: (String) -> Unit,
)

private val VAULT_POLICIES = listOf("isolated", "system_only", "allowlist", "global")

@Composable
private fun policyLabel(policy: String): String = when (policy) {
    "system_only" -> stringResource(R.string.vault_policy_system_only)
    "allowlist" -> stringResource(R.string.vault_policy_allowlist)
    "global" -> stringResource(R.string.vault_policy_global)
    else -> stringResource(R.string.vault_policy_isolated)
}

@Composable
internal fun ZygiskVaultMaterialSection(
    uiState: BuiltinZygiskUiState,
    callbacks: VaultCallbacks,
) {
    val vault = uiState.vaultState
    val verify = uiState.vaultVerify
    val vaultedIds = remember(vault.modules) { vault.modules.map { it.id }.toSet() }
    val unvaulted = remember(uiState.zygiskModules, vaultedIds) {
        uiState.zygiskModules.filter {
            it.id !in vaultedIds && !it.suppressedByBuiltin &&
                it.id != "kazezygisk" && it.id != "zygisksu" && it.id != "nyazygisk"
        }
    }

    var uidPickerTarget by remember { mutableStateOf<Pair<VaultModule, Boolean>?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<VaultModule?>(null) }

    uidPickerTarget?.let { (mod, isAllow) ->
        VaultUidPickerDialog(
            title = stringResource(
                if (isAllow) R.string.vault_pick_allow_title else R.string.vault_pick_deny_title,
                mod.name
            ),
            initialUids = if (isAllow) mod.allowUids else mod.denyUids,
            onDismiss = { uidPickerTarget = null },
            onSave = { selected ->
                uidPickerTarget = null
                if (isAllow) {
                    callbacks.onSetPolicy(mod.id, "allowlist", selected, null)
                } else {
                    callbacks.onSetPolicy(mod.id, mod.policy, null, selected)
                }
            }
        )
    }

    deleteConfirmTarget?.let { mod ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text(stringResource(R.string.vault_delete_title)) },
            text = { Text(stringResource(R.string.vault_delete_message, mod.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteConfirmTarget = null
                    callbacks.onDeleteModule(mod.id)
                }) {
                    Text(stringResource(R.string.vault_action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    Icons.Filled.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.vault_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            val ok = verify?.ok == true
            val badgeText = when {
                !uiState.config.vaultEnabled -> stringResource(R.string.vault_status_off)
                verify == null -> stringResource(R.string.vault_status_unknown)
                ok -> stringResource(R.string.vault_status_verified)
                else -> stringResource(R.string.vault_status_issues)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        when {
                            !uiState.config.vaultEnabled -> MaterialTheme.colorScheme.surfaceContainerHighest
                            ok -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.errorContainer
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        !uiState.config.vaultEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                        ok -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onErrorContainer
                    }
                )
            }
        }

        Text(
            text = stringResource(R.string.vault_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SegmentedColumn(
            modifier = Modifier.fillMaxWidth(),
            content = buildList {
                add {
                    SegmentedSwitchItem(
                        title = stringResource(R.string.vault_auto_isolate),
                        summary = stringResource(R.string.vault_auto_isolate_summary),
                        checked = uiState.config.vaultEnabled,
                        onCheckedChange = callbacks.onToggleVaultEnabled,
                    )
                }
                add {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VaultStatChip(
                            label = stringResource(R.string.vault_stat_slots, vault.modules.size),
                            modifier = Modifier.weight(1f),
                        )
                        VaultStatChip(
                            label = stringResource(R.string.vault_stat_hidden, vault.hiddenUids.size),
                            modifier = Modifier.weight(1f),
                        )
                        VaultStatChip(
                            label = stringResource(R.string.vault_stat_leaked, verify?.leakedModuleSos?.size ?: 0),
                            isAlert = (verify?.leakedModuleSos?.isNotEmpty() == true),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                add {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = callbacks.onAddModuleZip,
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.vaultBusy,
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.vault_action_add_zip), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = callbacks.onOpenHideapps,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.vault_action_hidden_apps), maxLines = 1)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = callbacks.onSyncVault,
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.vaultBusy,
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.vault_action_sync), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = callbacks.onVerifyVault,
                                modifier = Modifier.weight(1f),
                                enabled = !uiState.vaultBusy,
                            ) {
                                Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.vault_action_verify), maxLines = 1)
                            }
                        }
                    }
                }
                if (vault.modules.isEmpty()) {
                    add {
                        SegmentedListItem(
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.vault_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        )
                    }
                } else {
                    vault.modules.forEach { mod ->
                        val expanded = uiState.expandedVaultId == mod.id
                        add {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                SegmentedListItem(
                                    onClick = { callbacks.onToggleExpand(mod.id) },
                                    leadingContent = {
                                        Icon(
                                            Icons.Filled.Lock,
                                            contentDescription = null,
                                            tint = if (mod.enabled && mod.slotExists) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outline
                                            }
                                        )
                                    },
                                    headlineContent = {
                                        Text(
                                            text = mod.name,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    supportingContent = {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "${mod.id} · ${policyLabel(mod.policy)} · ${mod.payloadCount} file(s)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = "slot #${mod.slot}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    },
                                    trailingContent = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Switch(
                                                checked = mod.enabled,
                                                onCheckedChange = { callbacks.onToggleModuleEnabled(mod.id, it) },
                                                enabled = !uiState.vaultBusy,
                                            )
                                            Icon(
                                                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                )
                                AnimatedVisibility(visible = expanded) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.vault_policy_title),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            VAULT_POLICIES.forEach { p ->
                                                FilterChip(
                                                    selected = mod.policy == p,
                                                    onClick = { callbacks.onSetPolicy(mod.id, p, null, null) },
                                                    label = {
                                                        Text(
                                                            policyLabel(p),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            maxLines = 1,
                                                        )
                                                    },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = { uidPickerTarget = mod to true },
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text(
                                                    stringResource(R.string.vault_allow_uids, mod.allowUids.size),
                                                    maxLines = 1,
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { uidPickerTarget = mod to false },
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text(
                                                    stringResource(R.string.vault_deny_uids, mod.denyUids.size),
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = { callbacks.onRestoreModule(mod.id) },
                                                modifier = Modifier.weight(1f),
                                                enabled = !uiState.vaultBusy,
                                            ) {
                                                Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.vault_action_restore), maxLines = 1)
                                            }
                                            OutlinedButton(
                                                onClick = { deleteConfirmTarget = mod },
                                                modifier = Modifier.weight(1f),
                                                enabled = !uiState.vaultBusy,
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = MaterialTheme.colorScheme.error
                                                ),
                                            ) {
                                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.vault_action_delete), maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (unvaulted.isNotEmpty()) {
                    add {
                        SegmentedListItem(
                            headlineContent = {
                                Text(
                                    text = stringResource(R.string.vault_unvaulted_title, unvaulted.size),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                        )
                    }
                    unvaulted.forEach { mod: Module ->
                        add {
                            SegmentedListItem(
                                headlineContent = { Text(mod.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(mod.id, style = MaterialTheme.typography.bodySmall) },
                                trailingContent = {
                                    FilledTonalButton(
                                        onClick = { callbacks.onIsolateModule(mod.id) },
                                        enabled = !uiState.vaultBusy,
                                    ) {
                                        Text(stringResource(R.string.vault_action_isolate))
                                    }
                                }
                            )
                        }
                    }
                }
            }
        )
    }
}

@Composable
internal fun ZygiskVaultMiuixSection(
    uiState: BuiltinZygiskUiState,
    callbacks: VaultCallbacks,
) {
    val vault = uiState.vaultState
    val verify = uiState.vaultVerify
    val vaultedIds = remember(vault.modules) { vault.modules.map { it.id }.toSet() }
    val unvaulted = remember(uiState.zygiskModules, vaultedIds) {
        uiState.zygiskModules.filter {
            it.id !in vaultedIds && !it.suppressedByBuiltin &&
                it.id != "kazezygisk" && it.id != "zygisksu" && it.id != "nyazygisk"
        }
    }
    var uidPickerTarget by remember { mutableStateOf<Pair<VaultModule, Boolean>?>(null) }

    uidPickerTarget?.let { (mod, isAllow) ->
        VaultUidPickerDialog(
            title = stringResource(
                if (isAllow) R.string.vault_pick_allow_title else R.string.vault_pick_deny_title,
                mod.name
            ),
            initialUids = if (isAllow) mod.allowUids else mod.denyUids,
            onDismiss = { uidPickerTarget = null },
            onSave = { selected ->
                uidPickerTarget = null
                if (isAllow) {
                    callbacks.onSetPolicy(mod.id, "allowlist", selected, null)
                } else {
                    callbacks.onSetPolicy(mod.id, mod.policy, null, selected)
                }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MiuixText(
            text = stringResource(R.string.vault_title),
            style = miuixTextStyles.title4,
            color = miuixColors.primary,
            modifier = Modifier.padding(start = 12.dp),
        )
        MiuixText(
            text = stringResource(R.string.vault_subtitle),
            style = miuixTextStyles.footnote1,
            color = miuixColors.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 12.dp),
        )
        AppCard(modifier = Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = stringResource(R.string.vault_auto_isolate),
                summary = stringResource(R.string.vault_auto_isolate_summary),
                checked = uiState.config.vaultEnabled,
                onCheckedChange = callbacks.onToggleVaultEnabled,
            )
            MiuixHorizontalDivider()
            BasicComponent(
                title = "${stringResource(R.string.vault_stat_slots, vault.modules.size)} · ${stringResource(R.string.vault_stat_hidden, vault.hiddenUids.size)}",
                summary = stringResource(R.string.vault_stat_leaked, verify?.leakedModuleSos?.size ?: 0),
            )
            MiuixHorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MiuixTextButton(
                    text = stringResource(R.string.vault_action_add_zip),
                    onClick = callbacks.onAddModuleZip,
                    modifier = Modifier.weight(1f),
                )
                MiuixTextButton(
                    text = stringResource(R.string.vault_action_sync),
                    onClick = callbacks.onSyncVault,
                    modifier = Modifier.weight(1f),
                )
                MiuixTextButton(
                    text = stringResource(R.string.vault_action_verify),
                    onClick = callbacks.onVerifyVault,
                    modifier = Modifier.weight(1f),
                )
            }
            MiuixHorizontalDivider()
            BasicComponent(
                title = stringResource(R.string.vault_action_hidden_apps),
                summary = stringResource(R.string.vault_stat_hidden, vault.hiddenUids.size),
                onClick = callbacks.onOpenHideapps,
            )
            vault.modules.forEach { mod ->
                MiuixHorizontalDivider()
                SwitchPreference(
                    title = mod.name,
                    summary = "slot #${mod.slot} · ${policyLabel(mod.policy)} · ${mod.payloadCount}",
                    checked = mod.enabled,
                    onCheckedChange = { callbacks.onToggleModuleEnabled(mod.id, it) },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MiuixTextButton(
                        text = policyLabel(mod.policy),
                        onClick = {
                            val next = VAULT_POLICIES[(VAULT_POLICIES.indexOf(mod.policy) + 1) % VAULT_POLICIES.size]
                            callbacks.onSetPolicy(mod.id, next, null, null)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    MiuixTextButton(
                        text = stringResource(R.string.vault_allow_uids, mod.allowUids.size),
                        onClick = { uidPickerTarget = mod to true },
                        modifier = Modifier.weight(1f),
                    )
                    MiuixTextButton(
                        text = stringResource(R.string.vault_action_restore),
                        onClick = { callbacks.onRestoreModule(mod.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (unvaulted.isNotEmpty()) {
                unvaulted.forEach { mod ->
                    MiuixHorizontalDivider()
                    BasicComponent(
                        title = "${mod.name} (${stringResource(R.string.vault_action_isolate)})",
                        summary = mod.id,
                        onClick = { callbacks.onIsolateModule(mod.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultStatChip(
    label: String,
    modifier: Modifier = Modifier,
    isAlert: Boolean = false,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isAlert) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isAlert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private data class InstalledAppEntry(
    val uid: Int,
    val label: String,
    val packageName: String,
)

@Composable
private fun VaultUidPickerDialog(
    title: String,
    initialUids: List<Int>,
    onDismiss: () -> Unit,
    onSave: (List<Int>) -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
    var selected by remember { mutableStateOf(initialUids.toSet()) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
                .filter { it.uid >= 10000 && (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .groupBy { it.uid }
                .map { (uid, list) ->
                    val first = list.first()
                    val label = runCatching { pm.getApplicationLabel(first).toString() }.getOrDefault(first.packageName)
                    InstalledAppEntry(uid = uid, label = label, packageName = first.packageName)
                }
                .sortedBy { it.label.lowercase() }
        }
    }

    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter {
            it.label.lowercase().contains(q) ||
                it.packageName.lowercase().contains(q) ||
                it.uid.toString().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.vault_search_apps)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(filtered, key = { it.uid }) { app ->
                        val checked = app.uid in selected
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (checked) selected - app.uid else selected + app.uid
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selected = if (it) selected + app.uid else selected - app.uid
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${app.packageName} · UID ${app.uid}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selected.sorted()) }) {
                Text(stringResource(R.string.vault_action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}
