package com.kazesu.manager.ui.viewmodel

import com.kazesu.manager.data.hideapps.HideappsRepositoryImpl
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
    fun backupExportAndImportRoundTripsPackages() {
        val json = HideappsRepositoryImpl.exportListJson(
            packages = listOf("com.zeta.bank", "com.alpha.wallet"),
            flags = 0x7f,
        )
        val parsed = HideappsRepositoryImpl.parseImportedPackages(json)
        assertEquals(listOf("com.alpha.wallet", "com.zeta.bank"), parsed)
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
    fun filterAndSortPlacesHiddenFirstAndAppliesFilters() {
        val items = listOf(
            HideappItem("com.user.beta", "Beta", 10102, isSystemApp = false, hasRootAccess = false, isHidden = false),
            HideappItem("com.sys.hidden", "SysHidden", 10050, isSystemApp = true, hasRootAccess = false, isHidden = true),
            HideappItem("com.sys.plain", "SysPlain", 10051, isSystemApp = true, hasRootAccess = false, isHidden = false),
            HideappItem("com.user.alpha", "Alpha", 10101, isSystemApp = false, hasRootAccess = true, isHidden = true),
        )

        // ALL shows user apps + hidden system apps, with hidden items pinned first
        val all = HideappsViewModel.filterAndSort(items, "", HideappsFilter.ALL)
        assertEquals(
            listOf("com.user.alpha", "com.sys.hidden", "com.user.beta"),
            all.map { it.packageName },
        )

        // HIDDEN returns only hidden apps
        val hidden = HideappsViewModel.filterAndSort(items, "", HideappsFilter.HIDDEN)
        assertEquals(listOf("com.user.alpha", "com.sys.hidden"), hidden.map { it.packageName })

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
