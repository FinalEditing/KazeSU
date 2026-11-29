// SPDX-License-Identifier: GPL-2.0
/*
 * Hideapps SU extension.
 *
 * Provides per-app comprehensive, persistent stock-kernel isolation for apps
 * placed in the Hideapps SU list:
 *   - Persists package names, enabled state, and protection flags to
 *     /data/adb/ksu/.hideapps directly from the kernel (loaded on post-fs-data).
 *   - Re-resolves package -> appid mappings automatically on every packages.list
 *     change via track_throne() so reinstalls/updates never lose protection.
 *   - Publishes lockless RCU bitmaps (appids 10000..19999) + manager UID
 *     snapshots gated by a static key (zero overhead when empty/disabled).
 *   - Synchronizes TIF_KSU_HIDEAPP / TIF_PROC_UMOUNTED / TIF_PROC_NO_SU /
 *     TIF_KSU_DISABLE_ESCAPE_WITH_ROOT across live tasks immediately.
 *   - Marks KSU/SUSFS/Zygisk and manager VFS paths with AS_FLAGS_KSU_HIDEAPP_PATH
 *     so hidden apps receive -ENOENT (stock behavior) instead of -EACCES.
 */
#include <linux/bitmap.h>
#include <linux/cred.h>
#include <linux/ctype.h>
#include <linux/errno.h>
#include <linux/fcntl.h>
#include <linux/file.h>
#include <linux/fs.h>
#include <linux/jump_label.h>
#include <linux/kernel.h>
#include <linux/list.h>
#include <linux/mutex.h>
#include <linux/namei.h>
#include <linux/path.h>
#include <linux/rcupdate.h>
#include <linux/sched.h>
#include <linux/sched/signal.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/thread_info.h>
#include <linux/types.h>
#include <linux/uaccess.h>
#include <linux/version.h>
#include <linux/vmalloc.h>
#include <linux/workqueue.h>

#ifdef CONFIG_KSU_SUSFS
#include <linux/susfs_def.h>
#endif

#include "compat/kernel_compat.h"
#include "extension/hideapps.h"
#include "extension/dynamic_manager.h"
#include "klog.h" // IWYU pragma: keep
#include "ksu.h"
#include "manager/apk_sign.h"
#include "manager/manager_identity.h"
#include "manager/throne_tracker.h"
#include "policy/allowlist.h"
#include "policy/app_profile.h"
#include "selinux/selinux.h"

#define KSU_HIDEAPPS_FILE "/data/adb/ksu/.hideapps"
#define KSU_HIDEAPPS_PACKAGES_LIST "/data/system/packages.list"
#define KSU_HIDEAPPS_MAGIC 0x4B534841U /* 'KSHA' */
#define KSU_HIDEAPPS_VERSION 1U
#define KSU_HIDEAPPS_MAX_ENTRIES 1024U
#define KSU_HIDEAPPS_MAX_IO_BUF (64U * 1024U)
#define KSU_HIDEAPPS_APPID_COUNT (LAST_APPLICATION_UID - FIRST_APPLICATION_UID + 1)
#define KSU_HIDEAPPS_MAX_MGR_PKGS 32U
#define KSU_HIDEAPPS_DATA_PATH_LEN 384

#ifndef TIF_KSU_HIDEAPP
#define TIF_KSU_HIDEAPP 36
#endif

#ifndef AS_FLAGS_KSU_HIDEAPP_PATH
#define AS_FLAGS_KSU_HIDEAPP_PATH 40
#endif

struct ksu_hideapps_file_hdr {
    __u32 magic;
    __u32 version;
    __u32 enabled;
    __u32 flags;
    __u32 count;
};

struct ksu_hideapp_entry {
    struct list_head list;
    char package[KSU_MAX_PACKAGE_NAME];
    uid_t appid; /* KSU_INVALID_APPID when not currently installed */
};

struct ksu_hideapp_bitmap {
    struct rcu_head rcu;
    unsigned long bits[BITS_TO_LONGS(KSU_HIDEAPPS_APPID_COUNT)];
};

struct ksu_hideapp_mgr_uids {
    struct rcu_head rcu;
    u32 count;
    uid_t appids[KSU_HIDEAPPS_MAX_MGR_PKGS];
};

static DEFINE_STATIC_KEY_FALSE(ksu_hideapps_active_key);
static DEFINE_MUTEX(ksu_hideapps_mutex);
static DEFINE_MUTEX(ksu_hideapps_mgr_pkg_mutex);

static LIST_HEAD(ksu_hideapps_list);
static u32 ksu_hideapps_count;
static bool ksu_hideapps_enabled = true;
static u32 ksu_hideapps_flags = KSU_HIDEAPP_FLAGS_DEFAULT;

static struct ksu_hideapp_bitmap __rcu *ksu_hideapps_bitmap;
static struct ksu_hideapp_mgr_uids __rcu *ksu_hideapps_mgr_uids;

static char ksu_hideapps_mgr_pkgs[KSU_HIDEAPPS_MAX_MGR_PKGS][KSU_MAX_PACKAGE_NAME];
static u32 ksu_hideapps_mgr_pkg_count;

static void ksu_hideapps_vfs_work_fn(struct work_struct *work);
static void ksu_hideapps_persist_work_fn(struct work_struct *work);
static DECLARE_WORK(ksu_hideapps_vfs_work, ksu_hideapps_vfs_work_fn);
static DECLARE_WORK(ksu_hideapps_persist_work, ksu_hideapps_persist_work_fn);

static bool ksu_hideapp_package_valid(const char *pkg)
{
    size_t len;
    size_t i;

    if (!pkg)
        return false;
    len = strnlen(pkg, KSU_MAX_PACKAGE_NAME);
    if (len == 0 || len >= KSU_MAX_PACKAGE_NAME)
        return false;
    if (!isalpha((unsigned char)pkg[0]))
        return false;
    for (i = 0; i < len; i++) {
        unsigned char c = (unsigned char)pkg[i];
        if (!isalnum(c) && c != '_' && c != '.')
            return false;
    }
    return true;
}

