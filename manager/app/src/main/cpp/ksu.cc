//
// Created by weishu on 2022/12/9.
//

#include <sys/prctl.h>
#include <cstdint>
#include <cstring>
#include <cstdio>
#include <unistd.h>
#include <utility>
#include <android/log.h>
#include <dirent.h>
#include <cstdlib>

#include <unistd.h>
#include <climits>
#include <sys/syscall.h>
#include <cerrno>
#include "ksu.h"

static int fd = -1;

static inline int scan_driver_fd() {
    const char *kName = "[ksu_driver]";
    DIR *dir = opendir("/proc/self/fd");
    if (!dir) {
        return -1;
    }

    int found = -1;
    struct dirent *de;
    char path[64];
    char target[PATH_MAX];

    while ((de = readdir(dir)) != nullptr) {
        if (de->d_name[0] == '.') {
            continue;
        }

        char *endptr = nullptr;
        long fd_long = strtol(de->d_name, &endptr, 10);
        if (!de->d_name[0] || *endptr != '\0' || fd_long < 0 || fd_long > INT_MAX) {
            continue;
        }

        snprintf(path, sizeof(path), "/proc/self/fd/%s", de->d_name);
        ssize_t n = readlink(path, target, sizeof(target) - 1);
        if (n < 0) {
            continue;
        }
        target[n] = '\0';

        const char *base = strrchr(target, '/');
        base = base ? base + 1 : target;

        if (strstr(base, kName)) {
            found = (int)fd_long;
            break;
        }
    }

    closedir(dir);
    return found;
}

template<typename... Args>
static int ksuctl(unsigned long op, Args &&... args) {

    if (fd < 0) {
        fd = scan_driver_fd();
    }

    static_assert(sizeof...(Args) <= 1, "ioctl expects at most one extra argument");

    return ioctl(fd, op, std::forward<Args>(args)...);
}

static struct ksu_get_info_cmd g_version {};

struct ksu_get_info_cmd get_info() {
    if (!g_version.version) {
        if (ksuctl(KSU_IOCTL_GET_INFO, &g_version) < 0) {
            ksuctl(KSU_IOCTL_GET_INFO_LEGACY, &g_version);
            g_version.uapi_version = 0;
        }
    }
    return g_version;
}

uint32_t get_kernel_uapi_version() {
    auto info = get_info();
    return info.uapi_version;
}

uint32_t get_manager_uapi_version() {
    return KERNEL_SU_UAPI_VERSION;
}

uint32_t get_version() {
    auto info = get_info();
    return info.version;
}

bool get_allow_list(struct ksu_new_get_allow_list_cmd *cmd) {
    return ksuctl(KSU_IOCTL_NEW_GET_ALLOW_LIST, cmd) == 0;
}

bool is_safe_mode() {
    struct ksu_check_safemode_cmd cmd = {};
    ksuctl(KSU_IOCTL_CHECK_SAFEMODE, &cmd);
    return cmd.in_safe_mode;
}

bool is_lkm_mode() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_LKM) != 0;
    }
    return (legacy_get_info().second & KSU_GET_INFO_FLAG_LKM) != 0;
}

bool is_lkm_bundled() {
    auto info = get_info();
    return (info.flags & KSU_GET_INFO_FLAG_LKM) != 0 &&
           (info.flags & KSU_GET_INFO_FLAG_BUNDLED) != 0;
}

bool is_late_load_mode() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_LATE_LOAD) != 0;
    }
    return false;
}

bool is_manager() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_MANAGER) != 0;
    }
    return legacy_get_info().first > 0;
}

bool is_pr_build() {
    auto info = get_info();
    if (info.version > 0) {
        return (info.flags & KSU_GET_INFO_FLAG_PR_BUILD) != 0;
    }
    return false;
}

bool uid_should_umount(int uid) {
    struct ksu_uid_should_umount_cmd cmd = {};
    cmd.uid = uid;
    ksuctl(KSU_IOCTL_UID_SHOULD_UMOUNT, &cmd);
    return cmd.should_umount;
}

bool set_app_profile(const app_profile *profile) {
    struct ksu_set_app_profile_cmd cmd = {};
    cmd.profile = *profile;
    return ksuctl(KSU_IOCTL_SET_APP_PROFILE, &cmd) == 0;
}

