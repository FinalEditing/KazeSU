//! `#[repr(C)]` structs mirroring the SuSFS kernel UAPI.
//!
//! Field order, types, and sizes must match the kernel-side declarations
//! exactly because the syscall passes them by raw pointer.

use super::consts::{
    NEW_UTS_LEN, SUSFS_APP_STR_BUF_SIZE, SUSFS_ENABLED_FEATURES_SIZE,
    SUSFS_FAKE_CMDLINE_OR_BOOTCONFIG_SIZE, SUSFS_MAX_PATHNAME, SUSFS_MAX_VARIANT_BUFSIZE,
    SUSFS_MAX_VERSION_BUFSIZE, SUSFS_PRIORITY_UID_FILTER_APP_STR_SIZE,
    SUSFS_RUNTIME_FILTER_PREVIEW_SIZE,
};

#[repr(C)]
pub struct SusfsVersion {
    pub susfs_version: [u8; SUSFS_MAX_VERSION_BUFSIZE],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsFeatures {
    pub enabled_features: [u8; SUSFS_ENABLED_FEATURES_SIZE],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsVariant {
    pub susfs_variant: [u8; SUSFS_MAX_VARIANT_BUFSIZE],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsUname {
    pub release: [u8; NEW_UTS_LEN + 1],
    pub version: [u8; NEW_UTS_LEN + 1],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsLog {
    pub enabled: u32,
    pub err: i32,
}

#[repr(C)]
pub struct SusfsAvcLogSpoofing {
    pub enabled: u32,
    pub err: i32,
}

#[repr(C)]
pub struct SusfsHideSusMnts {
    pub enabled: u32,
    pub err: i32,
}

#[repr(C)]
pub struct SusfsOpenRedirect {
    pub target_pathname: [u8; SUSFS_MAX_PATHNAME],
    pub redirected_pathname: [u8; SUSFS_MAX_PATHNAME],
    pub uid_scheme: u32,
    pub err: i32,
}

#[repr(C)]
pub struct SusfsKstat {
    pub is_statically: u32,
    pub target_ino: u64,
    pub target_pathname: [u8; SUSFS_MAX_PATHNAME],
    pub spoofed_ino: u64,
    pub spoofed_dev: u64,
    pub spoofed_nlink: u32,
    pub spoofed_size: u64,
    pub spoofed_atime_tv_sec: i64,
    pub spoofed_atime_tv_nsec: u64,
    pub spoofed_mtime_tv_sec: i64,
    pub spoofed_mtime_tv_nsec: u64,
    pub spoofed_ctime_tv_sec: i64,
    pub spoofed_ctime_tv_nsec: u64,
    pub spoofed_blocks: u64,
    pub spoofed_blksize: i64,
    pub flags: u32,
    pub err: i32,
}

#[repr(C)]
pub struct SusfsMap {
    pub target_pathname: [u8; SUSFS_MAX_PATHNAME],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsSusPath {
    pub target_pathname: [u8; SUSFS_MAX_PATHNAME],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsSusPathUidFilter {
    pub app_strings: [u8; SUSFS_APP_STR_BUF_SIZE],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsPriorityUidFilter {
    pub app_strings: [u8; SUSFS_PRIORITY_UID_FILTER_APP_STR_SIZE],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsCmdlineOrBootconfig {
    pub fake_cmdline_or_bootconfig: [u8; SUSFS_FAKE_CMDLINE_OR_BOOTCONFIG_SIZE],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsRuntimeState {
    pub abi_version: u32,
    pub capabilities: u32,
    pub flags: u32,
    pub cmdline_len: u32,
    pub cmdline_hash: u32,
    pub sus_path_loop_count: u32,
    pub sus_kstat_count: u32,
    pub open_redirect_count: u32,
    pub priority_uid_count: u32,
    pub priority_strings_hash: u32,
    pub sus_path_uid_count: u32,
    pub sus_path_strings_hash: u32,
    pub uname_release: [u8; NEW_UTS_LEN + 1],
    pub uname_version: [u8; NEW_UTS_LEN + 1],
    pub reserved: [u8; 2],
    pub priority_app_strings: [u8; SUSFS_RUNTIME_FILTER_PREVIEW_SIZE],
    pub sus_path_app_strings: [u8; SUSFS_RUNTIME_FILTER_PREVIEW_SIZE],
    pub err: i32,
}

#[repr(C)]
pub struct SusfsCheckPathState {
    pub target_pathname: [u8; SUSFS_MAX_PATHNAME],
    pub kind: u32,
    pub active: u32,
    pub err: i32,
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::mem::{offset_of, size_of};

    #[test]
    fn runtime_state_abi_layout_matches_kernel() {
        assert_eq!(size_of::<SusfsRuntimeState>(), 8376);
        assert_eq!(offset_of!(SusfsRuntimeState, abi_version), 0);
        assert_eq!(offset_of!(SusfsRuntimeState, capabilities), 4);
        assert_eq!(offset_of!(SusfsRuntimeState, flags), 8);
        assert_eq!(offset_of!(SusfsRuntimeState, uname_release), 48);
        assert_eq!(offset_of!(SusfsRuntimeState, uname_version), 113);
        assert_eq!(offset_of!(SusfsRuntimeState, priority_app_strings), 180);
        assert_eq!(offset_of!(SusfsRuntimeState, sus_path_app_strings), 4276);
        assert_eq!(offset_of!(SusfsRuntimeState, err), 8372);
    }

    #[test]
    fn check_path_state_abi_layout_matches_kernel() {
        assert_eq!(size_of::<SusfsCheckPathState>(), 268);
        assert_eq!(offset_of!(SusfsCheckPathState, target_pathname), 0);
        assert_eq!(offset_of!(SusfsCheckPathState, kind), 256);
        assert_eq!(offset_of!(SusfsCheckPathState, active), 260);
        assert_eq!(offset_of!(SusfsCheckPathState, err), 264);
    }
}
