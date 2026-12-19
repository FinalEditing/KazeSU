//! Hideapps SU userspace CLI, diagnostics, and NoMount reconciliation bridge.
//!
//! Communicates directly with the kernel `KSU_EXTENSION_HIDEAPPS` handler
//! (`KSU_IOCTL_EXTENSION`), which persists `/data/adb/ksu/.hideapps`.

use anyhow::{Context, Result, bail};
use serde::Serialize;
use std::collections::BTreeSet;
use std::ffi::CString;
use std::fs;
use std::path::Path;
use std::process::Command;

use crate::{defs, ksu_uapi, ksucalls, nomount, prop_sanitize};
use crate::extension_id::ExtensionId;

const NOMOUNT_TRACK_PATH: &str = "/data/adb/ksu/.hideapps_nomount_uids";
const CLOAK_TRACK_PATH: &str = "/data/adb/ksu/.hideapps_auto_cloaked";

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum HideappProfile {
    Global = 0,
    Banking = 1,
    Gaming = 2,
    Light = 3,
    Custom = 4,
}

impl HideappProfile {
    pub fn from_u32(val: u32) -> Self {
        match val {
            x if x == ksu_uapi::KSU_HIDEAPP_PROFILE_BANKING => Self::Banking,
            x if x == ksu_uapi::KSU_HIDEAPP_PROFILE_GAMING => Self::Gaming,
            x if x == ksu_uapi::KSU_HIDEAPP_PROFILE_LIGHT => Self::Light,
            x if x == ksu_uapi::KSU_HIDEAPP_PROFILE_CUSTOM => Self::Custom,
            _ => Self::Global,
        }
    }

    pub fn from_name(name: &str) -> Result<Self> {
        match name.trim().to_ascii_lowercase().as_str() {
            "global" | "default" => Ok(Self::Global),
            "banking" | "strict" => Ok(Self::Banking),
            "game" | "gaming" | "anticheat" | "anti-cheat" => Ok(Self::Gaming),
            "light" | "minimal" => Ok(Self::Light),
            "custom" => Ok(Self::Custom),
            other => bail!(
                "Unknown profile '{other}' (expected global, banking, game, light, or custom)"
            ),
        }
    }

    pub fn as_u32(self) -> u32 {
        self as u32
    }

