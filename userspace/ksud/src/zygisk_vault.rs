#![allow(clippy::missing_errors_doc, clippy::must_use_candidate)]

//! Zygisk Vault: isolated per-module payload storage and stealth bridge links.
//!
//! When a Zygisk or Zygisk Next module is installed (regular or hot install),
//! `ksud` moves its `zygisk/*.so` payloads (and `zn_modules.txt` + referenced
//! libraries) out of `/data/adb/modules/<id>/` into an opaque `0700` slot under
//! `/data/adb/ksu/.zvlt/slots/<slot_id>/`, leaving the module's regular files
//! and `getModuleDir()` target intact for full compatibility.
//!
//! A `0600 root:root` bridge manifest (`vault.json`) is synced into the
//! `kazezygiskd` runtime directory carrying:
//! - `hidden_uids`: UIDs from Hideapps SU (when enabled) plus `vault_deny_uids`
//! - `links`: active module -> opaque vault slot mappings and per-module policy

use crate::defs::{KAZEZYGISK_WORK_DIR, MODULE_DIR, MODULE_UPDATE_DIR, WORKING_DIR};
use anyhow::{Context, Result, bail};
use const_format::concatcp;
use log::{info, warn};
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};
use std::fs::{self, Permissions};
use std::io::{Read, Write};
use std::os::unix::fs::{PermissionsExt, lchown};
use std::os::unix::net::UnixStream;
use std::path::{Path, PathBuf};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

const VAULT_ROOT: &str = concatcp!(WORKING_DIR, ".zvlt");
const VAULT_SLOTS_DIR: &str = concatcp!(WORKING_DIR, ".zvlt/slots");
const VAULT_REGISTRY_PATH: &str = concatcp!(WORKING_DIR, ".zvlt/registry.json");
const VAULT_SALT_PATH: &str = concatcp!(WORKING_DIR, ".zvlt/.salt");
const DAEMON_VAULT_PATH: &str = concatcp!(KAZEZYGISK_WORK_DIR, "/vault.json");

const DAEMON_ACTION_REFRESH_MODULES: u8 = 13;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VaultEntry {
    pub slot: String,
    pub policy: String,
    #[serde(default)]
    pub allow_uids: Vec<u32>,
    #[serde(default)]
    pub deny_uids: Vec<u32>,
    #[serde(default)]
    pub has_zygisk: bool,
    #[serde(default)]
    pub has_zn: bool,
    #[serde(default)]
    pub sha256: BTreeMap<String, String>,
    #[serde(default)]
    pub created_at: u64,
    #[serde(default)]
    pub updated_at: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VaultRegistry {
    pub version: u32,
    #[serde(default)]
    pub modules: BTreeMap<String, VaultEntry>,
}

impl Default for VaultRegistry {
    fn default() -> Self {
        Self {
            version: 1,
            modules: BTreeMap::new(),
        }
    }
}

#[derive(Debug, Clone, Serialize)]
struct DaemonVaultLink {
    id: String,
    slot_path: String,
    module_dir: String,
    policy: String,
    allow_uids: Vec<u32>,
    deny_uids: Vec<u32>,
}

#[derive(Debug, Clone, Serialize)]
struct DaemonVaultManifest {
    version: u32,
    hidden_uids: Vec<u32>,
    links: Vec<DaemonVaultLink>,
}

#[derive(Debug, Clone, Serialize)]
pub struct VaultSealReport {
    pub module_id: String,
    pub slot: String,
    pub policy: String,
    pub payload_count: usize,
    pub has_zygisk: bool,
    pub has_zn: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct VaultSyncReport {
    pub vault_enabled: bool,
    pub sealed: Vec<VaultSealReport>,
    pub pruned: Vec<String>,
    pub hidden_uid_count: usize,
    pub active_links: usize,
    pub daemon_refreshed: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct VaultVerifyIssue {
    pub scope: String,
    pub message: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct VaultVerifyReport {
    pub ok: bool,
    pub vault_enabled: bool,
    pub slot_count: usize,
    pub leaked_module_sos: Vec<String>,
    pub issues: Vec<VaultVerifyIssue>,
}

fn now_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_secs())
}

fn set_dir_private(path: &Path) -> Result<()> {
    fs::create_dir_all(path).with_context(|| format!("create {}", path.display()))?;
    fs::set_permissions(path, Permissions::from_mode(0o700))
        .with_context(|| format!("chmod 0700 {}", path.display()))?;
    let _ = lchown(path, Some(0), Some(0));
    Ok(())
}

fn write_private_file(path: &Path, content: &[u8]) -> Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent).with_context(|| format!("create {}", parent.display()))?;
    }
    let tmp = path.with_extension("tmp");
    {
        let mut f = fs::File::create(&tmp).with_context(|| format!("create {}", tmp.display()))?;
        f.write_all(content)
            .with_context(|| format!("write {}", tmp.display()))?;
        f.sync_all()?;
    }
    fs::set_permissions(&tmp, Permissions::from_mode(0o600))
        .with_context(|| format!("chmod 0600 {}", tmp.display()))?;
    let _ = lchown(&tmp, Some(0), Some(0));
    fs::rename(&tmp, path)
        .with_context(|| format!("rename {} -> {}", tmp.display(), path.display()))?;
    Ok(())
}