int get_app_profile(app_profile *profile) {
    struct ksu_get_app_profile_cmd cmd = {.profile = *profile};
    int ret = ksuctl(KSU_IOCTL_GET_APP_PROFILE, &cmd);
    *profile = cmd.profile;
    return ret;
}

bool set_su_enabled(bool enabled) {
    struct ksu_set_feature_cmd cmd = {};
    cmd.feature_id = KSU_FEATURE_SU_COMPAT;
    cmd.value = enabled ? 1 : 0;
    return ksuctl(KSU_IOCTL_SET_FEATURE, &cmd) == 0;
}

bool is_su_enabled() {
    struct ksu_get_feature_cmd cmd = {};
    cmd.feature_id = KSU_FEATURE_SU_COMPAT;
    if (ksuctl(KSU_IOCTL_GET_FEATURE, &cmd) != 0) {
        return false;
    }
    if (!(cmd.supported & KSU_FEATURE_FLAG_SUPPORTED)) {
        return false;
    }
    return cmd.value != 0;
}

static inline bool get_feature(uint32_t feature_id, uint64_t *out_value, bool *out_supported) {
    struct ksu_get_feature_cmd cmd = {};
    cmd.feature_id = feature_id;
    if (ksuctl(KSU_IOCTL_GET_FEATURE, &cmd) != 0) {
        return false;
    }
    if (out_value) *out_value = cmd.value;
    if (out_supported) *out_supported = cmd.supported & KSU_FEATURE_FLAG_SUPPORTED;
    return true;
}

static inline bool set_feature(uint32_t feature_id, uint64_t value) {
    struct ksu_set_feature_cmd cmd = {};
    cmd.feature_id = feature_id;
    cmd.value = value;
    return ksuctl(KSU_IOCTL_SET_FEATURE, &cmd) == 0;
}

bool set_kernel_umount_enabled(bool enabled) {
    return set_feature(KSU_FEATURE_KERNEL_UMOUNT, enabled ? 1 : 0);
}

bool is_kernel_umount_enabled() {
    uint64_t value = 0;
    bool supported = false;
    if (!get_feature(KSU_FEATURE_KERNEL_UMOUNT, &value, &supported)) {
        return false;
    }
    if (!supported) {
        return false;
    }
    return value != 0;
}

int set_selinux_hide_enabled(bool enabled) {
    if (!set_feature(KSU_FEATURE_SELINUX_HIDE, enabled ? 1 : 0)) {
        return -errno;
    }
    return 0;
}

bool is_selinux_hide_enabled() {
    uint64_t value = 0;
    bool supported = false;
    if (!get_feature(KSU_FEATURE_SELINUX_HIDE, &value, &supported)) {
        return false;
    }
    if (!supported) {
        return false;
    }
    return value != 0;
}

int set_mount_hide_enabled(bool enabled) {
    if (!set_feature(KSU_FEATURE_MOUNT_HIDE, enabled ? 1 : 0)) {
        return -errno;
    }
    return 0;
}

bool is_mount_hide_enabled() {
    uint64_t value = 0;
    bool supported = false;
    if (!get_feature(KSU_FEATURE_MOUNT_HIDE, &value, &supported)) {
        return false;
    }
    if (!supported) {
        return false;
    }
    return value != 0;
}

int set_avc_spoof_enabled(bool enabled) {
    return set_feature(KSU_FEATURE_AVC_SPOOF, enabled ? 1 : 0) ? 0 : -errno;
}

bool is_avc_spoof_enabled() {
    uint64_t value = 0;
    bool supported = false;
    return get_feature(KSU_FEATURE_AVC_SPOOF, &value, &supported) && supported && value != 0;
}

// Custom
DEFINE_CACHED_GETTER(full_version, KSU_IOCTL_GET_FULL_VERSION, ksu_get_full_version_cmd, version_full, 255)
DEFINE_CACHED_GETTER(hook_type, KSU_IOCTL_HOOK_TYPE, ksu_hook_type_cmd, hook_type, 32)

int get_stealth_state() {
    struct ksu_stealth_cmd cmd = {};
    if (ksuctl(KSU_IOCTL_STEALTH_GET, &cmd) < 0) {
        return -1;
    }
    return cmd.enabled != 0 ? 1 : 0;
}

