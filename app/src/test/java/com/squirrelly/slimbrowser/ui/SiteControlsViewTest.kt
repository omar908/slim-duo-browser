package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.view.ContextThemeWrapper
import android.os.Looper
import android.widget.Button
import android.widget.CheckBox
import android.widget.Spinner
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.ui.bottomscreen.SiteControlsView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SiteControlsViewTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private fun withView(incognito: Boolean = false, test: (SiteControlsView, PrivacyProfile, () -> Int) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val prefs = activity.getSharedPreferences("site-view", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val profile = PrivacyProfile(prefs, incognito)
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        var reloads = 0
        val view = SiteControlsView(ContextThemeWrapper(activity, R.style.Theme_SlimBrowser), owner, profile) { reloads++ }
        activity.setContentView(view)
        controller.visible()
        view.bind(BrowserPageContext("tab", "https://publisher.example/watch"))
        try { test(view, profile) { reloads } }
        finally { view.close(); controller.pause().stop().destroy() }
    }
    private fun confirm() {
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun redditFixRequiresConfirmationAndShowsAlreadyAppliedWithoutDuplicatingRules() = withView { view, profile, reloads ->
        val button = view.findViewById<Button>(R.id.reddit_fix_apply)
        assertEquals(android.view.View.GONE, button.visibility)
        val summary = view.findViewById<android.widget.TextView>(R.id.reddit_fix_summary)
        assertEquals(android.view.View.GONE, summary.visibility)
        val reddit = SiteKey.fromUrl(RedditPageFix.ORIGIN)!!
        view.bind(BrowserPageContext("tab", "${RedditPageFix.ORIGIN}/r/test"))
        assertEquals(android.view.View.VISIBLE, button.visibility)
        assertEquals(android.view.View.VISIBLE, summary.visibility)
        assertEquals(view.context.getString(R.string.reddit_fix_summary), summary.text.toString())
        assertTrue(button.isEnabled)
        button.performClick()
        assertTrue(profile.savedHides.site(reddit).rules.isEmpty())
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        assertEquals(0, reloads())
        button.performClick(); confirm()
        assertEquals(9, profile.savedHides.site(reddit).rules.size)
        assertTrue(profile.savedHides.site(reddit).restoreInteraction)
        assertFalse(button.isEnabled)
        assertEquals(view.context.getString(R.string.reddit_fix_applied), button.text.toString())
        button.performClick()
        assertEquals(9, profile.savedHides.site(reddit).rules.size)
        assertEquals(1, reloads())
        profile.resetElementHides(reddit)
        assertTrue(button.isEnabled)
        button.performClick(); confirm()
        assertEquals(9, profile.savedHides.site(reddit).rules.size)
        assertEquals(2, reloads())
    }

    @Test fun redditFixConfirmationCannotApplyAfterChangingOriginOrTab() = withView { view, profile, reloads ->
        val reddit = BrowserPageContext("tab", RedditPageFix.ORIGIN)
        val button = view.findViewById<Button>(R.id.reddit_fix_apply)
        for (destination in listOf(BrowserPageContext("tab", "https://publisher.example"),
            BrowserPageContext("other-tab", RedditPageFix.ORIGIN))) {
            view.bind(reddit); button.performClick()
            view.bind(destination); confirm()
            assertTrue(profile.savedHides.snapshot().isEmpty())
            assertEquals(0, reloads())
        }
    }

    @Test fun playbackOverrideAppliesOnConfirmationAndCanReturnToGlobal() = withView { view, profile, reloads ->
        val site = SiteKey.fromUrl("https://publisher.example")!!
        val modes = view.findViewById<Spinner>(R.id.privacy_playback_mode)
        val apply = view.findViewById<Button>(R.id.privacy_playback_apply)
        modes.setSelection(SiteMode.DISABLE.ordinal)
        apply.performClick()
        assertTrue(ContentPolicyResolver.allowsPlaybackWithoutGesture(profile.store.snapshot, site))
        confirm()
        assertFalse(ContentPolicyResolver.allowsPlaybackWithoutGesture(profile.store.snapshot, site))
        assertEquals(1, reloads())
        modes.setSelection(SiteMode.INHERIT.ordinal)
        apply.performClick()
        confirm()
        assertTrue(ContentPolicyResolver.allowsPlaybackWithoutGesture(profile.store.snapshot, site))
        assertFalse(profile.store.snapshot.sites.containsKey(site))
        assertEquals(2, reloads())
    }

    @Test fun inspectorEntryRequiresAnExplicitMainPageActionAndDoesNotEditPolicies() = withView { view, profile, reloads ->
        val button = view.findViewById<Button>(R.id.inspector_open_button)
        assertEquals(android.view.View.GONE, button.visibility)
        var calls = 0
        val before = profile.store.snapshot
        view.setInspectorAction { calls++ }
        assertEquals(android.view.View.VISIBLE, button.visibility)
        button.performClick()
        assertEquals(1, calls); assertEquals(0, reloads()); assertEquals(before, profile.store.snapshot)
        view.setInspectorAction(null)
        assertEquals(android.view.View.GONE, button.visibility)
        button.performClick(); assertEquals(1, calls)
    }
    @Test fun savedHidesDisableAndResetRequireConfirmationAndDoNotChangeNoScript() = withView { view, profile, reloads ->
        val site = SiteKey.fromUrl("https://publisher.example")!!
        profile.saveElementHide(site, SavedHideRule.from(listOf("div#overlay"))!!)
        val before = profile.store.snapshot
        view.findViewById<Button>(R.id.inspector_saved_manage).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).findViewById<Button>(R.id.inspector_saved_toggle)!!.performClick()
        assertTrue(profile.savedHides.site(site).enabled)
        confirm()
        assertFalse(profile.savedHides.site(site).enabled); assertEquals(1, reloads())
        view.findViewById<Button>(R.id.inspector_saved_manage).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).findViewById<Button>(R.id.inspector_saved_reset)!!.performClick()
        confirm()
        assertTrue(profile.savedHides.site(site).rules.isEmpty()); assertEquals(2, reloads())
        assertEquals(before, profile.store.snapshot)
    }
    @Test fun savedInteractionRepairRequiresConfirmationAndResetClearsBothActions() = withView { view, profile, reloads ->
        val site = SiteKey.fromUrl("https://publisher.example")!!
        profile.saveElementHide(site, SavedHideRule.from(listOf("div#banner"))!!)
        view.findViewById<Button>(R.id.inspector_saved_manage).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).findViewById<Button>(R.id.inspector_saved_interaction)!!.performClick()
        assertFalse(profile.savedHides.site(site).restoreInteraction)
        confirm()
        assertTrue(profile.savedHides.site(site).restoreInteraction); assertEquals(1, reloads())
        view.findViewById<Button>(R.id.inspector_saved_manage).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).findViewById<Button>(R.id.inspector_saved_reset)!!.performClick()
        confirm()
        assertFalse(profile.savedHides.site(site).restoreInteraction)
        assertTrue(profile.savedHides.site(site).rules.isEmpty()); assertEquals(2, reloads())
    }

    @Test fun experimentalResetRequiresConfirmationAndLeavesExistingPoliciesUnchanged() = withView { view, profile, reloads ->
        val site = SiteKey.fromUrl("https://publisher.example")!!
        profile.setMainCsp(site, MainCspLevel.CUSTOM, setOf(ResourceHost.from("cdn.example.org")!!))
        val before = profile.store.snapshot
        view.findViewById<Button>(R.id.main_csp_reset).performClick()
        assertEquals(MainCspLevel.CUSTOM, profile.mainCsp.level(site))
        confirm()
        assertEquals(MainCspLevel.OFF, profile.mainCsp.level(site))
        assertTrue(profile.mainCsp.scriptHosts(site).isEmpty())
        assertEquals(before, profile.store.snapshot)
        assertEquals(1, reloads())
    }

    @Test fun savedOverrideRequiresConfirmationThenReloads_andDoesNotChangeNoScript() = withView { view, profile, reloads ->
        view.findViewById<Spinner>(R.id.privacy_adblock_mode).setSelection(SiteMode.DISABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_apply).performClick()
        assertTrue(profile.store.snapshot.sites.isEmpty())
        confirm()
        val site = SiteKey.fromUrl("https://publisher.example")!!
        assertEquals(SiteMode.DISABLE, profile.store.snapshot.sites[site]!!.adBlockMode)
        assertEquals(SiteMode.INHERIT, profile.store.snapshot.sites[site]!!.noScriptMode)
        assertEquals(1, reloads())
    }
    @Test fun temporaryChoiceIsScopedAndTabCloseRemovesIt() = withView { view, profile, _ ->
        view.findViewById<CheckBox>(R.id.privacy_temporary).isChecked = true
        view.findViewById<Spinner>(R.id.privacy_adblock_mode).setSelection(SiteMode.DISABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_apply).performClick()
        confirm()
        assertTrue(profile.store.snapshot.sites.isEmpty())
        assertEquals(1, profile.store.snapshot.temporary.size)
        profile.closeTab("tab")
        assertTrue(profile.store.snapshot.temporary.isEmpty())
    }
    @Test fun pageChangeOrCloseInvalidatesAPendingConfirmation() = withView { view, profile, reloads ->
        view.findViewById<Spinner>(R.id.privacy_adblock_mode).setSelection(SiteMode.DISABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_apply).performClick()
        view.bind(BrowserPageContext("tab", "https://other.example"))
        confirm()
        assertTrue(profile.store.snapshot.sites.isEmpty())
        assertEquals(0, reloads())
        assertTrue(profile.state.hasObservers())
        view.close()
        assertFalse(profile.state.hasObservers())
    }
    @Test fun unknownPageDisablesEditing_andResetOnlyTouchesAdBlock() = withView { view, profile, _ ->
        val site = SiteKey.fromUrl("https://publisher.example")!!
        profile.store.setSite(site, SiteContentPolicy(adBlockMode = SiteMode.DISABLE, noScriptMode = SiteMode.ENABLE))
        view.findViewById<Button>(R.id.privacy_reset).performClick()
        confirm()
        assertEquals(SiteMode.INHERIT, profile.store.snapshot.sites[site]!!.adBlockMode)
        assertEquals(SiteMode.ENABLE, profile.store.snapshot.sites[site]!!.noScriptMode)
        view.bind(BrowserPageContext(null, "about:blank"))
        assertFalse(view.findViewById<Button>(R.id.privacy_apply).isEnabled)
    }

    @Test fun privateModeNeverLabelsAnEphemeralChoiceAsASavedSitePolicy() = withView(incognito = true) { view, profile, _ ->
        view.findViewById<Spinner>(R.id.privacy_adblock_mode).setSelection(SiteMode.DISABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_apply).performClick()
        confirm()
        val text = view.findViewById<android.widget.TextView>(R.id.privacy_effective_status).text.toString()
        assertTrue(text.contains(view.context.getString(R.string.privacy_source_private_site)))
        assertFalse(text.contains(view.context.getString(R.string.privacy_source_site)))
        assertFalse(profile.store.snapshot.global.noScriptEnabledByDefault)
    }

    @Test fun sameOriginPathChangeDoesNotDiscardAConfirmedSiteChoice() = withView { view, profile, reloads ->
        view.findViewById<Spinner>(R.id.privacy_adblock_mode).setSelection(SiteMode.DISABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_apply).performClick()
        view.bind(BrowserPageContext("tab", "https://publisher.example/another-video?position=1"))
        confirm()
        assertEquals(SiteMode.DISABLE, profile.store.snapshot.sites[SiteKey.fromUrl("https://publisher.example")!!]!!.adBlockMode)
        assertEquals(1, reloads())
    }

    @Test fun noScriptSavedAndTemporaryChoicesAreIndependentOfAdBlock() = withView { view, profile, reloads ->
        val site = SiteKey.fromUrl("https://publisher.example")!!
        profile.setAdBlockMode(site, "tab", SiteMode.DISABLE, false)
        view.findViewById<Spinner>(R.id.privacy_noscript_mode).setSelection(SiteMode.ENABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_noscript_apply).performClick()
        assertFalse(ContentPolicyResolver.mode(profile.store.snapshot, site, "tab", BlockingEngine.NOSCRIPT).enabled)
        confirm()
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(profile.store.snapshot, BrowserPageContext("tab", site.origin)))
        assertEquals(SiteMode.DISABLE, profile.store.snapshot.sites[site]!!.adBlockMode)
        view.findViewById<CheckBox>(R.id.privacy_noscript_temporary).isChecked = true
        view.findViewById<Spinner>(R.id.privacy_noscript_mode).setSelection(SiteMode.DISABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_noscript_apply).performClick()
        confirm()
        assertTrue(BrowserNoScriptPolicy.javaScriptEnabled(profile.store.snapshot, BrowserPageContext("tab", site.origin)))
        view.findViewById<Button>(R.id.privacy_noscript_reset).performClick()
        confirm()
        assertEquals(SiteMode.DISABLE, profile.store.snapshot.sites[site]!!.adBlockMode)
        assertTrue(profile.store.snapshot.temporary.isEmpty())
        assertEquals(SiteMode.INHERIT, profile.store.snapshot.sites[site]!!.noScriptMode)
        assertEquals(3, reloads())
    }

    @Test fun staleNoScriptConfirmationCannotChangeAnotherPage() = withView { view, profile, reloads ->
        view.findViewById<Spinner>(R.id.privacy_noscript_mode).setSelection(SiteMode.ENABLE.ordinal)
        view.findViewById<Button>(R.id.privacy_noscript_apply).performClick()
        view.bind(BrowserPageContext("other-tab", "https://other.example"))
        confirm()
        assertTrue(profile.store.snapshot.sites.isEmpty())
        assertEquals(0, reloads())
    }

    @Test fun contentEditorAppliesTemporaryCategoryOnlyAfterConfirmation() = withView { view, profile, reloads ->
        val site = SiteKey.fromUrl("https://publisher.example")!!
        profile.setNoScriptDefault(true)
        view.findViewById<Button>(R.id.privacy_content_edit).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).listView.performItemClick(null, ControlledContent.MEDIA.ordinal, ControlledContent.MEDIA.ordinal.toLong())
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.findViewById<CheckBox>(R.id.privacy_permission_temporary)!!.isChecked = true
        dialog.findViewById<Spinner>(R.id.privacy_permission_choice)!!.setSelection(2)
        assertTrue(profile.store.snapshot.temporary.isEmpty())
        confirm()
        assertEquals(ContentPermission.BLOCK, profile.store.snapshot.temporary[TemporaryPolicyKey("tab", site)]!!.contentOverrides[ControlledContent.MEDIA])
        assertEquals(1, reloads())
        assertTrue(profile.store.snapshot.sites.isEmpty())
    }

    @Test fun observedHostEditorRejectsAnOldNavigationAndReleasesObservers() = withView { view, profile, reloads ->
        profile.setNoScriptDefault(true)
        val page = BrowserPageContext("tab", "https://publisher.example/watch", 1)
        profile.beginObservation(page)
        val classification = FilterRequestClassifier.describe("https://cdn.example/a.js", false, emptyMap())
        profile.recordObservation(page, "https://cdn.example/a.js", classification,
            BrowserAdBlockDecision(false, AdBlockRequestReason.NO_MATCH),
            ContentPolicyDecision(ContentPermission.BLOCK, PolicySource.GLOBAL, ContentDecisionReason.CONTENT_PERMISSION), null)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        val rows = view.findViewById<android.widget.LinearLayout>(R.id.privacy_observed_rows)
        assertEquals(1, rows.childCount)
        rows.getChildAt(0).performClick()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.findViewById<Spinner>(R.id.privacy_permission_choice)!!.setSelection(1)
        profile.beginObservation(page.copy(navigationId = 2))
        confirm()
        assertTrue(profile.store.snapshot.sites.isEmpty())
        assertEquals(0, reloads())
        assertTrue(profile.observations.hasObservers())
        view.close()
        assertFalse(profile.observations.hasObservers())
    }
}