fn ensure_vault_dirs() -> Result<()> {
    set_dir_private(Path::new(VAULT_ROOT))?;
    set_dir_private(Path::new(VAULT_SLOTS_DIR))?;
    Ok(())
}

fn load_or_create_salt() -> Result<String> {
    ensure_vault_dirs()?;
    let path = Path::new(VAULT_SALT_PATH);
    if let Ok(existing) = fs::read_to_string(path) {
        let trimmed = existing.trim();
        if trimmed.len() >= 16 {
            return Ok(trimmed.to_owned());
        }
    }
    let mut buf = [0u8; 16];
    fs::File::open("/dev/urandom")
        .context("open /dev/urandom")?
        .read_exact(&mut buf)
        .context("read random vault salt")?;
    let mut hex = String::with_capacity(32);
    for b in buf {
        hex.push_str(&format!("{b:02x}"));
    }
    write_private_file(path, hex.as_bytes())?;
    Ok(hex)
}

fn compute_slot_id(salt: &str, module_id: &str) -> String {
    let digest = sha256::digest(format!("{salt}:{module_id}"));
    digest[..16].to_owned()
}

pub fn normalize_policy(policy: &str) -> Result<&'static str> {
    match policy.trim().to_ascii_lowercase().as_str() {
        "isolated" | "default" => Ok("isolated"),
        "system_only" | "system" => Ok("system_only"),
        "allowlist" | "allow" => Ok("allowlist"),
        "global" | "all" => Ok("global"),
        other => bail!(
            "Invalid vault policy '{other}' (expected isolated, system_only, allowlist, or global)"
        ),
    }
}

fn read_config_value(key: &str) -> Option<String> {
    let raw = fs::read_to_string(Path::new(KAZEZYGISK_WORK_DIR).join("config.prop")).ok()?;
    raw.lines()
        .rev()
        .filter_map(|line| line.split_once('='))
        .find(|(k, _)| k.trim() == key)
        .map(|(_, v)| v.trim().to_owned())
}

pub fn is_vault_enabled() -> bool {
    read_config_value("vault_enabled").is_none_or(|v| v != "0")
}

fn read_registry() -> VaultRegistry {
    let path = Path::new(VAULT_REGISTRY_PATH);
    let Ok(raw) = fs::read_to_string(path) else {
        return VaultRegistry::default();
    };
    serde_json::from_str(&raw).unwrap_or_else(|e| {
        warn!("Corrupt vault registry ({e}), resetting empty state");
        VaultRegistry::default()
    })
}

fn write_registry(reg: &VaultRegistry) -> Result<()> {
    ensure_vault_dirs()?;
    let json = serde_json::to_string_pretty(reg)?;
    write_private_file(Path::new(VAULT_REGISTRY_PATH), json.as_bytes())
}

