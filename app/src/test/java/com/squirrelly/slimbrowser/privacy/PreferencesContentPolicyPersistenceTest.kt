package com.squirrelly.slimbrowser.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.content.SharedPreferences
import org.mockito.Mockito.*
import org.mockito.ArgumentMatchers.anyString

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PreferencesContentPolicyPersistenceTest {
    private val prefs get() = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("policy-test", Context.MODE_PRIVATE)
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    private val host = ResourceHost.from("cdn.example")!!

    @Before fun clear() { prefs.edit().clear().commit() }

    @Test fun migrationPreservesLegacyAdBlockChoiceAndLeavesNoScriptOff() {
        for (enabled in listOf(false, true)) {
            prefs.edit().clear().putBoolean("enable_ad_block", enabled).commit()
            val persistence = PreferencesContentPolicyPersistence(prefs)
            val state = persistence.load()
            assertEquals(enabled, state.global.adBlockEnabledByDefault)
            assertFalse(state.global.noScriptEnabledByDefault)
            assertEquals(PolicyLoadStatus.LEGACY_DEFAULTS, persistence.loadStatus)
            assertFalse("Reading must not rewrite settings", prefs.contains(PreferencesContentPolicyPersistence.KEY))
        }
    }

    @Test fun savedPolicyRoundTripsWithoutSerializingTemporaryChoicesOrCredentials() {
        val persistence = PreferencesContentPolicyPersistence(prefs)
        val store = ContentPolicyStore(persistence)
        val privateUrlSite = SiteKey.fromUrl("https://user:secret@publisher.example/watch?token=secret")!!
        store.setGlobal(GlobalContentPolicy(false, true, mapOf(ControlledContent.MEDIA to ContentPermission.BLOCK)))
        val policy = SiteContentPolicy(SiteMode.ENABLE, SiteMode.DISABLE,
            mapOf(ControlledContent.FRAME to ContentPermission.BLOCK),
            mapOf(ResourcePermissionKey(host, ControlledContent.SCRIPT) to ContentPermission.ALLOW), setOf(host))
        store.setSite(privateUrlSite, policy)
        store.setTemporaryMode("tab", site, BlockingEngine.ADBLOCK, SiteMode.DISABLE)
        val restored = ContentPolicyStore(PreferencesContentPolicyPersistence(prefs)).snapshot
        assertEquals(store.snapshot.global, restored.global)
        assertEquals(policy, restored.sites[site])
        assertTrue(restored.temporary.isEmpty())
        val json = prefs.getString(PreferencesContentPolicyPersistence.KEY, "")!!
        assertFalse(json.contains("secret"))
        assertFalse(json.contains("tab"))
        assertFalse(json.contains("temporary"))
    }

    @Test fun malformedJsonAndInvalidEnumAreReportedWithoutOverwritingTheOriginal() {
        val persistence = PreferencesContentPolicyPersistence(prefs)
        persistence.save(ContentPolicySnapshot())
        val valid = prefs.getString(PreferencesContentPolicyPersistence.KEY, "")!!
        for (raw in listOf("{broken", "{}", valid.replace("\"sites\":[]", "\"sites\":[{}]"),
            valid.replace("\"content\":{}", "\"content\":{\"SCRIPT\":\"INVALID\"}"),
            valid.replace("\"adBlockEnabledByDefault\":true", "\"adBlockEnabledByDefault\":\"true\""))) {
            prefs.edit().putString(PreferencesContentPolicyPersistence.KEY, raw).commit()
            val storage = PreferencesContentPolicyPersistence(prefs)
            val result = storage.load()
            assertEquals(PolicyLoadStatus.CORRUPT, storage.loadStatus)
            assertFalse(result.global.noScriptEnabledByDefault)
            assertEquals(raw, prefs.getString(PreferencesContentPolicyPersistence.KEY, null))
        }
    }

    @Test fun playbackDefaultsAndOriginOverridesSurviveReloadAndOlderPoliciesStillLoad() {
        val persistence = PreferencesContentPolicyPersistence(prefs)
        val store = ContentPolicyStore(persistence)
        assertTrue(ContentPolicyResolver.allowsPlaybackWithoutGesture(store.snapshot, site))
        store.setGlobal(store.snapshot.global.copy(allowPlaybackWithoutGesture = false))
        store.setPlaybackWithoutGestureMode(site, SiteMode.ENABLE)
        val restored = PreferencesContentPolicyPersistence(prefs).load()
        assertTrue(ContentPolicyResolver.allowsPlaybackWithoutGesture(restored, site))
        assertFalse(ContentPolicyResolver.allowsPlaybackWithoutGesture(restored, SiteKey.fromUrl("http://publisher.example")))

        val json = prefs.getString(PreferencesContentPolicyPersistence.KEY, "")!!
            .replace("\"allowPlaybackWithoutGesture\":false,", "")
            .replace("\"playbackWithoutGestureMode\":\"ENABLE\",", "")
        prefs.edit().putString(PreferencesContentPolicyPersistence.KEY, json).commit()
        val legacy = persistence.load()
        assertEquals(PolicyLoadStatus.LOADED, persistence.loadStatus)
        assertTrue(legacy.global.allowPlaybackWithoutGesture)
        assertEquals(SiteMode.INHERIT, legacy.sites.getValue(site).playbackWithoutGestureMode)
    }

    @Test fun futureSchemaIsPreservedAndCannotBeOverwrittenByOlderCode() {
        val raw = "{\"version\":2,\"future\":\"data\"}"
        prefs.edit().putString(PreferencesContentPolicyPersistence.KEY, raw).commit()
        val storage = PreferencesContentPolicyPersistence(prefs)
        val store = ContentPolicyStore(storage)
        assertEquals(PolicyLoadStatus.UNSUPPORTED_VERSION, storage.loadStatus)
        try { store.setGlobal(GlobalContentPolicy(false, true)); fail("Expected newer schema protection") }
        catch (_: IllegalStateException) { }
        assertEquals(raw, prefs.getString(PreferencesContentPolicyPersistence.KEY, null))
    }

    @Test fun incognitoDoesNotPersistEvenGlobalOrSiteEdits() {
        val persistence = PreferencesContentPolicyPersistence(prefs)
        persistence.save(ContentPolicySnapshot())
        val before = prefs.getString(PreferencesContentPolicyPersistence.KEY, null)
        val private = ContentPolicyStore(PreferencesContentPolicyPersistence(prefs), incognito = true)
        private.setGlobal(GlobalContentPolicy(false, true))
        private.setSiteMode(site, BlockingEngine.ADBLOCK, SiteMode.DISABLE)
        assertEquals(before, prefs.getString(PreferencesContentPolicyPersistence.KEY, null))
    }

    @Test fun failedDurableCommitDoesNotPublishASavedPolicy() {
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putString(anyString(), anyString())).thenReturn(editor)
        `when`(editor.commit()).thenReturn(false)
        val store = ContentPolicyStore(PreferencesContentPolicyPersistence(prefs))
        val before = store.snapshot
        try { store.setSiteMode(site, BlockingEngine.ADBLOCK, SiteMode.DISABLE); fail("Must report an unconfirmed disk write") }
        catch (_: IllegalStateException) { }
        assertSame(before, store.snapshot)
        verify(editor).commit()
    }
}