static bool ksu_hideapp_is_protected_manager_pkg(const char *pkg)
{
    u32 i;
    bool match = false;

    if (!pkg)
        return false;
    if (!strcmp(pkg, KSU_PACKAGE_NAME))
        return true;

    mutex_lock(&ksu_hideapps_mgr_pkg_mutex);
    for (i = 0; i < ksu_hideapps_mgr_pkg_count; i++) {
        if (!strcmp(ksu_hideapps_mgr_pkgs[i], pkg)) {
            match = true;
            break;
        }
    }
    mutex_unlock(&ksu_hideapps_mgr_pkg_mutex);
    return match;
}

/* Lockless RCU check: safe under tasklist_lock and atomic contexts */
bool ksu_hideapps_is_manager_uid(uid_t uid)
{
    struct ksu_hideapp_mgr_uids *mgrs;
    uid_t appid;
    u32 i;
    bool found = false;

    if (uid < FIRST_APPLICATION_UID)
        return false;

    appid = uid % PER_USER_RANGE;
    if (ksu_is_manager_appid_valid() && ksu_get_manager_appid() == appid)
        return true;

    rcu_read_lock();
    mgrs = rcu_dereference(ksu_hideapps_mgr_uids);
    if (mgrs) {
        for (i = 0; i < mgrs->count; i++) {
            if (mgrs->appids[i] == appid) {
                found = true;
                break;
            }
        }
    }
    rcu_read_unlock();
    return found;
}

bool ksu_hideapps_is_uid_hidden(uid_t uid)
{
    struct ksu_hideapp_bitmap *bm;
    uid_t appid;
    bool hidden = false;

    if (!static_branch_unlikely(&ksu_hideapps_active_key))
        return false;

    if (uid < FIRST_APPLICATION_UID)
        return false;

    if (unlikely(ksu_hideapps_is_manager_uid(uid)))
        return false;

    if (is_isolated_process(uid))
        return !!(READ_ONCE(ksu_hideapps_flags) & KSU_HIDEAPP_FLAG_COVER_ISOLATED);

    if (!is_appuid(uid))
        return false;

    appid = uid % PER_USER_RANGE;

    rcu_read_lock();
    bm = rcu_dereference(ksu_hideapps_bitmap);
    if (bm)
        hidden = test_bit(appid - FIRST_APPLICATION_UID, bm->bits);
    rcu_read_unlock();

    return hidden;
}

bool ksu_hideapps_is_uid_hidden_with_flag(uid_t uid, u32 flag)
{
    if (!static_branch_unlikely(&ksu_hideapps_active_key))
        return false;

    if (flag && !(READ_ONCE(ksu_hideapps_flags) & flag))
        return false;

    return ksu_hideapps_is_uid_hidden(uid);
}

bool ksu_hideapps_is_current_hidden(u32 flag)
{
    if (!static_branch_unlikely(&ksu_hideapps_active_key))
        return false;

    if (flag && !(READ_ONCE(ksu_hideapps_flags) & flag))
        return false;

    if (unlikely(test_thread_flag(TIF_KSU_HIDEAPP)))
        return true;

    return ksu_hideapps_is_uid_hidden(current_uid().val);
}

bool ksu_hideapps_is_manager_or_ksu_task(struct task_struct *task)
{
    const struct cred *cred;
    uid_t uid;
    bool ksu_dom;

    if (!task)
        return false;

    rcu_read_lock();
    cred = __task_cred(task);
    uid = cred->uid.val;
    ksu_dom = is_task_ksu_domain(cred);
    rcu_read_unlock();

    if (ksu_dom)
        return true;
    return ksu_hideapps_is_manager_uid(uid);
}

static void ksu_hideapps_update_static_key_locked(void)
{
    bool want_active = ksu_hideapps_enabled && ksu_hideapps_count > 0;

    if (want_active) {
        if (!static_key_enabled(&ksu_hideapps_active_key))
            static_branch_enable(&ksu_hideapps_active_key);
    } else {
        if (static_key_enabled(&ksu_hideapps_active_key))
            static_branch_disable(&ksu_hideapps_active_key);
    }
}

static void ksu_hideapps_publish_bitmap_locked(void)
{
    struct ksu_hideapp_bitmap *new_bm, *old_bm;
    struct ksu_hideapp_entry *entry;

    new_bm = kzalloc(sizeof(*new_bm), GFP_KERNEL);
    if (!new_bm) {
        pr_err("hideapps: failed to allocate bitmap\n");
        return;
    }

    list_for_each_entry (entry, &ksu_hideapps_list, list) {
        uid_t appid = entry->appid;

        if (appid == KSU_INVALID_APPID)
            continue;
        if (appid < FIRST_APPLICATION_UID || appid > LAST_APPLICATION_UID)
            continue;
        if (unlikely(is_uid_manager(appid)))
            continue;
        set_bit(appid - FIRST_APPLICATION_UID, new_bm->bits);
    }

    old_bm = rcu_dereference_protected(ksu_hideapps_bitmap, lockdep_is_held(&ksu_hideapps_mutex));
    rcu_assign_pointer(ksu_hideapps_bitmap, new_bm);
    if (old_bm)
        kfree_rcu(old_bm, rcu);

    ksu_hideapps_update_static_key_locked();
}

