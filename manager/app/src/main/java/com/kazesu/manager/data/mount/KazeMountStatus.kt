package com.kazesu.manager.data.mount

import org.json.JSONObject

/** Provider mode persisted by ksud. Ids are part of the CLI/config ABI. */
enum class KazeMountMode(val id: String) {
    Auto("auto"),
    OverlayFs("overlay"),
    BindMount("bind"),
    Kagami("kagami"),
    Metamodule("metamodule"),
    ZeroMount("zeromount"),
    NoMount("nomount"),
    Off("off");

    companion object {
        fun fromId(id: String): KazeMountMode = when (id) {
            // Earlier builds persisted the built-in engine as `builtin`.
            "builtin" -> OverlayFs
            else -> entries.firstOrNull { it.id == id } ?: Auto
        }
    }
}

data class KazeMountRuntime(
    val bootId: String = "",
    val provider: String = "",
    val configured: String = "",
    val result: String = "",
    val targetCount: Int? = null,
    val error: String = "",
    val warning: String = "",
    val warningCode: String = "",
)

data class NoMountStatus(
    val driverState: String = "absent",
    val driverVersion: String = "",
    val rulesExpected: Int = 0,
    val rulesApplied: Int = 0,
    val uidCount: Int = 0,
    val isolatedBlocked: Boolean = false,
    val deferredTo: String = "",
    val ownsInjection: Boolean = false,
    val unavailableCode: String = "",
    val unavailableDetail: String = "",
    val error: String = "",
)

data class KazeMountStatus(
    val available: Boolean = false,
    val mode: KazeMountMode = KazeMountMode.Auto,
    val provider: String = "none",
    val metamoduleId: String = "",
    val kernelEngines: List<String> = emptyList(),
    val runtime: KazeMountRuntime? = null,
    val nomount: NoMountStatus? = null,
)

data class NoMountUidState(
    val active: List<Int> = emptyList(),
    val stored: List<Int> = emptyList(),
    val isolatedBlocked: Boolean = false,
)

private fun jsonPayload(output: String): String? = output.lineSequence()
    .map { it.trim() }
    .lastOrNull { it.startsWith("{") && it.endsWith("}") }

// Android's org.json.JSONObject.optString() turns JSONObject.NULL into literal "null".
private fun JSONObject.optNonNullString(key: String, fallback: String = ""): String =
    if (!has(key) || isNull(key)) fallback else optString(key, fallback)

fun parseKazeMountStatus(output: String): KazeMountStatus {
    val payload = jsonPayload(output) ?: return KazeMountStatus()
    return runCatching {
        val root = JSONObject(payload)
        val runtime = root.optJSONObject("runtime")?.let { json ->
            KazeMountRuntime(
                bootId = json.optNonNullString("boot_id"),
                provider = json.optNonNullString("provider"),
                configured = json.optNonNullString("configured"),
                result = json.optNonNullString("result"),
                targetCount = if (json.has("target_count") && !json.isNull("target_count")) {
                    json.optInt("target_count")
                } else {
                    null
                },
                error = json.optNonNullString("error"),
                warning = json.optNonNullString("warning"),
                warningCode = json.optNonNullString("warning_code"),
            )
        }
        val nomount = root.optJSONObject("nomount")?.let { json ->
            NoMountStatus(
                driverState = json.optNonNullString("driver_state", "absent"),
                driverVersion = json.optNonNullString("driver_version"),
                rulesExpected = json.optInt("rules_expected"),
                rulesApplied = json.optInt("rules_applied"),
                uidCount = json.optInt("uid_count"),
                isolatedBlocked = json.optBoolean("isolated_blocked"),
                deferredTo = json.optNonNullString("deferred_to"),
                ownsInjection = json.optBoolean("owns_injection"),
                unavailableCode = json.optNonNullString("unavailable_code"),
                unavailableDetail = json.optNonNullString("unavailable_detail"),
                error = json.optNonNullString("error"),
            )
        }
        KazeMountStatus(
            available = true,
            mode = KazeMountMode.fromId(root.optNonNullString("mode", "auto")),
            provider = root.optNonNullString("provider", "none"),
            metamoduleId = root.optNonNullString("metamodule"),
            kernelEngines = root.optJSONArray("kernel")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    if (array.isNull(index)) null else array.optString(index).takeIf { it.isNotBlank() }
                }
            }.orEmpty(),
            runtime = runtime,
            nomount = nomount,
        )
    }.getOrDefault(KazeMountStatus())
}

fun parseNoMountUidState(output: String): NoMountUidState {
    val payload = jsonPayload(output) ?: return NoMountUidState()
    return runCatching {
        val root = JSONObject(payload)
        fun uids(name: String): List<Int> = root.optJSONArray(name)?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                array.optInt(index, -1).takeIf { it >= 0 }
            }
        }.orEmpty()
        NoMountUidState(
            active = uids("active"),
            stored = uids("stored"),
            isolatedBlocked = root.optBoolean("isolated_blocked"),
        )
    }.getOrDefault(NoMountUidState())
}
