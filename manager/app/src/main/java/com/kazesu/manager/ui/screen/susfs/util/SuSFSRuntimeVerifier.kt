package com.kazesu.manager.ui.screen.susfs.util

import com.kazesu.manager.ui.component.ConfigRuntimeStatus
import com.kazesu.manager.ui.component.resolveRuntimeStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class SuSFSRuntimeCapabilities(
    val enableLog: Boolean = false,
    val avcLogSpoofing: Boolean = false,
    val hideSusMnts: Boolean = false,
    val spoofUname: Boolean = false,
    val spoofCmdline: Boolean = false,
    val susPath: Boolean = false,
    val susPathUidFilter: Boolean = false,
    val priorityUidFilter: Boolean = false,
    val susKstat: Boolean = false,
    val susMap: Boolean = false,
    val openRedirect: Boolean = false,
)

data class SuSFSRuntimeState(
    val abiVersion: Int,
    val capabilities: SuSFSRuntimeCapabilities,
    val enableLog: Boolean,
    val avcLogSpoofing: Boolean,
    val hideSusMntsForNonSuProcs: Boolean,
    val unameActive: Boolean,
    val unameRelease: String,
    val unameVersion: String,
    val cmdlineActive: Boolean,
    val cmdlineLen: Int,
    val cmdlineHash: Long,
    val susPathLoopCount: Int,
    val susKstatCount: Int,
    val openRedirectCount: Int,
    val priorityUidFilterSet: Boolean,
    val priorityUidCount: Int,
    val priorityAppStrings: String,
    val priorityStringsHash: Long,
    val susPathUidFilterSet: Boolean,
    val susPathUidCount: Int,
    val susPathAppStrings: String,
    val susPathStringsHash: Long,
)

object SuSFSRuntimeVerifier {
    private const val KERNEL_CMDLINE_MAX_LEN = 8192 - 2
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * FNV-1a 32-bit hash returning an unsigned 32-bit value inside [Long],
     * matching `susfs_fnv1a_32()` in `fs/susfs.c`.
     */
    fun fnv1a32(bytes: ByteArray, length: Int = bytes.size): Long {
        var hash = 0x811c9dc5L
        val limit = length.coerceIn(0, bytes.size)
        for (i in 0 until limit) {
            hash = hash xor (bytes[i].toInt() and 0xff).toLong()
            hash = (hash * 0x01000193L) and 0xffffffffL
        }
        return hash
    }

    fun parseRuntimeStateJson(raw: String): SuSFSRuntimeState? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val candidate = if (trimmed.startsWith("{")) {
            trimmed
        } else {
            trimmed.lineSequence()
                .map { it.trim() }
                .lastOrNull { it.startsWith("{") && it.endsWith("}") }
                ?: return null
        }
        val root = runCatching { json.parseToJsonElement(candidate).jsonObject }.getOrNull() ?: return null
        val abiVersion = root.intField("abi_version") ?: return null
        val capsObj = root["capabilities"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val capabilities = SuSFSRuntimeCapabilities(
            enableLog = capsObj?.boolField("enable_log") ?: false,
            avcLogSpoofing = capsObj?.boolField("avc_log_spoofing") ?: false,
            hideSusMnts = capsObj?.boolField("hide_sus_mnts") ?: false,
            spoofUname = capsObj?.boolField("spoof_uname") ?: false,
            spoofCmdline = capsObj?.boolField("spoof_cmdline") ?: false,
            susPath = capsObj?.boolField("sus_path") ?: false,
            susPathUidFilter = capsObj?.boolField("sus_path_uid_filter") ?: false,
            priorityUidFilter = capsObj?.boolField("priority_uid_filter") ?: false,
            susKstat = capsObj?.boolField("sus_kstat") ?: false,
            susMap = capsObj?.boolField("sus_map") ?: false,
            openRedirect = capsObj?.boolField("open_redirect") ?: false,
        )
        return SuSFSRuntimeState(
            abiVersion = abiVersion,
            capabilities = capabilities,
            enableLog = root.boolField("enable_log") ?: false,
            avcLogSpoofing = root.boolField("avc_log_spoofing") ?: false,
            hideSusMntsForNonSuProcs = root.boolField("hide_sus_mnts_for_non_su_procs") ?: false,
            unameActive = root.boolField("uname_active") ?: false,
            unameRelease = root.strField("uname_release").orEmpty(),
            unameVersion = root.strField("uname_version").orEmpty(),
            cmdlineActive = root.boolField("cmdline_active") ?: false,
            cmdlineLen = root.intField("cmdline_len") ?: 0,
            cmdlineHash = root.longField("cmdline_hash") ?: 0L,
            susPathLoopCount = root.intField("sus_path_loop_count") ?: 0,
            susKstatCount = root.intField("sus_kstat_count") ?: 0,
            openRedirectCount = root.intField("open_redirect_count") ?: 0,
            priorityUidFilterSet = root.boolField("priority_uid_filter_set") ?: false,
            priorityUidCount = root.intField("priority_uid_count") ?: 0,
            priorityAppStrings = root.strField("priority_app_strings").orEmpty(),
            priorityStringsHash = root.longField("priority_strings_hash") ?: 0L,
            susPathUidFilterSet = root.boolField("sus_path_uid_filter_set") ?: false,
            susPathUidCount = root.intField("sus_path_uid_count") ?: 0,
            susPathAppStrings = root.strField("sus_path_app_strings").orEmpty(),
            susPathStringsHash = root.longField("sus_path_strings_hash") ?: 0L,
        )
    }

