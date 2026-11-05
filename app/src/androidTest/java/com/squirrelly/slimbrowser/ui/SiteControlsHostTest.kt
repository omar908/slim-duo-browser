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
                assertTrue(host.selectModule("site-controls"))
                assertNotNull(sheet.findViewById<View>(R.id.privacy_adblock_mode))
                assertTrue(host.selectModule("links"))
                sheet.dismiss()
            }
            instrumentation.waitForIdleSync()
            main { assertFalse("Dismissed host must reject new mounts", host.selectModule("site-controls")) }
        }
    }

    private fun findHost(view: View): com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost? {
        if (view is com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost) return view
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) {
            findHost(view.getChildAt(i))?.let { return it }
        }
        return null
    }
}