bool set_stealth_enabled(bool enabled) {
    struct ksu_stealth_cmd cmd = {};
    cmd.enabled = enabled ? 1 : 0;
    return ksuctl(KSU_IOCTL_STEALTH_SET, &cmd) == 0;
}

static int ksu_extension_call(struct ksu_extension_cmd *cmd) {
    return ksuctl(KSU_IOCTL_EXTENSION, cmd);
}

int ksu_set_spoof_cpu(const struct ksu_set_spoof_cpu_cmd *cmd) {
    if (!cmd) return -EINVAL;
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_CPU_SPOOF;
    ec.op = KSU_EXTENSION_IO;
    ec.user_ptr = (uint64_t)(uintptr_t)cmd;
    return ksu_extension_call(&ec);
}


int umount_paths_wipe() {
    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_WIPE;
    return ksu_extension_call(&cmd);
}

int umount_paths_add(const char *path, uint32_t flags) {
    if (!path) return -EINVAL;
    struct ksu_extension_umount_cmd uc = {};
    uc.op = KSU_UMOUNT_IO_OP_ADD;
    uc.payload.add.mode = KSU_UMOUNT_ADD;
    uc.payload.add.flags = flags;
    uc.payload.add.arg = (uintptr_t)path;

    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_IO;
    cmd.user_ptr = (uint64_t)(uintptr_t)&uc;
    return ksu_extension_call(&cmd);
}

int umount_paths_delete(const char *path) {
    if (!path) return -EINVAL;
    struct ksu_extension_umount_cmd uc = {};
    uc.op = KSU_UMOUNT_IO_OP_DEL;
    uc.payload.add.mode = KSU_UMOUNT_DEL;
    uc.payload.add.flags = 0;
    uc.payload.add.arg = (uintptr_t)path;

    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_IO;
    cmd.user_ptr = (uint64_t)(uintptr_t)&uc;
    return ksu_extension_call(&cmd);
}

int umount_paths_list(char *buffer, uint32_t buf_size) {
    if (!buffer || buf_size == 0) return -EINVAL;
    struct ksu_extension_umount_cmd uc = {};
    uc.op = KSU_UMOUNT_IO_OP_LIST;
    uc.payload.list.buf_size = buf_size;
    uc.payload.list.arg = (uintptr_t)buffer;

    struct ksu_extension_cmd cmd = {};
    cmd.id = KSU_EXTENSION_UMOUNT_PATHS;
    cmd.op = KSU_EXTENSION_IO;
    cmd.user_ptr = (uint64_t)(uintptr_t)&uc;
    return ksu_extension_call(&cmd);
}

// ----- Dynamic manager -----
int dynamic_manager_get(struct ksu_manager_cmd *cmd) {
    if (!cmd) return -EINVAL;
    cmd->operation = KSU_MANAGER_GET;
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_DYNAMIC_MANAGER;
    ec.op = KSU_EXTENSION_IO;
    ec.user_ptr = (uint64_t)(uintptr_t)cmd;
    return ksu_extension_call(&ec);
}

int dynamic_manager_set(struct ksu_manager_cmd *cmd) {
    if (!cmd) return -EINVAL;
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_DYNAMIC_MANAGER;
    ec.op = KSU_EXTENSION_IO;
    ec.user_ptr = (uint64_t)(uintptr_t)cmd;
    return ksu_extension_call(&ec);
}

// ----- Hideapps SU -----
static int hideapps_io(struct ksu_extension_hideapps_cmd *hc) {
    if (!hc) return -EINVAL;
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_HIDEAPPS;
    ec.op = KSU_EXTENSION_IO;
    ec.api_version = KSU_EXTENSION_API_VERSION;
    ec.user_ptr = (uint64_t)(uintptr_t)hc;
    return ksu_extension_call(&ec);
}

bool hideapps_is_supported() {
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_HIDEAPPS;
    ec.op = KSU_EXTENSION_GET;
    ec.api_version = KSU_EXTENSION_API_VERSION;
    if (ksu_extension_call(&ec) != 0) {
        return false;
    }
    return (ec.supported & KSU_FEATURE_FLAG_SUPPORTED) != 0;
}

