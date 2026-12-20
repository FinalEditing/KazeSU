package com.kazesu.manager.ui.screen.hideapps

import com.kazesu.manager.Natives
import com.kazesu.manager.R
import com.kazesu.manager.data.hideapps.HideappProfile
import com.kazesu.manager.data.hideapps.HideappSmartCategory

internal data class HideappsLayerBadgeSpec(
    val flag: Int,
    val shortLabelRes: Int,
    val titleRes: Int,
    val descRes: Int,
) {
    companion object {
        val ALL = listOf(
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_SUPERCALL_BLACKOUT,
                shortLabelRes = R.string.hideapps_layer_supercall_short,
                titleRes = R.string.hideapps_layer_supercall_title,
                descRes = R.string.hideapps_layer_supercall_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_VFS_AUTO_HIDE,
                shortLabelRes = R.string.hideapps_layer_vfs_short,
                titleRes = R.string.hideapps_layer_vfs_title,
                descRes = R.string.hideapps_layer_vfs_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_MOUNT_FORCE_HIDE,
                shortLabelRes = R.string.hideapps_layer_mount_short,
                titleRes = R.string.hideapps_layer_mount_title,
                descRes = R.string.hideapps_layer_mount_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_SELINUX_MASK,
                shortLabelRes = R.string.hideapps_layer_selinux_short,
                titleRes = R.string.hideapps_layer_selinux_title,
                descRes = R.string.hideapps_layer_selinux_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_PROC_UID_HIDE,
                shortLabelRes = R.string.hideapps_layer_proc_short,
                titleRes = R.string.hideapps_layer_proc_title,
                descRes = R.string.hideapps_layer_proc_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_CMDLINE_SANITIZE,
                shortLabelRes = R.string.hideapps_layer_cmdline_short,
                titleRes = R.string.hideapps_layer_cmdline_title,
                descRes = R.string.hideapps_layer_cmdline_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_COVER_ISOLATED,
                shortLabelRes = R.string.hideapps_layer_isolated_short,
                titleRes = R.string.hideapps_layer_isolated_title,
                descRes = R.string.hideapps_layer_isolated_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_MAPS_SANITIZE,
                shortLabelRes = R.string.hideapps_layer_maps_short,
                titleRes = R.string.hideapps_layer_maps_title,
                descRes = R.string.hideapps_layer_maps_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_KALLSYMS_UNAME_HIDE,
                shortLabelRes = R.string.hideapps_layer_kallsyms_short,
                titleRes = R.string.hideapps_layer_kallsyms_title,
                descRes = R.string.hideapps_layer_kallsyms_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_CUSTOM_VFS_PATHS,
                shortLabelRes = R.string.hideapps_layer_custom_vfs_short,
                titleRes = R.string.hideapps_layer_custom_vfs_title,
                descRes = R.string.hideapps_layer_custom_vfs_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_COMPANION_CLOAK,
                shortLabelRes = R.string.hideapps_layer_companion_short,
                titleRes = R.string.hideapps_layer_companion_title,
                descRes = R.string.hideapps_layer_companion_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_NOMOUNT_BYPASS,
                shortLabelRes = R.string.hideapps_layer_nomount_short,
                titleRes = R.string.hideapps_layer_nomount_title,
                descRes = R.string.hideapps_layer_nomount_desc,
            ),
            HideappsLayerBadgeSpec(
                flag = Natives.HIDEAPP_FLAG_ZYGISK_ISOLATE,
                shortLabelRes = R.string.hideapps_layer_zygisk_isolate_short,
                titleRes = R.string.hideapps_layer_zygisk_isolate_title,
                descRes = R.string.hideapps_layer_zygisk_isolate_desc,
            ),
        )
    }
}

internal fun HideappProfile.labelRes(): Int = when (this) {
    HideappProfile.GLOBAL -> R.string.hideapps_profile_global
    HideappProfile.BANKING -> R.string.hideapps_profile_banking
    HideappProfile.GAMING -> R.string.hideapps_profile_gaming
    HideappProfile.LIGHT -> R.string.hideapps_profile_light
    HideappProfile.CUSTOM -> R.string.hideapps_profile_custom
}

internal fun HideappSmartCategory.labelRes(): Int? = when (this) {
    HideappSmartCategory.NONE -> null
    HideappSmartCategory.BANKING -> R.string.hideapps_cat_banking
    HideappSmartCategory.WALLET -> R.string.hideapps_cat_wallet
    HideappSmartCategory.GAMING -> R.string.hideapps_cat_gaming
    HideappSmartCategory.DETECTOR -> R.string.hideapps_cat_detector
    HideappSmartCategory.WORK_GOV -> R.string.hideapps_cat_work_gov
}