    pub fn as_str(self) -> &'static str {
        match self {
            Self::Global => "global",
            Self::Banking => "banking",
            Self::Gaming => "gaming",
            Self::Light => "light",
            Self::Custom => "custom",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct HideappEntry {
    pub package: String,
    pub uid: u32,
    pub profile: u32,
    pub flags: u32,
    pub effective_flags: u32,
}

#[derive(Debug, Clone, Serialize)]
pub struct HideappsState {
    pub supported: bool,
    pub enabled: bool,
    pub count: u32,
    pub flags: u32,
    pub uapi_version: u32,
    pub supported_flags: u32,
    pub custom_path_count: u32,
    pub cloak_pkg_count: u32,
    pub active_vfs_inodes: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct HideappAuditReport {
    pub target: String,
    pub uid: u32,
    pub hidden: bool,
    pub isolated: bool,
    pub manager: bool,
    pub custom_policy: bool,
    pub profile: String,
    pub effective_flags: u32,
    pub nomount_bypass: bool,
    pub live_task_tif: bool,
    pub vfs_marked: bool,
    pub companion_cloak: bool,
    pub live_pids: Vec<i32>,
    pub maps_scan_scope: String,
    pub leaked_mounts: Vec<String>,
    pub leaked_maps: Vec<String>,
    pub passed: bool,
}

pub fn query_state() -> Result<HideappsState> {
    let ext = ksucalls::get_extension(ExtensionId::Hideapps as u32)
        .unwrap_or_else(|_| ksucalls::unknown_extension_state());
    if !ext.supported {
        return Ok(HideappsState {
            supported: false,
            enabled: false,
            count: 0,
            flags: 0,
            uapi_version: 0,
            supported_flags: 0,
            custom_path_count: 0,
            cloak_pkg_count: 0,
            active_vfs_inodes: 0,
        });
    }

    let mut meta = ksu_uapi::ksu_hideapps_meta {
        uapi_version: 0,
        supported_flags: 0,
        global_flags: 0,
        enabled: 0,
        app_count: 0,
        custom_path_count: 0,
        cloak_pkg_count: 0,
        active_vfs_inodes: 0,
    };
    let mut meta_cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_GET_META,
        flags: 0,
        uid: 0,
        buf_size: std::mem::size_of::<ksu_uapi::ksu_hideapps_meta>() as u32,
        arg: (&raw mut meta) as u64,
    };
    let meta_res = unsafe { ksucalls::hideapps_io(&raw mut meta_cmd) };
    if meta_res.is_ok() && meta.uapi_version > 0 {
        return Ok(HideappsState {
            supported: true,
            enabled: meta.enabled != 0,
            count: meta.app_count,
            flags: meta.global_flags,
            uapi_version: meta.uapi_version,
            supported_flags: meta.supported_flags,
            custom_path_count: meta.custom_path_count,
            cloak_pkg_count: meta.cloak_pkg_count,
            active_vfs_inodes: meta.active_vfs_inodes,
        });
    }

    // Legacy fallback on kernels before ABI v3
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_GET_STATE,
        flags: 0,
        uid: 0,
        buf_size: 0,
        arg: 0,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }

    Ok(HideappsState {
        supported: true,
        enabled: cmd.buf_size != 0,
        count: cmd.uid,
        flags: cmd.flags,
        uapi_version: 2,
        supported_flags: 0x7F,
        custom_path_count: 0,
        cloak_pkg_count: 0,
        active_vfs_inodes: 0,
    })
}

fn fetch_io_string(op: u32, sub_op: u32) -> Result<String> {
    let mut size_cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op,
        flags: 0,
        uid: sub_op,
        buf_size: 0,
        arg: 0,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut size_cmd)?;
    }

    if size_cmd.uid == 0 || size_cmd.buf_size <= 1 {
        return Ok(String::new());
    }

    let cap = (size_cmd.buf_size as usize).clamp(64, 128 * 1024);
    let mut buf = vec![0u8; cap];
    let mut list_cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op,
        flags: 0,
        uid: sub_op,
        buf_size: cap as u32,
        arg: buf.as_mut_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut list_cmd)?;
    }

    let used = (list_cmd.buf_size as usize).min(buf.len());
    Ok(String::from_utf8_lossy(&buf[..used]).into_owned())
}

fn parse_list_v2(text: &str) -> Vec<HideappEntry> {
    let mut out = Vec::new();
    for line in text.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let mut parts = trimmed.split('\t');
        let Some(pkg) = parts.next() else {
            continue;
        };
        let uid = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(0);
        let profile = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(0);
        let flags = parts.next().and_then(|s| s.parse::<u32>().ok()).unwrap_or(0);
        let effective_flags = parts
            .next()
            .and_then(|s| s.parse::<u32>().ok())
            .unwrap_or(ksu_uapi::KSU_HIDEAPP_FLAGS_DEFAULT);
        out.push(HideappEntry {
            package: pkg.to_owned(),
            uid,
            profile,
            flags,
            effective_flags,
        });
    }
    out
}

pub fn fetch_list() -> Result<Vec<HideappEntry>> {
    if let Ok(text) = fetch_io_string(ksu_uapi::KSU_HIDEAPPS_IO_OP_LIST_V2, 0) {
        return Ok(parse_list_v2(&text));
    }

    let text = fetch_io_string(ksu_uapi::KSU_HIDEAPPS_IO_OP_LIST, 0)?;
    Ok(parse_list_v2(&text))
}

fn discover_user_ids() -> Vec<u32> {
    let mut ids = BTreeSet::new();
    ids.insert(0);
    if let Ok(entries) = fs::read_dir("/data/user") {
        for entry in entries.flatten() {
            if let Ok(uid) = entry.file_name().to_string_lossy().parse::<u32>() {
                ids.insert(uid);
            }
        }
    }
    ids.into_iter().collect()
}

