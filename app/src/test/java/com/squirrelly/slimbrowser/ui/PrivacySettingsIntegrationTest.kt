package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PrivacySettingsIntegrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = context.getSharedPreferences("slimbrowser_prefs", Context.MODE_PRIVATE)
    @Before @After fun resetProfiles() {
        for (name in listOf("regular", "privateProfile")) BrowserPrivacy::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.set(null, null)
        prefs.edit().clear().commit()
        context.getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun globalControlPersistsWhileSourcesAndNavigationRemainIndependent() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            val activity = controller.get()
            val adBlock = activity.findViewById<SwitchMaterial>(R.id.switchEnableAdBlock)
            val navigation = activity.findViewById<SwitchMaterial>(R.id.switchQueueNavigation)
            assertTrue(adBlock.isChecked)
            assertTrue(navigation.isChecked)
            adBlock.isChecked = false
            assertFalse(BrowserPrivacy.profile(activity, false).store.snapshot.global.adBlockEnabledByDefault)
            assertTrue(navigation.isChecked)
            assertTrue(prefs.getBoolean(PrivacyProfile.NAVIGATION_KEY, false))
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.btnManageSources).visibility)
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.btnUpdateBlocklist).visibility)
            assertFalse(activity.findViewById<View>(R.id.btnCurrentSitePolicy).isEnabled)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun currentSiteOriginEnablesTheReusableSettingsSheet() {
        val intent = Intent(context, SettingsActivity::class.java)
            .putExtra(PrivacyProfile.SITE_EXTRA, "https://publisher.example")
            .putExtra(PrivacyProfile.TAB_EXTRA, "tab")
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup()
        try {
            val button = controller.get().findViewById<View>(R.id.btnCurrentSitePolicy)
            assertTrue(button.isEnabled)
            button.performClick()
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertNotNull(dialog.findViewById<View>(R.id.privacy_adblock_mode))
            val content = SettingsActivity::class.java.getDeclaredField("content").apply { isAccessible = true }
                .get(controller.get()) as SettingsContent
            val original = com.google.android.material.bottomsheet.BottomSheetDialog(content)
            for (attr in listOf(android.R.attr.windowIsFloating, android.R.attr.colorBackground,
                com.google.android.material.R.attr.colorSurface)) {
                val expected = android.util.TypedValue(); val actual = android.util.TypedValue()
                original.context.theme.resolveAttribute(attr, expected, true)
                dialog.context.theme.resolveAttribute(attr, actual, true)
                assertEquals("Site controls must keep its original sheet theme", expected.data, actual.data)
                assertEquals(expected.resourceId, actual.resourceId)
            }
            original.dismiss()
            dialog.dismiss()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun settingsShowsActualRequestCountersWithoutChangingPolicy() {
        val profile = BrowserPrivacy.profile(context, false)
        profile.adBlockDiagnostics.record(AdBlockRequestReason.FILTER_RULE)
        profile.adBlockDiagnostics.record(AdBlockRequestReason.NO_MATCH)
        profile.adBlockDiagnostics.record(AdBlockRequestReason.FIRST_PARTY)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            val text = controller.get().findViewById<android.widget.TextView>(R.id.tvRequestDiagnostics).text.toString()
            assertTrue(text.contains("Observed: 3 · Blocked: 1"))
            assertTrue(text.contains("Rules evaluated: 2 · No match: 1"))
            assertTrue(text.contains("First-party bypass: 1"))
            assertTrue(profile.store.snapshot.global.adBlockEnabledByDefault)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun traceControlsStartAndClearCaptureWithoutChangingAdBlock() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            val activity = controller.get()
            val profile = BrowserPrivacy.profile(activity, false)
            activity.findViewById<android.widget.Button>(R.id.btnRequestTrace).performClick()
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog)
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(profile.requestTrace.isRecording())
            activity.findViewById<android.widget.Button>(R.id.btnRequestTrace).performClick()
            (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog)
                .getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertFalse(profile.requestTrace.isRecording())
            assertTrue(profile.requestTrace.snapshot().entries.isEmpty())
            assertTrue(profile.store.snapshot.global.adBlockEnabledByDefault)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun endingPrivateSessionClearsItsTraceAndLeavesRegularCaptureAlone() {
        val regular = BrowserPrivacy.profile(context, false)
        val private = BrowserPrivacy.profile(context, true)
        regular.requestTrace.start(); private.requestTrace.start()
        private.requestTrace.record(TraceAction.RESOURCE, "https://page.example", "https://cdn.example/a.js",
            FilterResourceType.SCRIPT, AdBlockRequestReason.NO_MATCH, AdBlockRuleDecision(false))
        BrowserPrivacy.endPrivateSession()
        assertFalse(private.requestTrace.isRecording())
        assertTrue(private.requestTrace.snapshot().entries.isEmpty())
        assertFalse(BrowserPrivacy.profile(context, true).requestTrace.isRecording())
        assertTrue(regular.requestTrace.isRecording())
    }

    @Test fun privateSettingsDoNotPersistAdBlockOrNavigationEdits() {
        prefs.edit().putBoolean("enable_ad_block", true).commit()
        val before = prefs.all.toMap()
        val controller = Robolectric.buildActivity(IncognitoSettingsActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.findViewById<SwitchMaterial>(R.id.switchEnableAdBlock).isChecked = false
            activity.findViewById<SwitchMaterial>(R.id.switchQueueNavigation).isChecked = false
            assertFalse(BrowserPrivacy.profile(activity, true).store.snapshot.global.adBlockEnabledByDefault)
            assertEquals(before, prefs.all)
        } finally { controller.pause().stop().destroy() }
    }
}
