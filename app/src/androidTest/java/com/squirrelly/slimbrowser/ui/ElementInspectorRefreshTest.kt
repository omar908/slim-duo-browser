package com.squirrelly.slimbrowser.ui

import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.webkit.*
import androidx.appcompat.app.AlertDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream

@RunWith(AndroidJUnit4::class)
class ElementInspectorRefreshTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java, true, false)
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun waitFor(condition: () -> Boolean) {
        repeat(300) { var ready = false; main { ready = condition() }; if (ready) return; Thread.sleep(25) }
        fail("Inspector refresh state timed out")
    }

    @Test fun refreshDuringTestPageAndDetailsClosesInspectorAndAllowsRestart() {
        rule.launchActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("about:blank")))
        waitFor {
            val initial = rule.activity.findViewById<WebView>(R.id.webView)
            initial.url == "about:blank" && initial.progress == 100
        }
        lateinit var web: WebView
        lateinit var controller: ElementInspectorController
        var loads = 0
        val field = MainActivity::class.java.getDeclaredField("elementInspector").apply { isAccessible = true }
        val dialogField = ElementInspectorController::class.java.getDeclaredField("dialog").apply { isAccessible = true }
        val busy = ElementInspectorController::class.java.getDeclaredField("busy").apply { isAccessible = true }
        fun dialog() = dialogField.get(controller) as? AlertDialog
        main {
            web = rule.activity.findViewById(R.id.webView)
            val production = web.webViewClient
            web.settings.javaScriptEnabled = true
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest) = WebResourceResponse(
                    "text/html", "UTF-8", 200, "OK", mapOf("Cache-Control" to "no-store"),
                    ByteArrayInputStream("<html><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0'><div id='banner' style='height:200px'>Banner</div></body></html>".toByteArray()))
                override fun onPageStarted(view: WebView?, url: String?, icon: Bitmap?) { production.onPageStarted(view, url, icon) }
                override fun onPageFinished(view: WebView?, url: String?) { production.onPageFinished(view, url); loads++ }
            }
            web.loadUrl("https://inspector-refresh.example.test/page")
        }
        waitFor { loads > 0 }
        // Both Details-open and Test-page (dialog dismissed, inspector still active).
        for (testPage in listOf(false, true)) {
            main { MainActivity::class.java.getDeclaredMethod("startElementInspector").apply { isAccessible = true }.invoke(rule.activity) }
            waitFor { (field.get(rule.activity) as? ElementInspectorController)?.active == true }
            main { controller = field.get(rule.activity) as ElementInspectorController }
            waitFor { !busy.getBoolean(controller) && (rule.activity.findViewById<View>(R.id.inspector_picker)?.height ?: 0) > 0 }
            main {
                val picker = rule.activity.findViewById<View>(R.id.inspector_picker)
                val now = android.os.SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    val event = android.view.MotionEvent.obtain(now, now, action, picker.width / 2f, 30f, 0)
                    picker.dispatchTouchEvent(event); event.recycle()
                }
            }
            waitFor { dialog()?.isShowing == true && !busy.getBoolean(controller) }
            if (testPage) {
                main { dialog()!!.findViewById<View>(R.id.inspector_hide_button)!!.performClick() }
                waitFor { dialog()?.isShowing == true && !busy.getBoolean(controller) }
                main { dialog()!!.findViewById<View>(R.id.inspector_repair_button)!!.performClick() }
                waitFor { dialog()?.isShowing == true && !busy.getBoolean(controller) }
                main { dialog()!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
            }
            val previousLoads = loads
            if (testPage) {
                // Real touch path: the inspector overlay remains mounted above the page.
                var x = 0f; var y = 0f
                main {
                    val location = IntArray(2); web.getLocationOnScreen(location)
                    x = location[0] + web.width / 2f; y = location[1] + 20f
                }
                val down = android.os.SystemClock.uptimeMillis()
                for (step in 0..30) {
                    val action = when (step) { 0 -> android.view.MotionEvent.ACTION_DOWN; 30 -> android.view.MotionEvent.ACTION_UP; else -> android.view.MotionEvent.ACTION_MOVE }
                    val event = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y + step * 15f, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
                    instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle(); Thread.sleep(16)
                }
            } else main { web.reload() } // Same URL, bypassing proactive reload cleanup.
            waitFor { loads > previousLoads && !controller.active }
            main {
                assertNull(dialog())
                assertNull(rule.activity.findViewById<View>(R.id.inspector_toolbar))
                assertNull(rule.activity.findViewById<View>(R.id.inspector_picker))
                assertFalse(rule.activity.isFinishing)
                controller.close() // Repeated teardown must remain safe.
            }
        }
    }
}
