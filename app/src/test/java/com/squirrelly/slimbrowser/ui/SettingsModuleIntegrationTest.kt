package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.switchmaterial.SwitchMaterial
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.BrowserPrivacy
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsModuleIntegrationTest {
    @Before @After fun resetProfiles() {
        for (name in listOf("regular", "privateProfile")) BrowserPrivacy::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.set(null, null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("slimbrowser_prefs", 0).edit().clear().putBoolean("auto_update_blocklist", false).commit()
        context.getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, 0).edit().clear().commit()
    }

    @Test fun settingsEntryUsesSharedSheetAndCurrentSiteWithoutLaunchingAnActivity() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            val sheet = sheet(activity)
            assertTrue(sheet.isShowing)
            assertNull("Settings must not navigate to another Activity", shadowOf(activity).nextStartedActivity)
            assertNotNull(sheet.findViewById<View>(R.id.switchEnableAdBlock))
            sheet.findViewById<View>(R.id.settings_site_tab)!!.performClick()
            assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.settings_site_content)!!.visibility)
            assertEquals(View.GONE, sheet.findViewById<View>(R.id.settings_global_content)!!.visibility)
            sheet.findViewById<View>(R.id.settings_global_tab)!!.performClick()
            assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.settings_global_content)!!.visibility)
            assertEquals(View.GONE, sheet.findViewById<View>(R.id.settings_site_content)!!.visibility)
            sheet.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun editsRemainDeferredUntilReturningToBrowser() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("preparePageContext", String::class.java, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activity, "https://settings.example/page", true)
            val field = MainActivity::class.java.getDeclaredField("appliedPrivacyRevision").apply { isAccessible = true }
            val before = field.getLong(activity)
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            val sheet = sheet(activity)
            val toggle = sheet.findViewById<SwitchMaterial>(R.id.switchEnableNoScript)!!
            toggle.isChecked = !toggle.isChecked
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Editing must not apply/reload the document", before, field.getLong(activity))
            sheet.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(BrowserPrivacy.profile(activity, false).revision, field.getLong(activity))
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertTrue("Return should offer the existing reload confirmation", dialog is androidx.appcompat.app.AlertDialog && dialog.isShowing)
            dialog.dismiss()
        } finally { controller.pause().stop().destroy() }
    }

    private fun sheet(activity: MainActivity): BottomSheetDialog =
        MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }.get(activity) as BottomSheetDialog

    @Test fun linksEntrySelectsLinksAfterClosingSettingsAndSettingsCanSelectBackInPlace() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            sheet(activity).dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            activity.findViewById<View>(R.id.btnPanelLinks).performClick()
            val links = sheet(activity)
            assertTrue(links.isShowing)
            assertNotNull("Links entry must mount Links, not the last Settings module", links.findViewById<View>(R.id.rvLinks))
            assertNull(links.findViewById<View>(R.id.settings_global_content))
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            assertSame("Switching tools must reuse the open sheet", links, sheet(activity))
            assertNotNull(links.findViewById<View>(R.id.settings_global_content))
            assertNull(links.findViewById<View>(R.id.rvLinks))
            links.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally { controller.pause().stop().destroy() }
    }
}
