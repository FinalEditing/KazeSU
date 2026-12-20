package com.kazesu.manager

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import com.kazesu.manager.Natives.Profile.RootProfileFlag
import com.kazesu.manager.ui.util.rootAvailable

/**
 * @author weishu
 * @date 2022/12/8.
 */
object Natives {
    // minimal supported kernel version
    // 10915: allowlist breaking change, add app profile
    // 10931: app profile struct add 'version' field
    // 10946: add capabilities
    // 10977: change groups_count and groups to avoid overflow write
    // 11071: Fix the issue of failing to set a custom SELinux type.
    // 12143: breaking: new supercall impl
    // 32310: new get_allow_list ioctl
    // 32336: new set_sepolicy ioctl
    // 32377: add set_init_pgrp ioctl
    // 32513: add uapi version
    const val MINIMAL_SUPPORTED_KERNEL = 32513

    // Get full version
    // The kernel returns null when the GET_FULL_VERSION supercall is unavailable.
    external fun getFullVersion(): String?
    const val MINIMAL_SUPPORTED_KERNEL_FULL = "v3.0.0"

    // 12040: Support disable sucompat mode
    const val KERNEL_SU_DOMAIN = "u:r:ksu:s0"

    const val ROOT_UID = 0
    const val ROOT_GID = 0

    fun isVersionLessThan(v1Full: String, v2Full: String): Boolean {
        fun extractVersionParts(version: String): List<Int> {
            val match = Regex("""v\d+(\.\d+)*""").find(version)
            val simpleVersion = match?.value ?: version
            return simpleVersion.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
        }

        val v1Parts = extractVersionParts(v1Full)
        val v2Parts = extractVersionParts(v2Full)
        val maxLength = maxOf(v1Parts.size, v2Parts.size)
        for (i in 0 until maxLength) {
            val num1 = v1Parts.getOrElse(i) { 0 }
            val num2 = v2Parts.getOrElse(i) { 0 }
            if (num1 != num2) return num1 < num2
        }
        return false
    }

    init {
        System.loadLibrary("kernelsu")
    }

    val version: Int
        external get

    val isSafeMode: Boolean
        external get

    val isLkmMode: Boolean
        external get

    val isLkmBundled: Boolean
        external get

    val isLateLoadMode: Boolean
        external get

    val isManager: Boolean
        external get

    val isPrBuild: Boolean
        external get

    external fun uidShouldUmount(uid: Int): Boolean

    /**
     * Get the profile of the given package.
     * @param key usually the package name
     * @return return null if failed.
     */
    external fun getAppProfile(key: String?, uid: Int): Profile
    external fun setAppProfile(profile: Profile?): Boolean

    /**
     * `su` compat mode can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    external fun isSuEnabled(): Boolean
    external fun setSuEnabled(enabled: Boolean): Boolean

    /**
     * Kernel module umount can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    external fun isKernelUmountEnabled(): Boolean
    external fun setKernelUmountEnabled(enabled: Boolean): Boolean

    /**
     * SELinux hide can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    external fun isSelinuxHideEnabled(): Boolean
    external fun setSelinuxHideEnabled(enabled: Boolean): Int

    
    external fun isAvcSpoofEnabled(): Boolean
    external fun setAvcSpoofEnabled(enabled: Boolean): Boolean

    /**
     * Mount hide can be disabled temporarily.
     *  0: disabled
     *  1: enabled
     *  negative : error
     */
    external fun isMountHideEnabled(): Boolean
    external fun setMountHideEnabled(enabled: Boolean): Int

    /**
     * Get the user name for the uid.
     */
    external fun getUserName(uid: Int): String?

    external fun getSuperuserCount(): Int

    external fun getHookType(): String

    /**
     * Stealth mode: 1 = on, 0 = off, negative = the kernel does not expose it.
     * While on, GET_INFO hides the manager flag so the UI looks uninstalled.
     */
    external fun stealthState(): Int
    external fun stealthSet(enabled: Boolean): Boolean

    // Hideapps SU (KSU_EXTENSION_HIDEAPPS = 6, ABI v3.1)
    const val HIDEAPP_PROFILE_GLOBAL = 0
    const val HIDEAPP_PROFILE_BANKING = 1
    const val HIDEAPP_PROFILE_GAMING = 2
    const val HIDEAPP_PROFILE_LIGHT = 3
    const val HIDEAPP_PROFILE_CUSTOM = 4