fn force_stop_package_all_users(package: &str, user_ids: &[u32]) {
    for &user_id in user_ids {
        let user_str = user_id.to_string();
        let _ = Command::new("/system/bin/am")
            .args(["force-stop", "--user", &user_str, package])
            .status();
    }
}

fn load_tracked_nomount_uids() -> Vec<u32> {
    let Ok(raw) = fs::read_to_string(NOMOUNT_TRACK_PATH) else {
        return Vec::new();
    };
    raw.lines()
        .filter_map(|line| line.trim().parse::<u32>().ok())
        .collect()
}

fn save_tracked_nomount_uids(uids: &[u32]) {
    let _ = fs::create_dir_all(defs::WORKING_DIR);
    let body: String = uids.iter().map(|u| format!("{u}\n")).collect();
    let _ = fs::write(NOMOUNT_TRACK_PATH, body);
}

/// Bidirectionally reconcile NoMount UID exclusions with currently hidden apps.
/// Ensures newly hidden apps (with NOMOUNT_BYPASS) are added and unhidden or
/// disabled apps are cleanly removed from NoMount's userspace-driven exclusion list.
pub fn reconcile_nomount() {
    let driver = nomount::Driver::kernel();
    if !driver.probe().ready() {
        return;
    }

    let state = match query_state() {
        Ok(s) if s.supported => s,
        _ => return,
    };

    let wanted_uids: BTreeSet<u32> = if !state.enabled {
        BTreeSet::new()
    } else if let Ok(entries) = fetch_list() {
        entries
            .into_iter()
            .filter(|e| {
                e.uid >= 10_000
                    && (e.effective_flags & ksu_uapi::KSU_HIDEAPP_FLAG_NOMOUNT_BYPASS) != 0
            })
            .map(|e| e.uid)
            .collect()
    } else {
        return;
    };

    let prev_uids: BTreeSet<u32> = load_tracked_nomount_uids().into_iter().collect();
    let (to_add, to_del) = compute_uid_diff(&prev_uids, &wanted_uids);

    if !to_add.is_empty() {
        let _ = driver.add_uids(&to_add);
    }
    if !to_del.is_empty() {
        let _ = driver.del_uids(&to_del);
    }

    let isolated_wanted = state.enabled
        && (state.flags & ksu_uapi::KSU_HIDEAPP_FLAG_COVER_ISOLATED) != 0
        && state.count > 0;
    if isolated_wanted && driver.isolated_state().ok() == Some(false) {
        let _ = driver.block_isolated(true);
    }

    let next_tracked: Vec<u32> = wanted_uids.into_iter().collect();
    save_tracked_nomount_uids(&next_tracked);
}

fn compute_uid_diff(prev: &BTreeSet<u32>, wanted: &BTreeSet<u32>) -> (Vec<u32>, Vec<u32>) {
    let to_add: Vec<u32> = wanted.difference(prev).copied().collect();
    let to_del: Vec<u32> = prev.difference(wanted).copied().collect();
    (to_add, to_del)
}

pub fn list_cli(json: bool) -> Result<()> {
    let entries = fetch_list()?;
    if json {
        println!("{}", serde_json::to_string(&entries)?);
    } else {
        for entry in entries {
            println!(
                "{}\t{}\t{}\t0x{:x}",
                entry.package,
                entry.uid,
                HideappProfile::from_u32(entry.profile).as_str(),
                entry.effective_flags
            );
        }
    }
    Ok(())
}

pub fn add_cli(
    package: &str,
    profile_name: Option<&str>,
    custom_flags: Option<u32>,
    force_stop: bool,
) -> Result<()> {
    let profile = match profile_name {
        Some(name) => HideappProfile::from_name(name)?,
        None => HideappProfile::Global,
    };
    let c_pkg = CString::new(package).context("Invalid package name")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_ADD,
        flags: custom_flags.unwrap_or(0),
        uid: profile.as_u32(),
        buf_size: (package.len() + 1) as u32,
        arg: c_pkg.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    if force_stop {
        let users = discover_user_ids();
        force_stop_package_all_users(package, &users);
    }
    reconcile_nomount();
    let _ = crate::zygisk_vault::sync_hidden_uids();
    println!("Added {package} (profile={})", profile.as_str());
    Ok(())
}

