package com.kazesu.manager.data.hideapps

import android.content.Context
import androidx.core.content.edit
import com.kazesu.manager.Natives
import com.kazesu.manager.ksuApp
import com.kazesu.manager.ui.util.forceStopApp
import com.kazesu.manager.ui.util.getKsuDaemonPath
import com.kazesu.manager.ui.util.getRootShell
import com.kazesu.manager.ui.util.shellQuote
import com.topjohnwu.superuser.ShellUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class HideappsKernelEntry(
    val packageName: String,
    val uid: Int = 0,
    val profile: HideappProfile = HideappProfile.GLOBAL,
    val customFlags: Int = 0,
    val effectiveFlags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
)

data class HideappsKernelState(
    val supported: Boolean = false,
    val enabled: Boolean = false,
    val uapiVersion: Int = 0,
    val supportedFlags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
    val flags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
    val entries: Map<String, HideappsKernelEntry> = emptyMap(),
    val customPaths: List<String> = emptyList(),
    val cloakPackages: List<String> = emptyList(),
    val activeVfsInodes: Int = 0,
) {
    val hiddenPackages: Set<String> get() = entries.keys
}

data class HideappKernelAudit(
    val uid: Int,
    val hidden: Boolean,
    val isolated: Boolean,
    val manager: Boolean,
    val customPolicy: Boolean,
    val nomountBypass: Boolean,
    val liveTaskTif: Boolean,
    val vfsMarked: Boolean,
    val companionCloak: Boolean,
    val zygiskIsolate: Boolean = false,
    val profile: HideappProfile,
    val effectiveFlags: Int,
    val livePids: List<Int> = emptyList(),
    val leakedMounts: List<String> = emptyList(),
    val leakedMaps: List<String> = emptyList(),
    val doctorAvailable: Boolean = false,
)

data class HideappsBackupEntry(
    val packageName: String,
    val profile: HideappProfile = HideappProfile.GLOBAL,
    val flags: Int = 0,
)

data class HideappsBackupPayload(
    val version: Int = 2,
    val flags: Int? = null,
    val enabled: Boolean? = null,
    val entries: List<HideappsBackupEntry> = emptyList(),
    val customPaths: List<String>? = null,
    val cloakPackages: List<String>? = null,
)

interface HideappsRepository {
    var autoForceStop: Boolean
    var autoHideOnInstall: Boolean

    fun readState(): HideappsKernelState
    fun setEnabled(enabled: Boolean): Boolean
    fun setFlags(flags: Int): Boolean
    fun addPackage(
        packageName: String,
        uid: Int,
        revokeRootFirst: Boolean,
        forceStop: Boolean,
        profile: HideappProfile = HideappProfile.GLOBAL,
        customFlags: Int = 0,
        userIds: List<Int> = emptyList(),
    ): Boolean
    fun setAppPolicy(
        packageName: String,
        uid: Int,
        profile: HideappProfile,
        customFlags: Int,
        addIfMissing: Boolean,
        revokeRootFirst: Boolean,
        forceStop: Boolean,
        userIds: List<Int> = emptyList(),
    ): Boolean
    fun removePackage(packageName: String): Boolean
    fun replacePackages(
        packages: List<String>,
        forceStop: Boolean,
        entries: List<HideappsBackupEntry> = emptyList(),
    ): Boolean
    fun clearAll(): Boolean
    fun isUidHidden(uid: Int): Boolean
    fun auditPackage(packageName: String, uid: Int): HideappKernelAudit
    fun forceStopPackage(packageName: String, userIds: List<Int> = emptyList())
    fun setCustomPaths(paths: List<String>): Boolean
    fun addCustomPath(path: String): Boolean
    fun removeCustomPath(path: String): Boolean
    fun setCloakPackages(packages: List<String>): Boolean
    fun addCloakPackage(packageName: String): Boolean
    fun removeCloakPackage(packageName: String): Boolean
}

class HideappsRepositoryImpl : HideappsRepository {

