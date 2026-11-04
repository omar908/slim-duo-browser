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
            .edit().clear().putBoolean("auto_update_blocklist", false).commit()
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test fun noScriptAppliesBeforeLoadAndAtMainNavigationButNotForFramesOrQueuedNavigation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val profile = BrowserPrivacy.profile(context, false)
        profile.setNoScriptDefault(true)
        val allowed = SiteKey.fromUrl("https://allowed.example")!!
        profile.setNoScriptMode(allowed, null, SiteMode.DISABLE, false)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val web = activity.findViewById<WebView>(R.id.webView)
            val load = MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }
            load.invoke(activity, "https://blocked.example/page")
            com.squirrelly.slimbrowser.testutil.awaitMainCondition { web.url == "https://blocked.example/page" }
            assertFalse(web.settings.javaScriptEnabled)
            val client = web.webViewClient
            assertFalse(client.shouldOverrideUrlLoading(web, Request("https://allowed.example/frame", false)))
            assertFalse("A frame must not enable its parent's JavaScript", web.settings.javaScriptEnabled)
            profile.setQueueAutomaticNavigations(false)
            assertFalse(client.shouldOverrideUrlLoading(web, Request("https://allowed.example/page", true, true)))
            assertTrue(web.settings.javaScriptEnabled)
            client.onPageStarted(web, "https://blocked.example/redirected", null)
            assertFalse("Page-start fallback must resolve the destination", web.settings.javaScriptEnabled)
            profile.setQueueAutomaticNavigations(true)
            assertTrue(client.shouldOverrideUrlLoading(web, Request("https://allowed.example/popup", true)))
            assertFalse("Queued proposals must not change scripting on the current page", web.settings.javaScriptEnabled)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun noScriptChoicesPersistButPrivateEditsAndTemporaryTrustDoNot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val profile = BrowserPrivacy.profile(context, false)
        val site = SiteKey.fromUrl("https://publisher.example")!!
        profile.setNoScriptDefault(true)
        profile.setNoScriptMode(site, "tab", SiteMode.DISABLE, false)
        profile.setNoScriptMode(site, "tab", SiteMode.ENABLE, true)
        val prefs = context.getSharedPreferences("slimbrowser_prefs", 0)
        val policyPrefs = context.getSharedPreferences(BrowserPrivacy.POLICY_PREFS_NAME, 0)
        val restarted = PrivacyProfile(prefs, false, policyPrefs)
        assertTrue(restarted.store.snapshot.global.noScriptEnabledByDefault)
        assertTrue(restarted.store.snapshot.temporary.isEmpty())
        assertEquals(SiteMode.DISABLE, restarted.store.snapshot.sites[site]!!.noScriptMode)
        val private = PrivacyProfile(prefs, true, policyPrefs)
        private.setNoScriptDefault(false)
        private.setNoScriptMode(site, "private-tab", SiteMode.ENABLE, false)
        val regular = PrivacyProfile(prefs, false, policyPrefs)
        assertTrue(regular.store.snapshot.global.noScriptEnabledByDefault)
        assertEquals(SiteMode.DISABLE, regular.store.snapshot.sites[site]!!.noScriptMode)
    }

    @Test fun noScriptGlobalSettingsSwitchLeavesAdBlockUnchanged() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            val activity = controller.get()
            val profile = BrowserPrivacy.profile(activity, false)
            val adBlock = profile.store.snapshot.global.adBlockEnabledByDefault
            val toggle = activity.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchEnableNoScript)
            assertFalse(toggle.isChecked)
            toggle.isChecked = true
            assertTrue(profile.store.snapshot.global.noScriptEnabledByDefault)
            assertEquals(adBlock, profile.store.snapshot.global.adBlockEnabledByDefault)
            toggle.isChecked = false
            assertFalse(profile.store.snapshot.global.noScriptEnabledByDefault)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun requestGateCombinesIndependentDenialsAndSiteOffBypassesOnlyItsEngine() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val url = "https://publisher.example/watch"
            MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }.invoke(activity, url)
            val web = activity.findViewById<WebView>(R.id.webView)
            com.squirrelly.slimbrowser.testutil.awaitMainCondition { web.url == url }
            val profile = BrowserPrivacy.profile(activity, false)
            val site = SiteKey.fromUrl(url)!!
            val tab = TabManager.getCurrentTab()!!.id
            val resource = Request("https://graph.facebook.com/player.js")
            profile.setNoScriptDefault(true)
            profile.requestTrace.start()
            val both = web.webViewClient.shouldInterceptRequest(web, resource)!!
            assertEquals("Blocked by AdBlock and NoScript", both.reasonPhrase)
            assertEquals(ContentPermission.BLOCK, profile.requestTrace.snapshot().entries.last().noScript!!.permission)
            profile.setAdBlockMode(site, tab, SiteMode.DISABLE, false)
            assertEquals("Blocked by NoScript", web.webViewClient.shouldInterceptRequest(web, resource)!!.reasonPhrase)
            profile.setNoScriptMode(site, tab, SiteMode.DISABLE, false)
            assertNull(web.webViewClient.shouldInterceptRequest(web, resource))
            val row = profile.observedResources.snapshot().rows.single { it.key.host.value == "graph.facebook.com" }
            assertEquals(3L, row.observed)
            assertEquals(1L, row.bothBlocked)
            assertEquals(2L, row.noScriptBlocked)
        } finally { controller.pause().stop().destroy() }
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
            assertEquals(1L, profile.adBlockDiagnostics.snapshot().getValue(AdBlockRequestReason.FILTER_RULE))
            profile.setAdBlockMode(SiteKey.fromUrl("https://publisher.example")!!, TabManager.getCurrentTab()!!.id, SiteMode.DISABLE, false)
            assertNull(client.shouldInterceptRequest(web, request))
            assertEquals(1L, profile.adBlockDiagnostics.snapshot().getValue(AdBlockRequestReason.DISABLED))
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

    @Test fun traceRecordsActualBlocksAndFirstPartyShadowChecksWithoutChangingDecisions() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val load = MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }
            load.invoke(activity, "https://publisher.example/watch?token=private")
            val web = activity.findViewById<WebView>(R.id.webView)
            val profile = BrowserPrivacy.profile(activity, false)
            profile.requestTrace.start()
            assertEquals(403, web.webViewClient.shouldInterceptRequest(web, Request("https://graph.facebook.com/player.js?auth=private"))!!.statusCode)
            val blocked = profile.requestTrace.snapshot().entries.single()
            assertEquals(AdBlockRequestReason.FILTER_RULE, blocked.reason)
            assertEquals(true, blocked.ruleBlocked)
            assertNotNull(blocked.source)
            load.invoke(activity, "https://graph.facebook.com/")
            assertNull(web.webViewClient.shouldInterceptRequest(web, Request("https://graph.facebook.com/player.js")))
            val exempt = profile.requestTrace.snapshot().entries.last()
            assertEquals(AdBlockRequestReason.FIRST_PARTY, exempt.reason)
            assertEquals(true, exempt.ruleBlocked)
            assertFalse(profile.requestTrace.snapshot().toString().contains("token="))
            assertFalse(profile.requestTrace.snapshot().toString().contains("auth="))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun traceDistinguishesQueuedAndAllowedNavigationWithoutChangingQueueBehavior() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }
                .invoke(activity, "https://publisher.example/watch")
            val web = activity.findViewById<WebView>(R.id.webView)
            val profile = BrowserPrivacy.profile(activity, false)
            profile.requestTrace.start()
            profile.setQueueAutomaticNavigations(true)
            assertTrue(web.webViewClient.shouldOverrideUrlLoading(web, Request("https://other.example/next?secret=yes", true)))
            assertEquals(TraceAction.NAVIGATION_QUEUED, profile.requestTrace.snapshot().entries.last().action)
            profile.setQueueAutomaticNavigations(false)
            assertFalse(web.webViewClient.shouldOverrideUrlLoading(web, Request("https://other.example/next", true)))
            assertEquals(TraceAction.NAVIGATION_ALLOWED, profile.requestTrace.snapshot().entries.last().action)
        } finally { controller.pause().stop().destroy() }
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
                    "@@||cdn.example/ads.js?allowed=1|\$script\n" +
                    "||publisher.example/ads/*\$script\n@@||publisher.example/ads/player.js\$script")))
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
                assertEquals(403, web.webViewClient.shouldInterceptRequest(web, Request("https://publisher.example/ads/banner.js"))!!.statusCode)
                assertNull(web.webViewClient.shouldInterceptRequest(web, Request("https://publisher.example/ads/player.js")))
                assertNull(web.webViewClient.shouldInterceptRequest(web, Request("https://publisher.example/player.js")))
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