static void ksu_hideapps_sync_running_tasks(void)
{
    struct task_struct *p, *t;
    bool active = static_key_enabled(&ksu_hideapps_active_key);

    rcu_read_lock();
    for_each_process_thread (p, t) {
        uid_t uid = __task_cred(t)->uid.val;
        bool hidden = active && ksu_hideapps_is_uid_hidden(uid);

        if (hidden) {
            set_tsk_thread_flag(t, TIF_KSU_HIDEAPP);
            set_tsk_thread_flag(t, TIF_KSU_DISABLE_ESCAPE_WITH_ROOT);
#ifdef CONFIG_KSU_SUSFS
            set_tsk_thread_flag(t, TIF_PROC_NO_SU);
            set_tsk_thread_flag(t, TIF_PROC_UMOUNTED);
#endif
        } else if (test_tsk_thread_flag(t, TIF_KSU_HIDEAPP)) {
            clear_tsk_thread_flag(t, TIF_KSU_HIDEAPP);
            clear_tsk_thread_flag(t, TIF_KSU_DISABLE_ESCAPE_WITH_ROOT);
#ifdef CONFIG_KSU_SUSFS
            if (is_uid_manager(uid) || __ksu_is_allow_uid(uid))
                clear_tsk_thread_flag(t, TIF_PROC_NO_SU);
#endif
        }
    }
    rcu_read_unlock();
}

static void ksu_hideapps_update_mgr_snapshot_from_uids(struct list_head *uid_list)
{
    struct ksu_hideapp_mgr_uids *new_mgrs, *old_mgrs;
    struct uid_data *np;
    u32 i;

    new_mgrs = kzalloc(sizeof(*new_mgrs), GFP_KERNEL);
    if (!new_mgrs)
        return;

    mutex_lock(&ksu_hideapps_mgr_pkg_mutex);
    ksu_hideapps_mgr_pkg_count = 0;

    /* Always track the canonical KSU_PACKAGE_NAME */
    strscpy(ksu_hideapps_mgr_pkgs[ksu_hideapps_mgr_pkg_count++], KSU_PACKAGE_NAME, KSU_MAX_PACKAGE_NAME);

    if (ksu_is_manager_appid_valid()) {
        new_mgrs->appids[new_mgrs->count++] = ksu_get_manager_appid();
    }

    if (uid_list) {
        list_for_each_entry (np, uid_list, list) {
            uid_t appid = np->uid % PER_USER_RANGE;
            bool is_mgr = is_uid_manager(np->uid);

            if (!is_mgr && strcmp(np->package, KSU_PACKAGE_NAME) != 0)
                continue;

            if (is_mgr && new_mgrs->count < KSU_HIDEAPPS_MAX_MGR_PKGS) {
                bool dup_uid = false;
                for (i = 0; i < new_mgrs->count; i++) {
                    if (new_mgrs->appids[i] == appid) {
                        dup_uid = true;
                        break;
                    }
                }
                if (!dup_uid)
                    new_mgrs->appids[new_mgrs->count++] = appid;
            }

            if (ksu_hideapps_mgr_pkg_count < KSU_HIDEAPPS_MAX_MGR_PKGS) {
                bool dup_pkg = false;
                for (i = 0; i < ksu_hideapps_mgr_pkg_count; i++) {
                    if (!strcmp(ksu_hideapps_mgr_pkgs[i], np->package)) {
                        dup_pkg = true;
                        break;
                    }
                }
                if (!dup_pkg)
                    strscpy(ksu_hideapps_mgr_pkgs[ksu_hideapps_mgr_pkg_count++], np->package, KSU_MAX_PACKAGE_NAME);
            }
        }
    }

    old_mgrs = rcu_dereference_protected(ksu_hideapps_mgr_uids, lockdep_is_held(&ksu_hideapps_mgr_pkg_mutex));
    rcu_assign_pointer(ksu_hideapps_mgr_uids, new_mgrs);
    mutex_unlock(&ksu_hideapps_mgr_pkg_mutex);

    if (old_mgrs)
        kfree_rcu(old_mgrs, rcu);
}

static void ksu_hideapps_resolve_from_uid_list_locked(struct list_head *uid_list)
{
    struct ksu_hideapp_entry *entry;
    struct uid_data *np;

    list_for_each_entry (entry, &ksu_hideapps_list, list) {
        entry->appid = KSU_INVALID_APPID;
        list_for_each_entry (np, uid_list, list) {
            if (!strcmp(entry->package, np->package)) {
                entry->appid = np->uid % PER_USER_RANGE;
                break;
            }
        }
    }
}

static int ksu_hideapps_read_packages_list(struct list_head *uid_list)
{
    const struct cred *saved;
    struct file *fp;
    char chr = 0;
    loff_t pos = 0;
    loff_t line_start = 0;
    char buf[KSU_MAX_PACKAGE_NAME];

    if (!ksu_cred)
        return -ENOENT;

    saved = override_creds(ksu_cred);
    fp = filp_open(KSU_HIDEAPPS_PACKAGES_LIST, O_RDONLY, 0);
    if (IS_ERR(fp)) {
        int err = PTR_ERR(fp);
        revert_creds(saved);
        return err;
    }

    for (;;) {
        ssize_t count = ksu_kernel_read_compat(fp, &chr, sizeof(chr), &pos);
        if (count != sizeof(chr))
            break;
        if (chr != '\n')
            continue;

        count = ksu_kernel_read_compat(fp, buf, sizeof(buf) - 1, &line_start);
        if (count <= 0)
            break;
        buf[count] = '\0';
        line_start = pos;

        {
            char *tmp = buf;
            char *package = strsep(&tmp, " ");
            char *uid_str = strsep(&tmp, " ");
            u32 uid_val;
            struct uid_data *data;

            if (!package || !uid_str)
                continue;
            if (kstrtou32(uid_str, 10, &uid_val))
                continue;

            data = kzalloc(sizeof(*data), GFP_KERNEL);
            if (!data)
                break;
            data->uid = uid_val;
            strscpy(data->package, package, sizeof(data->package));
            list_add_tail(&data->list, uid_list);
        }
    }

    filp_close(fp, NULL);
    revert_creds(saved);
    return 0;
}