pub fn policy_cli(
    package: &str,
    profile_name: &str,
    custom_flags: Option<u32>,
    add_if_missing: bool,
) -> Result<()> {
    let profile = HideappProfile::from_name(profile_name)?;
    let c_pkg = CString::new(package).context("Invalid package name")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_SET_APP_POLICY,
        flags: custom_flags.unwrap_or(0),
        uid: profile.as_u32(),
        buf_size: u32::from(add_if_missing),
        arg: c_pkg.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    reconcile_nomount();
    let _ = crate::zygisk_vault::sync_hidden_uids();
    println!("Updated policy for {package}: profile={}", profile.as_str());
    Ok(())
}

pub fn remove_cli(package: &str) -> Result<()> {
    let c_pkg = CString::new(package).context("Invalid package name")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_DEL,
        flags: 0,
        uid: 0,
        buf_size: (package.len() + 1) as u32,
        arg: c_pkg.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    reconcile_nomount();
    let _ = crate::zygisk_vault::sync_hidden_uids();
    println!("Removed {package}");
    Ok(())
}

pub fn set_cli(packages: &str, force_stop: bool) -> Result<()> {
    let bytes = packages.as_bytes();
    if bytes.is_empty() {
        return clear_cli();
    }
    let mut buf = Vec::with_capacity(bytes.len() + 1);
    buf.extend_from_slice(bytes);
    buf.push(0);
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_SET_ALL,
        flags: 0,
        uid: 0,
        buf_size: bytes.len() as u32,
        arg: buf.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    if force_stop {
        let users = discover_user_ids();
        for pkg in packages.split([',', '\n', '\r', ' ', '\t']) {
            let trimmed = pkg.trim();
            if !trimmed.is_empty() {
                force_stop_package_all_users(trimmed, &users);
            }
        }
    }
    reconcile_nomount();
    let _ = crate::zygisk_vault::sync_hidden_uids();
    println!("Updated Hideapps SU list");
    Ok(())
}

pub fn clear_cli() -> Result<()> {
    ksucalls::wipe_extension(ExtensionId::Hideapps as u32)?;
    reconcile_nomount();
    let _ = crate::zygisk_vault::sync_hidden_uids();
    println!("Cleared Hideapps SU list");
    Ok(())
}

pub fn force_stop_all_cli() -> Result<()> {
    let entries = fetch_list()?;
    let users = discover_user_ids();
    for entry in &entries {
        force_stop_package_all_users(&entry.package, &users);
    }
    println!(
        "Force-stopped {} hidden packages across {} user profiles",
        entries.len(),
        users.len()
    );
    Ok(())
}

pub fn set_enabled_cli(enabled: bool) -> Result<()> {
    ksucalls::set_extension(ExtensionId::Hideapps as u32, u64::from(enabled))?;
    reconcile_nomount();
    let _ = crate::zygisk_vault::sync_hidden_uids();
    println!(
        "Hideapps SU {}",
        if enabled { "enabled" } else { "disabled" }
    );
    Ok(())
}

pub fn flags_get_cli() -> Result<()> {
    let state = query_state()?;
    if !state.supported {
        bail!("Hideapps SU is not supported by this kernel");
    }
    println!("0x{:x}", state.flags);
    Ok(())
}

pub fn flags_set_cli(flags: u32) -> Result<()> {
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_SET_FLAGS,
        flags,
        uid: 0,
        buf_size: 0,
        arg: 0,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    reconcile_nomount();
    println!("Set Hideapps SU flags to 0x{flags:x}");
    Ok(())
}

pub fn paths_list_cli() -> Result<()> {
    let text = fetch_io_string(
        ksu_uapi::KSU_HIDEAPPS_IO_OP_CUSTOM_PATHS,
        ksu_uapi::KSU_HIDEAPPS_SUBOP_LIST,
    )?;
    for line in text.lines() {
        if !line.trim().is_empty() {
            println!("{}", line.trim());
        }
    }
    Ok(())
}

