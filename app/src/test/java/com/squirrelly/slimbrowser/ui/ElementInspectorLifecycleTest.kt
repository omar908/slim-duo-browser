package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import com.squirrelly.slimbrowser.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ElementInspectorLifecycleTest {
    private val open = MainActivity::class.java.getDeclaredMethod("startElementInspector").apply { isAccessible = true }
    private val inspector = MainActivity::class.java.getDeclaredField("elementInspector").apply { isAccessible = true }
    @Test fun backClosesTheNativePickerWithoutNavigatingThePage() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.webView)
                web.settings.javaScriptEnabled = true; web.loadUrl("https://example.test/page")
                val root = activity.findViewById<ViewGroup>(R.id.container)
                val before = root.childCount
                open.invoke(activity); shadowOf(Looper.getMainLooper()).idle()
                val controller = inspector.get(activity) as ElementInspectorController
                assertTrue(controller.active); assertEquals(before + 2, root.childCount)
                activity.onBackPressedDispatcher.onBackPressed()
                shadowOf(Looper.getMainLooper()).idle()
                assertFalse(controller.active); assertEquals(before, root.childCount)
                assertEquals("https://example.test/page", web.url)
            }
        }
    }
    @Test fun inspectionDoesNotEnableJavascriptWhenWholePagePermissionIsOff() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.webView)
                web.loadUrl("https://example.test/page"); web.settings.javaScriptEnabled = false
                val root = activity.findViewById<ViewGroup>(R.id.container)
                val before = root.childCount
                open.invoke(activity); shadowOf(Looper.getMainLooper()).idle()
                assertFalse((inspector.get(activity) as ElementInspectorController).active)
                assertFalse(web.settings.javaScriptEnabled); assertEquals(before, root.childCount)
            }
        }
    }

    @Test fun deferredCloseCannotRemoveReplacementInspectionOrClearItsInset() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.webView)
                web.settings.javaScriptEnabled = true
                web.loadUrl("https://example.test/page")
                val root = activity.findViewById<android.widget.FrameLayout>(R.id.container)
                val before = root.childCount
                var resets = 0
                val controller = ElementInspectorController(activity, web, root, reserveToolbar = { if (it == 0) resets++ })
                controller.start()
                shadowOf(Looper.getMainLooper()).idle()
                resets = 0
                controller.close()
                assertFalse(controller.active)
                // Session invalidation is immediate, child mutation is deferred.
                assertEquals(before + 2, root.childCount)
                controller.start()
                shadowOf(Looper.getMainLooper()).idle()
                assertTrue(controller.active)
                assertEquals(before + 2, root.childCount)
                assertEquals("Old teardown must not reset replacement toolbar", 0, resets)
                controller.close(); controller.close()
                shadowOf(Looper.getMainLooper()).idle()
                assertFalse(controller.active)
                assertEquals(before, root.childCount)
            }
        }
    }
}
