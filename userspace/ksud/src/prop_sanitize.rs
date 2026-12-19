use std::collections::BTreeSet;
use std::sync::atomic::{AtomicU32, Ordering};

pub const PROP_AREA_HEADER_SIZE: usize = 128;
pub const PROP_AREA_MAGIC: u32 = 0x504f_5250;
pub const PROP_AREA_VERSION_AOSP: u32 = 0xfc6e_d0ab;
pub const PROP_AREA_VERSION_LEGACY: u32 = 0xfc6e_f160;
pub const PROP_TRIE_NODE_HEADER_SIZE: usize = 20;
pub const PROP_INFO_HEADER_SIZE: usize = 96;
/// Preserve value length bits `[31:24]` and `PROP_INFO_LONG_FLAG` (`1 << 16`); clear counter/dirty bits.
pub const PROP_SERIAL_KEEP_MASK: u32 = 0xff01_0000;

fn read_u32_le(buf: &[u8], off: usize) -> Option<u32> {
    let slice = buf.get(off..off.checked_add(4)?)?;
    Some(u32::from_le_bytes(slice.try_into().ok()?))
}

fn read_prop_name(buf: &[u8], name_abs: usize, end_abs: usize) -> Option<&[u8]> {
    if name_abs >= end_abs || end_abs > buf.len() {
        return None;
    }
    let max_end = end_abs.min(name_abs.saturating_add(256));
    let tail = &buf[name_abs..max_end];
    let nul_pos = tail.iter().position(|&b| b == 0)?;
    if nul_pos == 0 {
        return None;
    }
    Some(&tail[..nul_pos])
}

/// Returns `true` when `name` is an immutable/bootloader property whose `prop_info.serial`
/// counter should stay at `0` (`valuelen << 24 | long_flag`) like stock `init`.
#[allow(dead_code)]
#[must_use]
pub fn should_zero_serial_counter(name: &[u8]) -> bool {
    name.starts_with(b"ro.")
        || name.starts_with(b"vendor.boot.")
        || name == b"sys.oem_unlock_allowed"
        || name == b"sys.usb.adb.disabled"
}

fn store_serial_clean(buf: &mut [u8], serial_abs: usize, clean_serial: u32) {
    let ptr = buf.as_mut_ptr();
    // SAFETY: `serial_abs + 4 <= buf.len()` is checked before calling and alignment is verified.
    unsafe {
        let target = ptr.add(serial_abs);
        if (target as usize).is_multiple_of(4) {
            let atomic = &*(target as *const AtomicU32);
            atomic.store(clean_serial, Ordering::Release);
        } else {
            let bytes = clean_serial.to_le_bytes();
            std::ptr::copy_nonoverlapping(bytes.as_ptr(), target, 4);
        }
    }
}

/// Clears non-zero modification counters (`serial_counter`) on read-only/bootloader `prop_info`
/// records inside a Bionic `prop_area` mmap buffer. Returns how many records were updated.
#[allow(dead_code)]
#[must_use]
pub fn sanitize_prop_area_bytes(buf: &mut [u8]) -> usize {
    if buf.len() < PROP_AREA_HEADER_SIZE + PROP_TRIE_NODE_HEADER_SIZE {
        return 0;
    }

    let Some(bytes_used) = read_u32_le(buf, 0) else {
        return 0;
    };
    let Some(magic) = read_u32_le(buf, 8) else {
        return 0;
    };
    let Some(version) = read_u32_le(buf, 12) else {
        return 0;
    };

    if magic != PROP_AREA_MAGIC
        || (version != PROP_AREA_VERSION_AOSP && version != PROP_AREA_VERSION_LEGACY)
    {
        return 0;
    }

    let data_len = bytes_used as usize;
    let end_abs = PROP_AREA_HEADER_SIZE.saturating_add(data_len);
    if data_len < PROP_TRIE_NODE_HEADER_SIZE || end_abs > buf.len() {
        return 0;
    }

    let mut stack = vec![0u32];
    let mut visited = BTreeSet::new();
    let mut props_to_update: Vec<(usize, u32)> = Vec::new();

    while let Some(node_off) = stack.pop() {
        if !visited.insert(node_off) {
            continue;
        }
        let node_abs = PROP_AREA_HEADER_SIZE.saturating_add(node_off as usize);
        if node_abs.saturating_add(PROP_TRIE_NODE_HEADER_SIZE) > end_abs {
            continue;
        }

        let prop_off = read_u32_le(buf, node_abs + 4).unwrap_or(0);
        let left_off = read_u32_le(buf, node_abs + 8).unwrap_or(0);
        let right_off = read_u32_le(buf, node_abs + 12).unwrap_or(0);
        let child_off = read_u32_le(buf, node_abs + 16).unwrap_or(0);

        for next in [left_off, right_off, child_off] {
            if next != 0 && !visited.contains(&next) {
                stack.push(next);
            }
        }

        if prop_off != 0 {
            let prop_abs = PROP_AREA_HEADER_SIZE.saturating_add(prop_off as usize);
            if prop_abs.saturating_add(PROP_INFO_HEADER_SIZE) < end_abs
                && let Some(name) = read_prop_name(buf, prop_abs + PROP_INFO_HEADER_SIZE, end_abs)
                && should_zero_serial_counter(name)
                && let Some(serial) = read_u32_le(buf, prop_abs)
            {
                let clean = serial & PROP_SERIAL_KEEP_MASK;
                if clean != serial {
                    props_to_update.push((prop_abs, clean));
                }
            }
        }
    }

    let updated = props_to_update.len();
    for (prop_abs, clean) in props_to_update {
        store_serial_clean(buf, prop_abs, clean);
    }
    updated
}