fn sha256_file(path: &Path) -> Result<String> {
    let data = fs::read(path).with_context(|| format!("read {}", path.display()))?;
    Ok(sha256::digest(&data))
}

fn collect_hidden_uids() -> Vec<u32> {
    let mut uids = BTreeSet::new();

    if crate::hideapps::query_state().is_ok_and(|s| s.enabled)
        && let Ok(entries) = crate::hideapps::fetch_list()
    {
        for entry in entries {
            if entry.uid > 0 {
                uids.insert(entry.uid);
            }
        }
    }

    if let Some(raw) = read_config_value("vault_deny_uids") {
        for part in raw.split([',', ';', ' ']) {
            let trimmed = part.trim();
            if let Ok(uid) = trimmed.parse::<u32>()
                && uid > 0
            {
                uids.insert(uid);
            }
        }
    }

    uids.into_iter().collect()
}

pub fn sync_daemon_bridge() -> Result<usize> {
    let reg = read_registry();
    let hidden_uids = collect_hidden_uids();
    let mut links = Vec::new();

    for (id, entry) in &reg.modules {
        let slot_path = Path::new(VAULT_SLOTS_DIR).join(&entry.slot);
        if !slot_path.is_dir() {
            continue;
        }
        let module_dir = Path::new(MODULE_DIR).join(id);
        links.push(DaemonVaultLink {
            id: id.clone(),
            slot_path: slot_path.to_string_lossy().into_owned(),
            module_dir: module_dir.to_string_lossy().into_owned(),
            policy: entry.policy.clone(),
            allow_uids: entry.allow_uids.clone(),
            deny_uids: entry.deny_uids.clone(),
        });
    }

    let manifest = DaemonVaultManifest {
        version: 1,
        hidden_uids,
        links,
    };

    let work_dir = Path::new(KAZEZYGISK_WORK_DIR);
    if !work_dir.exists() {
        fs::create_dir_all(work_dir).with_context(|| format!("create {}", work_dir.display()))?;
        let _ = fs::set_permissions(work_dir, Permissions::from_mode(0o755));
    }

    let json = serde_json::to_string_pretty(&manifest)?;
    write_private_file(Path::new(DAEMON_VAULT_PATH), json.as_bytes())?;
    Ok(manifest.links.len())
}

pub fn sync_hidden_uids() -> Result<()> {
    let _ = sync_daemon_bridge()?;
    Ok(())
}

fn copy_and_hash(src: &Path, dst: &Path) -> Result<String> {
    if let Some(parent) = dst.parent() {
        set_dir_private(parent)?;
    }
    let data = fs::read(src).with_context(|| format!("read {}", src.display()))?;
    let hash = sha256::digest(&data);
    write_private_file(dst, &data)?;
    Ok(hash)
}

fn dir_has_zygisk_so(zygisk_dir: &Path) -> bool {
    fs::read_dir(zygisk_dir).ok().is_some_and(|entries| {
        entries.flatten().any(|e| {
            e.path().is_file()
                && e.path()
                    .extension()
                    .and_then(|s| s.to_str())
                    .is_some_and(|ext| ext == "so")
        })
    })
}

fn remove_dir_if_empty(dir: &Path) {
    if fs::read_dir(dir).is_ok_and(|mut it| it.next().is_none()) {
        let _ = fs::remove_dir(dir);
    }
}

