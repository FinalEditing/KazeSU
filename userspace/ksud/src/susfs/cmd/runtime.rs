//! Live runtime-state queries for SuSFS verification.
//!
//! Calls `CMD_SUSFS_GET_RUNTIME_STATE` (`0x60040`) and
//! `CMD_SUSFS_CHECK_PATH_STATE` (`0x60041`) so userspace and the manager UI
//! can confirm that kernel state matches what was applied.

use std::str::FromStr;

use anyhow::Result;
use serde::Serialize;

use crate::susfs::abi::consts::{
    CMD_SUSFS_CHECK_PATH_STATE, CMD_SUSFS_GET_RUNTIME_STATE, ERR_CMD_NOT_SUPPORTED,
    SUSFS_MAX_PATHNAME, SUSFS_PATH_CHECK_OPEN_REDIRECT, SUSFS_PATH_CHECK_SUS_KSTAT,
    SUSFS_PATH_CHECK_SUS_MAP, SUSFS_PATH_CHECK_SUS_PATH, SUSFS_PATH_CHECK_SUS_PATH_LOOP,
    SUSFS_RT_CAP_AVC_LOG_SPOOFING, SUSFS_RT_CAP_ENABLE_LOG, SUSFS_RT_CAP_HIDE_SUS_MNTS,
    SUSFS_RT_CAP_OPEN_REDIRECT, SUSFS_RT_CAP_PRIORITY_UID_FILTER, SUSFS_RT_CAP_SPOOF_CMDLINE,
    SUSFS_RT_CAP_SPOOF_UNAME, SUSFS_RT_CAP_SUS_KSTAT, SUSFS_RT_CAP_SUS_MAP, SUSFS_RT_CAP_SUS_PATH,
    SUSFS_RT_CAP_SUS_PATH_UID_FILTER, SUSFS_RT_FLAG_AVC_LOG_SPOOFING, SUSFS_RT_FLAG_CMDLINE_ACTIVE,
    SUSFS_RT_FLAG_ENABLE_LOG, SUSFS_RT_FLAG_HIDE_SUS_MNTS, SUSFS_RT_FLAG_PRIORITY_FILTER_SET,
    SUSFS_RT_FLAG_SUS_PATH_FILTER_SET, SUSFS_RT_FLAG_UNAME_ACTIVE, SUSFS_RUNTIME_STATE_ABI_VERSION,
};
use crate::susfs::abi::{SusfsCheckPathState, SusfsRuntimeState, send};
use crate::susfs::util::{canonicalize, copy_path_into, cstr_buf_to_string};