pub fn paths_add_cli(path: &str) -> Result<()> {
    let c_path = CString::new(path).context("Invalid path")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_CUSTOM_PATHS,
        flags: 0,
        uid: ksu_uapi::KSU_HIDEAPPS_SUBOP_ADD,
        buf_size: (path.len() + 1) as u32,
        arg: c_path.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    println!("Added custom hidden path {path}");
    Ok(())
}

pub fn paths_remove_cli(path: &str) -> Result<()> {
    let c_path = CString::new(path).context("Invalid path")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_CUSTOM_PATHS,
        flags: 0,
        uid: ksu_uapi::KSU_HIDEAPPS_SUBOP_DEL,
        buf_size: (path.len() + 1) as u32,
        arg: c_path.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    println!("Removed custom hidden path {path}");
    Ok(())
}

pub fn paths_clear_cli() -> Result<()> {
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_CUSTOM_PATHS,
        flags: 0,
        uid: ksu_uapi::KSU_HIDEAPPS_SUBOP_CLEAR,
        buf_size: 0,
        arg: 0,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    println!("Cleared custom hidden paths");
    Ok(())
}

pub fn paths_presets_cli(preset: &str) -> Result<()> {
    let paths: &[&str] = match preset.trim().to_ascii_lowercase().as_str() {
        "recovery" | "twrp" => &[
            "/sdcard/TWRP",
            "/sdcard/Fox",
            "/sdcard/OrangeFox",
            "/sdcard/PBRP",
        ],
        "tmp" | "probes" => &[
            "/data/local/tmp/ksu",
            "/data/local/tmp/frida",
            "/data/local/tmp/re.frida.server",
            "/data/local/tmp/lsposed",
            "/sdcard/MT2",
        ],
        "all" => &[
            "/sdcard/TWRP",
            "/sdcard/Fox",
            "/sdcard/OrangeFox",
            "/sdcard/PBRP",
            "/sdcard/MT2",
            "/data/local/tmp/ksu",
            "/data/local/tmp/frida",
            "/data/local/tmp/re.frida.server",
            "/data/local/tmp/lsposed",
        ],
        other => bail!("Unknown path preset '{other}' (expected recovery, tmp, or all)"),
    };
    for path in paths {
        paths_add_cli(path)?;
    }
    Ok(())
}

pub fn cloak_list_cli() -> Result<()> {
    let text = fetch_io_string(
        ksu_uapi::KSU_HIDEAPPS_IO_OP_CLOAK_PKGS,
        ksu_uapi::KSU_HIDEAPPS_SUBOP_LIST,
    )?;
    for line in text.lines() {
        if !line.trim().is_empty() {
            println!("{}", line.trim());
        }
    }
    Ok(())
}

fn load_tracked_auto_cloak_pkgs() -> BTreeSet<String> {
    let Ok(raw) = fs::read_to_string(CLOAK_TRACK_PATH) else {
        return BTreeSet::new();
    };
    raw.lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .map(ToOwned::to_owned)
        .collect()
}

fn save_tracked_auto_cloak_pkgs(pkgs: &BTreeSet<String>) {
    let _ = fs::create_dir_all(defs::WORKING_DIR);
    let body: String = pkgs.iter().map(|p| format!("{p}\n")).collect();
    let _ = fs::write(CLOAK_TRACK_PATH, body);
}

fn installed_companion_packages() -> Vec<String> {
    let Ok(raw) = fs::read_to_string("/data/system/packages.list") else {
        return Vec::new();
    };
    let mut found = BTreeSet::new();
    for line in raw.lines() {
        let mut cols = line.split_whitespace();
        let Some(pkg) = cols.next() else {
            continue;
        };
        let Some(uid_str) = cols.next() else {
            continue;
        };
        let Ok(uid) = uid_str.parse::<u32>() else {
            continue;
        };
        if uid >= 10_000 && prop_sanitize::is_auto_cloak_companion_package(pkg) {
            found.insert(pkg.to_owned());
        }
    }
    found.into_iter().collect()
}