/// Move a module's Zygisk / Zygisk Next payloads into its isolated Vault slot.
///
/// Returns `Ok(None)` when vaulting is disabled or the module has no Zygisk payload.
pub fn seal_module(module_id: &str, mod_dir: &Path) -> Result<Option<VaultSealReport>> {
    if !is_vault_enabled() {
        return Ok(None);
    }
    if matches!(module_id, "kazezygisk" | "zygisksu" | "nyazygisk") {
        return Ok(None);
    }

    let zygisk_dir = mod_dir.join("zygisk");
    let zn_file = mod_dir.join("zn_modules.txt");
    let has_zygisk_src = zygisk_dir.is_dir() && dir_has_zygisk_so(&zygisk_dir);
    let has_zn_src = zn_file.is_file();

    if !has_zygisk_src && !has_zn_src {
        return Ok(None);
    }

    ensure_vault_dirs()?;
    let salt = load_or_create_salt()?;
    let mut reg = read_registry();
    let prev = reg.modules.get(module_id).cloned();

    let slot = prev
        .as_ref()
        .map_or_else(|| compute_slot_id(&salt, module_id), |e| e.slot.clone());
    let policy = prev
        .as_ref()
        .map_or_else(|| "isolated".to_owned(), |e| e.policy.clone());
    let allow_uids = prev.as_ref().map_or_else(Vec::new, |e| e.allow_uids.clone());
    let deny_uids = prev.as_ref().map_or_else(Vec::new, |e| e.deny_uids.clone());
    let created_at = prev.as_ref().map_or_else(now_secs, |e| e.created_at);

    let slot_dir = Path::new(VAULT_SLOTS_DIR).join(&slot);
    let staging_dir = Path::new(VAULT_SLOTS_DIR).join(format!(".tmp_{slot}"));
    if staging_dir.exists() {
        let _ = fs::remove_dir_all(&staging_dir);
    }
    set_dir_private(&staging_dir)?;

    let mut sha_map = BTreeMap::new();
    let mut has_zygisk = false;
    let mut has_zn = false;
    let mut moved_files = Vec::new();

    if has_zygisk_src {
        let payload_dir = staging_dir.join("payload");
        set_dir_private(&payload_dir)?;
        for entry in fs::read_dir(&zygisk_dir)?.flatten() {
            let src = entry.path();
            if !src.is_file() {
                continue;
            }
            if src.extension().and_then(|s| s.to_str()) != Some("so") {
                continue;
            }
            let file_name = entry.file_name().to_string_lossy().into_owned();
            let dst = payload_dir.join(&file_name);
            let hash = copy_and_hash(&src, &dst)?;
            sha_map.insert(format!("payload/{file_name}"), hash);
            moved_files.push(src);
            has_zygisk = true;
        }
    }

    if has_zn_src {
        let zn_root = staging_dir.join("zn");
        let content = fs::read_to_string(&zn_file)
            .with_context(|| format!("read {}", zn_file.display()))?;
        let canon_mod = fs::canonicalize(mod_dir).unwrap_or_else(|_| mod_dir.to_path_buf());
        let mut manifest_lines = Vec::new();
        let mut copied_rel = BTreeSet::new();

        for line in content.lines() {
            let tokens: Vec<&str> = line.split_whitespace().collect();
            if tokens.len() < 2 {
                continue;
            }
            let lib_sub = tokens[tokens.len() - 1];
            let candidate = if lib_sub.starts_with('/') {
                PathBuf::from(lib_sub)
            } else {
                mod_dir.join(lib_sub)
            };
            let Ok(canon_lib) = fs::canonicalize(&candidate) else {
                continue;
            };
            if !canon_lib.starts_with(&canon_mod) || canon_lib == canon_mod {
                continue;
            }
            let Ok(rel) = canon_lib.strip_prefix(&canon_mod) else {
                continue;
            };
            let rel_str = rel.to_string_lossy().into_owned();
            if copied_rel.insert(rel_str.clone()) {
                let dst = zn_root.join(rel);
                let hash = copy_and_hash(&canon_lib, &dst)?;
                sha_map.insert(format!("zn/{rel_str}"), hash);
                if rel_str.starts_with("zygisk/") {
                    moved_files.push(canon_lib);
                }
            }
            let mut out_tokens = tokens[..tokens.len() - 1].to_vec();
            out_tokens.push(&rel_str);
            manifest_lines.push(out_tokens.join(" "));
            has_zn = true;
        }

        if has_zn {
            let manifest_content = format!("{}\n", manifest_lines.join("\n"));
            write_private_file(&staging_dir.join("zn_manifest"), manifest_content.as_bytes())?;
            moved_files.push(zn_file.clone());
        }
    }

    if !has_zygisk && !has_zn {
        let _ = fs::remove_dir_all(&staging_dir);
        return Ok(None);
    }

    // Swap staged slot into place atomically.
    if slot_dir.exists() {
        fs::remove_dir_all(&slot_dir).with_context(|| format!("replace {}", slot_dir.display()))?;
    }
    fs::rename(&staging_dir, &slot_dir)
        .with_context(|| format!("commit vault slot {}", slot_dir.display()))?;

    // Remove the original exposed payloads from /data/adb/modules/<id>/ only after commit.
    for path in moved_files {
        let _ = fs::remove_file(path);
    }
    if has_zygisk_src {
        remove_dir_if_empty(&zygisk_dir);
    }

    let payload_count = sha_map.len();
    reg.modules.insert(
        module_id.to_owned(),
        VaultEntry {
            slot: slot.clone(),
            policy: policy.clone(),
            allow_uids,
            deny_uids,
            has_zygisk,
            has_zn,
            sha256: sha_map,
            created_at,
            updated_at: now_secs(),
        },
    );
    write_registry(&reg)?;
    let _ = sync_daemon_bridge();

    info!("Vaulted module '{module_id}' -> slot {slot} (policy={policy}, files={payload_count})");
    Ok(Some(VaultSealReport {
        module_id: module_id.to_owned(),
        slot,
        policy,
        payload_count,
        has_zygisk,
        has_zn,
    }))
}