    const val HIDEAPP_FLAG_SUPERCALL_BLACKOUT = 1 shl 0
    const val HIDEAPP_FLAG_VFS_AUTO_HIDE = 1 shl 1
    const val HIDEAPP_FLAG_MOUNT_FORCE_HIDE = 1 shl 2
    const val HIDEAPP_FLAG_SELINUX_MASK = 1 shl 3
    const val HIDEAPP_FLAG_PROC_UID_HIDE = 1 shl 4
    const val HIDEAPP_FLAG_CMDLINE_SANITIZE = 1 shl 5
    const val HIDEAPP_FLAG_COVER_ISOLATED = 1 shl 6
    const val HIDEAPP_FLAG_MAPS_SANITIZE = 1 shl 7
    const val HIDEAPP_FLAG_KALLSYMS_UNAME_HIDE = 1 shl 8
    const val HIDEAPP_FLAG_CUSTOM_VFS_PATHS = 1 shl 9
    const val HIDEAPP_FLAG_COMPANION_CLOAK = 1 shl 10
    const val HIDEAPP_FLAG_NOMOUNT_BYPASS = 1 shl 11
    const val HIDEAPP_FLAG_ZYGISK_ISOLATE = 1 shl 12

    const val HIDEAPP_FLAGS_DEFAULT =
        HIDEAPP_FLAG_SUPERCALL_BLACKOUT or
            HIDEAPP_FLAG_VFS_AUTO_HIDE or
            HIDEAPP_FLAG_MOUNT_FORCE_HIDE or
            HIDEAPP_FLAG_SELINUX_MASK or
            HIDEAPP_FLAG_PROC_UID_HIDE or
            HIDEAPP_FLAG_CMDLINE_SANITIZE or
            HIDEAPP_FLAG_COVER_ISOLATED or
            HIDEAPP_FLAG_MAPS_SANITIZE or
            HIDEAPP_FLAG_KALLSYMS_UNAME_HIDE or
            HIDEAPP_FLAG_CUSTOM_VFS_PATHS or
            HIDEAPP_FLAG_COMPANION_CLOAK or
            HIDEAPP_FLAG_NOMOUNT_BYPASS or
            HIDEAPP_FLAG_ZYGISK_ISOLATE

    const val HIDEAPP_FLAGS_PROFILE_BANKING = HIDEAPP_FLAGS_DEFAULT
    const val HIDEAPP_FLAGS_PROFILE_GAMING =
        HIDEAPP_FLAG_SUPERCALL_BLACKOUT or
            HIDEAPP_FLAG_VFS_AUTO_HIDE or
            HIDEAPP_FLAG_MOUNT_FORCE_HIDE or
            HIDEAPP_FLAG_PROC_UID_HIDE or
            HIDEAPP_FLAG_COVER_ISOLATED or
            HIDEAPP_FLAG_MAPS_SANITIZE or
            HIDEAPP_FLAG_CUSTOM_VFS_PATHS or
            HIDEAPP_FLAG_COMPANION_CLOAK or
            HIDEAPP_FLAG_NOMOUNT_BYPASS or
            HIDEAPP_FLAG_ZYGISK_ISOLATE
    const val HIDEAPP_FLAGS_PROFILE_LIGHT =
        HIDEAPP_FLAG_SUPERCALL_BLACKOUT or
            HIDEAPP_FLAG_VFS_AUTO_HIDE or
            HIDEAPP_FLAG_MOUNT_FORCE_HIDE or
            HIDEAPP_FLAG_PROC_UID_HIDE or
            HIDEAPP_FLAG_NOMOUNT_BYPASS or
            HIDEAPP_FLAG_ZYGISK_ISOLATE

    const val HIDEAPP_AUDIT_HIDDEN = 1 shl 0
    const val HIDEAPP_AUDIT_ISOLATED = 1 shl 1
    const val HIDEAPP_AUDIT_MANAGER = 1 shl 2
    const val HIDEAPP_AUDIT_CUSTOM_POLICY = 1 shl 3
    const val HIDEAPP_AUDIT_NOMOUNT_BYPASS = 1 shl 4
    const val HIDEAPP_AUDIT_LIVE_TASK_TIF = 1 shl 5
    const val HIDEAPP_AUDIT_VFS_MARKED = 1 shl 6
    const val HIDEAPP_AUDIT_COMPANION_CLOAK = 1 shl 7
    const val HIDEAPP_AUDIT_ZYGISK_ISOLATE = 1 shl 16

