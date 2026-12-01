//
// Created by weishu on 2022/12/9.
//

#ifndef KERNELSU_KSU_H
#define KERNELSU_KSU_H

#include <cstdint>
#include <string>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <utility>

#include "uapi/ksu.h"

uint32_t get_kernel_uapi_version();

uint32_t get_manager_uapi_version();

uint32_t get_version();

bool uid_should_umount(int uid);

bool is_safe_mode();

bool is_lkm_mode();

bool is_lkm_bundled();

bool is_late_load_mode();

bool is_manager();

bool is_pr_build();

using p_key_t = char[KSU_MAX_PACKAGE_NAME];

bool set_app_profile(const app_profile *profile);

int get_app_profile(app_profile *profile);

// Su compat
bool set_su_enabled(bool enabled);

bool is_su_enabled();

// Kernel umount
bool set_kernel_umount_enabled(bool enabled);

bool is_kernel_umount_enabled();

// SELinux hide
int set_selinux_hide_enabled(bool enabled);

bool is_selinux_hide_enabled();

// Mount hide
int set_mount_hide_enabled(bool enabled);

bool is_mount_hide_enabled();

// AVC log spoof
int set_avc_spoof_enabled(bool enabled);
bool is_avc_spoof_enabled();

// CPU spoof SET-MIDR io passthrough (kept struct layout from
// uapi/supercall.h::ksu_set_spoof_cpu_cmd).
int ksu_set_spoof_cpu(const struct ksu_set_spoof_cpu_cmd *cmd);

// KSU_EXTENSION_UMOUNT_PATHS
int umount_paths_wipe();
int umount_paths_add(const char *path, uint32_t flags);
int umount_paths_delete(const char *path);
int umount_paths_list(char *buffer, uint32_t buf_size);

// KSU_EXTENSION_DYNAMIC_MANAGER
int dynamic_manager_get(struct ksu_manager_cmd *cmd);
int dynamic_manager_set(struct ksu_manager_cmd *cmd);

// KSU_EXTENSION_HIDEAPPS
struct hideapps_meta_info {
    uint32_t uapi_version;
    uint32_t supported_flags;
    uint32_t global_flags;
    bool enabled;
    uint32_t app_count;
    uint32_t custom_path_count;
    uint32_t cloak_pkg_count;
    uint32_t active_vfs_inodes;
};

bool hideapps_is_supported();
bool hideapps_is_enabled();
bool hideapps_set_enabled(bool enabled);
int hideapps_get_state(uint32_t *out_flags, uint32_t *out_count, bool *out_enabled);
bool hideapps_get_meta(hideapps_meta_info *out);
bool hideapps_set_flags(uint32_t flags);
int hideapps_add(const char *pkg, uint32_t profile = 0, uint32_t flags = 0);
int hideapps_set_app_policy(const char *pkg, uint32_t profile, uint32_t flags, bool add_if_missing);
int hideapps_remove(const char *pkg);
int hideapps_set_all(const char *pkgs, uint32_t len);
int hideapps_wipe();
int hideapps_list(std::string &out, bool v2 = false);
bool hideapps_is_uid_hidden(int uid);
bool hideapps_audit_uid(int uid, uint32_t *out_eff_flags, uint32_t *out_status_bits);
int hideapps_custom_paths_list(std::string &out);
int hideapps_custom_paths_set_all(const char *paths, uint32_t len);
int hideapps_custom_path_op(uint32_t sub_op, const char *path);
int hideapps_cloak_pkgs_list(std::string &out);
int hideapps_cloak_pkgs_set_all(const char *pkgs, uint32_t len);
int hideapps_cloak_pkg_op(uint32_t sub_op, const char *pkg);

bool get_allow_list(struct ksu_new_get_allow_list_cmd *);

bool get_full_version(char* buff);
bool get_hook_type(char *buff);

// Stealth mode
int get_stealth_state();
bool set_stealth_enabled(bool enabled);

inline std::pair<int, int> legacy_get_info() {
    int32_t version = -1;
    int32_t flags = 0;
    int32_t result = 0;
    prctl(static_cast<int>(0xDEADBEEF), 2, &version, &flags, &result);
    return {version, flags};
}

#define DEFINE_CACHED_GETTER(name, ioctl, cmd_type, field, size) \
    static char g_##name[size] = {0}; \
    bool get_##name(char *buff) { \
        if (g_##name[0] == '\0') { \
            struct cmd_type cmd = {0}; \
            if (ksuctl(ioctl, &cmd) == 0) { \
                snprintf(g_##name, sizeof(g_##name), "%s", cmd.field); \
            } \
        } \
        if (g_##name[0] != '\0') { \
            snprintf(buff, size, "%s", g_##name); \
            return true; \
        } \
        return false; \
    }

#endif //KERNELSU_KSU_H