/// Automatically cloak newly installed companion/terminal/Xposed packages (`com.termux`,
/// `bin.mt.termex`, Xposed modules, etc.) without overriding user removals.
pub fn reconcile_cloak() {
    let Ok(state) = query_state() else {
        return;
    };
    if !state.supported || !state.enabled {
        return;
    }

    let current_text = fetch_io_string(
        ksu_uapi::KSU_HIDEAPPS_IO_OP_CLOAK_PKGS,
        ksu_uapi::KSU_HIDEAPPS_SUBOP_LIST,
    )
    .unwrap_or_default();
    let current_cloak: BTreeSet<String> = current_text
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty())
        .map(ToOwned::to_owned)
        .collect();

    let installed = installed_companion_packages();
    let installed_set: BTreeSet<String> = installed.iter().cloned().collect();

    // Keep track only of still-installed apps so uninstall + reinstall can re-auto-cloak cleanly.
    let mut tracked: BTreeSet<String> = load_tracked_auto_cloak_pkgs()
        .into_iter()
        .filter(|pkg| installed_set.contains(pkg))
        .collect();

    let mut changed = false;
    for pkg in installed {
        if current_cloak.contains(&pkg) {
            if tracked.insert(pkg) {
                changed = true;
            }
            continue;
        }
        if tracked.contains(&pkg) {
            continue;
        }
        if add_cloak_package_kernel(&pkg).is_ok() {
            tracked.insert(pkg);
            changed = true;
        }
    }

    if changed {
        save_tracked_auto_cloak_pkgs(&tracked);
    }
}

pub fn cloak_sync_cli() -> Result<()> {
    let installed = installed_companion_packages();
    let mut tracked = load_tracked_auto_cloak_pkgs();
    let mut added = 0usize;
    for pkg in installed {
        if add_cloak_package_kernel(&pkg).is_ok() {
            tracked.insert(pkg);
            added += 1;
        }
    }
    save_tracked_auto_cloak_pkgs(&tracked);
    println!("Synced {added} companion packages into Companion Cloak");
    Ok(())
}

fn add_cloak_package_kernel(package: &str) -> Result<()> {
    let c_pkg = CString::new(package).context("Invalid package")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_CLOAK_PKGS,
        flags: 0,
        uid: ksu_uapi::KSU_HIDEAPPS_SUBOP_ADD,
        buf_size: (package.len() + 1) as u32,
        arg: c_pkg.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    Ok(())
}

pub fn cloak_add_cli(package: &str) -> Result<()> {
    add_cloak_package_kernel(package)?;
    println!("Added cloaked companion package {package}");
    Ok(())
}

pub fn cloak_remove_cli(package: &str) -> Result<()> {
    let c_pkg = CString::new(package).context("Invalid package")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_CLOAK_PKGS,
        flags: 0,
        uid: ksu_uapi::KSU_HIDEAPPS_SUBOP_DEL,
        buf_size: (package.len() + 1) as u32,
        arg: c_pkg.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    println!("Removed cloaked companion package {package}");
    Ok(())
}

pub fn cloak_clear_cli() -> Result<()> {
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_CLOAK_PKGS,
        flags: 0,
        uid: ksu_uapi::KSU_HIDEAPPS_SUBOP_CLEAR,
        buf_size: 0,
        arg: 0,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    println!("Cleared cloaked companion packages");
    Ok(())
}

fn resolve_uid_for_target(target: &str) -> Result<u32> {
    if let Ok(uid) = target.trim().parse::<u32>() {
        return Ok(uid);
    }
    if let Ok(entries) = fetch_list()
        && let Some(found) = entries.into_iter().find(|e| e.package == target && e.uid > 0)
    {
        return Ok(found.uid);
    }
    if let Ok(list) = fs::read_to_string("/data/system/packages.list") {
        for line in list.lines() {
            let mut cols = line.split_whitespace();
            if cols.next() == Some(target)
                && let Some(uid_str) = cols.next()
                && let Ok(uid) = uid_str.parse::<u32>()
            {
                return Ok(uid);
            }
        }
    }
    bail!("Could not resolve UID for '{target}'")
}