static void ksu_hideapps_free_uid_list(struct list_head *uid_list)
{
    struct uid_data *np, *n;

    list_for_each_entry_safe (np, n, uid_list, list) {
        list_del(&np->list);
        kfree(np);
    }
}

static void ksu_hideapps_resolve_uids_locked(void)
{
    LIST_HEAD(uid_list);

    if (ksu_hideapps_read_packages_list(&uid_list) == 0) {
        ksu_hideapps_update_mgr_snapshot_from_uids(&uid_list);
        ksu_hideapps_resolve_from_uid_list_locked(&uid_list);
        ksu_hideapps_free_uid_list(&uid_list);
    } else {
        ksu_hideapps_update_mgr_snapshot_from_uids(NULL);
    }
}

/* -------------------------------------------------------------------------
 * Automatic VFS inode marking (AS_FLAGS_KSU_HIDEAPP_PATH)
 * ------------------------------------------------------------------------- */

static void ksu_hideapps_mark_path_inode(const char *pathname)
{
    struct path path;
    struct inode *inode;

    if (!pathname || !pathname[0])
        return;

    if (kern_path(pathname, 0, &path))
        return;

    inode = d_backing_inode(path.dentry);
    if (inode && inode->i_mapping &&
        !test_bit(AS_FLAGS_KSU_HIDEAPP_PATH, &inode->i_mapping->flags)) {
        set_bit(AS_FLAGS_KSU_HIDEAPP_PATH, &inode->i_mapping->flags);
    }
    path_put(&path);
}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 1, 0)
#define HIDEAPPS_FILLDIR_RET bool
#define HIDEAPPS_FILLDIR_CONT true
#else
#define HIDEAPPS_FILLDIR_RET int
#define HIDEAPPS_FILLDIR_CONT 0
#endif

struct hideapps_app_scan_ctx {
    struct dir_context ctx;
    const char *parent_dir;
    char (*mgr_pkgs)[KSU_MAX_PACKAGE_NAME];
    u32 mgr_pkg_count;
    int depth;
    u32 child_count;
    bool matched_mgr;
};

static bool ksu_hideapps_pkg_in_list(const char *pkg, char (*list)[KSU_MAX_PACKAGE_NAME], u32 count)
{
    u32 i;

    for (i = 0; i < count; i++) {
        if (!strcmp(pkg, list[i]))
            return true;
    }
    return false;
}

static void ksu_hideapps_scan_data_app_dir(const char *dir_path, int depth,
                                       char (*mgr_pkgs)[KSU_MAX_PACKAGE_NAME], u32 mgr_pkg_count);

static HIDEAPPS_FILLDIR_RET ksu_hideapps_app_dir_actor(struct dir_context *ctx, const char *name,
                                                   int namelen, loff_t off, u64 ino, unsigned int d_type)
{
    struct hideapps_app_scan_ctx *scan = container_of(ctx, struct hideapps_app_scan_ctx, ctx);
    char sub_path[KSU_HIDEAPPS_DATA_PATH_LEN];
    char pkg[KSU_MAX_PACKAGE_NAME];

    if ((namelen == 1 && name[0] == '.') || (namelen == 2 && name[0] == '.' && name[1] == '.'))
        return HIDEAPPS_FILLDIR_CONT;

    scan->child_count++;

    if (d_type != DT_DIR && d_type != DT_UNKNOWN)
        return HIDEAPPS_FILLDIR_CONT;

    if (snprintf(sub_path, sizeof(sub_path), "%s/%.*s", scan->parent_dir, namelen, name) >= (int)sizeof(sub_path))
        return HIDEAPPS_FILLDIR_CONT;

    if (get_pkg_from_apk_dir_path(pkg, sub_path) >= 0 &&
        ksu_hideapps_pkg_in_list(pkg, scan->mgr_pkgs, scan->mgr_pkg_count)) {
        ksu_hideapps_mark_path_inode(sub_path);
        scan->matched_mgr = true;
        return HIDEAPPS_FILLDIR_CONT;
    }

    if (scan->depth > 0 && namelen >= 2 && name[0] == '~' && name[1] == '~') {
        ksu_hideapps_scan_data_app_dir(sub_path, scan->depth - 1, scan->mgr_pkgs, scan->mgr_pkg_count);
    }

    return HIDEAPPS_FILLDIR_CONT;
}

static void ksu_hideapps_scan_data_app_dir(const char *dir_path, int depth,
                                       char (*mgr_pkgs)[KSU_MAX_PACKAGE_NAME], u32 mgr_pkg_count)
{
    struct file *file;
    struct hideapps_app_scan_ctx scan = {
        .ctx.actor = ksu_hideapps_app_dir_actor,
        .parent_dir = dir_path,
        .mgr_pkgs = mgr_pkgs,
        .mgr_pkg_count = mgr_pkg_count,
        .depth = depth,
        .child_count = 0,
        .matched_mgr = false,
    };

    file = ksu_filp_open_nonotify(dir_path, O_RDONLY | O_NOFOLLOW | O_NOATIME | O_DIRECTORY);
    if (IS_ERR(file))
        return;

    iterate_dir(file, &scan.ctx);
    filp_close(file, NULL);

    /*
     * On Android 11+, /data/app/~~random==/ is a single-package container.
     * Hide the container directory itself when it only holds a manager package
     * so directory listings of /data/app cannot expose it either.
     */
    if (scan.matched_mgr && scan.child_count == 1 && strncmp(dir_path, "/data/app/~~", 12) == 0) {
        ksu_hideapps_mark_path_inode(dir_path);
    }
}

