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
            dialog.dismiss()
        } finally { controller.pause().stop().destroy() }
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
