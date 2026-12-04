package com.kazesu.manager.ui.screen.susfs

import com.kazesu.manager.ui.component.ConfigRuntimeStatus
import com.kazesu.manager.ui.screen.susfs.util.SuSFSConfig
import com.kazesu.manager.ui.screen.susfs.util.SuSFSRuntimeCapabilities
import com.kazesu.manager.ui.screen.susfs.util.SuSFSRuntimeState
import com.kazesu.manager.ui.screen.susfs.util.SuSFSRuntimeVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuSFSRuntimeVerificationTest {

    @Test
    fun fnv1a32MatchesStandardTestVectors() {
        assertEquals(0x811c9dc5L, SuSFSRuntimeVerifier.fnv1a32(ByteArray(0)))
        assertEquals(0xe40c292cL, SuSFSRuntimeVerifier.fnv1a32("a".toByteArray()))
        assertEquals(0xbf9cf968L, SuSFSRuntimeVerifier.fnv1a32("foobar".toByteArray()))
        assertEquals(0x290c95cbL, SuSFSRuntimeVerifier.fnv1a32(",".toByteArray()))
    }

    @Test
    fun parseRuntimeStateJsonParsesFullKernelPayload() {
        val raw = """
            {
              "abi_version": 1,
              "capabilities": {
                "enable_log": true,
                "avc_log_spoofing": true,
                "hide_sus_mnts": true,
                "spoof_uname": true,
                "spoof_cmdline": true,
                "sus_path": true,
                "sus_path_uid_filter": true,
                "priority_uid_filter": true,
                "sus_kstat": true,
                "sus_map": true,
                "open_redirect": true
              },
              "enable_log": false,
              "avc_log_spoofing": true,
              "hide_sus_mnts_for_non_su_procs": true,
              "uname_active": true,
              "uname_release": "5.15.148-android13",
              "uname_version": "#1 SMP PREEMPT",
              "cmdline_active": true,
              "cmdline_len": 42,
              "cmdline_hash": 3132492632,
              "sus_path_loop_count": 2,
              "sus_kstat_count": 1,
              "open_redirect_count": 0,
              "priority_uid_filter_set": true,
              "priority_uid_count": 3,
              "priority_app_strings": "com.a,com.b",
              "priority_strings_hash": 123456,
              "sus_path_uid_filter_set": true,
              "sus_path_uid_count": 1,
              "sus_path_app_strings": "com.c",
              "sus_path_strings_hash": 654321
            }
        """.trimIndent()

        val state = SuSFSRuntimeVerifier.parseRuntimeStateJson(raw)
        assertNotNull(state)
        state!!
        assertEquals(1, state.abiVersion)
        assertTrue(state.capabilities.enableLog)
        assertTrue(state.capabilities.susPathUidFilter)
        assertEquals(false, state.enableLog)
        assertEquals(true, state.avcLogSpoofing)
        assertEquals(true, state.hideSusMntsForNonSuProcs)
        assertEquals("5.15.148-android13", state.unameRelease)
        assertEquals("#1 SMP PREEMPT", state.unameVersion)
        assertEquals(42, state.cmdlineLen)
        assertEquals(3132492632L, state.cmdlineHash)
        assertEquals(2, state.susPathLoopCount)
        assertEquals(3, state.priorityUidCount)
        assertEquals("com.c", state.susPathAppStrings)
    }

    @Test
    fun parseRuntimeStateJsonRejectsInvalidInput() {
        assertNull(SuSFSRuntimeVerifier.parseRuntimeStateJson(""))
        assertNull(SuSFSRuntimeVerifier.parseRuntimeStateJson("not json"))
        assertNull(SuSFSRuntimeVerifier.parseRuntimeStateJson("{}"))
    }

    @Test
    fun verifyToggleReturnsAppliedMismatchUnsupportedAndUnverified() {
        val state = sampleState(enableLog = true)
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifyToggle(state, state.capabilities.enableLog, true, state.enableLog),
        )
        assertEquals(
            ConfigRuntimeStatus.MISMATCH,
            SuSFSRuntimeVerifier.verifyToggle(state, state.capabilities.enableLog, false, state.enableLog),
        )
        assertEquals(
            ConfigRuntimeStatus.UNSUPPORTED,
            SuSFSRuntimeVerifier.verifyToggle(state, false, true, false),
        )
        assertEquals(
            ConfigRuntimeStatus.UNVERIFIED,
            SuSFSRuntimeVerifier.verifyToggle(null, null, true, null),
        )
    }

    @Test
    fun verifyUnameChecksExplicitAndDefaultValues() {
        val state = sampleState(
            unameActive = true,
            unameRelease = "5.10.209-android12",
            unameVersion = "#1 SMP PREEMPT",
        )
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifyUname(state, "5.10.209-android12", "#1 SMP PREEMPT"),
        )
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifyUname(state, SuSFSConfig.DEFAULT_UNAME, SuSFSConfig.DEFAULT_BUILD_TIME),
        )
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifyUname(state, "", ""),
        )
        assertEquals(
            ConfigRuntimeStatus.MISMATCH,
            SuSFSRuntimeVerifier.verifyUname(state, "6.1.0", "#1 SMP PREEMPT"),
        )
        assertEquals(
            ConfigRuntimeStatus.MISMATCH,
            SuSFSRuntimeVerifier.verifyUname(sampleState(unameActive = false), "5.10.209-android12", "#1"),
        )
        assertEquals(
            ConfigRuntimeStatus.UNVERIFIED,
            SuSFSRuntimeVerifier.verifyUname(null, "5.10.209-android12", "#1"),
        )
    }

    @Test
    fun verifyCmdlineChecksLengthAndFnv1aHash() {
        val payload = "androidboot.verifiedbootstate=green androidboot.vbmeta.device_state=locked".toByteArray()
        val state = sampleState(
            cmdlineActive = true,
            cmdlineLen = payload.size,
            cmdlineHash = SuSFSRuntimeVerifier.fnv1a32(payload),
        )
        assertEquals(ConfigRuntimeStatus.APPLIED, SuSFSRuntimeVerifier.verifyCmdline(state, payload))
        assertEquals(
            ConfigRuntimeStatus.MISMATCH,
            SuSFSRuntimeVerifier.verifyCmdline(state, "different".toByteArray()),
        )
        assertEquals(ConfigRuntimeStatus.UNVERIFIED, SuSFSRuntimeVerifier.verifyCmdline(null, payload))
    }

    @Test
    fun verifyUidFiltersMatchNormalizedHashAndEmptyClear() {
        val packages = setOf("com.zeta", "com.alpha")
        val normalized = "com.alpha,com.zeta"
        val hash = SuSFSRuntimeVerifier.fnv1a32(normalized.toByteArray())
        val state = sampleState(
            priorityFilterSet = true,
            priorityUidCount = 2,
            priorityHash = hash,
            susPathFilterSet = true,
            susPathUidCount = 2,
            susPathHash = hash,
        )
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifyPriorityUidFilter(state, packages),
        )
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifySusPathUidFilter(state, packages),
        )
        assertEquals(
            ConfigRuntimeStatus.MISMATCH,
            SuSFSRuntimeVerifier.verifyPriorityUidFilter(state, setOf("com.other")),
        )

        val clearedHash = SuSFSRuntimeVerifier.fnv1a32(",".toByteArray())
        val cleared = sampleState(
            priorityFilterSet = true,
            priorityUidCount = 0,
            priorityHash = clearedHash,
            susPathFilterSet = true,
            susPathUidCount = 0,
            susPathHash = clearedHash,
        )
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifyPriorityUidFilter(cleared, emptySet()),
        )
        assertEquals(
            ConfigRuntimeStatus.APPLIED,
            SuSFSRuntimeVerifier.verifySusPathUidFilter(cleared, emptySet()),
        )
    }

    @Test
    fun verifyPathAndAutoStartModuleStates() {
        assertEquals(ConfigRuntimeStatus.APPLIED, SuSFSRuntimeVerifier.verifyPath(true, true))
        assertEquals(ConfigRuntimeStatus.MISMATCH, SuSFSRuntimeVerifier.verifyPath(true, false))
        assertEquals(ConfigRuntimeStatus.UNVERIFIED, SuSFSRuntimeVerifier.verifyPath(true, null))
        assertEquals(ConfigRuntimeStatus.UNSUPPORTED, SuSFSRuntimeVerifier.verifyPath(false, false))

        assertEquals(ConfigRuntimeStatus.APPLIED, SuSFSRuntimeVerifier.verifyAutoStartModule(true, true))
        assertEquals(ConfigRuntimeStatus.APPLIED, SuSFSRuntimeVerifier.verifyAutoStartModule(false, false))
        assertEquals(ConfigRuntimeStatus.MISMATCH, SuSFSRuntimeVerifier.verifyAutoStartModule(true, false))
        assertEquals(ConfigRuntimeStatus.UNVERIFIED, SuSFSRuntimeVerifier.verifyAutoStartModule(true, null))
    }

    @Test
    fun parseRuntimeStateJsonHandlesTrailingNoiseAndRejectsBlank() {
        assertNull(SuSFSRuntimeVerifier.parseRuntimeStateJson(""))
        assertNull(SuSFSRuntimeVerifier.parseRuntimeStateJson("   \n  "))
        val noisy = """
            warning: something on stdout
            {"abi_version":1,"capabilities":{"enable_log":true},"enable_log":true}
        """.trimIndent()
        val parsed = SuSFSRuntimeVerifier.parseRuntimeStateJson(noisy)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.abiVersion)
        assertTrue(parsed.capabilities.enableLog)
        assertTrue(parsed.enableLog)
    }

    private fun sampleState(
        enableLog: Boolean = false,
        avcLogSpoofing: Boolean = false,
        hideSusMnts: Boolean = false,
        unameActive: Boolean = false,
        unameRelease: String = "",
        unameVersion: String = "",
        cmdlineActive: Boolean = false,
        cmdlineLen: Int = 0,
        cmdlineHash: Long = 0L,
        priorityFilterSet: Boolean = false,
        priorityUidCount: Int = 0,
        priorityHash: Long = 0L,
        susPathFilterSet: Boolean = false,
        susPathUidCount: Int = 0,
        susPathHash: Long = 0L,
    ) = SuSFSRuntimeState(
        abiVersion = 1,
        capabilities = SuSFSRuntimeCapabilities(
            enableLog = true,
            avcLogSpoofing = true,
            hideSusMnts = true,
            spoofUname = true,
            spoofCmdline = true,
            susPath = true,
            susPathUidFilter = true,
            priorityUidFilter = true,
            susKstat = true,
            susMap = true,
            openRedirect = true,
        ),
        enableLog = enableLog,
        avcLogSpoofing = avcLogSpoofing,
        hideSusMntsForNonSuProcs = hideSusMnts,
        unameActive = unameActive,
        unameRelease = unameRelease,
        unameVersion = unameVersion,
        cmdlineActive = cmdlineActive,
        cmdlineLen = cmdlineLen,
        cmdlineHash = cmdlineHash,
        susPathLoopCount = 0,
        susKstatCount = 0,
        openRedirectCount = 0,
        priorityUidFilterSet = priorityFilterSet,
        priorityUidCount = priorityUidCount,
        priorityAppStrings = "",
        priorityStringsHash = priorityHash,
        susPathUidFilterSet = susPathFilterSet,
        susPathUidCount = susPathUidCount,
        susPathAppStrings = "",
        susPathStringsHash = susPathHash,
    )
}
