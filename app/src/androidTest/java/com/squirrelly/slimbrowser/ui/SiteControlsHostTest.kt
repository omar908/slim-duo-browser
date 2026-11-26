package com.squirrelly.slimbrowser.ui

import android.app.Presentation
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.view.Surface
import android.view.View
import android.widget.Button
import android.widget.Spinner
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.ui.bottomscreen.SiteControlsView
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Actual WindowManager coverage: an Activity-only test misses Presentation token failures. */
@RunWith(AndroidJUnit4::class)
class SiteControlsHostTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java)
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    @Test fun customScriptHostDraftRequiresConfirmationAndResetClearsSelection() {
        var supported = false
        main { supported = DocumentStartCsp.available() }
        org.junit.Assume.assumeTrue(supported)
        lateinit var controls: SiteControlsView
        lateinit var profile: PrivacyProfile
        lateinit var host: AlertDialog
        val site = SiteKey.fromUrl("https://custom-host-test.example")!!
        val cdn = ResourceHost.from("cdn.example.org")!!
        val field = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
        fun editor() = field.get(controls) as AlertDialog
        var reloads = 0
        main {
            profile = PrivacyProfile(rule.activity.getSharedPreferences("custom_script_ui_test", Context.MODE_PRIVATE), true)
            controls = SiteControlsView(rule.activity, rule.activity, profile) { reloads++ }
            controls.bind(BrowserPageContext("custom-tab", site.origin))
            host = AlertDialog.Builder(rule.activity).setView(controls).create()
            host.show()
        }
        try {
            instrumentation.waitForIdleSync()
            fun choose() {
                main {
                    controls.findViewById<View>(R.id.main_csp_hosts).performClick()
                    editor().findViewById<android.widget.CheckBox>(R.id.main_csp_inline)!!.isChecked = false
                    editor().findViewById<android.widget.CheckBox>(R.id.main_csp_own_origin)!!.isChecked = false
                    editor().findViewById<android.widget.EditText>(R.id.main_csp_host_input)!!.setText(cdn.value)
                    editor().findViewById<View>(R.id.main_csp_host_add)!!.performClick()
                    editor().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                }
                instrumentation.waitForIdleSync() // AlertDialog dispatches button actions asynchronously.
            }
            fun decide(button: Int) {
                main { editor().getButton(button).performClick() }
                instrumentation.waitForIdleSync()
            }
            choose()
            main {
                assertEquals(MainCspLevel.OFF, profile.mainCsp.level(site))
            }
            decide(AlertDialog.BUTTON_NEGATIVE)
            main {
                assertTrue(profile.mainCsp.scriptHosts(site).isEmpty())
                assertEquals(CustomScriptPermissions(), profile.mainCsp.permissions(site))
                assertEquals(0, reloads)
            }
            choose()
            decide(AlertDialog.BUTTON_POSITIVE)
            main {
                assertEquals(MainCspLevel.CUSTOM, profile.mainCsp.level(site))
                assertEquals(setOf(cdn), profile.mainCsp.scriptHosts(site))
                assertEquals(CustomScriptPermissions(false, false), profile.mainCsp.permissions(site))
                assertEquals(1, reloads)
                controls.findViewById<View>(R.id.main_csp_hosts).performClick()
                editor().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main {
                controls.bind(BrowserPageContext("different-tab", "https://different.example"))
            }
            decide(AlertDialog.BUTTON_POSITIVE)
            main {
                assertEquals(1, reloads)
                assertEquals(MainCspLevel.OFF, profile.mainCsp.level(SiteKey.fromUrl("https://different.example")))
                controls.bind(BrowserPageContext("custom-tab", site.origin))
                controls.findViewById<View>(R.id.main_csp_reset).performClick()
            }
            decide(AlertDialog.BUTTON_POSITIVE)
            main {
                assertEquals(MainCspLevel.OFF, profile.mainCsp.level(site))
                assertTrue(profile.mainCsp.scriptHosts(site).isEmpty())
                assertEquals(CustomScriptPermissions(), profile.mainCsp.permissions(site))
                assertEquals(2, reloads)
            }
        } finally { main { controls.close(); host.dismiss(); profile.clearObservations() } }
    }

    @Test fun presentation_canConfirmAndSaveSitePolicy() {
        lateinit var controls: SiteControlsView
        lateinit var profile: PrivacyProfile
        lateinit var cleanup: () -> Unit
        lateinit var showPresentation: () -> Unit
        val site = SiteKey.fromUrl("https://host-test.example")!!
        var reloads = 0
        main {
            val activity = rule.activity
            val manager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val texture = SurfaceTexture(0).apply { setDefaultBufferSize(800, 600) }
            val surface = Surface(texture)
            val display = manager.createVirtualDisplay("Site controls regression", 800, 600, 160,
                surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            val presentation = Presentation(activity, display.display, R.style.Theme_SlimBrowser)
            val prefs = activity.getSharedPreferences("site_controls_host_test", Context.MODE_PRIVATE)
            // An ephemeral profile avoids changing the user's saved site policies.
            profile = PrivacyProfile(prefs, true)
            controls = SiteControlsView(presentation.context, activity, profile) { reloads++ }
            showPresentation = { presentation.setContentView(controls); presentation.show() }
            cleanup = {
                controls.close()
                presentation.dismiss()
                profile.clearObservations()
                display.release()
                surface.release()
                texture.release()
            }
        }
        try {
            main {
                controls.bind(BrowserPageContext("test-tab", site.origin))
            }
            main { showPresentation() }
            instrumentation.waitForIdleSync()
            main {
                controls.findViewById<Spinner>(R.id.privacy_adblock_mode).setSelection(2)
                controls.findViewById<View>(R.id.privacy_apply).performClick()
                val field = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
                val dialog = field.get(controls) as AlertDialog
                assertTrue(dialog.isShowing)
                assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG, dialog.window!!.attributes.type)
                assertEquals(controls.windowToken, dialog.window!!.attributes.token)
                assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main {
                val field = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
                assertEquals(1, reloads)
                assertEquals(SiteMode.DISABLE, profile.store.snapshot.sites[site]?.adBlockMode)
                controls.findViewById<Button>(R.id.privacy_reset).performClick()
                (field.get(controls) as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
                assertEquals("Cancelling must not reload", 1, reloads)
                profile.setNoScriptMode(site, "test-tab", SiteMode.ENABLE, false)
                controls.findViewById<View>(R.id.privacy_content_edit).performClick()
                val picker = field.get(controls) as AlertDialog
                picker.listView.performItemClick(picker.listView.getChildAt(0), 0, 0)
                val editor = field.get(controls) as AlertDialog
                assertTrue("Nested content editor must attach to the same display", editor.isShowing)
                controls.close()
                assertFalse("Unmounting must dismiss active editors", editor.isShowing)
            }
        } finally {
            main { cleanup() }
        }
    }

    @Test fun singleScreen_sheetExposesSiteControlsAndCanReopen() {
        val activity = rule.activity
        val open = MainActivity::class.java.getDeclaredMethod("showModuleSheet").apply { isAccessible = true }
        val sheetField = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
        repeat(2) {
            lateinit var host: com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost
            main {
                open.invoke(activity)
                val sheet = sheetField.get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
                host = findHost(sheet.window!!.decorView)!!
                assertTrue(host.selectModule("settings"))
                sheet.findViewById<View>(R.id.settings_site_tab)!!.performClick()
                assertNotNull(sheet.findViewById<View>(R.id.privacy_adblock_mode))
                assertTrue(host.selectModule("links"))
                sheet.dismiss()
            }
            instrumentation.waitForIdleSync()
            main { assertFalse("Dismissed host must reject new mounts", host.selectModule("settings")) }
        }
    }

    @Test fun settingsDialogsWorkOnPresentationAndCloseWithContent() {
        lateinit var content: SettingsContent
        lateinit var presentation: Presentation
        lateinit var cleanup: () -> Unit
        lateinit var currentSiteDialog: android.app.Dialog
        val site = SiteKey.fromUrl("https://settings-host.example")!!
        main {
            val activity = rule.activity
            val texture = SurfaceTexture(0).apply { setDefaultBufferSize(800, 900) }
            val surface = Surface(texture)
            val manager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = manager.createVirtualDisplay("Settings regression", 800, 900, 160,
                surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            presentation = Presentation(activity, display.display, R.style.Theme_SlimBrowser)
            val profile = PrivacyProfile(activity.getSharedPreferences("settings_module_test", Context.MODE_PRIVATE), true)
            content = SettingsContent(presentation.context, activity, profile,
                androidx.lifecycle.MutableLiveData(BrowserPageContext("test-tab", site.origin)), {})
            presentation.setContentView(content.view)
            cleanup = {
                content.close(); presentation.dismiss(); profile.clearObservations()
                display.release(); surface.release(); texture.release()
            }
        }
        try {
            main { presentation.show() }
            instrumentation.waitForIdleSync()
            main {
                assertFalse(content.view.findViewById<View>(R.id.btnClearBlocklist).isEnabled)
                content.view.findViewById<View>(R.id.btnChangeDns).performClick()
                val dialogsField = SettingsContent::class.java.getDeclaredField("dialogs").apply { isAccessible = true }
                @Suppress("UNCHECKED_CAST")
                val dialogs = dialogsField.get(content) as Set<android.app.Dialog>
                val dns = dialogs.last()
                assertTrue(dns.isShowing)
                assertEquals(content.view.windowToken, dns.window!!.attributes.token)
                assertNotNull(dns.findViewById<View>(R.id.rvDnsProviders))
                dns.dismiss()
                content.view.findViewById<View>(R.id.btnCurrentSitePolicy).performClick()
                currentSiteDialog = dialogs.last()
                assertTrue(currentSiteDialog.isShowing)
                assertNotNull(currentSiteDialog.findViewById<View>(R.id.privacy_adblock_mode))
            }
            instrumentation.waitForIdleSync()
            main {
                currentSiteDialog.findViewById<View>(R.id.privacy_apply).performClick()
                var ancestor = currentSiteDialog.findViewById<View>(R.id.privacy_apply)
                while (ancestor !is SiteControlsView) ancestor = ancestor.parent as View
                val controls = ancestor
                val confirmationField = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
                val confirmation = confirmationField.get(controls) as AlertDialog
                assertTrue("Nested current-site confirmation must open", confirmation.isShowing)
                content.close()
            }
            instrumentation.waitForIdleSync()
            main {
                val dialogsField = SettingsContent::class.java.getDeclaredField("dialogs").apply { isAccessible = true }
                assertTrue((dialogsField.get(content) as Set<*>).isEmpty())
            }
        } finally { main { cleanup() } }
    }

    private fun findHost(view: View): com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost? {
        if (view is com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost) return view
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) {
            findHost(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    @Test fun historyAndTabsOpenInTheSharedSheet() {
        val activity = rule.activity
        val sheetField = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
        lateinit var historySheet: com.google.android.material.bottomsheet.BottomSheetDialog
        main {
            activity.findViewById<View>(R.id.btnPanelHistory).performClick()
            historySheet = sheetField.get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
        }
        instrumentation.waitForIdleSync()
        main {
            assertTrue(historySheet.isShowing)
            assertTrue(historySheet.behavior.isDraggable)
            val history = historySheet.window!!.decorView.findViewWithTag<androidx.compose.ui.platform.ComposeView>("history")
            assertTrue(history.hasComposition)
            historySheet.dismiss()
        }
        instrumentation.waitForIdleSync()
        main {
            activity.findViewById<View>(R.id.btnTabs).performClick()
            val tabsSheet = sheetField.get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            assertTrue(tabsSheet.isShowing)
            assertTrue(tabsSheet.behavior.isDraggable)
            assertNotNull(tabsSheet.window!!.decorView.findViewWithTag<androidx.compose.ui.platform.ComposeView>("tabs"))
            tabsSheet.dismiss()
        }
    }

    @Test fun playbackComposesInTheSharedSheet() {
        val activity = rule.activity
        val sheetField = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
        lateinit var sheet: com.google.android.material.bottomsheet.BottomSheetDialog
        main {
            activity.findViewById<View>(R.id.btnPanelHistory).performClick()
            sheet = sheetField.get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            assertTrue(findHost(sheet.window!!.decorView)!!.selectModule("playback"))
        }
        instrumentation.waitForIdleSync()
        main {
            val playback = sheet.window!!.decorView
                .findViewWithTag<androidx.compose.ui.platform.ComposeView>("playback")
            assertTrue(playback.hasComposition)
            sheet.dismiss()
        }
    }

    @Test fun settingsContentScrollsBackWithoutDraggingSheetAndLinksReopens() {
        val activity = rule.activity
        lateinit var sheet: com.google.android.material.bottomsheet.BottomSheetDialog
        main {
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
                .get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            // Expand categories to exercise a long list with actual touch scrolling.
            listOf(R.id.settings_browsing_header, R.id.settings_adblock_header, R.id.settings_scripts_header,
                R.id.settings_sites_header, R.id.settings_appearance_header, R.id.settings_dns_header,
                R.id.settings_storage_header, R.id.settings_diagnostics_header).forEach {
                sheet.findViewById<View>(it)!!.performClick()
            }
        }
        instrumentation.waitForIdleSync()
        val content = androidx.test.espresso.Espresso.onView(
            androidx.test.espresso.matcher.ViewMatchers.withId(R.id.settings_global_content))
        content.perform(androidx.test.espresso.action.ViewActions.swipeUp(), androidx.test.espresso.action.ViewActions.swipeUp())
        var before = 0
        main {
            before = sheet.findViewById<View>(R.id.settings_global_content)!!.scrollY
            assertTrue("Fixture must scroll down the settings list first", before > 0)
        }
        content.perform(androidx.test.espresso.action.GeneralSwipeAction(
            androidx.test.espresso.action.Swipe.SLOW,
            androidx.test.espresso.action.GeneralLocation.TOP_CENTER,
            androidx.test.espresso.action.GeneralLocation.CENTER,
            androidx.test.espresso.action.Press.FINGER))
        main {
            assertTrue(sheet.isShowing)
            assertEquals(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED, sheet.behavior.state)
            assertTrue("A fresh downward finger gesture must scroll toward earlier settings", sheet.findViewById<View>(R.id.settings_global_content)!!.scrollY < before)
            sheet.dismiss()
        }
        instrumentation.waitForIdleSync()
        main { activity.findViewById<View>(R.id.btnPanelLinks).performClick() }
        instrumentation.waitForIdleSync()
        main {
            val reopened = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
                .get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            assertTrue(reopened.isShowing)
            assertNotNull(reopened.window!!.decorView.findViewWithTag<androidx.compose.ui.platform.ComposeView>("links"))
            assertNull(reopened.findViewById<View>(R.id.settings_global_content))
            reopened.dismiss()
        }
    }
}