/// Returns `true` if `buf` contains an exact NUL-delimited property record fragment for `needle`
/// (used to spot orphaned uncompacted tombstones in `shell_prop` mmap regions).
#[allow(dead_code)]
#[must_use]
pub fn contains_prop_name_bytes(buf: &[u8], needle: &[u8]) -> bool {
    if needle.is_empty() || buf.len() < needle.len() {
        return false;
    }
    buf.windows(needle.len() + 1)
        .any(|w| w[..needle.len()] == *needle && w[needle.len()] == 0)
}

const KNOWN_COMPANION_PACKAGES: &[&str] = &[
    "com.termux",
    "com.termux.api",
    "com.termux.boot",
    "com.termux.styling",
    "com.termux.tasker",
    "com.termux.widget",
    "bin.mt.plus",
    "bin.mt.plus.canary",
    "bin.mt.termex",
    "org.lsposed.manager",
    "io.github.lsposed.manager",
    "com.topjohnwu.magisk",
    "io.github.huskydg.magisk",
    "me.weishu.kernelsu",
    "me.bmax.apatch",
    "com.sukisu.ultra",
    "moe.shizuku.privileged.api",
    "moe.shizuku.redirectstorage",
    "rikka.appops",
    "com.aistra.hail",
    "com.sevtinge.hyperceiler",
    "github.tornaco.android.thanos",
    "tornaco.apps.shortx",
    "com.omarea.vtools",
    "io.github.qauxv",
    "xzr.konabess",
    "xzr.hkf",
    "me.gm.cleaner",
    "com.google.android.hmal",
    "org.lsposed.hide_my_applist",
    "ts.io.trickystore",
    "io.github.beakthoven.TrickyStoreOSS",
    "com.obsidian.studio",
    "com.kousei.kaorios",
    "com.franco.kernel",
    "com.agy",
];

const COMPANION_TOKENS: &[&str] = &[
    "hidemyapplist",
    "trickystore",
    "lsposed",
    "corepatch",
    "shamiko",
    "zygisk",
    "playintegrityfix",
    "waenhancer",
];