    private val prefs by lazy {
        ksuApp.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override var autoForceStop: Boolean
        get() = prefs.getBoolean(KEY_AUTO_FORCE_STOP, true)
        set(value) {
            prefs.edit { putBoolean(KEY_AUTO_FORCE_STOP, value) }
        }

    override var autoHideOnInstall: Boolean
        get() = prefs.getBoolean(KEY_AUTO_HIDE_INSTALL, false)
        set(value) {
            prefs.edit { putBoolean(KEY_AUTO_HIDE_INSTALL, value) }
        }

    override fun readState(): HideappsKernelState {
        val supported = runCatching { Natives.isHideappsSupported() }.getOrDefault(false)
        if (!supported) {
            return HideappsKernelState(supported = false)
        }

        val meta = runCatching { Natives.getHideappsMeta() }.getOrNull()
        val uapiVersion = meta?.getOrNull(0)?.takeIf { it > 0 } ?: 2
        val supportedFlags = meta?.getOrNull(1)?.takeIf { it != 0 } ?: 0x7F
        val flags = meta?.getOrNull(2)?.takeIf { uapiVersion > 0 }
            ?: runCatching { Natives.getHideappsFlags() }.getOrDefault(Natives.HIDEAPP_FLAGS_DEFAULT)
        val enabled = if (meta != null && meta.size >= 4 && meta[0] > 0) {
            meta[3] != 0
        } else {
            runCatching { Natives.isHideappsEnabled() }.getOrDefault(false)
        }
        val activeVfsInodes = meta?.getOrNull(7) ?: 0

        val rawLines = runCatching {
            val v2 = Natives.getHideappsListV2()
            if (v2.isNotEmpty() || uapiVersion >= 3) v2 else Natives.getHideappsList()
        }.getOrElse {
            runCatching { Natives.getHideappsList() }.getOrDefault(emptyArray())
        }

        val entries = LinkedHashMap<String, HideappsKernelEntry>()
        for (line in rawLines) {
            val entry = parseEntryLine(line, flags) ?: continue
            entries[entry.packageName] = entry
        }

        val customPaths = if (uapiVersion >= 3) {
            runCatching { Natives.getHideappCustomPaths().toList() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val cloakPackages = if (uapiVersion >= 3) {
            runCatching { Natives.getHideappCloakPkgs().toList() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        return HideappsKernelState(
            supported = true,
            enabled = enabled,
            uapiVersion = uapiVersion,
            supportedFlags = supportedFlags,
            flags = flags,
            entries = entries,
            customPaths = customPaths,
            cloakPackages = cloakPackages,
            activeVfsInodes = activeVfsInodes,
        )
    }

    override fun setEnabled(enabled: Boolean): Boolean {
        return runCatching { Natives.setHideappsEnabled(enabled) }.getOrDefault(false)
    }

    override fun setFlags(flags: Int): Boolean {
        return runCatching { Natives.setHideappsFlags(flags) }.getOrDefault(false)
    }

    private fun revokeRootIfNeeded(packageName: String, uid: Int) {
        if (uid < 10_000) return
        runCatching {
            val current = Natives.getAppProfile(packageName, uid)
            if (current.allowSu) {
                Natives.setAppProfile(
                    current.copy(
                        allowSu = false,
                        nonRootUseDefault = false,
                        umountModules = true,
                    )
                )
            }
        }
    }

    override fun addPackage(
        packageName: String,
        uid: Int,
        revokeRootFirst: Boolean,
        forceStop: Boolean,
        profile: HideappProfile,
        customFlags: Int,
        userIds: List<Int>,
    ): Boolean {
        if (revokeRootFirst) {
            revokeRootIfNeeded(packageName, uid)
        }
        val ok = runCatching {
            if (profile == HideappProfile.GLOBAL && customFlags == 0) {
                Natives.addHideapp(packageName)
            } else {
                Natives.addHideappWithPolicy(packageName, profile.id, customFlags)
            }
        }.getOrDefault(false)
        if (ok && forceStop) {
            forceStopPackage(packageName, userIds)
        }
        return ok
    }

    override fun setAppPolicy(
        packageName: String,
        uid: Int,
        profile: HideappProfile,
        customFlags: Int,
        addIfMissing: Boolean,
        revokeRootFirst: Boolean,
        forceStop: Boolean,
        userIds: List<Int>,
    ): Boolean {
        if (revokeRootFirst) {
            revokeRootIfNeeded(packageName, uid)
        }
        val ok = runCatching {
            Natives.setHideappPolicy(packageName, profile.id, customFlags, addIfMissing)
        }.getOrDefault(false)
        if (ok && forceStop) {
            forceStopPackage(packageName, userIds)
        }
        return ok
    }

    override fun removePackage(packageName: String): Boolean {
        return runCatching { Natives.removeHideapp(packageName) }.getOrDefault(false)
    }

    override fun replacePackages(
        packages: List<String>,
        forceStop: Boolean,
        entries: List<HideappsBackupEntry>,
    ): Boolean {
        val lines = if (entries.isNotEmpty()) {
            entries.mapNotNull { e ->
                val pkg = e.packageName.trim()
                if (!isValidPackageName(pkg)) null
                else if (e.profile == HideappProfile.GLOBAL && e.flags == 0) pkg
                else "$pkg\t${e.profile.id}\t${e.flags}"
            }.distinct()
        } else {
            packages.map { it.trim() }.filter { isValidPackageName(it) }.distinct()
        }
        val ok = runCatching { Natives.setHideappsList(lines.toTypedArray()) }.getOrDefault(false)
        if (ok && forceStop) {
            val stopTargets = if (entries.isNotEmpty()) entries.map { it.packageName } else lines
            stopTargets.distinct().forEach { forceStopPackage(it) }
        }
        return ok
    }

    override fun clearAll(): Boolean {
        return runCatching { Natives.wipeHideapps() }.getOrDefault(false)
    }

    override fun isUidHidden(uid: Int): Boolean {
        return runCatching { Natives.isUidHideapp(uid) }.getOrDefault(false)
    }

    override fun auditPackage(packageName: String, uid: Int): HideappKernelAudit {
        val targetUid = if (uid > 0) uid else 0
        val rawAudit = runCatching { Natives.auditHideappUid(targetUid) }.getOrDefault(intArrayOf(0, 0))
        val effFlags = rawAudit.getOrElse(0) { 0 }
        val status = rawAudit.getOrElse(1) { 0 }
        val profileId = (status and 0xFF00) ushr 8

        var pids = emptyList<Int>()
        var leakedMounts = emptyList<String>()
        var leakedMaps = emptyList<String>()
        var doctorOk = false

        runCatching {
            val cmdTarget = if (packageName.isNotBlank()) packageName else targetUid.toString()
            val out = ShellUtils.fastCmd(
                getRootShell(),
                "${getKsuDaemonPath()} hideapps doctor ${cmdTarget.shellQuote()} --json"
            ).trim()
            if (out.startsWith("{")) {
                val obj = jsonFormatter.parseToJsonElement(out).jsonObject
                doctorOk = true
                pids = obj["live_pids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
                leakedMounts = obj["leaked_mounts"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                leakedMaps = obj["leaked_maps"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            }
        }

        return HideappKernelAudit(
            uid = targetUid,
            hidden = (status and Natives.HIDEAPP_AUDIT_HIDDEN) != 0,
            isolated = (status and Natives.HIDEAPP_AUDIT_ISOLATED) != 0,
            manager = (status and Natives.HIDEAPP_AUDIT_MANAGER) != 0,
            customPolicy = (status and Natives.HIDEAPP_AUDIT_CUSTOM_POLICY) != 0,
            nomountBypass = (status and Natives.HIDEAPP_AUDIT_NOMOUNT_BYPASS) != 0,
            liveTaskTif = (status and Natives.HIDEAPP_AUDIT_LIVE_TASK_TIF) != 0,
            vfsMarked = (status and Natives.HIDEAPP_AUDIT_VFS_MARKED) != 0,
            companionCloak = (status and Natives.HIDEAPP_AUDIT_COMPANION_CLOAK) != 0,
            zygiskIsolate = (status and Natives.HIDEAPP_AUDIT_ZYGISK_ISOLATE) != 0,
            profile = HideappProfile.fromId(profileId),
            effectiveFlags = effFlags,
            livePids = pids,
            leakedMounts = leakedMounts,
            leakedMaps = leakedMaps,
            doctorAvailable = doctorOk,
        )
    }

    override fun forceStopPackage(packageName: String, userIds: List<Int>) {
        runCatching {
            if (userIds.isEmpty()) {
                forceStopApp(packageName, null)
            } else {
                userIds.distinct().forEach { userId ->
                    forceStopApp(packageName, userId)
                }
            }
        }
    }

    override fun setCustomPaths(paths: List<String>): Boolean {
        val clean = paths.map { it.trim() }.filter { isValidCustomPath(it) }.distinct()
        return runCatching { Natives.setHideappCustomPaths(clean.toTypedArray()) }.getOrDefault(false)
    }

    override fun addCustomPath(path: String): Boolean {
        val clean = path.trim()
        if (!isValidCustomPath(clean)) return false
        return runCatching { Natives.addHideappCustomPath(clean) }.getOrDefault(false)
    }

    override fun removeCustomPath(path: String): Boolean {
        return runCatching { Natives.removeHideappCustomPath(path.trim()) }.getOrDefault(false)
    }

    override fun setCloakPackages(packages: List<String>): Boolean {
        val clean = packages.map { it.trim() }.filter { isValidPackageName(it) }.distinct()
        return runCatching { Natives.setHideappCloakPkgs(clean.toTypedArray()) }.getOrDefault(false)
    }

    override fun addCloakPackage(packageName: String): Boolean {
        val clean = packageName.trim()
        if (!isValidPackageName(clean)) return false
        return runCatching { Natives.addHideappCloakPkg(clean) }.getOrDefault(false)
    }

    override fun removeCloakPackage(packageName: String): Boolean {
        return runCatching { Natives.removeHideappCloakPkg(packageName.trim()) }.getOrDefault(false)
    }

    companion object {
        private const val PREFS_NAME = "hideapps_su"
        private const val KEY_AUTO_FORCE_STOP = "auto_force_stop"
        private const val KEY_AUTO_HIDE_INSTALL = "auto_hide_on_install"

        private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_.]*$")

        fun isValidPackageName(pkg: String): Boolean {
            return pkg.isNotEmpty() && pkg.length < 256 && PACKAGE_REGEX.matches(pkg)
        }

        fun isValidCustomPath(path: String): Boolean {
            return path.startsWith("/") && path.length in 2..255 && !path.contains("..") &&
                !path.contains('\n') && !path.contains('\r')
        }

        internal fun parseEntryLine(line: String, globalFlags: Int): HideappsKernelEntry? {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split('\t')
            val pkg = parts.getOrNull(0)?.trim() ?: return null
            if (!isValidPackageName(pkg)) return null
            val uid = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val profile = HideappProfile.fromId(parts.getOrNull(2)?.toIntOrNull() ?: 0)
            val customFlags = parts.getOrNull(3)?.toIntOrNull() ?: 0
            val effectiveFlags = parts.getOrNull(4)?.toIntOrNull()
                ?: HideappProfile.resolveEffectiveFlags(profile, customFlags, globalFlags)
            return HideappsKernelEntry(
                packageName = pkg,
                uid = uid,
                profile = profile,
                customFlags = customFlags,
                effectiveFlags = effectiveFlags,
            )
        }

        private val jsonFormatter = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

        fun exportListJson(packages: Collection<String>, flags: Int): String {
            val entries = packages.sorted().map { HideappsBackupEntry(packageName = it) }
            return exportBackupJsonV2(
                HideappsBackupPayload(
                    version = 2,
                    flags = flags,
                    entries = entries,
                )
            )
        }

        fun exportBackupJsonV2(payload: HideappsBackupPayload): String {
            val obj = buildJsonObject {
                put("version", 2)
                payload.flags?.let { put("flags", it) }
                payload.enabled?.let { put("enabled", it) }
                put(
                    "packages",
                    buildJsonArray {
                        payload.entries.sortedBy { it.packageName }.forEach {
                            add(JsonPrimitive(it.packageName))
                        }
                    },
                )
                put(
                    "entries",
                    buildJsonArray {
                        payload.entries.sortedBy { it.packageName }.forEach { entry ->
                            add(
                                buildJsonObject {
                                    put("package", entry.packageName)
                                    put("profile", entry.profile.id)
                                    put("flags", entry.flags)
                                }
                            )
                        }
                    },
                )
                payload.customPaths?.let { paths ->
                    put(
                        "customPaths",
                        buildJsonArray {
                            paths.distinct().sorted().forEach { add(JsonPrimitive(it)) }
                        },
                    )
                }
                payload.cloakPackages?.let { cloak ->
                    put(
                        "cloakPackages",
                        buildJsonArray {
                            cloak.distinct().sorted().forEach { add(JsonPrimitive(it)) }
                        },
                    )
                }
            }
            return jsonFormatter.encodeToString(JsonObject.serializer(), obj)
        }

        fun parseBackupPayload(raw: String): HideappsBackupPayload {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return HideappsBackupPayload()

            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                val parsed = runCatching { jsonFormatter.parseToJsonElement(trimmed) }.getOrNull()
                if (parsed is JsonArray) {
                    val entries = parsed.mapNotNull {
                        runCatching { it.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
                    }.filter { isValidPackageName(it) }.distinct()
                        .map { HideappsBackupEntry(it) }
                    return HideappsBackupPayload(version = 1, entries = entries)
                }
                if (parsed is JsonObject) {
                    val version = parsed["version"]?.jsonPrimitive?.intOrNull ?: 1
                    val flags = parsed["flags"]?.jsonPrimitive?.intOrNull
                    val enabled = parsed["enabled"]?.jsonPrimitive?.booleanOrNull

                    val richEntries = parsed["entries"]?.let { runCatching { it.jsonArray }.getOrNull() }
                        ?.mapNotNull { elem ->
                            val o = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                            val pkg = o["package"]?.jsonPrimitive?.contentOrNull?.trim()
                                ?: return@mapNotNull null
                            if (!isValidPackageName(pkg)) return@mapNotNull null
                            val prof = HideappProfile.fromId(o["profile"]?.jsonPrimitive?.intOrNull ?: 0)
                            val f = o["flags"]?.jsonPrimitive?.intOrNull ?: 0
                            HideappsBackupEntry(pkg, prof, f)
                        }?.distinctBy { it.packageName }.orEmpty()

                    val entries = if (richEntries.isNotEmpty()) {
                        richEntries
                    } else {
                        parsed["packages"]?.let { runCatching { it.jsonArray }.getOrNull() }
                            ?.mapNotNull { elem ->
                                runCatching { elem.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
                            }?.filter { isValidPackageName(it) }?.distinct()
                            ?.map { HideappsBackupEntry(it) }.orEmpty()
                    }

                    val customPaths = parsed["customPaths"]?.let {
                        runCatching { it.jsonArray }.getOrNull()
                    }?.mapNotNull {
                        runCatching { it.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
                    }?.filter { isValidCustomPath(it) }?.distinct()

                    val cloakPackages = parsed["cloakPackages"]?.let {
                        runCatching { it.jsonArray }.getOrNull()
                    }?.mapNotNull {
                        runCatching { it.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
                    }?.filter { isValidPackageName(it) }?.distinct()

                    return HideappsBackupPayload(
                        version = version,
                        flags = flags,
                        enabled = enabled,
                        entries = entries,
                        customPaths = customPaths,
                        cloakPackages = cloakPackages,
                    )
                }
                return HideappsBackupPayload()
            }

            val entries = trimmed.split('\n', '\r', ',', ' ', '\t')
                .map { it.trim() }
                .filter { isValidPackageName(it) }
                .distinct()
                .map { HideappsBackupEntry(it) }
            return HideappsBackupPayload(version = 1, entries = entries)
        }

        fun parseImportedPackages(raw: String): List<String> {
            return parseBackupPayload(raw).entries.map { it.packageName }
        }
    }
}