pub fn remove_module(module_id: &str) -> Result<()> {
    let mut reg = read_registry();
    if let Some(entry) = reg.modules.remove(module_id) {
        let slot_dir = Path::new(VAULT_SLOTS_DIR).join(&entry.slot);
        if slot_dir.exists() {
            let _ = fs::remove_dir_all(&slot_dir);
        }
        write_registry(&reg)?;
        let _ = sync_daemon_bridge();
        info!("Removed vault slot {} for module '{module_id}'", entry.slot);
    }
    Ok(())
}

pub fn restore_module(module_id: &str) -> Result<()> {
    let mut reg = read_registry();
    let Some(entry) = reg.modules.get(module_id).cloned() else {
        bail!("Module '{module_id}' is not in Zygisk Vault");
    };
    let slot_dir = Path::new(VAULT_SLOTS_DIR).join(&entry.slot);
    let mod_dir = Path::new(MODULE_DIR).join(module_id);
    if !mod_dir.is_dir() {
        bail!("Module directory {} does not exist", mod_dir.display());
    }

    let payload_dir = slot_dir.join("payload");
    if payload_dir.is_dir() {
        let target_dir = mod_dir.join("zygisk");
        fs::create_dir_all(&target_dir)?;
        fs::set_permissions(&target_dir, Permissions::from_mode(0o755))?;
        for item in fs::read_dir(&payload_dir)?.flatten() {
            let src = item.path();
            if src.is_file() {
                let dst = target_dir.join(item.file_name());
                fs::copy(&src, &dst)?;
                fs::set_permissions(&dst, Permissions::from_mode(0o644))?;
            }
        }
    }

    let zn_manifest = slot_dir.join("zn_manifest");
    if zn_manifest.is_file() {
        fs::copy(&zn_manifest, mod_dir.join("zn_modules.txt"))?;
        let zn_root = slot_dir.join("zn");
        if zn_root.is_dir() {
            for rel in entry.sha256.keys() {
                if let Some(sub) = rel.strip_prefix("zn/") {
                    let src = zn_root.join(sub);
                    let dst = mod_dir.join(sub);
                    if src.is_file() {
                        if let Some(parent) = dst.parent() {
                            fs::create_dir_all(parent)?;
                        }
                        fs::copy(&src, &dst)?;
                    }
                }
            }
        }
    }

    let _ = fs::remove_dir_all(&slot_dir);
    reg.modules.remove(module_id);
    write_registry(&reg)?;
    let _ = sync_daemon_bridge();
    let _ = notify_daemon_refresh();
    Ok(())
}