#[allow(dead_code)]
#[must_use]
pub fn is_auto_cloak_companion_package(pkg: &str) -> bool {
    let trimmed = pkg.trim();
    if trimmed.is_empty() {
        return false;
    }
    if KNOWN_COMPANION_PACKAGES.contains(&trimmed) {
        return true;
    }
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("com.android.")
        || lower.starts_with("android.")
        || lower.starts_with("com.qualcomm.")
        || lower.starts_with("com.xiaomi.")
        || lower.starts_with("com.miui.")
    {
        return false;
    }
    COMPANION_TOKENS.iter().any(|tok| lower.contains(tok))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn build_synthetic_area(entries: &[(&str, u32, &str)]) -> Vec<u8> {
        // Layout: 128-byte header + root trie (20) + optional child/left/right nodes + prop_infos
        let mut buf = vec![0u8; 4096];
        buf[8..12].copy_from_slice(&PROP_AREA_MAGIC.to_le_bytes());
        buf[12..16].copy_from_slice(&PROP_AREA_VERSION_AOSP.to_le_bytes());

        let mut cursor = PROP_TRIE_NODE_HEADER_SIZE as u32;
        // Root trie node at data offset 0; chain children down via `children` pointers
        let mut prev_node_off = 0u32;
        for (i, (name, serial, val)) in entries.iter().enumerate() {
            let prop_off = cursor;
            let prop_abs = PROP_AREA_HEADER_SIZE + prop_off as usize;
            buf[prop_abs..prop_abs + 4].copy_from_slice(&serial.to_le_bytes());
            let vbytes = val.as_bytes();
            buf[prop_abs + 4..prop_abs + 4 + vbytes.len()].copy_from_slice(vbytes);
            let nbytes = name.as_bytes();
            buf[prop_abs + PROP_INFO_HEADER_SIZE..prop_abs + PROP_INFO_HEADER_SIZE + nbytes.len()]
                .copy_from_slice(nbytes);
            buf[prop_abs + PROP_INFO_HEADER_SIZE + nbytes.len()] = 0;

            let name_total = PROP_INFO_HEADER_SIZE + nbytes.len() + 1;
            let aligned = (name_total + 3) & !3;
            cursor += aligned as u32;

            if i == 0 {
                // Attach first prop directly to root node's `prop`
                buf[PROP_AREA_HEADER_SIZE + 4..PROP_AREA_HEADER_SIZE + 8]
                    .copy_from_slice(&prop_off.to_le_bytes());
            } else {
                let node_off = cursor;
                let node_abs = PROP_AREA_HEADER_SIZE + node_off as usize;
                buf[node_abs + 4..node_abs + 8].copy_from_slice(&prop_off.to_le_bytes());
                let prev_abs = PROP_AREA_HEADER_SIZE + prev_node_off as usize;
                buf[prev_abs + 16..prev_abs + 20].copy_from_slice(&node_off.to_le_bytes());
                prev_node_off = node_off;
                cursor += PROP_TRIE_NODE_HEADER_SIZE as u32;
            }
        }
        buf[0..4].copy_from_slice(&cursor.to_le_bytes());
        buf
    }

    #[test]
    fn sanitize_clears_ro_counters_and_preserves_length_and_long_flag() {
        let mut buf = build_synthetic_area(&[
            ("ro.boot.verifiedbootstate", 0x0500_0002, "green"),
            ("ro.build.tags", 0x0c00_0004, "release-keys"),
            ("ro.long.prop", 0x3101_0006, "long"),
            ("sys.boot_completed", 0x0100_0002, "1"),
        ]);

        let updated = sanitize_prop_area_bytes(&mut buf);
        assert_eq!(updated, 3);

        // Read back serials to confirm length + long flag kept and counters cleared
        assert_eq!(sanitize_prop_area_bytes(&mut buf), 0);
        // Verify mutable sys.boot_completed kept its counter intact
        assert!(contains_prop_name_bytes(&buf, b"ro.boot.verifiedbootstate"));

        // Walk serialized bytes for sys.boot_completed vs ro.long.prop
        let mut found_long = None;
        let mut found_sys = None;
        for off in (PROP_AREA_HEADER_SIZE..buf.len() - PROP_INFO_HEADER_SIZE - 20).step_by(4) {
            if buf[off + PROP_INFO_HEADER_SIZE..].starts_with(b"ro.long.prop\0") {
                found_long = read_u32_le(&buf, off);
            }
            if buf[off + PROP_INFO_HEADER_SIZE..].starts_with(b"sys.boot_completed\0") {
                found_sys = read_u32_le(&buf, off);
            }
        }
        assert_eq!(found_long, Some(0x3101_0000));
        assert_eq!(found_sys, Some(0x0100_0002));
    }

    #[test]
    fn companion_matcher_handles_termux_lsposed_and_system_ignores() {
        assert!(is_auto_cloak_companion_package("com.termux"));
        assert!(is_auto_cloak_companion_package("bin.mt.termex"));
        assert!(is_auto_cloak_companion_package("io.github.hml.hidemyapplist"));
        assert!(is_auto_cloak_companion_package("me.custom.trickystore"));
        assert!(is_auto_cloak_companion_package("com.kousei.kaorios"));
        assert!(is_auto_cloak_companion_package("com.franco.kernel"));
        assert!(is_auto_cloak_companion_package("com.agy"));
        assert!(!is_auto_cloak_companion_package("com.android.settings"));
        assert!(!is_auto_cloak_companion_package("com.whatsapp"));
    }
}
