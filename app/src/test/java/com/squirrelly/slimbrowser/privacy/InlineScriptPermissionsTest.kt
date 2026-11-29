package com.squirrelly.slimbrowser.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InlineScriptPermissionsTest {
    private val site = SiteKey.fromUrl("https://example.test")!!
    @Test fun patternHintsCoverRecognizableMarkersWithoutChangingHashesOrClaimingBehavior() {
        val code = """fetch('/api'); localStorage.getItem('key'); document.querySelector('main');
            addEventListener('load', fn); eval(input); dataLayer.push({}); window.__NUXT__ = {};"""
        assertEquals(InlineScriptHint.entries.toSet(), InlineScriptHints.inspect(code))
        assertTrue(InlineScriptHints.inspect("const count=42;").isEmpty())
        // Deliberately lexical: comments/strings can match, which the UI must explain.
        assertTrue(InlineScriptHints.inspect("// fetch('/example')").contains(InlineScriptHint.REQUESTS))
        val source = " ".repeat(2_100) + "localStorage.getItem('key');"
        val encoded = JSONObject.quote(JSONObject().put("scripts", JSONArray(listOf(source))).toString())
        val entry = InlineScriptCatalog.parse(encoded)!!.entries.single()
        assertFalse(entry.preview.contains("localStorage"))
        assertEquals(setOf(InlineScriptHint.STORAGE), entry.hints)
        assertEquals(InlineScriptHash.of(source), entry.hash)
    }
    @Test fun hashesMatchStandardVectorsAndRejectPolicyInjection() {
        assertEquals("sha256-47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=", InlineScriptHash.of(""))
        assertTrue(InlineScriptHash.valid(InlineScriptHash.of("window.allowed=true;")))
        for (bad in listOf("'unsafe-inline'", "sha256-nope", InlineScriptHash.of("") + "; script-src *")) assertFalse(InlineScriptHash.valid(bad))
    }
    @Test fun catalogDeduplicatesExactContentExcludesRawPersistenceAndRejectsOversize() {
        val code = "window.allowed = '日本語';"
        fun encoded(scripts: List<String>) = JSONObject.quote(JSONObject().put("scripts", JSONArray(scripts)).put("omitted", 3).toString())
        val catalog = InlineScriptCatalog.parse(encoded(listOf(code, code)))!!
        assertEquals(1, catalog.entries.size); assertEquals(2, catalog.entries.single().copies)
        assertEquals(InlineScriptHash.of(code), catalog.entries.single().hash)
        assertEquals(3, catalog.omitted)
        assertNull(InlineScriptCatalog.parse(encoded(listOf("x".repeat(65_537)))))
        assertNull(InlineScriptCatalog.parse(encoded((1..65).map { code })))
    }
    @Test fun selectedHashesPersistStayPrivateAreDefensiveAndReset() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("inline-hashes-test", 0)
        prefs.edit().clear().commit()
        val store = MainCspSettings(prefs, false)
        val selected = mutableSetOf(InlineScriptHash.of("window.allowed=true;"))
        val expected = selected.toSet()
        store.set(site, MainCspLevel.CUSTOM, permissions = CustomScriptPermissions(false, true, selected))
        selected.clear()
        assertEquals(expected, store.permissions(site).inlineHashes)
        assertEquals(expected, MainCspSettings(prefs, false).permissions(site).inlineHashes)
        assertFalse(prefs.all.toString().contains("window.allowed"))
        val private = MainCspSettings(prefs, true)
        private.set(site, MainCspLevel.CUSTOM, permissions = CustomScriptPermissions(false, true))
        assertEquals(expected, MainCspSettings(prefs, false).permissions(site).inlineHashes)
        val before = prefs.all.toMap()
        assertThrows(IllegalArgumentException::class.java) {
            store.set(site, MainCspLevel.CUSTOM, permissions = CustomScriptPermissions(false, true, setOf("'unsafe-inline'")))
        }
        assertEquals(before, prefs.all)
        store.set(site, MainCspLevel.OFF)
        assertTrue(MainCspSettings(prefs, false).permissions(site).inlineHashes.isEmpty())
    }
    @Test fun hashesOnlyApplyInSelectiveCustomModeAndFramesDoNotInheritThem() {
        val hash = InlineScriptHash.of("window.allowed=true;")
        val selective = CustomScriptPermissions(false, true, setOf(hash))
        val policy = MainBrowserCsp.policy(site, MainCspLevel.CUSTOM, custom = selective)!!
        assertTrue(policy.contains("'$hash'")); assertFalse(policy.contains("'unsafe-inline'"))
        assertTrue(policy.contains("script-src-attr 'none'"))
        assertFalse(MainBrowserCsp.policy(site, MainCspLevel.CUSTOM, custom = selective.copy(inline = true))!!.contains(hash))
        val compiled = MainBrowserCsp.script(mapOf(site to MainCspLevel.CUSTOM), custom = mapOf(site to selective))
        assertTrue(compiled.contains("#frames"))
        assertFalse(MainBrowserCsp.policy(site, MainCspLevel.EXTERNAL_ONLY, custom = selective)!!.contains(hash))
    }
}