    external fun isHideappsSupported(): Boolean
    external fun isHideappsEnabled(): Boolean
    external fun setHideappsEnabled(enabled: Boolean): Boolean
    external fun getHideappsFlags(): Int
    external fun setHideappsFlags(flags: Int): Boolean
    external fun getHideappsCount(): Int
    external fun getHideappsMeta(): IntArray
    external fun getHideappsList(): Array<String>
    external fun getHideappsListV2(): Array<String>
    external fun addHideapp(pkg: String): Boolean
    external fun addHideappWithPolicy(pkg: String, profile: Int, flags: Int): Boolean
    external fun setHideappPolicy(pkg: String, profile: Int, flags: Int, addIfMissing: Boolean): Boolean
    external fun removeHideapp(pkg: String): Boolean
    external fun setHideappsList(pkgs: Array<String>): Boolean
    external fun wipeHideapps(): Boolean
    external fun isUidHideapp(uid: Int): Boolean
    external fun auditHideappUid(uid: Int): IntArray
    external fun getHideappCustomPaths(): Array<String>
    external fun setHideappCustomPaths(paths: Array<String>): Boolean
    external fun addHideappCustomPath(path: String): Boolean
    external fun removeHideappCustomPath(path: String): Boolean
    external fun getHideappCloakPkgs(): Array<String>
    external fun setHideappCloakPkgs(pkgs: Array<String>): Boolean
    external fun addHideappCloakPkg(pkg: String): Boolean
    external fun removeHideappCloakPkg(pkg: String): Boolean

    private const val NON_ROOT_DEFAULT_PROFILE_KEY = "$"
    private const val NOBODY_UID = 9999

    fun setDefaultUmountModules(umountModules: Boolean): Boolean {
        Profile(
            NON_ROOT_DEFAULT_PROFILE_KEY,
            NOBODY_UID,
            false,
            umountModules = umountModules
        ).let {
            return setAppProfile(it)
        }
    }

    fun isDefaultUmountModules(): Boolean {
        getAppProfile(NON_ROOT_DEFAULT_PROFILE_KEY, NOBODY_UID).let {
            return it.umountModules
        }
    }

    val kernelUAPIVersion: Int
        external get

    val managerUAPIVersion: Int
        external get

    /**
     * Root through some other means, no KazeSU kernel. Kernel calls just return defaults here,
     * so the pages can be opened and browsed.
     */
    fun isPreviewMode(): Boolean = !isManager && rootAvailable()

    fun isFullFeatured(): Boolean {
        val kernelFullVersion = getFullVersion()
        return (kernelFullVersion != null && isVersionLessThan(kernelFullVersion, MINIMAL_SUPPORTED_KERNEL_FULL)) ||
                isManager && kernelUAPIVersion == managerUAPIVersion && rootAvailable() ||
                isPreviewMode()
    }

    @Keep
    @Immutable
    @Parcelize
    @Serializable
    data class Profile(
        // and there is a default profile for root and non-root
        val name: String,
        // current uid for the package, this is convivent for kernel to check
        // if the package name doesn't match uid, then it should be invalidated.
        val currentUid: Int = 0,

        // if this is true, kernel will grant root permission to this package
        val allowSu: Boolean = false,

        // these are used for root profile
        val rootUseDefault: Boolean = true,
        val rootTemplate: String? = null,
        val uid: Int = ROOT_UID,
        val gid: Int = ROOT_GID,
        val groups: List<Int> = mutableListOf(),
        val capabilities: List<Int> = mutableListOf(),
        val context: String = KERNEL_SU_DOMAIN,
        val namespace: Int = Namespace.INHERITED.ordinal,

        val nonRootUseDefault: Boolean = true,
        val umountModules: Boolean = true,
        var rules: String = "", // this field is save in ksud!!

        val flags: Long = FLAG_KSU_NO_NEW_PRIVS,
    ) : Parcelable {
        @Keep
        enum class RootProfileFlag(val display: String, val desc: Int) {
            NO_NEW_PRIVS(
                "NO_NEW_PRIVS",
                R.string.profile_flags_desc_no_new_privs
            )
        }

        enum class Namespace {
            INHERITED,
            GLOBAL,
            INDIVIDUAL,
        }

        constructor() : this("")
    }

    const val FLAG_KSU_NO_NEW_PRIVS = 1L
}

fun List<RootProfileFlag>.toRawFlags(): Long =
    fold(0L) { acc, flag -> acc.or(1L.shl(flag.ordinal)) }

fun List<RootProfileFlag>.toOrdinalList(): List<Int> =
    map { it.ordinal }

fun Long.toRootProfileFlags(): List<RootProfileFlag> =
    RootProfileFlag.entries.filter { 1L.shl(it.ordinal).and(this) != 0L }.toList()
