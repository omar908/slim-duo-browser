package com.squirrelly.slimbrowser.ui

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.TabManager
import com.squirrelly.slimbrowser.network.NetworkManager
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
class BrowserPrivacyIntegrationTest {
    private class Request(private val target: String, private val main: Boolean = false, private val gesture: Boolean = false) : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(target)
        override fun isForMainFrame() = main
        override fun isRedirect() = false
        override fun hasGesture() = gesture
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }
    @Before @After fun resetProfiles() {
        // The production registry intentionally retains profile state across Activity recreation.
        for (name in listOf("regular", "privateProfile")) BrowserPrivacy::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.set(null, null)
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("slimbrowser_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test fun webViewUsesSiteOverride_andProxyClientCannotReblockIt() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }
                .invoke(activity, "https://publisher.example/watch")
            val web = activity.findViewById<WebView>(R.id.webView)
            val client = web.webViewClient
            val request = Request("https://graph.facebook.com/player.js")
            assertTrue(NetworkManager.shouldBlock("graph.facebook.com"))
            assertEquals(403, client.shouldInterceptRequest(web, request)!!.statusCode)
            val profile = BrowserPrivacy.profile(activity, false)
            profile.setAdBlockMode(SiteKey.fromUrl("https://publisher.example")!!, TabManager.getCurrentTab()!!.id, SiteMode.DISABLE, false)
            assertNull(client.shouldInterceptRequest(web, request))
            assertTrue("Proxy must not independently apply a context-free blocker", NetworkManager.provideOkHttpClient(activity).interceptors.isEmpty())
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun navigationQueuingIsIndependentOfAdBlock_andDoesNotQueueEmbeddedPlayers() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }
                .invoke(activity, "https://publisher.example/watch")
            val web = activity.findViewById<WebView>(R.id.webView)
            val profile = BrowserPrivacy.profile(activity, false)
            profile.setAdBlockDefault(false)
            assertTrue(profile.queueAutomaticNavigations)
            assertFalse(web.webViewClient.shouldOverrideUrlLoading(web, Request("https://player.example/embed", false)))
            assertTrue(web.webViewClient.shouldOverrideUrlLoading(web, Request("https://other.example/page", true)))
            profile.setQueueAutomaticNavigations(false)
            assertFalse(web.webViewClient.shouldOverrideUrlLoading(web, Request("https://other.example/page", true)))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun smallBundledListDoesNotBlockAnUnrelatedHostnameBySubstring() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NetworkManager.provideOkHttpClient(context)
        assertTrue(NetworkManager.shouldBlock("graph.facebook.com"))
        assertFalse(NetworkManager.shouldBlock("notgraph.facebook.com.attacker.example"))
    }

    @Test fun liveRequestGatePreservesFilterPathsTypesExceptionsAndSiteOff() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val field = NetworkManager::class.java.getDeclaredField("repository").apply { isAccessible = true }
        val original = field.get(NetworkManager)
        try {
            val cache = DiskFilterSourceCache(java.io.File(controller.get().cacheDir, "filter-integration-fixture"))
            val repo = FilterSourceRepository(cache)
            repo.configure(listOf(FilterSourceSpec("fixture", FilterListFormat.ABP,
                "||cdn.example/ads.js\$script,domain=publisher.example\n" +
                    "@@||cdn.example/ads.js?allowed=1|\$script")))
            field.set(NetworkManager, repo)
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }
                .invoke(activity, "https://publisher.example/watch")
            val web = activity.findViewById<WebView>(R.id.webView)
            fun intercept(path: String) = web.webViewClient.shouldInterceptRequest(web, Request("https://cdn.example$path"))
            for (queueEnabled in listOf(false, true)) {
                BrowserPrivacy.profile(activity, false).setQueueAutomaticNavigations(queueEnabled)
                assertEquals("AdBlock must remain active with navigation queue=$queueEnabled", 403,
                    intercept("/ads.js")!!.statusCode)
                assertNull(intercept("/player.js"))
                assertNull(intercept("/stream.m3u8"))
                assertNull(intercept("/ads.js?allowed=1"))
            }
            BrowserPrivacy.profile(activity, false).setAdBlockMode(SiteKey.fromUrl("https://publisher.example")!!,
                TabManager.getCurrentTab()!!.id, SiteMode.DISABLE, false)
            assertNull(intercept("/ads.js"))
        } finally {
            field.set(NetworkManager, original)
            controller.pause().stop().destroy()
        }
    }

    @Test fun redirectedFinalOriginIsUsedByControlsAndSavedExceptionAfterRestart() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val web = activity.findViewById<WebView>(R.id.webView)
            val client = web.webViewClient
            val requested = "http://publisher.example/watch"
            val committed = "https://www.publisher.example/watch"
            web.loadUrl(requested)
            client.onPageStarted(web, requested, null)
            // Simulate a native redirect whose final URL differs from the load/start URL.
            web.loadUrl(committed)
            client.onPageFinished(web, committed)
            val field = MainActivity::class.java.getDeclaredField("requestPage").apply { isAccessible = true }
            val page = field.get(activity) as BrowserPageContext
            val finalSite = SiteKey.fromUrl(committed)!!
            assertEquals("Controls must edit the final visible origin", finalSite, page.url?.let { SiteKey.fromUrl(it) })
            val profile = BrowserPrivacy.profile(activity, false)
            profile.setAdBlockMode(finalSite, page.tabId, SiteMode.DISABLE, false)
            assertNull(client.shouldInterceptRequest(web, Request("https://graph.facebook.com/player.js")))

            // Drop the session registry to exercise the same factory load as a cold restart.
            BrowserPrivacy::class.java.getDeclaredField("regular").apply { isAccessible = true }.set(null, null)
            val restored = BrowserPrivacy.profile(activity, false)
            assertEquals(SiteMode.DISABLE, restored.store.snapshot.sites[finalSite]!!.adBlockMode)
            assertFalse(BrowserAdBlockPolicy.evaluate(restored.store.snapshot, page, "https://graph.facebook.com/player.js", false) { true }.blocked)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun committedOriginUpdatesBeforeFinish_andOldPageCompletionCannotOverwriteIt() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val web = activity.findViewById<WebView>(R.id.webView)
            val client = web.webViewClient
            val old = "http://publisher.example/watch"
            val final = "https://www.publisher.example/watch"
            web.loadUrl(old)
            client.onPageStarted(web, old, null)
            web.loadUrl(final)
            client.onPageCommitVisible(web, final)
            val field = MainActivity::class.java.getDeclaredField("requestPage").apply { isAccessible = true }
            assertEquals(final, (field.get(activity) as BrowserPageContext).url)
            client.onPageFinished(web, old)
            assertEquals("Late old-origin callbacks must not restore the old policy context", final,
                (field.get(activity) as BrowserPageContext).url)
        } finally { controller.pause().stop().destroy() }
    }
}
