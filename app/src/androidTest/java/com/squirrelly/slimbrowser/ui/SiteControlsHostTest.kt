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
    @get:Rule val rule = object : ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent() = android.content.Intent(android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("about:blank"))
    }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    @org.junit.Before fun initialNavigationSettles() {
        repeat(300) {
            var ready = false
            main {
                val web = rule.activity.findViewById<android.webkit.WebView>(R.id.webView)
                ready = web.url == "about:blank" && web.progress == 100
            }
            if (ready) return
            Thread.sleep(50)
        }
        fail("Initial blank navigation did not settle")
    }
    @Test fun inlineScriptControlsRespondAtVisibleCentersAfterScrolling() {
        var supported = false; main { supported = DocumentStartCsp.available() }; org.junit.Assume.assumeTrue(supported)
        lateinit var controls: SiteControlsView
        lateinit var host: com.google.android.material.bottomsheet.BottomSheetDialog
        val entries = (1..12).map {
            val code = "window.example$it=true;"
            InlineScriptEntry(InlineScriptHash.of(code), code.length, code, 1)
        }
        val field = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
        fun dialog() = field.get(controls) as AlertDialog
        fun descendants(view: View): List<View> = listOf(view) + if (view is android.view.ViewGroup)
            (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        fun checkbox(hash: String) = descendants(dialog().window!!.decorView).filterIsInstance<android.widget.CheckBox>()
            .single { it.contentDescription == "Allow $hash" }
        fun tap(target: () -> View) {
            instrumentation.uiAutomation.waitForIdle(300, 3_000)
            var x = 0f; var y = 0f
            main {
                val view = target(); val rect = android.graphics.Rect(); val position = IntArray(2)
                assertTrue("Control must be visible: ${(view as? android.widget.TextView)?.text}", view.getGlobalVisibleRect(rect))
                assertEquals("Control must not be vertically clipped", view.height, rect.height())
                assertEquals("Control must not be horizontally clipped", view.width, rect.width())
                view.getLocationOnScreen(position)
                x = position[0] + view.width / 2f; y = position[1] + view.height / 2f
            }
            val now = android.os.SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val event = android.view.MotionEvent.obtain(now, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                instrumentation.sendPointerSync(event); event.recycle()
                if (action == android.view.MotionEvent.ACTION_DOWN) android.os.SystemClock.sleep(70)
            }
            instrumentation.waitForIdleSync()
            instrumentation.uiAutomation.waitForIdle(300, 3_000)
        }
        fun reveal(target: () -> View) {
            main {
                val scroll = dialog().findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)!!
                scroll.scrollTo(0, (target().top - scroll.height / 3).coerceAtLeast(0))
            }
            instrumentation.waitForIdleSync()
            instrumentation.uiAutomation.waitForIdle(300, 3_000)
        }
        main {
            val activity = rule.activity
            activity.findViewById<android.webkit.WebView>(R.id.webView).apply { stopLoading(); webViewClient = android.webkit.WebViewClient() }
            activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            host = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }.get(activity)
                as com.google.android.material.bottomsheet.BottomSheetDialog
            host.findViewById<View>(R.id.settings_site_tab)!!.performClick()
            controls = host.findViewById(R.id.settings_site_content)!!
            controls.bind(BrowserPageContext("hit-tab", "https://inline-hit.example", 1))
            controls.setInlineScriptScanner { done -> done(InlineScriptCatalog(entries, 0)) }
        }
        try {
            instrumentation.waitForIdleSync()
            main { controls.findViewById<View>(R.id.inline_scripts_open).performClick() }
            instrumentation.waitForIdleSync()
            for (entry in listOf(entries.first(), entries[6], entries.last())) {
                reveal { checkbox(entry.hash) }
                tap { checkbox(entry.hash) }
                main { assertTrue("Visible checkbox center must toggle for entry ${entries.indexOf(entry)}", checkbox(entry.hash).isChecked) }
                reveal { dialog().window!!.decorView.findViewWithTag<View>(entry.hash) }
                tap { dialog().window!!.decorView.findViewWithTag<View>(entry.hash) }
                main { assertEquals(rule.activity.getString(R.string.inspector_back), dialog().getButton(AlertDialog.BUTTON_POSITIVE).text.toString()) }
                tap { dialog().getButton(AlertDialog.BUTTON_POSITIVE) }
            }
            tap { dialog().getButton(AlertDialog.BUTTON_NEUTRAL) }
            main { assertTrue(descendants(dialog().window!!.decorView).filterIsInstance<android.widget.CheckBox>().none { it.isChecked }) }
            tap { dialog().getButton(AlertDialog.BUTTON_POSITIVE) }
            main { assertEquals(rule.activity.getString(R.string.privacy_reload), dialog().getButton(AlertDialog.BUTTON_POSITIVE).text.toString()) }
            tap { dialog().getButton(AlertDialog.BUTTON_NEGATIVE) }
            main { controls.findViewById<View>(R.id.inline_scripts_open).performClick() }
            instrumentation.waitForIdleSync()
            tap { dialog().getButton(AlertDialog.BUTTON_NEGATIVE) }
            main { assertFalse(dialog().isShowing) }
        } finally { main { controls.close(); host.dismiss() } }
    }
    @Test fun inlineScriptPreviewRestoresScrollDraftAndSavedOnlyRows() {
        var supported = false; main { supported = DocumentStartCsp.available() }; org.junit.Assume.assumeTrue(supported)
        lateinit var controls: SiteControlsView
        lateinit var profile: PrivacyProfile
        lateinit var host: AlertDialog
        val entries = (1..20).map {
            val code = "fetch('/api/$it');"
            InlineScriptEntry(InlineScriptHash.of(code), code.length, code, 1, setOf(InlineScriptHint.REQUESTS))
        }
        val absent = InlineScriptHash.of("window.old=true;")
        val site = SiteKey.fromUrl("https://inline-scroll.example")!!
        val field = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
        fun dialog() = field.get(controls) as AlertDialog
        fun descendants(view: View): List<View> = listOf(view) + if (view is android.view.ViewGroup)
            (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        fun boxes() = descendants(dialog().window!!.decorView).filterIsInstance<android.widget.CheckBox>()
        fun preview() = descendants(dialog().window!!.decorView).filterIsInstance<android.widget.Button>()
            .first { it.text == rule.activity.getString(R.string.inline_scripts_preview) }
        fun waitFor(condition: () -> Boolean) {
            repeat(120) { var ready = false; main { ready = condition() }; if (ready) return; Thread.sleep(25) }
            var actual: Int? = null
            main { actual = (field.get(controls) as? AlertDialog)?.findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)?.scrollY }
            fail("Inline list did not restore its position; actual=$actual")
        }
        main {
            profile = PrivacyProfile(rule.activity.getSharedPreferences("inline_scroll_test", Context.MODE_PRIVATE), true)
            profile.setMainCsp(site, MainCspLevel.CUSTOM, permissions = CustomScriptPermissions(false, true, setOf(absent)))
            controls = SiteControlsView(rule.activity, rule.activity, profile) { fail("Preview must not reload") }
            controls.bind(BrowserPageContext("scroll-tab", site.origin, 1))
            controls.setInlineScriptScanner { result -> result(InlineScriptCatalog(entries, 0)) }
            host = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(rule.activity).setView(controls).show()
        }
        try {
            instrumentation.waitForIdleSync()
            main { controls.findViewById<View>(R.id.inline_scripts_open).performClick() }
            waitFor { (dialog().findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)?.height ?: 0) > 0 }
            var offset = 0
            main {
                val scroll = dialog().findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)!!
                scroll.scrollTo(0, 1_200); offset = scroll.scrollY; assertTrue(offset > 0)
                boxes().first().isChecked = true
                boxes().last().isChecked = false
                preview().performClick()
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            waitFor { dialog().findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)?.scrollY == offset }
            main {
                assertEquals(21, boxes().size); assertTrue(boxes().first().isChecked); assertFalse(boxes().last().isChecked)
                assertEquals("Returned position must stay stable", offset, dialog().findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)!!.scrollY)
                preview().performClick(); dialog().cancel() // System Back uses cancellation.
            }
            waitFor { dialog().findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)?.scrollY == offset }
            main { dialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick() }
            waitFor { dialog().findViewById<android.widget.ScrollView>(R.id.inline_scripts_list)?.scrollY == offset }
            main {
                assertEquals(21, boxes().size); assertTrue(boxes().none { it.isChecked })
                assertEquals(setOf(absent), profile.mainCsp.permissions(site).inlineHashes)
            }
        } finally { main { controls.close(); host.dismiss() } }
    }
    @Test fun inlineScriptDraftSurvivesPreviewAndOnlyPublishesAfterReloadConfirmation() {
        var supported = false; main { supported = DocumentStartCsp.available() }; org.junit.Assume.assumeTrue(supported)
        lateinit var controls: SiteControlsView
        lateinit var profile: PrivacyProfile
        lateinit var host: AlertDialog
        var reloads = 0
        val hash = InlineScriptHash.of("window.approved=true;")
        val site = SiteKey.fromUrl("https://inline-ui.example")!!
        val field = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
        fun dialog() = field.get(controls) as AlertDialog
        fun descendants(view: View): List<View> = listOf(view) + if (view is android.view.ViewGroup)
            (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
        main {
            profile = PrivacyProfile(rule.activity.getSharedPreferences("inline_script_ui_test", Context.MODE_PRIVATE), true)
            controls = SiteControlsView(rule.activity, rule.activity, profile) { reloads++ }
            controls.bind(BrowserPageContext("inline-tab", site.origin, 1))
            controls.setInlineScriptScanner { result -> result(InlineScriptCatalog(listOf(InlineScriptEntry(hash, 21, "window.approved=true;", 1)), 0)) }
            host = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(rule.activity).setView(controls).show()
        }
        try {
            main {
                controls.findViewById<View>(R.id.inline_scripts_open).performClick()
                val views = descendants(dialog().window!!.decorView)
                views.filterIsInstance<android.widget.CheckBox>().single().isChecked = true
                views.filterIsInstance<android.widget.Button>().first { it.text == rule.activity.getString(R.string.inline_scripts_preview) }.performClick()
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main {
                assertTrue(descendants(dialog().window!!.decorView).filterIsInstance<android.widget.CheckBox>().single().isChecked)
                assertEquals(MainCspLevel.OFF, profile.mainCsp.level(site))
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main {
                assertEquals(MainCspLevel.OFF, profile.mainCsp.level(site))
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main {
                assertEquals(MainCspLevel.CUSTOM, profile.mainCsp.level(site))
                assertFalse(profile.mainCsp.permissions(site).inline)
                assertEquals(setOf(hash), profile.mainCsp.permissions(site).inlineHashes)
                assertEquals(1, reloads)
                controls.findViewById<View>(R.id.inline_scripts_open).performClick()
                dialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
                assertFalse(descendants(dialog().window!!.decorView).filterIsInstance<android.widget.CheckBox>().single().isChecked)
                dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main { assertEquals(setOf(hash), profile.mainCsp.permissions(site).inlineHashes) }
            main {
                controls.findViewById<View>(R.id.inline_scripts_open).performClick()
                dialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main {
                controls.bind(BrowserPageContext("inline-tab", site.origin, 2)) // Same URL, new document.
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            main {
                assertEquals(1, reloads)
                assertEquals(setOf(hash), profile.mainCsp.permissions(site).inlineHashes)
            }
        } finally { main { controls.close(); host.dismiss() } }
    }
    @Test fun inspectorReservesTopContentAndRootSelectionCanReturnOrCancelWithoutReopening() {
        val loaded = java.util.concurrent.CountDownLatch(1)
        lateinit var web: android.webkit.WebView
        lateinit var controller: ElementInspectorController
        val dialogField = ElementInspectorController::class.java.getDeclaredField("dialog").apply { isAccessible = true }
        val busy = ElementInspectorController::class.java.getDeclaredField("busy").apply { isAccessible = true }
        fun dialog() = dialogField.get(controller) as? AlertDialog
        fun waitFor(condition: () -> Boolean) {
            repeat(200) { var ready = false; main { ready = condition() }; if (ready) return; Thread.sleep(25) }
            fail("Inspector UI did not reach the expected state")
        }
        main {
            web = rule.activity.findViewById(R.id.webView)
            web.settings.javaScriptEnabled = true
            web.webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldInterceptRequest(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest) =
                    android.webkit.WebResourceResponse("text/html", "UTF-8", java.io.ByteArrayInputStream(
                        "<html><meta name='viewport' content='width=device-width,initial-scale=1'><body><div id='banner' style='position:fixed;top:0;left:0;width:100%;height:60px'>Top banner</div></body></html>".toByteArray()))
                override fun onPageFinished(view: android.webkit.WebView, url: String?) { loaded.countDown() }
            }
            web.loadUrl("https://inspector-ui.example.invalid/page")
        }
        assertTrue(loaded.await(15, java.util.concurrent.TimeUnit.SECONDS))
        main {
            controller = ElementInspectorController(rule.activity, web, rule.activity.findViewById(R.id.container),
                reserveToolbar = rule.activity::reserveInspectorToolbar)
            controller.start()
        }
        try {
            waitFor { !busy.getBoolean(controller) && (rule.activity.findViewById<View>(R.id.inspector_toolbar)?.height ?: 0) > 0 }
            instrumentation.waitForIdleSync()
            main {
                val bar = rule.activity.findViewById<View>(R.id.inspector_toolbar)
                val barPos = IntArray(2); val pagePos = IntArray(2)
                bar.getLocationOnScreen(barPos); web.getLocationOnScreen(pagePos)
                assertTrue("Toolbar must leave the top banner selectable", barPos[1] + bar.height <= pagePos[1])
                val picker = rule.activity.findViewById<View>(R.id.inspector_picker)
                val now = android.os.SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(now, now, action, picker.width / 2f, 8f, 0)
                    picker.dispatchTouchEvent(event); event.recycle()
                }
            }
            waitFor { dialog() != null && !busy.getBoolean(controller) }
            repeat(2) {
                main { dialog()!!.findViewById<View>(R.id.inspector_parent_button)!!.performClick() }
                waitFor { dialog() != null && !busy.getBoolean(controller) }
            }
            main {
                assertFalse(dialog()!!.findViewById<View>(R.id.inspector_parent_button)!!.isEnabled)
                assertTrue(dialog()!!.findViewById<View>(R.id.inspector_previous_button)!!.isEnabled)
                dialog()!!.findViewById<View>(R.id.inspector_previous_button)!!.performClick()
            }
            waitFor { dialog() != null && !busy.getBoolean(controller) }
            main { dialog()!!.cancel() }
            instrumentation.waitForIdleSync()
            main { assertFalse(controller.active); assertNull(dialog()) }
            // A queued Technical cancellation must not reopen Details after close.
            main { controller.start() }
            waitFor { !busy.getBoolean(controller) }
            main {
                ElementInspectorController::class.java.getDeclaredMethod("technical").apply { isAccessible = true }.invoke(controller)
                dialog()!!.cancel(); controller.close()
            }
            instrumentation.waitForIdleSync()
            main {
                assertFalse(controller.active); assertNull(dialog())
                assertNull(rule.activity.findViewById<View>(R.id.inspector_toolbar))
                assertEquals("https://inspector-ui.example.invalid/page", web.url)
            }
        } finally { main { controller.close() } }
    }
    @Test fun savedHideConfirmationRechecksTheCurrentSelectedElement() {
        var supported = false; main { supported = DocumentStartCsp.available() }
        org.junit.Assume.assumeTrue(supported)
        val loaded = java.util.concurrent.CountDownLatch(1)
        lateinit var web: android.webkit.WebView
        lateinit var controller: ElementInspectorController
        var saved: SavedHideRule? = null
        var storedRules = emptyList<SavedHideRule>()
        var rejectSave = false
        var saveCalls = 0
        val dialogField = ElementInspectorController::class.java.getDeclaredField("dialog").apply { isAccessible = true }
        fun dialog() = dialogField.get(controller) as? AlertDialog
        fun waitFor(condition: () -> Boolean) {
            repeat(200) { var ready = false; main { ready = condition() }; if (ready) return; Thread.sleep(25) }
            fail("Inspector UI did not reach the expected state")
        }
        fun clickSave() {
            main { dialog()!!.findViewById<View>(R.id.inspector_save_button)!!.performClick() }
            waitFor { dialog()?.getButton(AlertDialog.BUTTON_POSITIVE)?.text == rule.activity.getString(R.string.inspector_save_reload) }
        }
        main {
            web = rule.activity.findViewById(com.squirrelly.slimbrowser.R.id.webView)
            web.settings.javaScriptEnabled = true
            web.webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldInterceptRequest(view: android.webkit.WebView?, request: android.webkit.WebResourceRequest) =
                    android.webkit.WebResourceResponse("text/html", "UTF-8", java.io.ByteArrayInputStream(
                        "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='overflow:hidden'><div id='target' style='position:fixed;inset:0'>Prompt</div></body></html>".toByteArray()))
                override fun onPageFinished(view: android.webkit.WebView, url: String?) { loaded.countDown() }
            }
            web.loadUrl("https://save-ui.example.invalid/page")
        }
        assertTrue(loaded.await(15, java.util.concurrent.TimeUnit.SECONDS))
        main {
            controller = ElementInspectorController(rule.activity, web, rule.activity.findViewById(R.id.container),
                reserveToolbar = rule.activity::reserveInspectorToolbar, savedHides = { storedRules }) { site, candidate, restore ->
                saveCalls++
                if (rejectSave) throw IllegalArgumentException("Simulated storage limit")
                assertEquals("https://save-ui.example.invalid", site.origin); assertTrue(restore); saved = candidate
            }
            MainActivity::class.java.getDeclaredField("elementInspector").apply { isAccessible = true }.set(rule.activity, controller)
            controller.start()
        }
        try {
            val busy = ElementInspectorController::class.java.getDeclaredField("busy").apply { isAccessible = true }
            waitFor { !busy.getBoolean(controller) && (rule.activity.findViewById<View>(R.id.inspector_picker)?.height ?: 0) > 0 }
            main {
                val picker = rule.activity.findViewById<View>(R.id.inspector_picker)
                val now = android.os.SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(now, now, action, picker.width / 2f, picker.height / 2f, 0)
                    picker.dispatchTouchEvent(event); event.recycle()
                }
            }
            waitFor { dialog()?.findViewById<View>(R.id.inspector_save_button)?.isEnabled == true }
            // Actual injected input at the visible center, not performClick(), catches dialog hit-region errors.
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.inspector_hide_button))
                .perform(androidx.test.espresso.action.ViewActions.click())
            waitFor { !busy.getBoolean(controller) && dialog()?.findViewById<View>(R.id.inspector_save_button)?.isEnabled == true }
            val hidden = java.util.concurrent.CountDownLatch(1)
            var wasHidden = false
            main { web.evaluateJavascript("getComputedStyle(document.getElementById('target')).display==='none'") { wasHidden = it == "true"; hidden.countDown() } }
            assertTrue(hidden.await(5, java.util.concurrent.TimeUnit.SECONDS)); assertTrue("Visible button center must trigger Hide", wasHidden)
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.inspector_repair_button))
                .perform(androidx.test.espresso.action.ViewActions.click())
            waitFor { !busy.getBoolean(controller) && dialog()?.findViewById<View>(R.id.inspector_save_button)?.isEnabled == true }
            val unlocked = java.util.concurrent.CountDownLatch(1)
            var wasUnlocked = false
            main { web.evaluateJavascript("getComputedStyle(document.body).overflowY==='auto'") { wasUnlocked = it == "true"; unlocked.countDown() } }
            assertTrue(unlocked.await(5, java.util.concurrent.TimeUnit.SECONDS)); assertTrue("Visible button center must trigger Unlock", wasUnlocked)
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.inspector_keep_interaction))
                .perform(androidx.test.espresso.action.ViewActions.click())
            clickSave()
            assertNull(saved)
            val changed = java.util.concurrent.CountDownLatch(1)
            main { web.evaluateJavascript("document.getElementById('target').id='changed';") { changed.countDown() } }
            assertTrue(changed.await(5, java.util.concurrent.TimeUnit.SECONDS))
            main { dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
            instrumentation.waitForIdleSync()
            waitFor { !busy.getBoolean(controller) }
            main { assertNull("A changed selection must not save the stale selector", saved) }
            main { ElementInspectorController::class.java.getDeclaredMethod("details").apply { isAccessible = true }.invoke(controller) }
            clickSave()
            main { dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
            waitFor { saved != null }
            main { assertEquals(listOf("div#changed"), saved!!.path) }
            main { ElementInspectorController::class.java.getDeclaredMethod("details").apply { isAccessible = true }.invoke(controller) }
            clickSave()
            // Capacity can change while confirmation is open: reject without invoking storage or losing the inspector.
            main {
                storedRules = (1..SavedElementHides.MAX_HIDES_PER_ORIGIN).map { SavedHideRule.from(listOf("div#saved$it"))!! }
                saved = null
                dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            waitFor { dialog()?.findViewById<View>(R.id.inspector_save_button)?.isEnabled == false }
            main { assertNull(saved); assertTrue(controller.active) }
            main {
                storedRules = storedRules.dropLast(1)
                rejectSave = true
                ElementInspectorController::class.java.getDeclaredMethod("details").apply { isAccessible = true }.invoke(controller)
            }
            clickSave()
            var callsBeforeFailure = 0
            main { callsBeforeFailure = saveCalls; dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
            waitFor { saveCalls > callsBeforeFailure && !busy.getBoolean(controller) }
            main { assertTrue(controller.active); assertNull(saved) }
        } finally { main { controller.close() } }
    }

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
                if (DocumentStartCsp.available()) {
                    controls.setInlineScriptScanner { done -> done(InlineScriptCatalog(emptyList(), 0)) }
                    controls.findViewById<View>(R.id.inline_scripts_open).performClick()
                    val editorField = SiteControlsView::class.java.getDeclaredField("confirmation").apply { isAccessible = true }
                    val editor = editorField.get(controls) as AlertDialog
                    assertTrue(editor.isShowing)
                    assertEquals(controls.display.displayId, editor.window!!.windowManager.defaultDisplay.displayId)
                    assertEquals(controls.applicationWindowToken, editor.window!!.attributes.token)
                    assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG, editor.window!!.attributes.type)
                    assertTrue(editor.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                    editor.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
                }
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
                fun details(view: View): View? {
                    if (view is android.widget.TextView && view.text.toString() == "Provider details") return view
                    if (view is android.view.ViewGroup) for (index in 0 until view.childCount) details(view.getChildAt(index))?.let { return it }
                    return null
                }
                details(content.view)!!.performClick()
                val dialogsField = SettingsContent::class.java.getDeclaredField("dialogs").apply { isAccessible = true }
                @Suppress("UNCHECKED_CAST")
                val dialogs = dialogsField.get(content) as Set<android.app.Dialog>
                val dns = dialogs.last()
                assertTrue(dns.isShowing)
                assertEquals(content.view.windowToken, dns.window!!.attributes.token)
                assertTrue(dns.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString().contains("Endpoint:"))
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
            // Exercise the real Ads page in a compact viewport, as on handheld sheets.
            sheet.findViewById<View>(R.id.settings_group_blocking)!!.performClick()
            sheet.findViewById<View>(R.id.settings_adblock_header)!!.performClick()
            sheet.findViewById<View>(R.id.settings_global_content)!!.apply {
                layoutParams = layoutParams.apply { height = (240 * resources.displayMetrics.density).toInt() }
            }
        }
        instrumentation.waitForIdleSync()
        val content = androidx.test.espresso.Espresso.onView(
            androidx.test.espresso.matcher.ViewMatchers.withId(R.id.settings_global_content))
        content.perform(androidx.test.espresso.action.ViewActions.swipeUp(), androidx.test.espresso.action.ViewActions.swipeUp())
        // Let the previous fling finish before starting a genuinely fresh reverse drag.
        Thread.sleep(800)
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
        Thread.sleep(500)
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
            // The toolbar now opens the last-used module, rather than always Links.
            // Select Links explicitly through the shared host before checking it.
            assertTrue(findHost(reopened.window!!.decorView)!!.selectModule("links"))
        }
        instrumentation.waitForIdleSync()
        main {
            val reopened = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
                .get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            assertNotNull(reopened.window!!.decorView.findViewWithTag<androidx.compose.ui.platform.ComposeView>("links"))
            assertNull(reopened.findViewById<View>(R.id.settings_global_content))
            reopened.dismiss()
        }
    }
}
