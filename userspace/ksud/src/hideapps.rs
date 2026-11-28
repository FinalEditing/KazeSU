//! Hideapps SU userspace CLI & NoMount sync bridge.
//!
//! Communicates directly with the kernel `KSU_EXTENSION_HIDEAPPS` handler
//! (`KSU_IOCTL_EXTENSION`), which persists `/data/adb/ksu/.hideapps` itself.

use anyhow::{Context, Result, bail};
use serde::Serialize;
use std::ffi::CString;
use std::process::Command;

use crate::extension_id::ExtensionId;
use crate::{ksu_uapi, ksucalls, nomount};

#[derive(Debug, Clone, Serialize)]
pub struct HideappEntry {
    pub package: String,
    pub uid: u32,
}

#[derive(Debug, Clone, Serialize)]
pub struct HideappsState {
    pub supported: bool,
    pub enabled: bool,
    pub count: u32,
    pub flags: u32,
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
        });
    }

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
    })
}

pub fn fetch_list() -> Result<Vec<HideappEntry>> {
    let mut size_cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_LIST,
        flags: 0,
        uid: 0,
        buf_size: 0,
        arg: 0,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut size_cmd)?;
    }

    if size_cmd.uid == 0 || size_cmd.buf_size <= 1 {
        return Ok(Vec::new());
    }

    let cap = (size_cmd.buf_size as usize).clamp(64, 64 * 1024);
    let mut buf = vec![0u8; cap];
    let mut list_cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_LIST,
        flags: 0,
        uid: 0,
        buf_size: cap as u32,
        arg: buf.as_mut_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut list_cmd)?;
    }

    let used = (list_cmd.buf_size as usize).min(buf.len());
    let text = String::from_utf8_lossy(&buf[..used]);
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
        let uid = parts
            .next()
            .and_then(|s| s.parse::<u32>().ok())
            .unwrap_or(0);
        out.push(HideappEntry {
            package: pkg.to_owned(),
            uid,
        });
    }
    Ok(out)
}

fn force_stop_package(package: &str) {
    let _ = Command::new("/system/bin/am")
        .args(["force-stop", package])
        .status();
}

/// Best-effort sync of Hideapps SU UIDs into NoMount's UID exclusion table so
/// hidden apps see the completely unmodified stock filesystem when NoMount is active.
fn sync_nomount_exclusions() {
    let Ok(entries) = fetch_list() else {
        return;
    };
    let uids: Vec<u32> = entries
        .into_iter()
        .map(|entry| entry.uid)
        .filter(|&uid| uid >= 10_000)
        .collect();
    if uids.is_empty() {
        return;
    }
    let driver = nomount::Driver::kernel();
    if driver.probe().ready() {
        let _ = driver.add_uids(&uids);
    }
}

pub fn list_cli(json: bool) -> Result<()> {
    let entries = fetch_list()?;
    if json {
        println!("{}", serde_json::to_string(&entries)?);
    } else {
        for entry in entries {
            println!("{}\t{}", entry.package, entry.uid);
        }
    }
    Ok(())
}

pub fn add_cli(package: &str, force_stop: bool) -> Result<()> {
    let c_pkg = CString::new(package).context("Invalid package name")?;
    let mut cmd = ksu_uapi::ksu_extension_hideapps_cmd {
        op: ksu_uapi::KSU_HIDEAPPS_IO_OP_ADD,
        flags: 0,
        uid: 0,
        buf_size: (package.len() + 1) as u32,
        arg: c_pkg.as_ptr() as u64,
    };
    unsafe {
        ksucalls::hideapps_io(&raw mut cmd)?;
    }
    if force_stop {
        force_stop_package(package);
    }
    sync_nomount_exclusions();
    println!("Added {package}");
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
        for pkg in packages.split([',', '\n', '\r', ' ', '\t']) {
            let trimmed = pkg.trim();
            if !trimmed.is_empty() {
                force_stop_package(trimmed);
            }
        }
    }
    sync_nomount_exclusions();
    println!("Updated Hideapps SU list");
    Ok(())
}

pub fn clear_cli() -> Result<()> {
    ksucalls::wipe_extension(ExtensionId::Hideapps as u32)?;
    println!("Cleared Hideapps SU list");
    Ok(())
}

pub fn set_enabled_cli(enabled: bool) -> Result<()> {
    ksucalls::set_extension(ExtensionId::Hideapps as u32, u64::from(enabled))?;
    if enabled {
        sync_nomount_exclusions();
    }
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
    println!("Set Hideapps SU flags to 0x{flags:x}");
    Ok(())
}

pub fn status_cli(json: bool) -> Result<()> {
    let state = query_state()?;
    if json {
        println!("{}", serde_json::to_string(&state)?);
    } else {
        println!("supported={}", state.supported);
        println!("enabled={}", state.enabled);
        println!("count={}", state.count);
        println!("flags=0x{:x}", state.flags);
    }
    Ok(())
}