    fun verifyToggle(
        runtime: SuSFSRuntimeState?,
        supported: Boolean?,
        expected: Boolean,
        actual: Boolean?,
    ): ConfigRuntimeStatus {
        if (runtime == null) return ConfigRuntimeStatus.UNVERIFIED
        return resolveRuntimeStatus(supported, expected, actual)
    }

    fun verifyUname(
        runtime: SuSFSRuntimeState?,
        requestedRelease: String,
        requestedVersion: String,
    ): ConfigRuntimeStatus {
        if (runtime == null) return ConfigRuntimeStatus.UNVERIFIED
        if (!runtime.capabilities.spoofUname) return ConfigRuntimeStatus.UNSUPPORTED
        if (!runtime.unameActive) return ConfigRuntimeStatus.MISMATCH
        val expectedRelease = requestedRelease.trim().ifBlank { SuSFSConfig.DEFAULT_UNAME }
        val expectedVersion = requestedVersion.trim().ifBlank { SuSFSConfig.DEFAULT_BUILD_TIME }
        val releaseMatches =
            (expectedRelease == SuSFSConfig.DEFAULT_UNAME && runtime.unameRelease.isNotEmpty()) ||
                runtime.unameRelease == expectedRelease.take(64)
        val versionMatches =
            (expectedVersion == SuSFSConfig.DEFAULT_BUILD_TIME && runtime.unameVersion.isNotEmpty()) ||
                runtime.unameVersion == expectedVersion.take(64)
        return if (releaseMatches && versionMatches) {
            ConfigRuntimeStatus.APPLIED
        } else {
            ConfigRuntimeStatus.MISMATCH
        }
    }

    fun verifyCmdline(
        runtime: SuSFSRuntimeState?,
        writtenBytes: ByteArray,
    ): ConfigRuntimeStatus {
        if (runtime == null) return ConfigRuntimeStatus.UNVERIFIED
        if (!runtime.capabilities.spoofCmdline) return ConfigRuntimeStatus.UNSUPPORTED
        if (!runtime.cmdlineActive) return ConfigRuntimeStatus.MISMATCH
        // Kernel stores fake_cmdline_or_bootconfig via strscpy(..., SIZE - 1),
        // which stops at the first NUL byte and caps length to SIZE - 2.
        val nulIdx = writtenBytes.indexOf(0.toByte()).let { if (it < 0) writtenBytes.size else it }
        val expectedLen = minOf(nulIdx, KERNEL_CMDLINE_MAX_LEN)
        val expectedHash = fnv1a32(writtenBytes, expectedLen)
        return if (runtime.cmdlineLen == expectedLen && runtime.cmdlineHash == expectedHash) {
            ConfigRuntimeStatus.APPLIED
        } else {
            ConfigRuntimeStatus.MISMATCH
        }
    }

    fun normalizedFilterPayload(packages: Set<String>): String {
        val joined = packages.map { it.trim() }.filter { it.isNotEmpty() }.sorted().joinToString(",")
        return joined.ifEmpty { "," }
    }

    fun verifyPriorityUidFilter(
        runtime: SuSFSRuntimeState?,
        packages: Set<String>,
    ): ConfigRuntimeStatus {
        if (runtime == null) return ConfigRuntimeStatus.UNVERIFIED
        if (!runtime.capabilities.priorityUidFilter) return ConfigRuntimeStatus.UNSUPPORTED
        if (!runtime.priorityUidFilterSet) return ConfigRuntimeStatus.MISMATCH
        val payload = normalizedFilterPayload(packages)
        val expectedHash = fnv1a32(payload.toByteArray(Charsets.UTF_8))
        val clearedCountOk = payload != "," || runtime.priorityUidCount == 0
        return if (runtime.priorityStringsHash == expectedHash && clearedCountOk) {
            ConfigRuntimeStatus.APPLIED
        } else {
            ConfigRuntimeStatus.MISMATCH
        }
    }

    fun verifySusPathUidFilter(
        runtime: SuSFSRuntimeState?,
        packages: Set<String>,
    ): ConfigRuntimeStatus {
        if (runtime == null) return ConfigRuntimeStatus.UNVERIFIED
        if (!runtime.capabilities.susPathUidFilter) return ConfigRuntimeStatus.UNSUPPORTED
        if (!runtime.susPathUidFilterSet) return ConfigRuntimeStatus.MISMATCH
        val payload = normalizedFilterPayload(packages)
        val expectedHash = fnv1a32(payload.toByteArray(Charsets.UTF_8))
        val clearedCountOk = payload != "," || runtime.susPathUidCount == 0
        return if (runtime.susPathStringsHash == expectedHash && clearedCountOk) {
            ConfigRuntimeStatus.APPLIED
        } else {
            ConfigRuntimeStatus.MISMATCH
        }
    }

    fun verifyPath(supported: Boolean?, active: Boolean?): ConfigRuntimeStatus =
        resolveRuntimeStatus(supported, true, active)

    fun verifyAutoStartModule(expectedInstalled: Boolean, actualInstalled: Boolean?): ConfigRuntimeStatus =
        resolveRuntimeStatus(true, expectedInstalled, actualInstalled)

    private fun JsonObject.boolField(name: String): Boolean? =
        runCatching { this[name]?.jsonPrimitive?.booleanOrNull }.getOrNull()

    private fun JsonObject.intField(name: String): Int? =
        runCatching { this[name]?.jsonPrimitive?.intOrNull }.getOrNull()

    private fun JsonObject.longField(name: String): Long? =
        runCatching { this[name]?.jsonPrimitive?.longOrNull }.getOrNull()

    private fun JsonObject.strField(name: String): String? =
        runCatching { this[name]?.jsonPrimitive?.contentOrNull }.getOrNull()
}
