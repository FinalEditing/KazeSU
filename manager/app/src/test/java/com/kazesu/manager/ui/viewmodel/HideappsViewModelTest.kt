package com.kazesu.manager.ui.viewmodel

import com.kazesu.manager.Natives
import com.kazesu.manager.data.hideapps.HideappProfile
import com.kazesu.manager.data.hideapps.HideappSmartCategory
import com.kazesu.manager.data.hideapps.HideappsBackupEntry
import com.kazesu.manager.data.hideapps.HideappsBackupPayload
import com.kazesu.manager.data.hideapps.HideappsRepositoryImpl
import com.kazesu.manager.data.hideapps.HideappsSmartDetector
import com.kazesu.manager.ui.navigation3.Route
import com.kazesu.manager.ui.screen.extensions.ExtensionCatalog
import com.kazesu.manager.ui.screen.extensions.ExtensionEntry
import com.kazesu.manager.ui.screen.hideapps.HideappItem
import com.kazesu.manager.ui.screen.hideapps.HideappsFilter
import com.kazesu.manager.ui.util.ExtensionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HideappsViewModelTest {

    @Test
    fun packageNameValidationRejectsShellAndPathCharacters() {
        assertTrue(HideappsRepositoryImpl.isValidPackageName("com.bank.mobile"))
        assertTrue(HideappsRepositoryImpl.isValidPackageName("com.example.app_1"))
        assertFalse(HideappsRepositoryImpl.isValidPackageName(""))
        assertFalse(HideappsRepositoryImpl.isValidPackageName("../etc/passwd"))
        assertFalse(HideappsRepositoryImpl.isValidPackageName("com.foo;rm -rf /"))
        assertFalse(HideappsRepositoryImpl.isValidPackageName("123.numeric.start"))
    }

    @Test
    fun customPathValidationAcceptsSafeAbsolutePathsAndRejectsTraversal() {
        assertTrue(HideappsRepositoryImpl.isValidCustomPath("/sdcard/TWRP"))
        assertTrue(HideappsRepositoryImpl.isValidCustomPath("/data/local/tmp/probe"))
        assertFalse(HideappsRepositoryImpl.isValidCustomPath("sdcard/TWRP"))
        assertFalse(HideappsRepositoryImpl.isValidCustomPath("/sdcard/../adb"))
        assertFalse(HideappsRepositoryImpl.isValidCustomPath("/"))
    }

    @Test
    fun backupExportAndImportRoundTripsV2AndV1Payloads() {
        val v2Json = HideappsRepositoryImpl.exportBackupJsonV2(
            HideappsBackupPayload(
                version = 2,
                flags = 0xfff,
                enabled = true,
                entries = listOf(
                    HideappsBackupEntry("com.zeta.bank", HideappProfile.BANKING, 0xfff),
                    HideappsBackupEntry("com.alpha.wallet", HideappProfile.CUSTOM, 0x15),
                ),
                customPaths = listOf("/sdcard/TWRP", "/sdcard/Fox"),
                cloakPackages = listOf("com.obsidian.studio", "com.termux"),
            )
        )
        val parsed = HideappsRepositoryImpl.parseBackupPayload(v2Json)
        assertEquals(2, parsed.version)
        assertEquals(0xfff, parsed.flags)
        assertEquals(true, parsed.enabled)
        assertEquals(2, parsed.entries.size)
        assertEquals(HideappProfile.CUSTOM, parsed.entries[0].profile)
        assertEquals(0x15, parsed.entries[0].flags)
        assertEquals(HideappProfile.BANKING, parsed.entries[1].profile)
        assertEquals(listOf("/sdcard/Fox", "/sdcard/TWRP"), parsed.customPaths)
        assertEquals(listOf("com.obsidian.studio", "com.termux"), parsed.cloakPackages)

        // Legacy v1 backward compat check
        val v1Json = HideappsRepositoryImpl.exportListJson(
            packages = listOf("com.legacy.bank"),
            flags = 0x7f,
        )
        assertEquals(listOf("com.legacy.bank"), HideappsRepositoryImpl.parseImportedPackages(v1Json))
    }

    @Test
    fun importAcceptsJsonArrayAndPlainTextAndDeduplicates() {
        assertEquals(
            listOf("com.one.app", "com.two.app"),
            HideappsRepositoryImpl.parseImportedPackages("""["com.one.app", "bad/pkg", "com.two.app", "com.one.app"]"""),
        )
        assertEquals(
            listOf("com.one.app", "com.two.app"),
            HideappsRepositoryImpl.parseImportedPackages("com.one.app\ncom.two.app, com.one.app"),
        )
    }

    @Test
    fun smartDetectorClassifiesBankingWalletsDetectorsAndGames() {
        assertEquals(
            HideappSmartCategory.DETECTOR,
            HideappsSmartDetector.classify("io.github.vvb2060.mahoshojo", "Momo"),
        )
        assertEquals(
            HideappSmartCategory.WALLET,
            HideappsSmartDetector.classify("com.egypt.instapay", "InstaPay"),
        )
        assertEquals(
            HideappSmartCategory.BANKING,
            HideappsSmartDetector.classify("com.alrajhi.mobile", "AlRajhi Bank"),
        )
        assertEquals(
            HideappSmartCategory.GAMING,
            HideappsSmartDetector.classify("com.tencent.ig", "PUBG Mobile"),
        )
        assertEquals(
            HideappProfile.GAMING,
            HideappsSmartDetector.recommendedProfile(HideappSmartCategory.GAMING),
        )
        assertEquals(
            HideappSmartCategory.NONE,
            HideappsSmartDetector.classify("com.google.android.gms", "Google Play services"),
        )
        assertEquals(
            HideappSmartCategory.DETECTOR,
            HideappsSmartDetector.classify("com.eltavine.duckdetector", "Duck Detector"),
        )
        assertTrue(HideappsSmartDetector.isKnownCompanionApp("bin.mt.termex"))
        assertTrue(HideappsSmartDetector.isKnownCompanionApp("com.termux.api"))
        assertTrue(HideappsSmartDetector.isKnownCompanionApp("org.example.hidemyapplist"))
        assertTrue(HideappsSmartDetector.isKnownCompanionApp("me.custom.trickystore"))
        assertFalse(HideappsSmartDetector.isKnownCompanionApp("com.android.settings"))
        assertTrue("/sdcard/MT2" in HideappsSmartDetector.presetTmpProbePaths)
    }

    @Test
    fun parseV2KernelEntryResolvesProfilesAndFlags() {
        val line = "com.bank.app\t10240\t1\t0\t4095"
        val entry = HideappsRepositoryImpl.parseEntryLine(line, 0x7f)!!
        assertEquals("com.bank.app", entry.packageName)
        assertEquals(10240, entry.uid)
        assertEquals(HideappProfile.BANKING, entry.profile)
        assertEquals(4095, entry.effectiveFlags)

        assertEquals(
            Natives.HIDEAPP_FLAGS_PROFILE_LIGHT,
            HideappProfile.resolveEffectiveFlags(HideappProfile.LIGHT, 0, 0xfff),
        )
        assertTrue((Natives.HIDEAPP_FLAGS_DEFAULT and Natives.HIDEAPP_FLAG_ZYGISK_ISOLATE) != 0)
        assertTrue((Natives.HIDEAPP_FLAGS_PROFILE_BANKING and Natives.HIDEAPP_FLAG_ZYGISK_ISOLATE) != 0)
        assertTrue((Natives.HIDEAPP_FLAGS_PROFILE_GAMING and Natives.HIDEAPP_FLAG_ZYGISK_ISOLATE) != 0)
        assertTrue((Natives.HIDEAPP_FLAGS_PROFILE_LIGHT and Natives.HIDEAPP_FLAG_ZYGISK_ISOLATE) != 0)
        assertTrue((Natives.HIDEAPP_AUDIT_ZYGISK_ISOLATE and 0xFF00) == 0)
    }

    @Test
    fun filterAndSortPlacesHiddenFirstAndAppliesFilters() {
        val items = listOf(
            HideappItem("com.user.beta", "Beta", 10102, isSystemApp = false, hasRootAccess = false, isHidden = false),
            HideappItem("com.sys.hidden", "SysHidden", 10050, isSystemApp = true, hasRootAccess = false, isHidden = true),
            HideappItem("com.sys.plain", "SysPlain", 10051, isSystemApp = true, hasRootAccess = false, isHidden = false),
            HideappItem(
                "com.user.alpha",
                "Alpha",
                10101,
                isSystemApp = false,
                hasRootAccess = true,
                isHidden = true,
                smartCategory = HideappSmartCategory.BANKING,
            ),
            HideappItem(
                "com.egypt.instapay",
                "InstaPay",
                10105,
                isSystemApp = false,
                hasRootAccess = false,
                isHidden = false,
                smartCategory = HideappSmartCategory.WALLET,
            ),
        )

        // ALL shows user apps + hidden system apps, with hidden items pinned first
        val all = HideappsViewModel.filterAndSort(items, "", HideappsFilter.ALL)
        assertEquals(
            listOf("com.user.alpha", "com.sys.hidden", "com.egypt.instapay", "com.user.beta"),
            all.map { it.packageName },
        )

        // HIDDEN returns only hidden apps
        val hidden = HideappsViewModel.filterAndSort(items, "", HideappsFilter.HIDDEN)
        assertEquals(listOf("com.user.alpha", "com.sys.hidden"), hidden.map { it.packageName })

        // SUGGESTED returns banking/wallet/detector/game apps
        val suggested = HideappsViewModel.filterAndSort(items, "", HideappsFilter.SUGGESTED)
        assertEquals(listOf("com.user.alpha", "com.egypt.instapay"), suggested.map { it.packageName })

        // SYSTEM returns system apps including non-hidden ones
        val system = HideappsViewModel.filterAndSort(items, "", HideappsFilter.SYSTEM)
        assertEquals(listOf("com.sys.hidden", "com.sys.plain"), system.map { it.packageName })

        // Search query surfaces matching system apps even under ALL filter
        val search = HideappsViewModel.filterAndSort(items, "SysPlain", HideappsFilter.ALL)
        assertEquals(listOf("com.sys.plain"), search.map { it.packageName })
    }

    @Test
    fun extensionCatalogAndIdResolveHideapps() {
        assertEquals(ExtensionId.Hideapps, ExtensionId.fromWireName("hideapps"))
        assertEquals(6, ExtensionId.Hideapps.id)
        val desc = ExtensionCatalog.descriptorFor("hideapps", 6)
        assertEquals("hideapps", desc.wireName)
        assertEquals(ExtensionEntry.Screen(Route.HideappsSu), desc.entry)
    }
}
