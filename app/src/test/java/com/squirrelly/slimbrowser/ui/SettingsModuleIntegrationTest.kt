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
            val original = BottomSheetDialog(activity)
            for (attr in listOf(android.R.attr.windowIsFloating, android.R.attr.colorBackground,
                com.google.android.material.R.attr.colorSurface)) {
                val expected = android.util.TypedValue(); val actual = android.util.TypedValue()
                original.context.theme.resolveAttribute(attr, expected, true)
                sheet.context.theme.resolveAttribute(attr, actual, true)
                assertEquals("Module host must keep original sheet theme", expected.data, actual.data)
                assertEquals(expected.resourceId, actual.resourceId)
            }
            original.dismiss()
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

    @Test @Config(qualifiers = "night")
    fun incognitoExitActionsContrastWithTheDarkDialog() {
        val controller = Robolectric.buildActivity(IncognitoActivity::class.java).setup().visible()
        try {
            MainActivity::class.java.getDeclaredMethod("showExitConfirmation").apply { isAccessible = true }
                .invoke(controller.get())
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            for (action in listOf(android.content.DialogInterface.BUTTON_POSITIVE, android.content.DialogInterface.BUTTON_NEGATIVE)) {
                assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(
                    dialog.getButton(action).currentTextColor, android.graphics.Color.BLACK) >= 4.5)
            }
            dialog.dismiss()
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

    @Test fun modulesEntryResumesLastToolAndSettingsCanSelectBackInPlace() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            sheet(activity).dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            activity.findViewById<View>(R.id.btnPanelLinks).performClick()
            val modules = sheet(activity)
            assertTrue(modules.isShowing)
            assertNotNull(modules.findViewById<View>(R.id.settings_global_content))
            val host = MainActivity::class.java.getDeclaredField("moduleSheetHost").apply { isAccessible = true }
                .get(activity) as com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost
            assertTrue(host.selectModule("links"))
            assertNotNull(modules.window!!.decorView.findViewWithTag<View>("links"))
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            assertSame("Switching tools must reuse the open sheet", modules, sheet(activity))
            assertNotNull(modules.findViewById<View>(R.id.settings_global_content))
            assertNull(modules.window!!.decorView.findViewWithTag<View>("links"))
            modules.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun persistentNoticeSurvivesCancelAndReloadKeepsSettingsOpen() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("preparePageContext", String::class.java, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activity, "https://settings.example/page", true)
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            var sheet = sheet(activity)
            assertEquals(View.GONE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            val toggle = sheet.findViewById<SwitchMaterial>(R.id.switchEnableNoScript)!!
            toggle.isChecked = true
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            sheet.findViewById<View>(R.id.settings_site_tab)!!.performClick()
            assertEquals("Notice must stay outside either scrolling section", View.VISIBLE,
                sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            sheet.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            val prompt = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            prompt.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            sheet = sheet(activity)
            assertEquals("Cancel must not pretend settings were loaded", View.VISIBLE,
                sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            sheet.findViewById<View>(R.id.settings_reload_now)!!.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Explicit reload must keep Settings available", sheet.isShowing)
            assertEquals(View.GONE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            sheet.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun revertingAnEditClearsNoticeAndImageChangesAlsoOfferReload() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("preparePageContext", String::class.java, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activity, "https://settings.example/page", true)
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            val sheet = sheet(activity)
            val toggle = sheet.findViewById<SwitchMaterial>(R.id.switchEnableNoScript)!!
            toggle.isChecked = true
            toggle.isChecked = false
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.GONE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            val images = sheet.findViewById<SwitchMaterial>(R.id.switchBlockImages)!!
            val previous = images.isChecked
            images.isChecked = !previous
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            images.isChecked = previous
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.GONE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            sheet.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun privateBrowserUsesSharedSectionsAndReloadNoticeWithoutPersistingPolicy() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val regular = BrowserPrivacy.profile(context, false)
        val original = regular.store.snapshot
        val persisted = context.getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, 0).all.toMap()
        val controller = Robolectric.buildActivity(IncognitoActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("preparePageContext", String::class.java, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activity, "https://private-settings.example/page", true)
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            val sheet = sheet(activity)
            assertNotNull(sheet.findViewById<View>(R.id.settings_adblock_header))
            assertNotNull(sheet.findViewById<View>(R.id.settings_diagnostics_header))
            assertFalse(sheet.findViewById<View>(R.id.btnClearBlocklist)!!.isEnabled)
            val toggle = sheet.findViewById<SwitchMaterial>(R.id.switchEnableNoScript)!!
            toggle.isChecked = !toggle.isChecked
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.VISIBLE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            assertEquals(original, regular.store.snapshot)
            assertEquals(persisted, context.getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, 0).all)
            sheet.findViewById<View>(R.id.settings_reload_now)!!.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(sheet.isShowing)
            assertEquals(View.GONE, sheet.findViewById<View>(R.id.settings_reload_notice)!!.visibility)
            sheet.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        } finally { controller.pause().stop().destroy() }
    }

    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Test fun centralHistorySettingsAndModuleShortcutUseTheSameSessionAndStore() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        val activity = controller.get()
        try {
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            val sheet = sheet(activity)
            sheet.findViewById<View>(R.id.settings_group_modules)!!.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            descendants(sheet.window!!.decorView).filterIsInstance<android.widget.Button>()
                .first { it.text.toString() == "History settings" }.performClick()
            val session = androidx.lifecycle.ViewModelProvider(activity)[com.squirrelly.slimbrowser.ui.bottomscreen.HistorySessionModel::class.java].session!!
            val before = session.history.options.rememberPosition
            var dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            dialog.listView.performItemClick(null, 2, 2)
            dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            dialog.listView.performItemClick(null, if (before) 0 else 1, 0)
            repeat(200) {
                shadowOf(Looper.getMainLooper()).idle()
                if (session.busy) Thread.sleep(5)
            }
            assertFalse(session.busy)
            assertEquals(!before, session.history.options.rememberPosition)
            val host = descendants(sheet.window!!.decorView).filterIsInstance<com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost>().first()
            assertTrue(host.selectModule("history"))
            assertSame(session, androidx.lifecycle.ViewModelProvider(activity)[com.squirrelly.slimbrowser.ui.bottomscreen.HistorySessionModel::class.java].session)
            com.squirrelly.slimbrowser.ui.bottomscreen.showHistoryOptions(host, session)
            dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            assertEquals("Remember where I left off: "+ if (before) "Off" else "On", dialog.listView.adapter.getItem(2).toString())
            dialog.dismiss()
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun advancedControlsAreReachableAndBackReturnsWithoutEditingPolicy() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val profile = BrowserPrivacy.profile(activity, false)
            val before = profile.store.snapshot
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            val sheet = sheet(activity)
            sheet.findViewById<View>(R.id.settings_group_blocking)!!.performClick()
            assertTrue(sheet.findViewById<View>(R.id.switchQueueNavigation)!!.isShown)
            assertTrue(sheet.findViewById<View>(R.id.switchBlockImages)!!.isShown)
            sheet.findViewById<View>(R.id.settings_adblock_header)!!.performClick()
            assertFalse(sheet.findViewById<View>(R.id.btnClearBlocklist)!!.isShown)
            descendants(sheet.window!!.decorView).filterIsInstance<android.widget.Button>()
                .first { it.isShown && it.text.toString().startsWith("Advanced") }.performClick()
            assertTrue(sheet.findViewById<View>(R.id.btnClearBlocklist)!!.isShown)
            sheet.findViewById<View>(R.id.settings_category_back)!!.performClick()
            assertTrue(sheet.findViewById<View>(R.id.switchQueueNavigation)!!.isShown)
            sheet.findViewById<View>(R.id.settings_category_back)!!.performClick()
            assertTrue(sheet.findViewById<View>(R.id.settings_group_modules)!!.isShown)
            assertEquals(before, profile.store.snapshot)
        } finally { controller.pause().stop().destroy() }
    }
}