void ksu_hideapps_refresh_vfs_marks(void)
{
    static const char *const static_paths[] = {
        "/data/adb",
        "/data/system/kazezygisk",
        "/data/system/nyazygisk",
        "/metadata/vold/ksu",
        "/metadata/watchdog/ksu",
        "/metadata/ksu",
        "/debug_ramdisk/su",
        "/debug_ramdisk/.magisk",
    };
    const struct cred *saved;
    char (*mgr_pkgs)[KSU_MAX_PACKAGE_NAME];
    u32 mgr_count = 0;
    u32 i;
    char path_buf[KSU_HIDEAPPS_DATA_PATH_LEN];

    if (!ksu_cred || !static_key_enabled(&ksu_hideapps_active_key))
        return;
    if (!(READ_ONCE(ksu_hideapps_flags) & KSU_HIDEAPP_FLAG_VFS_AUTO_HIDE))
        return;

    mgr_pkgs = kcalloc(KSU_HIDEAPPS_MAX_MGR_PKGS, sizeof(*mgr_pkgs), GFP_KERNEL);
    if (!mgr_pkgs)
        return;

    mutex_lock(&ksu_hideapps_mgr_pkg_mutex);
    mgr_count = ksu_hideapps_mgr_pkg_count;
    if (mgr_count > KSU_HIDEAPPS_MAX_MGR_PKGS)
        mgr_count = KSU_HIDEAPPS_MAX_MGR_PKGS;
    if (mgr_count > 0)
        memcpy(mgr_pkgs, ksu_hideapps_mgr_pkgs, mgr_count * sizeof(*mgr_pkgs));
    mutex_unlock(&ksu_hideapps_mgr_pkg_mutex);

    if (mgr_count == 0) {
        strscpy(mgr_pkgs[0], KSU_PACKAGE_NAME, KSU_MAX_PACKAGE_NAME);
        mgr_count = 1;
    }

    saved = override_creds(ksu_cred);

    for (i = 0; i < ARRAY_SIZE(static_paths); i++)
        ksu_hideapps_mark_path_inode(static_paths[i]);

    for (i = 0; i < mgr_count; i++) {
        const char *pkg = mgr_pkgs[i];

        if (!pkg[0])
            continue;
        snprintf(path_buf, sizeof(path_buf), "/data/data/%s", pkg);
        ksu_hideapps_mark_path_inode(path_buf);
        snprintf(path_buf, sizeof(path_buf), "/data/user/0/%s", pkg);
        ksu_hideapps_mark_path_inode(path_buf);
        snprintf(path_buf, sizeof(path_buf), "/data/user_de/0/%s", pkg);
        ksu_hideapps_mark_path_inode(path_buf);
        snprintf(path_buf, sizeof(path_buf), "/data/media/0/Android/data/%s", pkg);
        ksu_hideapps_mark_path_inode(path_buf);
        snprintf(path_buf, sizeof(path_buf), "/data/media/0/Android/obb/%s", pkg);
        ksu_hideapps_mark_path_inode(path_buf);
        snprintf(path_buf, sizeof(path_buf), "/sdcard/Android/data/%s", pkg);
        ksu_hideapps_mark_path_inode(path_buf);
        snprintf(path_buf, sizeof(path_buf), "/sdcard/Android/obb/%s", pkg);
        ksu_hideapps_mark_path_inode(path_buf);
    }

    ksu_hideapps_scan_data_app_dir("/data/app", 1, mgr_pkgs, mgr_count);

    revert_creds(saved);
    kfree(mgr_pkgs);
}

static void ksu_hideapps_vfs_work_fn(struct work_struct *work)
{
    ksu_hideapps_refresh_vfs_marks();
}

void ksu_hideapps_schedule_vfs_refresh(void)
{
    if (!static_key_enabled(&ksu_hideapps_active_key))
        return;
    if (!work_pending(&ksu_hideapps_vfs_work))
        schedule_work(&ksu_hideapps_vfs_work);
}

/* -------------------------------------------------------------------------
 * Persistent storage: /data/adb/ksu/.hideapps
 * ------------------------------------------------------------------------- */

