package com.squirrelly.slimbrowser.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PrivacyProfileTest {
    private val prefs get() = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("profile-test", Context.MODE_PRIVATE)
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    @Before fun clear() { prefs.edit().clear().commit() }

    @Test fun contentAndHostCommandsRespectPrecedencePersistenceAndPrivateIsolation() {
        val profile = PrivacyProfile(prefs, false)
        profile.setNoScriptDefault(true)
        profile.setContentDefault(ControlledContent.MEDIA, ContentPermission.BLOCK)
        val host = ResourceHost.from("cdn.example")!!
        profile.setContentPermission(site, "tab", ControlledContent.MEDIA, ContentPermission.ALLOW, false, host)
        fun resolved(p: PrivacyProfile) = ContentPolicyResolver.content(p.store.snapshot, site, "tab", host, ControlledContent.MEDIA).permission
        assertEquals(ContentPermission.ALLOW, resolved(profile))
        profile.setContentPermission(site, "tab", ControlledContent.MEDIA, ContentPermission.BLOCK, true)
        assertEquals(ContentPermission.BLOCK, resolved(profile))
        val restarted = PrivacyProfile(prefs, false)
        assertEquals(ContentPermission.ALLOW, resolved(restarted))
        val before = prefs.all.toMap()
        val private = PrivacyProfile(prefs, true)
        private.setContentPermission(site, "tab", ControlledContent.MEDIA, ContentPermission.BLOCK, false, host)
        assertEquals(before, prefs.all)
        assertEquals(ContentPermission.BLOCK, resolved(private))
        restarted.setContentPermission(site, "tab", ControlledContent.MEDIA, null, false, host)
        assertEquals(ContentPermission.BLOCK, resolved(restarted))
    }

    @Test fun defaultMigrationPreservesNavigationChoiceIndependentlyAcrossRestart() {
        for (original in listOf(true, false)) {
            prefs.edit().clear().putBoolean("enable_ad_block", original).commit()
            val profile = PrivacyProfile(prefs, false)
            assertEquals(original, profile.queueAutomaticNavigations)
            profile.setAdBlockDefault(!original)
            assertEquals(original, profile.queueAutomaticNavigations)
            assertEquals(original, PrivacyProfile(prefs, false).queueAutomaticNavigations)
            assertEquals(!original, prefs.getBoolean("enable_ad_block", original))
        }
    }
    @Test fun savedAndTemporaryModesSurviveSettingsCommandsButOnlySavedModesSurviveRestart() {
        val profile = PrivacyProfile(prefs, false)
        profile.setAdBlockDefault(false)
        profile.setAdBlockMode(site, "tab", SiteMode.ENABLE, false)
        profile.setAdBlockMode(site, "tab", SiteMode.DISABLE, true)
        assertFalse(ContentPolicyResolver.mode(profile.store.snapshot, site, "tab", BlockingEngine.ADBLOCK).enabled)
        val restarted = PrivacyProfile(prefs, false)
        assertTrue(ContentPolicyResolver.mode(restarted.store.snapshot, site, "tab", BlockingEngine.ADBLOCK).enabled)
        profile.closeTab("tab")
        assertTrue(ContentPolicyResolver.mode(profile.store.snapshot, site, "tab", BlockingEngine.ADBLOCK).enabled)
    }
    @Test fun privateGlobalSiteAndNavigationEditsNeverChangeRegularPreferences() {
        val regular = PrivacyProfile(prefs, false)
        regular.setAdBlockDefault(true)
        val before = prefs.all.toMap()
        val private = PrivacyProfile(prefs, true)
        private.setAdBlockDefault(false)
        private.setAdBlockMode(site, "tab", SiteMode.DISABLE, false)
        private.setQueueAutomaticNavigations(false)
        assertEquals(before, prefs.all)
        assertTrue(regular.store.snapshot.global.adBlockEnabledByDefault)
    }
    @Test fun malformedStorageIsReadOnlyWithoutOverwritingData_andTemporaryCleanupStillWorks() {
        prefs.edit().putString(PreferencesContentPolicyPersistence.KEY, "{broken").commit()
        val profile = PrivacyProfile(prefs, false)
        assertFalse(profile.canEdit)
        try { profile.setAdBlockDefault(false); fail("Read-only policy") } catch (_: IllegalStateException) { }
        profile.closeTab("tab")
        profile.clearTemporary()
        assertEquals("{broken", prefs.getString(PreferencesContentPolicyPersistence.KEY, null))
    }
    @Test fun approvedReloadIsOriginAndTabScoped_andConsumedOnce() {
        val profile = PrivacyProfile(prefs, false)
        profile.requestReload(BrowserPageContext("tab", site.origin))
        assertTrue(profile.consumeReloadRequest(BrowserPageContext("tab", "https://publisher.example/watch?token=secret")))
        assertFalse(profile.consumeReloadRequest(BrowserPageContext("tab", site.origin)))
        profile.requestReload(BrowserPageContext("tab", site.origin))
        assertFalse(profile.consumeReloadRequest(BrowserPageContext("other-tab", site.origin)))
        profile.requestReload(BrowserPageContext("tab", site.origin))
        assertFalse(profile.consumeReloadRequest(BrowserPageContext("tab", "https://other.example")))
    }

    @Test fun sourceUpdatesRemainEligibleForEnabledSitesWithGlobalDefaultOff() {
        val profile = PrivacyProfile(prefs, false)
        profile.setAdBlockDefault(false)
        assertFalse(profile.adBlockMayBeUsed)
        profile.setAdBlockMode(site, "tab", SiteMode.ENABLE, false)
        assertTrue(profile.adBlockMayBeUsed)
        profile.resetAdBlock(site)
        assertFalse(profile.adBlockMayBeUsed)
        profile.setAdBlockMode(site, "tab", SiteMode.ENABLE, true)
        assertTrue(profile.adBlockMayBeUsed)
    }

    @Test fun legacyPolicyMigratesOnceAndSurvivesLaterLegacyFileReplacement() {
        val policyPrefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("dedicated-policy", Context.MODE_PRIVATE)
        policyPrefs.edit().clear().commit()
        val legacy = PrivacyProfile(prefs, false)
        legacy.setAdBlockMode(site, "tab", SiteMode.DISABLE, false)
        val migrated = PrivacyProfile(prefs, false, policyPrefs)
        assertEquals(SiteMode.DISABLE, migrated.store.snapshot.sites[site]!!.adBlockMode)
        assertTrue(policyPrefs.contains(PreferencesContentPolicyPersistence.KEY))
        // A separate legacy writer must not be able to erase the authoritative policy document.
        prefs.edit().clear().putBoolean("enable_ad_block", true).commit()
        val restarted = PrivacyProfile(prefs, false, policyPrefs)
        assertEquals(SiteMode.DISABLE, restarted.store.snapshot.sites[site]!!.adBlockMode)
        assertFalse(ContentPolicyResolver.mode(restarted.store.snapshot, site, "tab", BlockingEngine.ADBLOCK).enabled)
    }

    @Test fun freshSavedPolicyUsesDedicatedFileAndPrivateEditsLeaveItUntouched() {
        val policyPrefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("dedicated-policy", Context.MODE_PRIVATE)
        policyPrefs.edit().clear().commit()
        val regular = PrivacyProfile(prefs, false, policyPrefs)
        regular.setAdBlockMode(site, "tab", SiteMode.DISABLE, false)
        assertTrue(policyPrefs.contains(PreferencesContentPolicyPersistence.KEY))
        assertFalse(prefs.contains(PreferencesContentPolicyPersistence.KEY))
        val persisted = policyPrefs.all.toMap()
        val private = PrivacyProfile(prefs, true, policyPrefs)
        private.setAdBlockMode(site, "tab", SiteMode.ENABLE, false)
        assertEquals(persisted, policyPrefs.all)
        assertEquals(SiteMode.DISABLE, PrivacyProfile(prefs, false, policyPrefs).store.snapshot.sites[site]!!.adBlockMode)
    }
}
