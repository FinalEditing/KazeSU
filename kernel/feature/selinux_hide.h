#ifndef __KSU_H_SELINUX_HIDE
#define __KSU_H_SELINUX_HIDE

#include <linux/types.h>

struct page;

void ksu_selinux_hide_init(void);
void ksu_selinux_hide_exit(void);
void ksu_selinux_hide_drop_backup_if_unused(void);
void ksu_selinux_hide_handle_second_stage(void);
void ksu_selinux_hide_handle_post_fs_data(void);

bool ksu_selinux_hide_should_mask_current(void);
bool ksu_selinux_hide_is_ctx_hidden(const char *ctx, size_t len);
struct page *ksu_selinux_hide_get_fake_status_page(void);

#endif
