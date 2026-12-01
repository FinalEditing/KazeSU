package com.kazesu.manager

import android.system.Os
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * @author weishu
 * @date 2022/12/10.
 */

data class KernelVersion(val major: Int, val patchLevel: Int, val subLevel: Int) {
    override fun toString(): String {
        return "$major.$patchLevel.$subLevel"
    }

    fun isGKI(): Boolean {

        // kernel 6.x
        if (major > 5) {
            return true
        }

        // kernel 5.10.x
        if (major == 5) {
            return patchLevel >= 10
        }

        return false
    }

    /**
     * Whether this kernel is within the range the manager can install and
     * manage at all.
     *
     * GKI-ness only selects the install method: GKI kernels can use the
     * LKM/direct flows, while non-GKI trees fall back to boot-image
     * patching. It must not be used as a support check, otherwise working
     * non-GKI kernels (4.9, 5.4, vendor 3.4 ...) are reported as
     * "Unsupported" on the home card. KernelSU's oldest supported tree is
     * Linux 3.4.
     */
    fun isSupported(): Boolean {
        // parseKernelVersion() returns (-1, -1, -1) when uname is unreadable.
        return !(major < 0 || patchLevel < 0) && (major > 3 || (major == 3 && patchLevel >= 4))
    }
}

private val KERNEL_CONFIG_HEADER_REGEX = Regex("""^#\s*Linux/\S+\s+(\d+)\.(\d+)\.(\d+)""")

fun parseKernelVersion(version: String): KernelVersion {
    val find = "(\\d+)\\.(\\d+)\\.(\\d+)".toRegex().find(version)
    if (find != null) {
        val major = find.groupValues[1].toIntOrNull()
        val patchLevel = find.groupValues[2].toIntOrNull()
        val subLevel = find.groupValues[3].toIntOrNull()
        if (major != null && patchLevel != null && subLevel != null) {
            return KernelVersion(major, patchLevel, subLevel)
        }
    }
    return KernelVersion(-1, -1, -1)
}

fun parseKernelVersionFromProcConfigHeader(header: String): KernelVersion? {
    for (rawLine in header.lineSequence().take(16)) {
        val match = KERNEL_CONFIG_HEADER_REGEX.find(rawLine.trim()) ?: continue
        val major = match.groupValues[1].toIntOrNull() ?: continue
        val patchLevel = match.groupValues[2].toIntOrNull() ?: continue
        val subLevel = match.groupValues[3].toIntOrNull() ?: continue
        return KernelVersion(major, patchLevel, subLevel)
    }
    return null
}

private fun readRealKernelVersionFromProcConfig(): KernelVersion? = runCatching {
    val configFile = File("/proc/config.gz")
    if (!configFile.isFile || !configFile.canRead()) return@runCatching null
    GZIPInputStream(FileInputStream(configFile)).use { gz ->
        BufferedReader(InputStreamReader(gz)).use { reader ->
            val header = buildString {
                repeat(8) {
                    val line = reader.readLine() ?: return@repeat
                    appendLine(line)
                }
            }
            parseKernelVersionFromProcConfigHeader(header)
        }
    }
}.getOrNull()

fun getKernelVersion(): KernelVersion {
    Os.uname().release.let {
        return parseKernelVersion(it)
    }
}

/**
 * Returns the underlying kernel version rather than a spoofed `uname` release
 * (for example, 4.14 Obsidian kernels configured with CONFIG_FAKE_UNAME_5_15).
 */
fun getRealKernelVersion(): KernelVersion =
    readRealKernelVersionFromProcConfig() ?: getKernelVersion()