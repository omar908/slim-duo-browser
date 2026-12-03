package com.squirrelly.slimbrowser.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SavedElementHidesTest {
    private val site = SiteKey.fromUrl("https://example.test")!!
    private val rule = SavedHideRule.from(listOf("div#overlay"))!!
    private fun prefs() = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("saved-hides-test", 0).also { it.edit().clear().commit() }
    @Test fun changeSubscriptionsSeePublishedRegularAndPrivateStateAndCanDetach() {
        val prefs = prefs()
        val regular = SavedElementHides(prefs, false)
        val published = mutableListOf<Map<SiteKey, SavedHideSite>>()
        val durable = mutableListOf<Map<SiteKey, SavedHideSite>>()
        val subscription = regular.observeChanges {
            published.add(regular.snapshot())
            durable.add(SavedElementHides(prefs, false).snapshot())
        }
        regular.saveActions(site, rule, true)
        regular.setEnabled(site, false)
        assertEquals(2, published.size)
        assertEquals(published, durable)
        assertTrue(published.first().getValue(site).restoreInteraction)
        assertFalse(published.last().getValue(site).enabled)
        val private = SavedElementHides(prefs, true)
        var privateChanges = 0
        val privateSubscription = private.observeChanges { privateChanges++ }
        private.reset(site)
        assertEquals(1, privateChanges)
        assertEquals(2, published.size)
        assertFalse(SavedElementHides(prefs, false).site(site).enabled)
        subscription.close(); subscription.close()
        privateSubscription.close()
        regular.reset(site)
        private.add(site, rule)
        assertEquals(2, published.size)
        assertEquals(1, privateChanges)
    }

    @Test fun rejectedRulesNeverNotifyConsumersOrChangeTheirPublishedSnapshot() {
        val store = SavedElementHides(prefs(), false)
        var changes = 0
        val subscription = store.observeChanges { changes++ }
        try {
            try { store.add(site, SavedHideRule(listOf("body"))); fail("Unsafe selector must fail") }
            catch (_: IllegalArgumentException) { }
            assertEquals(0, changes)
            assertTrue(store.snapshot().isEmpty())
        } finally { subscription.close() }
    }
    @Test fun interactionOnlyActionsPersistAndAreIndependentlyDisabledOrReset() {
        val prefs = prefs()
        val store = SavedElementHides(prefs, false)
        store.saveActions(site, null, true)
        val restored = SavedElementHides(prefs, false)
        assertTrue(restored.site(site).restoreInteraction); assertTrue(restored.site(site).rules.isEmpty())
        restored.setEnabled(site, false)
        assertEquals(0, SavedElementHides.encodeActive(restored.snapshot()).length())
        restored.setEnabled(site, true)
        assertTrue(SavedElementHides.encodeActive(restored.snapshot()).getJSONObject(site.origin).getBoolean("restoreInteraction"))
        restored.add(site, rule)
        assertTrue(restored.site(site).restoreInteraction)
        restored.remove(site, rule)
        assertTrue(restored.site(site).restoreInteraction)
        restored.setRestoreInteraction(site, false)
        assertFalse(prefs.contains(site.origin))
    }
    @Test fun privateInteractionChangesDoNotAlterRegularRulesAndOldSchemasDefaultOff() {
        val prefs = prefs()
        val regular = SavedElementHides(prefs, false)
        regular.add(site, rule)
        assertFalse(SavedElementHides(prefs, false).site(site).restoreInteraction)
        val private = SavedElementHides(prefs, true)
        private.setRestoreInteraction(site, true)
        assertTrue(private.site(site).restoreInteraction)
        assertFalse(SavedElementHides(prefs, false).site(site).restoreInteraction)
        private.reset(site)
        assertFalse(private.site(site).restoreInteraction)
        assertEquals(listOf(rule), SavedElementHides(prefs, false).site(site).rules)
    }
    @Test fun selectorGrammarRejectsBroadRootsPathsAndExecutableOrComplexSyntax() {
        for (selector in listOf("*", "div", "body.locked", "html#root", "main#page", "div:has(input)", "div,body", "div[data-x]", "div#foo{display:none}", "script#source", "a > div", "div#x;alert(1)"))
            assertNull(selector, SavedHideRule.from(listOf(selector)))
        assertNotNull(SavedHideRule.from(listOf("x-prompt#host", "div.banner.blocking")))
        assertNull(SavedHideRule.from((1..5).map { "div#item$it" }))
    }
    @Test fun persistenceDeduplicatesAndKeepsOriginsSeparate() {
        val prefs = prefs()
        val store = SavedElementHides(prefs, false)
        store.add(site, rule); store.add(site, rule)
        val restored = SavedElementHides(prefs, false)
        assertEquals(listOf(rule), restored.site(SiteKey.fromUrl("https://example.test/path")).rules)
        assertTrue(restored.site(SiteKey.fromUrl("http://example.test")).rules.isEmpty())
        assertTrue(restored.site(SiteKey.fromUrl("https://other.example.test")).rules.isEmpty())
        restored.setEnabled(site, false)
        assertFalse(SavedElementHides(prefs, false).site(site).enabled)
        assertEquals(0, SavedElementHides.encodeActive(restored.snapshot()).length())
        restored.remove(site, rule)
        assertTrue(SavedElementHides(prefs, false).snapshot().isEmpty())
    }
    @Test fun privateChangesNeverWriteAndResetRemovesSavedEntry() {
        val prefs = prefs()
        SavedElementHides(prefs, false).add(site, rule)
        val before = prefs.all.toMap()
        val private = SavedElementHides(prefs, true)
        private.reset(site)
        assertTrue(private.site(site).rules.isEmpty()); assertEquals(before, prefs.all)
        assertEquals(listOf(rule), SavedElementHides(prefs, false).site(site).rules)
        SavedElementHides(prefs, false).reset(site)
        assertFalse(prefs.contains(site.origin))
    }
    @Test fun badStoredOriginDoesNotActivateOrDiscardOtherOrigins() {
        val prefs = prefs()
        SavedElementHides(prefs, false).add(site, rule)
        prefs.edit().putString("https://bad.test", "bad-json").commit()
        val store = SavedElementHides(prefs, false)
        assertTrue(store.site(SiteKey.fromUrl("https://bad.test")).rules.isEmpty())
        assertEquals(listOf(rule), store.site(site).rules)
    }
    @Test fun snapshotsAndCallerListsDoNotMutateStoredRulesAndCapFailureIsAtomic() {
        val prefs = prefs()
        val store = SavedElementHides(prefs, false)
        val path = mutableListOf("div#overlay")
        store.add(site, SavedHideRule(path)); path[0] = "body"
        assertEquals(rule, store.site(site).rules.single())
        for (i in 1 until SavedElementHides.MAX_HIDES_PER_ORIGIN) store.add(site, SavedHideRule.from(listOf("div#item$i"))!!)
        val before = prefs.all.toMap()
        assertThrows(IllegalArgumentException::class.java) { store.add(site, SavedHideRule.from(listOf("div#ninth"))!!) }
        assertEquals(before, prefs.all); assertEquals(SavedElementHides.MAX_HIDES_PER_ORIGIN, store.site(site).rules.size)
        assertEquals(store.snapshot(), SavedElementHides(prefs, false).snapshot())
        store.add(site, rule) // Saving an existing hide at capacity is still valid.
        assertEquals(SavedElementHides.MAX_HIDES_PER_ORIGIN, store.site(site).rules.size)
        store.remove(site, rule)
        store.add(site, SavedHideRule.from(listOf("div#replacement"))!!)
        assertEquals(SavedElementHides.MAX_HIDES_PER_ORIGIN, SavedElementHides(prefs, false).site(site).rules.size)
    }
    @Test fun expandedOriginCapacityRestoresAllEntriesAndRejectsOverflowAtomically() {
        val prefs = prefs()
        val entry = JSONObject().put("version", 1).put("enabled", true)
            .put("rules", org.json.JSONArray(listOf(org.json.JSONArray(rule.path)))).toString()
        val edit = prefs.edit()
        repeat(SavedElementHides.MAX_ORIGINS) { edit.putString("https://site$it.test", entry) }
        assertTrue(edit.commit())
        val store = SavedElementHides(prefs, false)
        assertEquals(SavedElementHides.MAX_ORIGINS, store.snapshot().size)
        val before = prefs.all.toMap()
        assertThrows(IllegalArgumentException::class.java) { store.add(SiteKey.fromUrl("https://overflow.test")!!, rule) }
        assertEquals(before, prefs.all)
        assertEquals(SavedElementHides.MAX_ORIGINS, store.snapshot().size)
    }
}
