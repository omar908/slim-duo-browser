package com.squirrelly.slimbrowser.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainBrowserCspTest {
    private val site = SiteKey.fromUrl("https://example.test")!!
    private fun prefs() = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("csp-test", 0).also { it.edit().clear().commit() }
    @Test fun customFlagsPersistStayPrivateRetainAcrossPresetsAndResetToCompatibleDefaults() {
        val prefs = prefs()
        val settings = MainCspSettings(prefs, false)
        val denied = CustomScriptPermissions(false, false)
        settings.set(site, MainCspLevel.CUSTOM, permissions = denied)
        assertEquals(denied, MainCspSettings(prefs, false).permissions(site))
        val private = MainCspSettings(prefs, true)
        private.set(site, MainCspLevel.CUSTOM, permissions = CustomScriptPermissions(true, false))
        assertEquals(denied, MainCspSettings(prefs, false).permissions(site))
        settings.set(site, MainCspLevel.NO_EVAL)
        assertEquals(denied, settings.permissions(site))
        settings.set(site, MainCspLevel.OFF)
        assertEquals(CustomScriptPermissions(), MainCspSettings(prefs, false).permissions(site))
    }
    @Test fun oldCustomSitesKeepBothAllowancesButMalformedFlagsDoNotGrantThem() {
        val prefs = prefs()
        prefs.edit().putString("main_csp_experiment:" + site.origin, "CUSTOM").commit()
        assertEquals(CustomScriptPermissions(), MainCspSettings(prefs, false).permissions(site))
        for (raw in listOf("bad-json", "{\"inline\":\"true\",\"ownOrigin\":true}", "{}")) {
            prefs.edit().putString("main_csp_custom:" + site.origin, raw).commit()
            assertEquals(CustomScriptPermissions(false, false), MainCspSettings(prefs, false).permissions(site))
        }
    }
    @Test fun ownHostnameCannotBypassOwnOriginBlockAndAllBlockedCompilesNone() {
        val own = ResourceHost.from("example.test")!!
        val custom = CustomScriptPermissions(false, false)
        val csp = MainBrowserCsp.policy(site, MainCspLevel.CUSTOM, setOf(own), custom)!!
        assertTrue(csp.contains("script-src 'none'")); assertTrue(csp.contains("script-src-attr 'none'"))
        assertFalse(csp.contains(site.origin)); assertFalse(csp.contains("'unsafe-inline'"))
        val prefs = prefs()
        val settings = MainCspSettings(prefs, false)
        settings.set(site, MainCspLevel.CUSTOM, setOf(own), custom)
        assertTrue(settings.scriptHosts(site).isEmpty())
        assertTrue(MainCspSettings(prefs, false).scriptHosts(site).isEmpty())
        val inlineOnly = MainBrowserCsp.policy(site, MainCspLevel.CUSTOM, custom = CustomScriptPermissions(true, false))!!
        assertTrue(inlineOnly.contains("script-src 'unsafe-inline';"))
        assertFalse(inlineOnly.contains(site.origin))
    }
    @Test fun customHostsPersistWithoutCrossSiteLeakAndResetClearsThem() {
        val prefs = prefs()
        val settings = MainCspSettings(prefs, false)
        val hosts = setOf(ResourceHost.from("cdn.example.org")!!)
        settings.set(site, MainCspLevel.CUSTOM, hosts)
        val reopened = MainCspSettings(prefs, false)
        assertEquals(MainCspLevel.CUSTOM, reopened.level(site))
        assertEquals(hosts, reopened.scriptHosts(site))
        assertTrue(reopened.scriptHosts(SiteKey.fromUrl("https://other.test")).isEmpty())
        reopened.set(site, MainCspLevel.NO_EVAL)
        assertEquals(hosts, reopened.scriptHosts(site)) // Preset switching retains the user's custom draft.
        reopened.set(site, MainCspLevel.OFF)
        assertTrue(MainCspSettings(prefs, false).scriptHosts(site).isEmpty())
    }
    @Test fun privateHostEditsStayPrivateAndSnapshotSetsAreIndependent() {
        val prefs = prefs()
        val original = setOf(ResourceHost.from("cdn.example.org")!!)
        MainCspSettings(prefs, false).set(site, MainCspLevel.CUSTOM, original)
        val private = MainCspSettings(prefs, true)
        val before = private.hostSnapshot()
        private.set(site, MainCspLevel.CUSTOM, emptySet())
        assertEquals(original, before[site])
        assertTrue(private.scriptHosts(site).isEmpty())
        assertEquals(original, MainCspSettings(prefs, false).scriptHosts(site))
    }
    @Test fun invalidAndOverBudgetHostSelectionsCannotChangeSavedPolicy() {
        val prefs = prefs()
        val settings = MainCspSettings(prefs, false)
        settings.set(site, MainCspLevel.CUSTOM)
        val before = prefs.all.toMap()
        for (raw in listOf("https://cdn.example.org", "*.example.org", "foo.org:123", "127.0.0.1", "::1", "foo.org;script-src *"))
            assertNull(raw, MainCspSettings.scriptHost(raw))
        assertEquals("cdn.example.org", MainCspSettings.scriptHost(" CDN.Example.Org. ")!!.value)
        assertThrows(IllegalArgumentException::class.java) {
            settings.set(site, MainCspLevel.CUSTOM, (1..65).map { ResourceHost.from("cdn$it.example.org")!! }.toSet())
        }
        assertEquals(before, prefs.all)
        assertTrue(settings.scriptHosts(site).isEmpty())
    }
    @Test fun corruptHostListsNeverGrantPartialTrustOrCrashOnRestart() {
        val prefs = prefs()
        MainCspSettings(prefs, false).set(site, MainCspLevel.CUSTOM)
        for (raw in listOf("invalid-json", "[\"cdn.example.org\",\"*.example.org\"]")) {
            prefs.edit().putString("main_csp_hosts:" + site.origin, raw).commit()
            val restored = MainCspSettings(prefs, false)
            assertEquals(MainCspLevel.CUSTOM, restored.level(site))
            assertTrue(restored.scriptHosts(site).isEmpty())
        }
    }
    @Test fun customCompilerUsesOnlyExplicitHostsWithoutChangingPresetPolicies() {
        val hosts = setOf(ResourceHost.from("cdn.example.org")!!)
        val custom = MainBrowserCsp.policy(site, MainCspLevel.CUSTOM, hosts)!!
        assertTrue(custom.contains(site.origin)); assertTrue(custom.contains("'unsafe-inline'"))
        assertTrue(custom.contains("https://cdn.example.org:*")); assertTrue(custom.contains("http://cdn.example.org:*"))
        assertFalse(custom.contains("*.example.org")); assertFalse(custom.contains("'unsafe-eval'"))
        assertTrue(custom.contains("worker-src 'none'"))
        assertEquals(MainBrowserCsp.policy(site, MainCspLevel.SAME_ORIGIN), MainBrowserCsp.policy(site, MainCspLevel.SAME_ORIGIN, hosts))
    }
    @Test fun defaultsOffPersistsExactOriginAndResetSurvivesRestart() {
        val prefs = prefs()
        val settings = MainCspSettings(prefs, false)
        assertEquals(MainCspLevel.OFF, settings.level(site))
        settings.set(site, MainCspLevel.SAME_ORIGIN)
        val reopened = MainCspSettings(prefs, false)
        assertEquals(MainCspLevel.SAME_ORIGIN, reopened.level(SiteKey.fromUrl("https://example.test/path?q=a")))
        assertEquals(MainCspLevel.OFF, reopened.level(SiteKey.fromUrl("http://example.test")))
        assertEquals(MainCspLevel.OFF, reopened.level(SiteKey.fromUrl("https://sub.example.test")))
        reopened.set(site, MainCspLevel.OFF)
        assertTrue(MainCspSettings(prefs, false).snapshot().isEmpty())
    }
    @Test fun privateChangesDoNotPersistAndSnapshotsCannotMutateSettings() {
        val prefs = prefs()
        val regular = MainCspSettings(prefs, false)
        regular.set(site, MainCspLevel.NO_EVAL)
        val private = MainCspSettings(prefs, true)
        private.set(site, MainCspLevel.EXTERNAL_ONLY)
        assertEquals(MainCspLevel.NO_EVAL, MainCspSettings(prefs, false).level(site))
        val before = private.snapshot()
        private.set(site, MainCspLevel.OFF)
        assertEquals(MainCspLevel.EXTERNAL_ONLY, before[site])
        assertEquals(MainCspLevel.NO_EVAL, MainCspSettings(prefs, true).level(site))
    }
    @Test fun levelsHaveExplicitScriptBoundariesWithoutPromotingHostAllowances() {
        assertNull(MainBrowserCsp.policy(site, MainCspLevel.OFF))
        val light = MainBrowserCsp.policy(site, MainCspLevel.NO_EVAL)!!
        assertTrue(light.contains("'unsafe-inline'")); assertFalse(light.contains("'unsafe-eval'"))
        val medium = MainBrowserCsp.policy(site, MainCspLevel.SAME_ORIGIN)!!
        assertTrue(medium.contains(site.origin)); assertTrue(medium.contains("'unsafe-inline'"))
        val strict = MainBrowserCsp.policy(site, MainCspLevel.EXTERNAL_ONLY)!!
        assertFalse(strict.contains("'unsafe-inline'")); assertTrue(strict.contains("script-src-attr 'none'"))
        assertFalse(strict.contains("'self'")) // Child documents must trust the top site's origin, not their own.
    }
    @Test fun scriptSelectsPolicyFromCurrentTopOriginAndGuardsOpaqueFrames() {
        val script = MainBrowserCsp.script(mapOf(site to MainCspLevel.EXTERNAL_ONLY))
        assertTrue(script.contains("ancestors[ancestors.length-1]"))
        assertTrue(script.contains("policies[owner]"))
        assertTrue(script.contains("if(!ancestors||!ancestors.length)return"))
        assertTrue(script.contains("e.persisted)location.reload()"))
        assertFalse(script.contains("top.document"))
        assertFalse(script.contains("addJavascriptInterface"))
    }
    @Test fun malformedStoredLevelsAreIgnoredAndCompilerRejectsOversizeRatherThanTruncating() {
        val prefs = prefs()
        prefs.edit().putString("main_csp_experiment:https://example.test", "invalid").commit()
        assertTrue(MainCspSettings(prefs, false).snapshot().isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            MainBrowserCsp.script((1..65).associate { SiteKey.fromUrl("https://$it.example")!! to MainCspLevel.NO_EVAL })
        }
    }
}