bool hideapps_is_enabled() {
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_HIDEAPPS;
    ec.op = KSU_EXTENSION_GET;
    ec.api_version = KSU_EXTENSION_API_VERSION;
    if (ksu_extension_call(&ec) != 0) {
        return false;
    }
    return (ec.supported & KSU_FEATURE_FLAG_SUPPORTED) != 0 && ec.value != 0;
}

bool hideapps_set_enabled(bool enabled) {
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_HIDEAPPS;
    ec.op = KSU_EXTENSION_SET;
    ec.api_version = KSU_EXTENSION_API_VERSION;
    ec.value = enabled ? 1 : 0;
    return ksu_extension_call(&ec) == 0;
}

int hideapps_get_state(uint32_t *out_flags, uint32_t *out_count, bool *out_enabled) {
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_GET_STATE;
    int ret = hideapps_io(&hc);
    if (ret != 0) return ret;
    if (out_flags) *out_flags = hc.flags;
    if (out_count) *out_count = hc.uid;
    if (out_enabled) *out_enabled = hc.buf_size != 0;
    return 0;
}

bool hideapps_get_meta(hideapps_meta_info *out) {
    if (!out) return false;
    struct ksu_hideapps_meta meta = {};
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_GET_META;
    hc.buf_size = sizeof(meta);
    hc.arg = (uint64_t)(uintptr_t)&meta;
    if (hideapps_io(&hc) == 0 && meta.uapi_version > 0) {
        out->uapi_version = meta.uapi_version;
        out->supported_flags = meta.supported_flags;
        out->global_flags = meta.global_flags;
        out->enabled = meta.enabled != 0;
        out->app_count = meta.app_count;
        out->custom_path_count = meta.custom_path_count;
        out->cloak_pkg_count = meta.cloak_pkg_count;
        out->active_vfs_inodes = meta.active_vfs_inodes;
        return true;
    }

    uint32_t flags = 0, count = 0;
    bool enabled = false;
    if (hideapps_get_state(&flags, &count, &enabled) != 0) return false;
    out->uapi_version = 2;
    out->supported_flags = 0x7Fu;
    out->global_flags = flags;
    out->enabled = enabled;
    out->app_count = count;
    out->custom_path_count = 0;
    out->cloak_pkg_count = 0;
    out->active_vfs_inodes = 0;
    return true;
}

bool hideapps_set_flags(uint32_t flags) {
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_SET_FLAGS;
    hc.flags = flags;
    return hideapps_io(&hc) == 0;
}

int hideapps_add(const char *pkg, uint32_t profile, uint32_t flags) {
    if (!pkg || !pkg[0]) return -EINVAL;
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_ADD;
    hc.uid = profile;
    hc.flags = flags;
    hc.buf_size = static_cast<uint32_t>(strlen(pkg) + 1);
    hc.arg = (uint64_t)(uintptr_t)pkg;
    return hideapps_io(&hc);
}

int hideapps_set_app_policy(const char *pkg, uint32_t profile, uint32_t flags, bool add_if_missing) {
    if (!pkg || !pkg[0]) return -EINVAL;
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_SET_APP_POLICY;
    hc.uid = profile;
    hc.flags = flags;
    hc.buf_size = add_if_missing ? 1u : 0u;
    hc.arg = (uint64_t)(uintptr_t)pkg;
    return hideapps_io(&hc);
}

int hideapps_remove(const char *pkg) {
    if (!pkg || !pkg[0]) return -EINVAL;
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_DEL;
    hc.buf_size = static_cast<uint32_t>(strlen(pkg) + 1);
    hc.arg = (uint64_t)(uintptr_t)pkg;
    return hideapps_io(&hc);
}

int hideapps_set_all(const char *pkgs, uint32_t len) {
    if (!pkgs) return -EINVAL;
    if (len == 0) return hideapps_wipe();
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_SET_ALL;
    hc.buf_size = len;
    hc.arg = (uint64_t)(uintptr_t)pkgs;
    return hideapps_io(&hc);
}

int hideapps_wipe() {
    struct ksu_extension_cmd ec = {};
    ec.id = KSU_EXTENSION_HIDEAPPS;
    ec.op = KSU_EXTENSION_WIPE;
    ec.api_version = KSU_EXTENSION_API_VERSION;
    return ksu_extension_call(&ec);
}