fn find_pids_for_uid(target_uid: u32) -> Vec<i32> {
    let mut pids = Vec::new();
    let appid = target_uid % 100_000;
    let Ok(proc_dir) = fs::read_dir("/proc") else {
        return pids;
    };
    for entry in proc_dir.flatten() {
        let Ok(pid) = entry.file_name().to_string_lossy().parse::<i32>() else {
            continue;
        };
        let status_path = Path::new("/proc").join(pid.to_string()).join("status");
        let Ok(status) = fs::read_to_string(status_path) else {
            continue;
        };
        for line in status.lines() {
            if let Some(rest) = line.strip_prefix("Uid:")
                && let Some(real_uid) = rest.split_whitespace().next().and_then(|s| s.parse::<u32>().ok())
                && (real_uid == target_uid || real_uid % 100_000 == appid)
            {
                pids.push(pid);
                break;
            }
        }
    }
    pids
}

fn scan_lines_for_leaks(content: &str, patterns: &[&str]) -> Vec<String> {
    let mut leaks = Vec::new();
    for line in content.lines() {
        let lower = line.to_ascii_lowercase();
        if patterns.iter().any(|pat| lower.contains(pat)) {
            leaks.push(line.trim().to_owned());
            if leaks.len() >= 16 {
                break;
            }
        }
    }
    leaks
}

pub fn doctor_cli(target: &str, json: bool) -> Result<()> {
    let uid = resolve_uid_for_target(target)?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_AUDIT_UID,
        flags: 0,
        uid,
        buf_size: 0,
        arg: 0,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }

    let status = cmd.buf_size;
    let profile_id = (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_PROFILE_MASK)
        >> ksu_uapi::KSU_HIDEAPPS_AUDIT_PROFILE_SHIFT;
    let live_pids = find_pids_for_uid(uid);

    let mount_patterns = [
        "/data/adb",
        "kazezygisk",
        "nyazygisk",
        "magisk",
        "kernelsu",
        "kazesu",
        "nomount",
        "debug_ramdisk",
    ];
    let map_patterns = [
        "/data/adb/",
        "kazezygisk",
        "nyazygisk",
        "jit-zygisk",
        "libzygisk",
        "zygisk",
        "lsposed",
        "lspd",
        "libriru",
        "riru",
        "kazesu",
        "kernelsu",
        "magisk",
        "shamiko",
        "frida",
        "edxposed",
        "xposed",
        "trickystore",
        "kaorios",
        "libkaoripif",
        "nomount",
        "susfs",
    ];

    let mut leaked_mounts = Vec::new();
    let mut leaked_maps = Vec::new();
    for &pid in &live_pids {
        if let Ok(mi) = fs::read_to_string(format!("/proc/{pid}/mountinfo")) {
            leaked_mounts.extend(scan_lines_for_leaks(&mi, &mount_patterns));
        }
        if let Ok(mp) = fs::read_to_string(format!("/proc/{pid}/maps")) {
            leaked_maps.extend(scan_lines_for_leaks(&mp, &map_patterns));
        }
    }

    let hidden = (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_HIDDEN) != 0;
    let report = HideappAuditReport {
        target: target.to_owned(),
        uid,
        hidden,
        isolated: (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_ISOLATED) != 0,
        manager: (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_MANAGER) != 0,
        custom_policy: (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_CUSTOM_POLICY) != 0,
        profile: HideappProfile::from_u32(profile_id).as_str().to_owned(),
        effective_flags: cmd.flags,
        nomount_bypass: (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_NOMOUNT_BYPASS) != 0,
        live_task_tif: (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_LIVE_TASK_TIF) != 0,
        vfs_marked: (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_VFS_MARKED) != 0,
        companion_cloak: (status & ksu_uapi::KSU_HIDEAPPS_AUDIT_COMPANION_CLOAK) != 0,
        live_pids,
        maps_scan_scope: "ksu_domain_uid0".to_owned(),
        passed: hidden && leaked_mounts.is_empty() && leaked_maps.is_empty(),
        leaked_mounts,
        leaked_maps,
    };

    if json {
        println!("{}", serde_json::to_string(&report)?);
    } else {
        println!("Target: {} (UID {})", report.target, report.uid);
        println!("  hidden={} profile={} flags=0x{:x}", report.hidden, report.profile, report.effective_flags);
        println!(
            "  live_tif={} nomount_bypass={} vfs_marked={} companion_cloak={}",
            report.live_task_tif, report.nomount_bypass, report.vfs_marked, report.companion_cloak
        );
        println!("  live_pids={:?}", report.live_pids);
        println!(
            "  leaked_mounts={} leaked_maps={} maps_scan_scope={} verdict={}",
            report.leaked_mounts.len(),
            report.leaked_maps.len(),
            report.maps_scan_scope,
            if report.passed { "PASS" } else { "WARN" }
        );
        println!(
            "  note: /proc/<pid>/maps & mountinfo were scanned as uid=0 (ksu_domain), so Hideapps SU/SUSFS filtering for the target app UID is not exercised by this read"
        );
    }
    Ok(())
}

