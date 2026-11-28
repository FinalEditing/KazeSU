package com.kazesu.manager.data.hideapps

import android.content.Context
import androidx.core.content.edit
import com.kazesu.manager.Natives
import com.kazesu.manager.ksuApp
import com.kazesu.manager.ui.util.getRootShell
import com.kazesu.manager.ui.util.shellQuote
import com.topjohnwu.superuser.ShellUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class HideappsKernelState(
    val supported: Boolean = false,
    val enabled: Boolean = false,
    val flags: Int = Natives.HIDEAPP_FLAGS_DEFAULT,
    val hiddenPackages: Set<String> = emptySet(),
)

interface HideappsRepository {
    var autoForceStop: Boolean

    fun readState(): HideappsKernelState
    fun setEnabled(enabled: Boolean): Boolean
    fun setFlags(flags: Int): Boolean
    fun addPackage(packageName: String, uid: Int, revokeRootFirst: Boolean, forceStop: Boolean): Boolean
    fun removePackage(packageName: String): Boolean
    fun replacePackages(packages: List<String>, forceStop: Boolean): Boolean
    fun clearAll(): Boolean
    fun isUidHidden(uid: Int): Boolean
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

    override fun readState(): HideappsKernelState {
        val supported = runCatching { Natives.isHideappsSupported() }.getOrDefault(false)
        if (!supported) {
            return HideappsKernelState(supported = false)
        }
        val enabled = runCatching { Natives.isHideappsEnabled() }.getOrDefault(false)
        val flags = runCatching { Natives.getHideappsFlags() }.getOrDefault(Natives.HIDEAPP_FLAGS_DEFAULT)
        val list = runCatching { Natives.getHideappsList().toSet() }.getOrDefault(emptySet())
        return HideappsKernelState(
            supported = true,
            enabled = enabled,
            flags = flags,
            hiddenPackages = list,
        )
    }

    override fun setEnabled(enabled: Boolean): Boolean {
        return runCatching { Natives.setHideappsEnabled(enabled) }.getOrDefault(false)
    }

    override fun setFlags(flags: Int): Boolean {
        return runCatching { Natives.setHideappsFlags(flags) }.getOrDefault(false)
    }

    override fun addPackage(
        packageName: String,
        uid: Int,
        revokeRootFirst: Boolean,
        forceStop: Boolean,
    ): Boolean {
        if (revokeRootFirst && uid >= 10_000) {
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
        val ok = runCatching { Natives.addHideapp(packageName) }.getOrDefault(false)
        if (ok && forceStop) {
            forceStopPackage(packageName)
        }
        return ok
    }

    override fun removePackage(packageName: String): Boolean {
        return runCatching { Natives.removeHideapp(packageName) }.getOrDefault(false)
    }

    override fun replacePackages(packages: List<String>, forceStop: Boolean): Boolean {
        val sanitized = packages.map { it.trim() }.filter { isValidPackageName(it) }.distinct()
        val ok = runCatching { Natives.setHideappsList(sanitized.toTypedArray()) }.getOrDefault(false)
        if (ok && forceStop) {
            sanitized.forEach(::forceStopPackage)
        }
        return ok
    }

    override fun clearAll(): Boolean {
        return runCatching { Natives.wipeHideapps() }.getOrDefault(false)
    }

    override fun isUidHidden(uid: Int): Boolean {
        return runCatching { Natives.isUidHideapp(uid) }.getOrDefault(false)
    }

    private fun forceStopPackage(packageName: String) {
        runCatching {
            ShellUtils.fastCmdResult(getRootShell(), "am force-stop ${packageName.shellQuote()}")
        }
    }

    companion object {
        private const val PREFS_NAME = "hideapps_su"
        private const val KEY_AUTO_FORCE_STOP = "auto_force_stop"

        private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_.]*$")

        fun isValidPackageName(pkg: String): Boolean {
            return pkg.isNotEmpty() && pkg.length < 256 && PACKAGE_REGEX.matches(pkg)
        }

        private val jsonFormatter = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

        fun exportListJson(packages: Collection<String>, flags: Int): String {
            val payload = buildJsonObject {
                put("version", 1)
                put("flags", flags)
                put(
                    "packages",
                    buildJsonArray {
                        packages.sorted().forEach { add(JsonPrimitive(it)) }
                    },
                )
            }
            return jsonFormatter.encodeToString(JsonObject.serializer(), payload)
        }

        fun parseImportedPackages(raw: String): List<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return emptyList()

            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                val parsedJson = runCatching { jsonFormatter.parseToJsonElement(trimmed) }.getOrNull()
                val arr: JsonArray? = when (parsedJson) {
                    is JsonObject -> parsedJson["packages"]?.let { runCatching { it.jsonArray }.getOrNull() }
                    is JsonArray -> parsedJson
                    else -> null
                }
                if (arr != null) {
                    return arr.mapNotNull { elem ->
                        runCatching { elem.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
                    }.filter { isValidPackageName(it) }.distinct()
                }
                if (parsedJson is JsonObject) {
                    return emptyList()
                }
            }

            return trimmed.split('\n', '\r', ',', ' ', '\t')
                .map { it.trim() }
                .filter { isValidPackageName(it) }
                .distinct()
        }
    }
}
