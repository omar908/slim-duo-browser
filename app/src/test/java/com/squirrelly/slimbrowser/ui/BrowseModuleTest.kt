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
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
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
        val browse = BrowseModule(profile, "Browser test", scope, {},
            visit = { url, _ -> visits.add(url) },
            cacheIcon = icons::cacheIcon,
            openShortcuts = { openedShortcuts++ }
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
        fun newHost(selected: String) = BottomScreenModuleHost(context, owner, listOf(home, browse), services, selected) {}
        var host = newHost(home.id)
        try {
            val url = "https://example.com/lower"
            browse.open(url)
            assertTrue(host.selectModule(browse.id))
            fun browseLayout(): ViewGroup {
                val content = host.getChildAt(1) as ViewGroup
                val container = content.getChildAt(0) as ViewGroup
                return container.getChildAt(0) as ViewGroup
            }
            fun webView(): WebView = browseLayout().getChildAt(2) as WebView
            val lower = webView()
            assertEquals(url, lower.url)
            val favicon = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            lower.webViewClient.onPageStarted(lower, url, favicon)
            assertSame(favicon, icons.memoryIcon(url))
            lower.webViewClient.doUpdateVisitedHistory(lower, url, false)
            lower.webViewClient.doUpdateVisitedHistory(lower, url, true)
            assertEquals(listOf(url), visits)
            lower.scrollTo(0, 180)
            assertTrue(host.selectModule(home.id))
            assertTrue(host.selectModule(browse.id))
            assertSame(lower, webView())
            assertEquals(url, lower.url)
            assertEquals(180, lower.scrollY)
            host.close()
            host = newHost(browse.id)
            assertSame(lower, webView())
            assertEquals(url, lower.url)
            assertEquals(180, lower.scrollY)
            val toolbar = browseLayout().getChildAt(0) as ViewGroup
            val close = toolbar.getChildAt(4)
            lower.webViewClient.onPageFinished(lower, url)
            assertTrue(close.isEnabled)
            close.performClick()
            assertNotSame(lower, webView())
            assertNull(webView().url)
            assertFalse(webView().canGoBack())
            val landing = browseLayout().getChildAt(3) as ViewGroup
            assertEquals(android.graphics.Color.BLACK,
                (landing.background as android.graphics.drawable.ColorDrawable).color)
            landing.getChildAt(0).performClick()
            assertEquals(1, openedShortcuts)
            assertTrue(host.selectModule(home.id))
            assertTrue(host.selectModule(browse.id))
            assertNull(webView().url)
        } finally {
            host.close()
            browse.close()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