static int hideapps_fetch_string(uint32_t op, uint32_t sub_op, std::string &out) {
    out.clear();
    struct ksu_extension_hideapps_cmd probe = {};
    probe.op = op;
    probe.uid = sub_op;
    int ret = hideapps_io(&probe);
    if (ret != 0) return ret;
    if (probe.uid == 0 || probe.buf_size <= 1) return 0;

    uint32_t cap = probe.buf_size;
    if (cap < 64) cap = 64;
    if (cap > 131072) cap = 131072;
    std::string buf(cap, '\0');

    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = op;
    hc.uid = sub_op;
    hc.buf_size = cap;
    hc.arg = (uint64_t)(uintptr_t)buf.data();
    ret = hideapps_io(&hc);
    if (ret != 0) return ret;

    uint32_t used = hc.buf_size;
    if (used > cap) used = cap;
    out.assign(buf.data(), used);
    return 0;
}

int hideapps_list(std::string &out, bool v2) {
    if (v2) {
        int ret = hideapps_fetch_string(KSU_HIDEAPPS_IO_OP_LIST_V2, 0, out);
        if (ret == 0) return 0;
    }
    return hideapps_fetch_string(KSU_HIDEAPPS_IO_OP_LIST, 0, out);
}

bool hideapps_is_uid_hidden(int uid) {
    if (uid < 0) return false;
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_CHECK_UID;
    hc.uid = static_cast<uint32_t>(uid);
    if (hideapps_io(&hc) != 0) return false;
    return hc.flags != 0;
}

bool hideapps_audit_uid(int uid, uint32_t *out_eff_flags, uint32_t *out_status_bits) {
    if (uid < 0) return false;
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_AUDIT_UID;
    hc.uid = static_cast<uint32_t>(uid);
    if (hideapps_io(&hc) == 0) {
        if (out_eff_flags) *out_eff_flags = hc.flags;
        if (out_status_bits) *out_status_bits = hc.buf_size;
        return true;
    }
    bool hidden = hideapps_is_uid_hidden(uid);
    if (out_eff_flags) *out_eff_flags = hidden ? KSU_HIDEAPP_FLAGS_DEFAULT : 0u;
    if (out_status_bits) *out_status_bits = hidden ? 1u : 0u;
    return false;
}

int hideapps_custom_paths_list(std::string &out) {
    return hideapps_fetch_string(KSU_HIDEAPPS_IO_OP_CUSTOM_PATHS, KSU_HIDEAPPS_SUBOP_LIST, out);
}

int hideapps_custom_paths_set_all(const char *paths, uint32_t len) {
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_CUSTOM_PATHS;
    hc.uid = KSU_HIDEAPPS_SUBOP_SET_ALL;
    hc.buf_size = len;
    hc.arg = (uint64_t)(uintptr_t)(paths ? paths : "");
    return hideapps_io(&hc);
}

int hideapps_custom_path_op(uint32_t sub_op, const char *path) {
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_CUSTOM_PATHS;
    hc.uid = sub_op;
    if (path) {
        hc.buf_size = static_cast<uint32_t>(strlen(path) + 1);
        hc.arg = (uint64_t)(uintptr_t)path;
    }
    return hideapps_io(&hc);
}

int hideapps_cloak_pkgs_list(std::string &out) {
    return hideapps_fetch_string(KSU_HIDEAPPS_IO_OP_CLOAK_PKGS, KSU_HIDEAPPS_SUBOP_LIST, out);
}

int hideapps_cloak_pkgs_set_all(const char *pkgs, uint32_t len) {
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_CLOAK_PKGS;
    hc.uid = KSU_HIDEAPPS_SUBOP_SET_ALL;
    hc.buf_size = len;
    hc.arg = (uint64_t)(uintptr_t)(pkgs ? pkgs : "");
    return hideapps_io(&hc);
}

int hideapps_cloak_pkg_op(uint32_t sub_op, const char *pkg) {
    struct ksu_extension_hideapps_cmd hc = {};
    hc.op = KSU_HIDEAPPS_IO_OP_CLOAK_PKGS;
    hc.uid = sub_op;
    if (pkg) {
        hc.buf_size = static_cast<uint32_t>(strlen(pkg) + 1);
        hc.arg = (uint64_t)(uintptr_t)pkg;
    }
    return hideapps_io(&hc);
}
