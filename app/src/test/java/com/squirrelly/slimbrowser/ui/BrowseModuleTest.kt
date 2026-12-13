package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.PrivacyProfile
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BrowseModuleTest {
    @Test fun handoffLoadsOnlyTheRetainedLowerWebView() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        val context = androidx.appcompat.view.ContextThemeWrapper(activity, R.style.Theme_SlimBrowser)
        val profile = PrivacyProfile(activity.getSharedPreferences("browse-test", Context.MODE_PRIVATE), false)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.STARTED }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val visits = mutableListOf<String>()
        val icons = ShortcutStore(context)
        var openedShortcuts = 0
        var returnedTo: String? = null
        var actionUrl: String? = null
        var actionText: String? = "unset"
        var actionStillCurrent: (() -> Boolean)? = null
        val browse = BrowseModule(profile, "Browser test", scope, {},
            linkActions = { url, text, _, current -> actionUrl = url; actionText = text; actionStillCurrent = current },
            visit = { url, _ -> visits.add(url) },
            cacheIcon = icons::cacheIcon,
            openShortcuts = { openedShortcuts++ },
            returnToModule = { returnedTo = it }
        ) { _, _ -> null }
        val home = object : BottomScreenModule {
            override val id = "home"
            override val titleRes = R.string.bottom_screen_links
            override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                                    services: BottomScreenServices): View = View(context)
        }
        val services = object : BottomScreenServices {
            override val page = MutableLiveData(BrowserPageState())
            override fun openUrl(url: String) = error("Browse must not navigate the top screen")
        }
        fun newHost(selected: String) = BottomScreenModuleHost(context, owner, listOf(home, browse), services, selected) {}.also { activity.setContentView(it) }
        var host = newHost(home.id)
        try {
            val url = "https://example.com/lower"
            browse.openFrom(url, BrowseReturnSource(home.id, home.titleRes))
            assertTrue(host.selectModule(browse.id))
            fun browseLayout(): ViewGroup {
                val content = host.getChildAt(1) as ViewGroup
                val container = content.getChildAt(0) as ViewGroup
                return container.getChildAt(0) as ViewGroup
            }
            fun webView(): WebView = browseLayout().getChildAt(2) as WebView
            fun returnButton() = host.findViewById<android.widget.Button>(R.id.browseReturnChip)
            val lower = webView()
            assertEquals(context.getString(home.titleRes), returnButton().text.toString())
            assertEquals(context.getString(R.string.bottom_screen_browse_return_source, context.getString(home.titleRes)), returnButton().contentDescription)
            assertEquals(View.VISIBLE, returnButton().visibility)
            returnButton().performClick()
            assertEquals(home.id, returnedTo)
            assertEquals(View.GONE, returnButton().visibility)
            returnedTo = null
            returnButton().performClick()
            assertNull("A consumed return shortcut must not run again", returnedTo)
            assertEquals(url, lower.url)
            val favicon = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            lower.webViewClient.onPageStarted(lower, url, favicon)
            assertSame(favicon, icons.memoryIcon(url))
            lower.webViewClient.doUpdateVisitedHistory(lower, url, false)
            lower.webViewClient.doUpdateVisitedHistory(lower, url, true)
            assertEquals(listOf(url), visits)
            lower.scrollTo(0, 180)
            lower.webViewClient.onPageFinished(lower, url)
            val pageActions = host.findViewById<View>(R.id.browsePageActions)
            assertTrue(pageActions.isEnabled)
            pageActions.performClick()
            assertEquals(url, actionUrl)
            assertNull("A current page has no literal link label", actionText)
            assertTrue(actionStillCurrent!!.invoke())
            assertEquals(url, lower.url)
            assertEquals(180, lower.scrollY)
            assertTrue(host.selectModule(home.id))
            assertFalse("Dismissed-page actions must not remain valid", actionStillCurrent!!.invoke())
            assertTrue(host.selectModule(browse.id))
            assertSame(lower, webView())
            assertEquals(url, lower.url)
            assertEquals(180, lower.scrollY)
            assertEquals(View.GONE, returnButton().visibility)
            host.close()
            host = newHost(browse.id)
            assertSame(lower, webView())
            assertEquals(url, lower.url)
            assertEquals(180, lower.scrollY)
            assertEquals(View.GONE, returnButton().visibility)
            browse.openFrom(url, BrowseReturnSource(home.id, home.titleRes))
            val close = host.findViewById<View>(R.id.browseClose)
            lower.webViewClient.onPageFinished(lower, url)
            assertTrue(close.isEnabled)
            close.performClick()
            assertNotSame(lower, webView())
            assertNull(webView().url)
            assertFalse(host.findViewById<View>(R.id.browsePageActions).isEnabled)
            assertFalse(webView().canGoBack())
            returnedTo = null
            returnButton().performClick()
            assertEquals("Closing the lower page must preserve its source", home.id, returnedTo)
            assertEquals(View.GONE, returnButton().visibility)
            val landing = browseLayout().getChildAt(3) as ViewGroup
            assertEquals(android.graphics.Color.BLACK,
                (landing.background as android.graphics.drawable.ColorDrawable).color)
            landing.getChildAt(0).performClick()
            assertEquals(1, openedShortcuts)
            assertTrue(host.selectModule(home.id))
            assertTrue(host.selectModule(browse.id))
            assertNull(webView().url)
            browse.open("https://example.com/next")
            assertEquals("Internal navigation must not revive a consumed return shortcut", View.GONE, returnButton().visibility)
            browse.openFrom("https://example.com/fresh", BrowseReturnSource(home.id, home.titleRes))
            browse.open("https://example.com/internal")
            assertEquals("Internal navigation must preserve an unconsumed return shortcut", View.VISIBLE, returnButton().visibility)
            browse.openFrom("https://example.com/from-top", null)
            assertEquals("A fresh unowned handoff must clear the old source", View.GONE, returnButton().visibility)
            browse.openFrom("https://example.com/tracker", BrowseReturnSource("tracker", R.string.tracker_module_title))
            assertTrue(returnButton().text.toString().contains(context.getString(R.string.tracker_module_title)))
            browse.openFrom("javascript:alert(1)", null)
            assertEquals(View.VISIBLE, returnButton().visibility)
            returnedTo = null
            returnButton().performClick()
            assertEquals("tracker", returnedTo)
            browse.openFrom("https://example.com/self", BrowseReturnSource(browse.id, browse.titleRes))
            assertEquals("Browse cannot return to itself", View.GONE, returnButton().visibility)
        } finally {
            host.close()
            browse.close()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