static void ksu_hideapps_persist_work_fn(struct work_struct *work)
{
    struct ksu_hideapps_file_hdr hdr;
    struct ksu_hideapp_entry *entry;
    const struct cred *saved;
    struct file *fp;
    loff_t off = 0;
    char *snapshot = NULL;
    size_t snap_len = 0, snap_cap = 0;

    if (!ksu_cred)
        return;

    mutex_lock(&ksu_hideapps_mutex);
    hdr.magic = KSU_HIDEAPPS_MAGIC;
    hdr.version = KSU_HIDEAPPS_VERSION;
    hdr.enabled = ksu_hideapps_enabled ? 1U : 0U;
    hdr.flags = ksu_hideapps_flags;
    hdr.count = ksu_hideapps_count;

    list_for_each_entry (entry, &ksu_hideapps_list, list) {
        snap_cap += sizeof(__u16) + strlen(entry->package);
    }
    if (snap_cap > 0) {
        snapshot = kvmalloc(snap_cap, GFP_KERNEL);
        if (!snapshot) {
            mutex_unlock(&ksu_hideapps_mutex);
            pr_err("hideapps: failed to alloc persist buffer\n");
            return;
        }
        list_for_each_entry (entry, &ksu_hideapps_list, list) {
            __u16 plen = (__u16)strlen(entry->package);
            memcpy(snapshot + snap_len, &plen, sizeof(plen));
            snap_len += sizeof(plen);
            memcpy(snapshot + snap_len, entry->package, plen);
            snap_len += plen;
        }
    }
    mutex_unlock(&ksu_hideapps_mutex);

    saved = override_creds(ksu_cred);
    fp = filp_open(KSU_HIDEAPPS_FILE, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (IS_ERR(fp)) {
        pr_err("hideapps: open %s for write failed: %ld\n", KSU_HIDEAPPS_FILE, PTR_ERR(fp));
        goto out_revert;
    }

    if (ksu_kernel_write_compat(fp, &hdr, sizeof(hdr), &off) != sizeof(hdr)) {
        pr_err("hideapps: short write header to %s\n", KSU_HIDEAPPS_FILE);
        goto out_close;
    }

    if (snap_len > 0 && ksu_kernel_write_compat(fp, snapshot, snap_len, &off) != (ssize_t)snap_len) {
        pr_err("hideapps: short write payload to %s\n", KSU_HIDEAPPS_FILE);
    }

out_close:
    filp_close(fp, NULL);
out_revert:
    revert_creds(saved);
    kvfree(snapshot);
}

static void ksu_hideapps_schedule_persist(void)
{
    schedule_work(&ksu_hideapps_persist_work);
}

static void ksu_hideapps_clear_list_locked(void)
{
    struct ksu_hideapp_entry *entry, *tmp;

    list_for_each_entry_safe (entry, tmp, &ksu_hideapps_list, list) {
        list_del(&entry->list);
        kfree(entry);
    }
    ksu_hideapps_count = 0;
}

static int ksu_hideapps_add_entry_locked(const char *pkg)
{
    struct ksu_hideapp_entry *entry;

    if (!ksu_hideapp_package_valid(pkg))
        return -EINVAL;
    if (ksu_hideapp_is_protected_manager_pkg(pkg))
        return -EPERM;

    list_for_each_entry (entry, &ksu_hideapps_list, list) {
        if (!strcmp(entry->package, pkg))
            return 0; /* already present */
    }

    if (ksu_hideapps_count >= KSU_HIDEAPPS_MAX_ENTRIES)
        return -ENOSPC;

    entry = kzalloc(sizeof(*entry), GFP_KERNEL);
    if (!entry)
        return -ENOMEM;

    strscpy(entry->package, pkg, sizeof(entry->package));
    entry->appid = KSU_INVALID_APPID;
    list_add_tail(&entry->list, &ksu_hideapps_list);
    ksu_hideapps_count++;
    return 0;
}

static int ksu_hideapps_del_entry_locked(const char *pkg)
{
    struct ksu_hideapp_entry *entry, *tmp;

    if (!ksu_hideapp_package_valid(pkg))
        return -EINVAL;

    list_for_each_entry_safe (entry, tmp, &ksu_hideapps_list, list) {
        if (!strcmp(entry->package, pkg)) {
            list_del(&entry->list);
            kfree(entry);
            ksu_hideapps_count--;
            return 0;
        }
    }
    return 0;
}

void ksu_hideapps_load(void)
{
    const struct cred *saved;
    struct file *fp;
    struct ksu_hideapps_file_hdr hdr;
    loff_t off = 0;
    u32 i;
    char pkg[KSU_MAX_PACKAGE_NAME];

    if (!ksu_cred)
        return;

    saved = override_creds(ksu_cred);
    fp = filp_open(KSU_HIDEAPPS_FILE, O_RDONLY, 0);
    if (IS_ERR(fp)) {
        revert_creds(saved);
        mutex_lock(&ksu_hideapps_mutex);
        ksu_hideapps_resolve_uids_locked();
        ksu_hideapps_publish_bitmap_locked();
        mutex_unlock(&ksu_hideapps_mutex);
        pr_info("hideapps: no persisted config at %s (starting clean)\n", KSU_HIDEAPPS_FILE);
        return;
    }

    if (ksu_kernel_read_compat(fp, &hdr, sizeof(hdr), &off) != sizeof(hdr) ||
        hdr.magic != KSU_HIDEAPPS_MAGIC || hdr.version != KSU_HIDEAPPS_VERSION ||
        hdr.count > KSU_HIDEAPPS_MAX_ENTRIES) {
        pr_err("hideapps: invalid config file header\n");
        filp_close(fp, NULL);
        revert_creds(saved);
        return;
    }

    mutex_lock(&ksu_hideapps_mutex);
    ksu_hideapps_clear_list_locked();
    ksu_hideapps_enabled = hdr.enabled != 0;
    WRITE_ONCE(ksu_hideapps_flags, (hdr.flags & KSU_HIDEAPP_FLAGS_ALL));

    for (i = 0; i < hdr.count; i++) {
        __u16 plen = 0;

        if (ksu_kernel_read_compat(fp, &plen, sizeof(plen), &off) != sizeof(plen))
            break;
        if (plen == 0 || plen >= sizeof(pkg))
            break;
        if (ksu_kernel_read_compat(fp, pkg, plen, &off) != (ssize_t)plen)
            break;
        pkg[plen] = '\0';
        (void)ksu_hideapps_add_entry_locked(pkg);
    }

    filp_close(fp, NULL);
    revert_creds(saved);

    ksu_hideapps_resolve_uids_locked();
    ksu_hideapps_publish_bitmap_locked();
    mutex_unlock(&ksu_hideapps_mutex);

    ksu_hideapps_sync_running_tasks();
    ksu_hideapps_schedule_vfs_refresh();

    pr_info("hideapps: loaded %u packages (enabled=%d, flags=0x%x)\n",
            ksu_hideapps_count, ksu_hideapps_enabled ? 1 : 0, READ_ONCE(ksu_hideapps_flags));
}

void ksu_hideapps_on_packages_updated(struct list_head *uid_list)
{
    ksu_hideapps_update_mgr_snapshot_from_uids(uid_list);

    mutex_lock(&ksu_hideapps_mutex);
    if (uid_list && ksu_hideapps_count > 0)
        ksu_hideapps_resolve_from_uid_list_locked(uid_list);
    ksu_hideapps_publish_bitmap_locked();
    mutex_unlock(&ksu_hideapps_mutex);

    ksu_hideapps_sync_running_tasks();
    ksu_hideapps_schedule_vfs_refresh();
}

/* -------------------------------------------------------------------------
 * Extension ABI callbacks (KSU_EXTENSION_HIDEAPPS = 6)
 * ------------------------------------------------------------------------- */

static int ksu_extension_hideapps_get(u32 id, u64 *value)
{
    mutex_lock(&ksu_hideapps_mutex);
    *value = ksu_hideapps_enabled ? 1ULL : 0ULL;
    mutex_unlock(&ksu_hideapps_mutex);
    return 0;
}

static int ksu_extension_hideapps_set(u32 id, u64 value)
{
    bool want = value != 0;

    mutex_lock(&ksu_hideapps_mutex);
    ksu_hideapps_enabled = want;
    ksu_hideapps_update_static_key_locked();
    mutex_unlock(&ksu_hideapps_mutex);

    ksu_hideapps_sync_running_tasks();
    ksu_hideapps_schedule_persist();
    if (want)
        ksu_hideapps_schedule_vfs_refresh();

    pr_info("hideapps: master switch set to %d\n", want ? 1 : 0);
    return 0;
}

const struct ksu_extension_handler_ops ksu_extension_hideapps_ops = {
    .get = ksu_extension_hideapps_get,
    .set = ksu_extension_hideapps_set,
};

static int ksu_hideapps_io_list(struct ksu_extension_hideapps_cmd *cmd, void __user *raw)
{
    struct ksu_hideapp_entry *entry;
    char *buf = NULL;
    size_t needed = 0;
    size_t offset = 0;
    u32 count = 0;
    int ret = 0;

    mutex_lock(&ksu_hideapps_mutex);
    list_for_each_entry (entry, &ksu_hideapps_list, list) {
        /* "<pkg>\t<uid>\n" */
        needed += strlen(entry->package) + 1 + 10 + 1;
        count++;
    }

    if (cmd->buf_size == 0 || !cmd->arg) {
        cmd->uid = count;
        cmd->buf_size = (u32)(needed + 1);
        mutex_unlock(&ksu_hideapps_mutex);
        if (copy_to_user(raw, cmd, sizeof(*cmd)))
            return -EFAULT;
        return 0;
    }

    if (cmd->buf_size > KSU_HIDEAPPS_MAX_IO_BUF) {
        mutex_unlock(&ksu_hideapps_mutex);
        return -EINVAL;
    }

    buf = kvzalloc(cmd->buf_size, GFP_KERNEL);
    if (!buf) {
        mutex_unlock(&ksu_hideapps_mutex);
        return -ENOMEM;
    }

    list_for_each_entry (entry, &ksu_hideapps_list, list) {
        u32 uid_out = (entry->appid == KSU_INVALID_APPID) ? 0U : (u32)entry->appid;
        int written = snprintf(buf + offset, cmd->buf_size - offset, "%s\t%u\n",
                               entry->package, uid_out);
        if (written < 0) {
            ret = -EFAULT;
            break;
        }
        if ((size_t)written >= cmd->buf_size - offset) {
            cmd->buf_size = (u32)(needed + 1);
            ret = -ENOSPC;
            break;
        }
        offset += (size_t)written;
    }
    cmd->uid = count;
    mutex_unlock(&ksu_hideapps_mutex);

    if (ret == 0) {
        cmd->buf_size = (u32)offset;
        if (offset + 1 <= KSU_HIDEAPPS_MAX_IO_BUF &&
            copy_to_user((void __user *)(uintptr_t)cmd->arg, buf, offset + 1)) {
            ret = -EFAULT;
        }
    }

    if (ret == 0 || ret == -ENOSPC) {
        if (copy_to_user(raw, cmd, sizeof(*cmd)))
            ret = -EFAULT;
    }

    kvfree(buf);
    return ret;
}

static int ksu_hideapps_io_set_all(const struct ksu_extension_hideapps_cmd *cmd)
{
    char *kbuf;
    char *p;
    size_t len;
    int ret = 0;

    if (!cmd->arg || cmd->buf_size == 0 || cmd->buf_size > KSU_HIDEAPPS_MAX_IO_BUF)
        return -EINVAL;

    kbuf = kvzalloc(cmd->buf_size + 1, GFP_KERNEL);
    if (!kbuf)
        return -ENOMEM;

    if (copy_from_user(kbuf, (const void __user *)(uintptr_t)cmd->arg, cmd->buf_size)) {
        kvfree(kbuf);
        return -EFAULT;
    }
    kbuf[cmd->buf_size] = '\0';
    len = strnlen(kbuf, cmd->buf_size);
    kbuf[len] = '\0';

    mutex_lock(&ksu_hideapps_mutex);
    ksu_hideapps_clear_list_locked();

    p = kbuf;
    while (*p) {
        char *start;

        while (*p && (*p == '\n' || *p == '\r' || *p == ',' || *p == ' ' || *p == '\t'))
            p++;
        if (!*p)
            break;
        start = p;
        while (*p && *p != '\n' && *p != '\r' && *p != ',' && *p != ' ' && *p != '\t')
            p++;
        if (*p)
            *p++ = '\0';

        if (ksu_hideapp_package_valid(start) && !ksu_hideapp_is_protected_manager_pkg(start)) {
            ret = ksu_hideapps_add_entry_locked(start);
            if (ret == -ENOSPC || ret == -ENOMEM)
                break;
            ret = 0;
        }
    }

    ksu_hideapps_resolve_uids_locked();
    ksu_hideapps_publish_bitmap_locked();
    mutex_unlock(&ksu_hideapps_mutex);

    kvfree(kbuf);
    ksu_hideapps_sync_running_tasks();
    ksu_hideapps_schedule_persist();
    ksu_hideapps_schedule_vfs_refresh();
    return ret;
}

int ksu_extension_hideapps_io(u32 id, void __user *raw)
{
    struct ksu_extension_hideapps_cmd cmd;
    char pkg[KSU_MAX_PACKAGE_NAME];
    long n;
    int ret = 0;

    if (!raw)
        return -EFAULT;
    if (copy_from_user(&cmd, raw, sizeof(cmd)))
        return -EFAULT;

    switch (cmd.op) {
    case KSU_HIDEAPPS_IO_OP_ADD:
        if (!cmd.arg)
            return -EINVAL;
        memset(pkg, 0, sizeof(pkg));
        n = strncpy_from_user(pkg, (const char __user *)(uintptr_t)cmd.arg, sizeof(pkg) - 1);
        if (n <= 0)
            return -EFAULT;
        pkg[sizeof(pkg) - 1] = '\0';

        mutex_lock(&ksu_hideapps_mutex);
        ret = ksu_hideapps_add_entry_locked(pkg);
        if (!ret) {
            ksu_hideapps_resolve_uids_locked();
            ksu_hideapps_publish_bitmap_locked();
        }
        mutex_unlock(&ksu_hideapps_mutex);

        if (!ret) {
            ksu_hideapps_sync_running_tasks();
            ksu_hideapps_schedule_persist();
            ksu_hideapps_schedule_vfs_refresh();
            pr_info("hideapps: added %s\n", pkg);
        }
        return ret;

    case KSU_HIDEAPPS_IO_OP_DEL:
        if (!cmd.arg)
            return -EINVAL;
        memset(pkg, 0, sizeof(pkg));
        n = strncpy_from_user(pkg, (const char __user *)(uintptr_t)cmd.arg, sizeof(pkg) - 1);
        if (n <= 0)
            return -EFAULT;
        pkg[sizeof(pkg) - 1] = '\0';

        mutex_lock(&ksu_hideapps_mutex);
        ret = ksu_hideapps_del_entry_locked(pkg);
        if (!ret)
            ksu_hideapps_publish_bitmap_locked();
        mutex_unlock(&ksu_hideapps_mutex);

        if (!ret) {
            ksu_hideapps_sync_running_tasks();
            ksu_hideapps_schedule_persist();
            pr_info("hideapps: removed %s\n", pkg);
        }
        return ret;

    case KSU_HIDEAPPS_IO_OP_LIST:
        return ksu_hideapps_io_list(&cmd, raw);

    case KSU_HIDEAPPS_IO_OP_SET_ALL:
        return ksu_hideapps_io_set_all(&cmd);

    case KSU_HIDEAPPS_IO_OP_GET_STATE:
        mutex_lock(&ksu_hideapps_mutex);
        cmd.flags = READ_ONCE(ksu_hideapps_flags);
        cmd.uid = ksu_hideapps_count;
        cmd.buf_size = ksu_hideapps_enabled ? 1U : 0U;
        mutex_unlock(&ksu_hideapps_mutex);
        if (copy_to_user(raw, &cmd, sizeof(cmd)))
            return -EFAULT;
        return 0;

    case KSU_HIDEAPPS_IO_OP_SET_FLAGS:
        mutex_lock(&ksu_hideapps_mutex);
        WRITE_ONCE(ksu_hideapps_flags, cmd.flags & KSU_HIDEAPP_FLAGS_ALL);
        mutex_unlock(&ksu_hideapps_mutex);
        ksu_hideapps_sync_running_tasks();
        ksu_hideapps_schedule_persist();
        ksu_hideapps_schedule_vfs_refresh();
        return 0;

    case KSU_HIDEAPPS_IO_OP_CHECK_UID:
        cmd.flags = ksu_hideapps_is_uid_hidden(cmd.uid) ? 1U : 0U;
        if (copy_to_user(raw, &cmd, sizeof(cmd)))
            return -EFAULT;
        return 0;

    default:
        return -EINVAL;
    }
}

int ksu_extension_hideapps_wipe(u32 id)
{
    mutex_lock(&ksu_hideapps_mutex);
    ksu_hideapps_clear_list_locked();
    ksu_hideapps_publish_bitmap_locked();
    mutex_unlock(&ksu_hideapps_mutex);

    ksu_hideapps_sync_running_tasks();
    ksu_hideapps_schedule_persist();
    pr_info("hideapps: wiped all entries\n");
    return 0;
}

void ksu_hideapps_exit(void)
{
    struct ksu_hideapp_bitmap *old_bm;
    struct ksu_hideapp_mgr_uids *old_mgrs;

    cancel_work_sync(&ksu_hideapps_vfs_work);
    cancel_work_sync(&ksu_hideapps_persist_work);

    mutex_lock(&ksu_hideapps_mutex);
    ksu_hideapps_clear_list_locked();
    if (static_key_enabled(&ksu_hideapps_active_key))
        static_branch_disable(&ksu_hideapps_active_key);
    old_bm = rcu_dereference_protected(ksu_hideapps_bitmap, lockdep_is_held(&ksu_hideapps_mutex));
    rcu_assign_pointer(ksu_hideapps_bitmap, NULL);
    mutex_unlock(&ksu_hideapps_mutex);

    mutex_lock(&ksu_hideapps_mgr_pkg_mutex);
    old_mgrs = rcu_dereference_protected(ksu_hideapps_mgr_uids, lockdep_is_held(&ksu_hideapps_mgr_pkg_mutex));
    rcu_assign_pointer(ksu_hideapps_mgr_uids, NULL);
    mutex_unlock(&ksu_hideapps_mgr_pkg_mutex);

    if (old_bm)
        kfree_rcu(old_bm, rcu);
    if (old_mgrs)
        kfree_rcu(old_mgrs, rcu);
}