pub fn status_cli(json: bool) -> Result<()> {
    let state = query_state()?;
    if json {
        println!("{}", serde_json::to_string(&state)?);
    } else {
        println!("supported={}", state.supported);
        println!("enabled={}", state.enabled);
        println!("uapi_version={}", state.uapi_version);
        println!("count={}", state.count);
        println!("flags=0x{:x}", state.flags);
        println!("custom_paths={}", state.custom_path_count);
        println!("cloak_pkgs={}", state.cloak_pkg_count);
        println!("active_vfs_inodes={}", state.active_vfs_inodes);
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_v2_and_v1_lines() {
        let v2 = "com.bank.app\t10234\t1\t0\t4095\ncom.game\t10300\t2\t512\t2615\n";
        let entries = parse_list_v2(v2);
        assert_eq!(entries.len(), 2);
        assert_eq!(entries[0].package, "com.bank.app");
        assert_eq!(entries[0].uid, 10234);
        assert_eq!(entries[0].profile, 1);
        assert_eq!(entries[0].effective_flags, 4095);
        assert_eq!(entries[1].profile, 2);

        let v1 = "com.legacy.app\t10400\n";
        let legacy = parse_list_v2(v1);
        assert_eq!(legacy.len(), 1);
        assert_eq!(legacy[0].profile, 0);
        assert_eq!(legacy[0].effective_flags, ksu_uapi::KSU_HIDEAPP_FLAGS_DEFAULT);
    }

    #[test]
    fn profile_name_roundtrip() {
        assert_eq!(HideappProfile::from_name("strict").unwrap(), HideappProfile::Banking);
        assert_eq!(HideappProfile::from_name("anti-cheat").unwrap(), HideappProfile::Gaming);
        assert_eq!(HideappProfile::from_name("minimal").unwrap(), HideappProfile::Light);
        assert_eq!(HideappProfile::from_name("custom").unwrap(), HideappProfile::Custom);
        assert!(HideappProfile::from_name("invalid").is_err());
    }

    #[test]
    fn nomount_uid_diff_handles_add_and_remove() {
        let prev: BTreeSet<u32> = [10001, 10002, 10003].into_iter().collect();
        let wanted: BTreeSet<u32> = [10002, 10004].into_iter().collect();
        let (add, del) = compute_uid_diff(&prev, &wanted);
        assert_eq!(add, vec![10004]);
        assert_eq!(del, vec![10001, 10003]);
    }

    #[test]
    fn leak_scanner_detects_sensitive_entries() {
        let sample = "7a00 r-xp 000 /system/lib64/libc.so\n\
                      7b00 r-xp 000 /data/adb/kazezygisk/lib64/libkazezygisk.so\n";
        let leaks = scan_lines_for_leaks(sample, &["/data/adb/", "kazezygisk"]);
        assert_eq!(leaks.len(), 1);
        assert!(leaks[0].contains("libkazezygisk.so"));
    }
}