#[derive(Debug, Clone, Serialize)]
pub struct SusfsRuntimeCapabilities {
    pub enable_log: bool,
    pub avc_log_spoofing: bool,
    pub hide_sus_mnts: bool,
    pub spoof_uname: bool,
    pub spoof_cmdline: bool,
    pub sus_path: bool,
    pub sus_path_uid_filter: bool,
    pub priority_uid_filter: bool,
    pub sus_kstat: bool,
    pub sus_map: bool,
    pub open_redirect: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct SusfsRuntimeStateInfo {
    pub abi_version: u32,
    pub capabilities: SusfsRuntimeCapabilities,
    pub enable_log: bool,
    pub avc_log_spoofing: bool,
    pub hide_sus_mnts_for_non_su_procs: bool,
    pub uname_active: bool,
    pub uname_release: String,
    pub uname_version: String,
    pub cmdline_active: bool,
    pub cmdline_len: u32,
    pub cmdline_hash: u32,
    pub sus_path_loop_count: u32,
    pub sus_kstat_count: u32,
    pub open_redirect_count: u32,
    pub priority_uid_filter_set: bool,
    pub priority_uid_count: u32,
    pub priority_app_strings: String,
    pub priority_strings_hash: u32,
    pub sus_path_uid_filter_set: bool,
    pub sus_path_uid_count: u32,
    pub sus_path_app_strings: String,
    pub sus_path_strings_hash: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PathCheckKind {
    SusPath,
    SusPathLoop,
    SusMap,
    SusKstat,
    OpenRedirect,
}

impl PathCheckKind {
    #[must_use]
    pub const fn as_u32(self) -> u32 {
        match self {
            Self::SusPath => SUSFS_PATH_CHECK_SUS_PATH,
            Self::SusPathLoop => SUSFS_PATH_CHECK_SUS_PATH_LOOP,
            Self::SusMap => SUSFS_PATH_CHECK_SUS_MAP,
            Self::SusKstat => SUSFS_PATH_CHECK_SUS_KSTAT,
            Self::OpenRedirect => SUSFS_PATH_CHECK_OPEN_REDIRECT,
        }
    }
}

impl FromStr for PathCheckKind {
    type Err = anyhow::Error;

    fn from_str(s: &str) -> Result<Self> {
        match s.trim().to_ascii_lowercase().replace('_', "-").as_str() {
            "sus-path" => Ok(Self::SusPath),
            "sus-path-loop" => Ok(Self::SusPathLoop),
            "sus-map" => Ok(Self::SusMap),
            "sus-kstat" => Ok(Self::SusKstat),
            "open-redirect" => Ok(Self::OpenRedirect),
            other => anyhow::bail!(
                "unknown path check kind '{other}' (expected sus-path, sus-path-loop, sus-map, sus-kstat, or open-redirect)"
            ),
        }
    }
}

fn alloc_runtime_state() -> Box<SusfsRuntimeState> {
    let mut payload = Box::<SusfsRuntimeState>::new_uninit();
    // SAFETY: allocation is aligned and zero is valid for all integer/byte fields.
    unsafe {
        std::ptr::write_bytes(
            payload.as_mut_ptr().cast::<u8>(),
            0,
            std::mem::size_of::<SusfsRuntimeState>(),
        );
        payload.assume_init()
    }
}

fn from_raw_runtime_state(raw: &SusfsRuntimeState) -> SusfsRuntimeStateInfo {
    let caps = raw.capabilities;
    let flags = raw.flags;
    SusfsRuntimeStateInfo {
        abi_version: raw.abi_version,
        capabilities: SusfsRuntimeCapabilities {
            enable_log: (caps & SUSFS_RT_CAP_ENABLE_LOG) != 0,
            avc_log_spoofing: (caps & SUSFS_RT_CAP_AVC_LOG_SPOOFING) != 0,
            hide_sus_mnts: (caps & SUSFS_RT_CAP_HIDE_SUS_MNTS) != 0,
            spoof_uname: (caps & SUSFS_RT_CAP_SPOOF_UNAME) != 0,
            spoof_cmdline: (caps & SUSFS_RT_CAP_SPOOF_CMDLINE) != 0,
            sus_path: (caps & SUSFS_RT_CAP_SUS_PATH) != 0,
            sus_path_uid_filter: (caps & SUSFS_RT_CAP_SUS_PATH_UID_FILTER) != 0,
            priority_uid_filter: (caps & SUSFS_RT_CAP_PRIORITY_UID_FILTER) != 0,
            sus_kstat: (caps & SUSFS_RT_CAP_SUS_KSTAT) != 0,
            sus_map: (caps & SUSFS_RT_CAP_SUS_MAP) != 0,
            open_redirect: (caps & SUSFS_RT_CAP_OPEN_REDIRECT) != 0,
        },
        enable_log: (flags & SUSFS_RT_FLAG_ENABLE_LOG) != 0,
        avc_log_spoofing: (flags & SUSFS_RT_FLAG_AVC_LOG_SPOOFING) != 0,
        hide_sus_mnts_for_non_su_procs: (flags & SUSFS_RT_FLAG_HIDE_SUS_MNTS) != 0,
        uname_active: (flags & SUSFS_RT_FLAG_UNAME_ACTIVE) != 0,
        uname_release: cstr_buf_to_string(&raw.uname_release),
        uname_version: cstr_buf_to_string(&raw.uname_version),
        cmdline_active: (flags & SUSFS_RT_FLAG_CMDLINE_ACTIVE) != 0,
        cmdline_len: raw.cmdline_len,
        cmdline_hash: raw.cmdline_hash,
        sus_path_loop_count: raw.sus_path_loop_count,
        sus_kstat_count: raw.sus_kstat_count,
        open_redirect_count: raw.open_redirect_count,
        priority_uid_filter_set: (flags & SUSFS_RT_FLAG_PRIORITY_FILTER_SET) != 0,
        priority_uid_count: raw.priority_uid_count,
        priority_app_strings: cstr_buf_to_string(&raw.priority_app_strings),
        priority_strings_hash: raw.priority_strings_hash,
        sus_path_uid_filter_set: (flags & SUSFS_RT_FLAG_SUS_PATH_FILTER_SET) != 0,
        sus_path_uid_count: raw.sus_path_uid_count,
        sus_path_app_strings: cstr_buf_to_string(&raw.sus_path_app_strings),
        sus_path_strings_hash: raw.sus_path_strings_hash,
    }
}

/// Query live SuSFS runtime state from the kernel.
pub fn get_runtime_state() -> Result<SusfsRuntimeStateInfo> {
    let mut payload = alloc_runtime_state();
    payload.err = ERR_CMD_NOT_SUPPORTED;
    send(
        CMD_SUSFS_GET_RUNTIME_STATE,
        payload.as_mut(),
        "get_runtime_state",
    )?;
    anyhow::ensure!(
        payload.abi_version >= SUSFS_RUNTIME_STATE_ABI_VERSION,
        "unsupported SuSFS runtime-state ABI version {}",
        payload.abi_version
    );
    Ok(from_raw_runtime_state(&payload))
}

/// Check whether `path` is actively marked/registered in kernel SuSFS state.
pub fn check_path_state(kind: PathCheckKind, path: &str) -> Result<bool> {
    let resolved_owned;
    let effective_path = if kind == PathCheckKind::SusKstat {
        if let Ok(resolved) = canonicalize(path) {
            if let Some(s) = resolved.to_str() {
                resolved_owned = s.to_string();
                resolved_owned.as_str()
            } else {
                path
            }
        } else {
            path
        }
    } else {
        path
    };

    let mut payload = SusfsCheckPathState {
        target_pathname: [0; SUSFS_MAX_PATHNAME],
        kind: kind.as_u32(),
        active: 0,
        err: ERR_CMD_NOT_SUPPORTED,
    };
    copy_path_into(&mut payload.target_pathname, effective_path)?;
    send(CMD_SUSFS_CHECK_PATH_STATE, &mut payload, "check_path_state")?;
    Ok(payload.active != 0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn path_check_kind_parses_variants() {
        assert_eq!(
            "sus-path".parse::<PathCheckKind>().unwrap(),
            PathCheckKind::SusPath
        );
        assert_eq!(
            "sus_path_loop".parse::<PathCheckKind>().unwrap(),
            PathCheckKind::SusPathLoop
        );
        assert_eq!(
            "sus-map".parse::<PathCheckKind>().unwrap(),
            PathCheckKind::SusMap
        );
        assert_eq!(
            "sus-kstat".parse::<PathCheckKind>().unwrap(),
            PathCheckKind::SusKstat
        );
        assert_eq!(
            "open-redirect".parse::<PathCheckKind>().unwrap(),
            PathCheckKind::OpenRedirect
        );
        assert!("invalid".parse::<PathCheckKind>().is_err());
    }

    #[test]
    fn raw_runtime_state_converts_flags_and_strings() {
        let mut raw = alloc_runtime_state();
        raw.abi_version = 1;
        raw.capabilities = SUSFS_RT_CAP_ENABLE_LOG | SUSFS_RT_CAP_SPOOF_UNAME;
        raw.flags = SUSFS_RT_FLAG_ENABLE_LOG | SUSFS_RT_FLAG_UNAME_ACTIVE;
        raw.uname_release[..7].copy_from_slice(b"5.15.99");
        raw.uname_version[..3].copy_from_slice(b"#42");
        raw.sus_path_loop_count = 3;

        let info = from_raw_runtime_state(&raw);
        assert_eq!(info.abi_version, 1);
        assert!(info.capabilities.enable_log);
        assert!(info.capabilities.spoof_uname);
        assert!(!info.capabilities.sus_map);
        assert!(info.enable_log);
        assert!(info.uname_active);
        assert_eq!(info.uname_release, "5.15.99");
        assert_eq!(info.uname_version, "#42");
        assert_eq!(info.sus_path_loop_count, 3);
    }
}
