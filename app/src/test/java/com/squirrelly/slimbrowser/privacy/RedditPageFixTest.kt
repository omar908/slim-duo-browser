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
class RedditPageFixTest {
    private val site = SiteKey.fromUrl(RedditPageFix.ORIGIN)!!
    private val manual = SavedHideRule.from(listOf("div#my-manual-hide"))!!
    private fun prefs() = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("reddit-fix-test", 0).also { it.edit().clear().commit() }

    @Test fun copiesAllNineTestedRulesWithScrollRepairAndRepeatedApplyDoesNotWriteAgain() {
        val prefs = prefs()
        val store = SavedElementHides(prefs, false)
        var changes = 0
        store.observeChanges { changes++ }
        assertEquals(9, RedditPageFix.rules.size)
        assertEquals(9, RedditPageFix.rules.distinct().size)
        assertTrue(RedditPageFix.apply(store, site))
        val saved = prefs.all.toMap()
        repeat(25) { assertFalse(RedditPageFix.apply(store, site)) }
        assertEquals(1, changes)
        assertEquals(saved, prefs.all)
        assertEquals(RedditPageFix.rules, store.site(site).rules)
        assertTrue(store.site(site).restoreInteraction)
        assertTrue(RedditPageFix.isApplied(site, store.site(site)))
        val restored = SavedElementHides(prefs, false)
        assertTrue(RedditPageFix.isApplied(site, restored.site(site)))
    }

    @Test fun mergesOnlyMissingRulesAndPreservesManualRulesAndOtherOrigins() {
        val prefs = prefs()
        val store = SavedElementHides(prefs, false)
        val other = SiteKey.fromUrl("https://example.test")!!
        store.add(site, manual)
        store.mergeActions(site, RedditPageFix.rules.take(4), false)
        store.saveActions(other, manual, true)
        val otherBefore = store.site(other)
        assertTrue(RedditPageFix.apply(store, site))
        assertEquals(10, store.site(site).rules.size)
        assertEquals(listOf(manual) + RedditPageFix.rules, store.site(site).rules)
        assertEquals(otherBefore, store.site(other))
        assertFalse(RedditPageFix.apply(store, site))
    }

    @Test fun existingCopiedRulesAreDetectedAndDisableRepairToggleAndResetAllowReapply() {
        val store = SavedElementHides(prefs(), false)
        store.mergeActions(site, RedditPageFix.rules, true)
        assertFalse(RedditPageFix.apply(store, site))
        store.setEnabled(site, false)
        assertFalse(RedditPageFix.isApplied(site, store.site(site)))
        assertTrue(RedditPageFix.apply(store, site))
        assertEquals(9, store.site(site).rules.size)
        store.setRestoreInteraction(site, false)
        assertTrue(RedditPageFix.apply(store, site))
        assertEquals(9, store.site(site).rules.size)
        store.reset(site)
        assertTrue(RedditPageFix.apply(store, site))
        assertEquals(9, store.site(site).rules.size)
    }

    @Test fun exactHttpsOriginOnlyAndNoUnrelatedPolicyChanges() {
        val prefs = prefs()
        val profile = PrivacyProfile(prefs, false)
        val policy = profile.store.snapshot
        assertTrue(RedditPageFix.supports(SiteKey.fromUrl("https://www.reddit.com/r/test/?x=1")))
        for (url in listOf("http://www.reddit.com", "https://reddit.com", "https://old.reddit.com",
            "https://www.reddit.com:444", "https://www.reddit.com.evil.test", "https://notreddit.com")) {
            val other = SiteKey.fromUrl(url)!!
            assertFalse(RedditPageFix.supports(other))
            assertThrows(IllegalArgumentException::class.java) { RedditPageFix.apply(profile.savedHides, other) }
        }
        assertFalse(RedditPageFix.supports(null))
        profile.applyRedditFix(site)
        assertEquals(policy, profile.store.snapshot)
    }

    @Test fun privateApplicationIsMemoryOnlyAndDoesNotChangeRegularSnapshot() {
        val prefs = prefs()
        val regular = SavedElementHides(prefs, false)
        regular.add(site, manual)
        val before = prefs.all.toMap()
        val private = SavedElementHides(prefs, true)
        assertTrue(RedditPageFix.apply(private, site))
        assertTrue(RedditPageFix.isApplied(site, private.site(site)))
        assertEquals(10, private.site(site).rules.size)
        assertEquals(before, prefs.all)
        assertEquals(listOf(manual), SavedElementHides(prefs, false).site(site).rules)
        private.reset(site)
        assertFalse(RedditPageFix.isApplied(site, private.site(site)))
        assertEquals(before, prefs.all)
    }

    @Test fun capacityAndValidationFailuresNeverPartiallyAddThePreset() {
        val prefs = prefs()
        val store = SavedElementHides(prefs, false)
        store.mergeActions(site, (1..SavedElementHides.MAX_HIDES_PER_ORIGIN - 1)
            .map { SavedHideRule.from(listOf("div#manual$it"))!! }, false)
        val before = prefs.all.toMap()
        val state = store.snapshot()
        assertThrows(IllegalArgumentException::class.java) { RedditPageFix.apply(store, site) }
        assertEquals(before, prefs.all)
        assertEquals(state, store.snapshot())
        assertThrows(IllegalArgumentException::class.java) {
            store.mergeActions(site, RedditPageFix.rules + SavedHideRule(listOf("body")), true)
        }
        assertEquals(before, prefs.all)
        assertEquals(state, store.snapshot())
    }
}