pub fn set_policy(
    module_id: &str,
    policy: &str,
    allow_uids: Option<Vec<u32>>,
    deny_uids: Option<Vec<u32>>,
) -> Result<()> {
    let norm = normalize_policy(policy)?;
    let mut reg = read_registry();
    let Some(entry) = reg.modules.get_mut(module_id) else {
        bail!("Module '{module_id}' is not in Zygisk Vault");
    };
    entry.policy = norm.to_owned();
    if let Some(allow) = allow_uids {
        let dedup: BTreeSet<u32> = allow.into_iter().filter(|&u| u > 0).collect();
        entry.allow_uids = dedup.into_iter().collect();
    }
    if let Some(deny) = deny_uids {
        let dedup: BTreeSet<u32> = deny.into_iter().filter(|&u| u > 0).collect();
        entry.deny_uids = dedup.into_iter().collect();
    }
    entry.updated_at = now_secs();
    write_registry(&reg)?;
    let _ = sync_daemon_bridge();
    let _ = notify_daemon_refresh();
    Ok(())
}

pub fn notify_daemon_refresh() -> bool {
    let mut ok_any = false;
    for sock_name in ["cp64.sock", "cp32.sock"] {
        let sock_path = Path::new(KAZEZYGISK_WORK_DIR).join(sock_name);
        if !sock_path.exists() {
            continue;
        }
        let Ok(mut stream) = UnixStream::connect(&sock_path) else {
            continue;
        };
        let _ = stream.set_read_timeout(Some(Duration::from_secs(2)));
        let _ = stream.set_write_timeout(Some(Duration::from_secs(2)));
        if stream.write_all(&[DAEMON_ACTION_REFRESH_MODULES]).is_err() {
            continue;
        }
        let mut ack = [0u8; 1];
        if stream.read_exact(&mut ack).is_ok() && ack[0] == 1 {
            ok_any = true;
        }
    }
    ok_any
}

pub fn sync_all() -> Result<VaultSyncReport> {
    let enabled = is_vault_enabled();
    let mut sealed = Vec::new();
    let mut pruned = Vec::new();

    if enabled {
        ensure_vault_dirs()?;
        // Seal any un-vaulted module under live modules/ first, then modules_update/.
        for root in [MODULE_DIR, MODULE_UPDATE_DIR] {
            let Ok(entries) = fs::read_dir(root) else {
                continue;
            };
            for entry in entries.flatten() {
                let path = entry.path();
                if !path.is_dir() {
                    continue;
                }
                let id = entry.file_name().to_string_lossy().into_owned();
                match seal_module(&id, &path) {
                    Ok(Some(rep)) => sealed.push(rep),
                    Ok(None) => {}
                    Err(e) => warn!("Vault seal failed for '{id}': {e:#}"),
                }
            }
        }
    }

    // Prune orphaned vault entries whose module directory no longer exists anywhere.
    let mut reg = read_registry();
    let orphan_ids: Vec<String> = reg
        .modules
        .keys()
        .filter(|id| {
            !Path::new(MODULE_DIR).join(id).is_dir()
                && !Path::new(MODULE_UPDATE_DIR).join(id).is_dir()
        })
        .cloned()
        .collect();
    for id in orphan_ids {
        if let Some(entry) = reg.modules.remove(&id) {
            let _ = fs::remove_dir_all(Path::new(VAULT_SLOTS_DIR).join(&entry.slot));
            pruned.push(id);
        }
    }
    if !pruned.is_empty() {
        write_registry(&reg)?;
    }

    let active_links = sync_daemon_bridge()?;
    let hidden_uid_count = collect_hidden_uids().len();
    let daemon_refreshed = notify_daemon_refresh();

    Ok(VaultSyncReport {
        vault_enabled: enabled,
        sealed,
        pruned,
        hidden_uid_count,
        active_links,
        daemon_refreshed,
    })
}

pub fn list_json() -> Result<serde_json::Value> {
    let reg = read_registry();
    let hidden_uids = collect_hidden_uids();
    let modules: Vec<serde_json::Value> = reg
        .modules
        .iter()
        .map(|(id, entry)| {
            let slot_dir = Path::new(VAULT_SLOTS_DIR).join(&entry.slot);
            serde_json::json!({
                "id": id,
                "slot": entry.slot,
                "slot_exists": slot_dir.is_dir(),
                "policy": entry.policy,
                "allow_uids": entry.allow_uids,
                "deny_uids": entry.deny_uids,
                "has_zygisk": entry.has_zygisk,
                "has_zn": entry.has_zn,
                "payload_count": entry.sha256.len(),
                "updated_at": entry.updated_at,
            })
        })
        .collect();
    Ok(serde_json::json!({
        "vault_enabled": is_vault_enabled(),
        "vault_root": VAULT_ROOT,
        "bridge_manifest": DAEMON_VAULT_PATH,
        "hidden_uids": hidden_uids,
        "count": modules.len(),
        "modules": modules,
    }))
}

pub fn verify_report() -> VaultVerifyReport {
    let enabled = is_vault_enabled();
    let reg = read_registry();
    let mut issues = Vec::new();
    let mut leaked_module_sos = Vec::new();

    for (id, entry) in &reg.modules {
        let slot_dir = Path::new(VAULT_SLOTS_DIR).join(&entry.slot);
        if !slot_dir.is_dir() {
            issues.push(VaultVerifyIssue {
                scope: id.clone(),
                message: format!("missing vault slot {}", entry.slot),
            });
            continue;
        }
        if let Ok(meta) = fs::metadata(&slot_dir)
            && meta.permissions().mode() & 0o077 != 0
        {
            issues.push(VaultVerifyIssue {
                scope: id.clone(),
                message: "vault slot permissions are wider than 0700".to_owned(),
            });
        }
        for (rel, expected_hash) in &entry.sha256 {
            let file_path = slot_dir.join(rel);
            match sha256_file(&file_path) {
                Ok(got) if got == *expected_hash => {}
                Ok(_) => issues.push(VaultVerifyIssue {
                    scope: format!("{id}:{rel}"),
                    message: "SHA-256 mismatch".to_owned(),
                }),
                Err(e) => issues.push(VaultVerifyIssue {
                    scope: format!("{id}:{rel}"),
                    message: format!("unreadable payload: {e}"),
                }),
            }
        }
    }

    if enabled && let Ok(entries) = fs::read_dir(MODULE_DIR) {
        for entry in entries.flatten() {
            let mod_dir = entry.path();
            if !mod_dir.is_dir() {
                continue;
            }
            let zdir = mod_dir.join("zygisk");
            if zdir.is_dir() && dir_has_zygisk_so(&zdir) {
                leaked_module_sos.push(zdir.to_string_lossy().into_owned());
            }
            let zn = mod_dir.join("zn_modules.txt");
            if zn.is_file() {
                leaked_module_sos.push(zn.to_string_lossy().into_owned());
            }
        }
    }

    let bridge_path = Path::new(DAEMON_VAULT_PATH);
    if !bridge_path.is_file() {
        issues.push(VaultVerifyIssue {
            scope: "vault.json".to_owned(),
            message: "daemon bridge manifest is missing".to_owned(),
        });
    } else if let Ok(meta) = fs::metadata(bridge_path)
        && meta.permissions().mode() & 0o077 != 0
    {
        issues.push(VaultVerifyIssue {
            scope: "vault.json".to_owned(),
            message: "vault.json permissions are wider than 0600".to_owned(),
        });
    }

    let ok = issues.is_empty() && leaked_module_sos.is_empty();
    VaultVerifyReport {
        ok,
        vault_enabled: enabled,
        slot_count: reg.modules.len(),
        leaked_module_sos,
        issues,
    }
}
