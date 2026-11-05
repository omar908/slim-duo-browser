package com.squirrelly.slimbrowser.privacy

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.MainActivity
import com.squirrelly.slimbrowser.network.NetworkManager
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicReference

/** Runs the actual Activity's navigation callbacks/settings against synthetic HTTPS pages. */
@RunWith(AndroidJUnit4::class)
class NoScriptNavigationInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java, false, false)
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val blocked = "https://blocked.example.test/page"
    private val allowed = "https://allowed.example.test/page"

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun invoke(activity: MainActivity, method: String, type: Class<*>, value: Any) {
        MainActivity::class.java.getDeclaredMethod(method, type).apply { isAccessible = true }.invoke(activity, value)
    }
    private fun await(view: WebView, url: String, scripts: Boolean) {
        val failure = AtomicReference<String>()
        repeat(150) {
            var ready = false
            main {
                val title = view.title.orEmpty()
                failure.set("url=${view.url}, title=$title, scripts=${view.settings.javaScriptEnabled}")
                ready = view.url == url && view.settings.javaScriptEnabled == scripts &&
                    (if (scripts) title.contains("inline") && title.contains("external") && title.contains("event") && title.contains("frame") else title == "not-run")
            }
            if (ready) return
            Thread.sleep(100)
        }
        fail("Synthetic navigation did not settle: ${failure.get()}")
    }

    private fun fixture(test: (MainActivity, WebView, PrivacyProfile) -> Unit) {
        val context = instrumentation.targetContext
        val tabPrefs = context.getSharedPreferences("slimbrowser_tabs", Context.MODE_PRIVATE)
        val originalTabs = tabPrefs.getString("open_tabs", null)
        val originalIndex = tabPrefs.getInt("current_tab_index", 0)
        val profile = AtomicReference<PrivacyProfile>()
        var original: ContentPolicySnapshot? = null
        var queue = true
        val dns = NetworkManager.getSelectedDns(context)
        val activity = rule.launchActivity(Intent(context, MainActivity::class.java).setData(Uri.parse("about:blank")))
        val web = activity.findViewById<WebView>(R.id.webView)
        try {
            // Wait for the initial app navigation so it cannot replace a fixture page later.
            var initialReady = false
            for (attempt in 0 until 300) {
                var ready = false
                main { ready = web.url == "about:blank" && web.progress == 100 }
                if (ready) { initialReady = true; break }
                Thread.sleep(100)
            }
            assertTrue("Initial navigation must finish before fixture installation", initialReady)
            instrumentation.waitForIdleSync()
            main {
                val p = BrowserPrivacy.profile(context, false)
                profile.set(p); original = p.store.snapshot; queue = p.queueAutomaticNavigations
                p.setQueueAutomaticNavigations(false)
                NetworkManager.setSelectedDns(context, "System Default")
                p.setAdBlockDefault(false)
                p.setNoScriptDefault(true)
                p.setNoScriptMode(SiteKey.fromUrl(allowed)!!, null, SiteMode.DISABLE, false)
                val delegate = web.webViewClient
                web.settings.cacheMode = WebSettings.LOAD_NO_CACHE
                web.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                        val uri = request.url
                        android.util.Log.i("NoScriptFixture", "request=${uri.host}${uri.path}")
                        assertTrue("Fixture must never contact real hosts", uri.host!!.endsWith(".example.test"))
                        delegate.shouldInterceptRequest(view, request)?.let { return it }
                        val body = when {
                            uri.path == "/external.js" -> "document.title += '-external';"
                            uri.path == "/child" -> "<script>parent.document.title += '-frame';</script>"
                            uri.path == "/redirect" -> "<html><head><title>redirect-not-run</title></head><body><script>document.title='redirect-script-ran'; setTimeout(function(){location.replace('$blocked');}, 100);</script></body></html>"
                            else -> """<html><head><title>not-run</title><script>document.title='inline';</script><script src='/external.js'></script></head><body onload="document.title += '-event'"><iframe src='/child'></iframe><a href='$allowed'>Allow page</a></body></html>"""
                        }
                        return WebResourceResponse(if (uri.path == "/external.js") "application/javascript" else "text/html",
                            "UTF-8", ByteArrayInputStream(body.toByteArray()))
                    }
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val result = delegate.shouldOverrideUrlLoading(view, request)
                        android.util.Log.i("NoScriptFixture", "override=${request?.url} cancel=$result scripts=${view?.settings?.javaScriptEnabled}")
                        return result
                    }
                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        delegate.onPageStarted(view, url, favicon)
                        android.util.Log.i("NoScriptFixture", "start=$url scripts=${view?.settings?.javaScriptEnabled}")
                    }
                    override fun onPageFinished(view: WebView?, url: String?) = delegate.onPageFinished(view, url)
                    override fun onPageCommitVisible(view: WebView?, url: String?) = delegate.onPageCommitVisible(view, url)
                }
            }
            test(activity, web, profile.get())
        } finally {
            main {
                original?.let { snapshot ->
                    val p = profile.get()
                    // Restore fixture policy changes without affecting unrelated saved sites.
                    for (site in (p.store.snapshot.sites.keys + snapshot.sites.keys))
                        p.store.setSite(site, snapshot.sites[site] ?: SiteContentPolicy())
                    p.store.setGlobal(snapshot.global)
                    p.setQueueAutomaticNavigations(queue)
                    NetworkManager.setSelectedDns(context, dns.name, dns.url)
                }
            }
            rule.finishActivity()
            val edit = tabPrefs.edit().putInt("current_tab_index", originalIndex)
            if (originalTabs == null) edit.remove("open_tabs") else edit.putString("open_tabs", originalTabs)
            edit.commit()
        }
    }

    @Test fun wholePageDenialCoversInlineExternalEventsAndFrames_thenSiteOffReloadRestoresScripts() = fixture { activity, web, profile ->
        main { invoke(activity, "loadBrowserUrl", String::class.java, blocked) }
        await(web, blocked, false)
        main {
            profile.setNoScriptMode(SiteKey.fromUrl(blocked)!!, null, SiteMode.DISABLE, false)
            MainActivity::class.java.getDeclaredMethod("reloadBrowserPage").apply { isAccessible = true }.invoke(activity)
        }
        await(web, blocked, true)
    }

    @Test fun scriptRedirectResolvesDestinationBeforeItsInlineScript() = fixture { activity, web, _ ->
        main { invoke(activity, "loadBrowserUrl", String::class.java, "https://allowed.example.test/redirect") }
        await(web, blocked, false)
    }

    @Test fun settingsNoticeReloadsRealPageWithoutClosingTheModule() = fixture { activity, web, _ ->
        main { invoke(activity, "loadBrowserUrl", String::class.java, blocked) }
        await(web, blocked, false)
        lateinit var sheet: com.google.android.material.bottomsheet.BottomSheetDialog
        main {
            activity.findViewById<android.view.View>(R.id.btnPanelSettings).performClick()
            sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
                .get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            sheet.findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchEnableNoScript)!!.isChecked = false
        }
        instrumentation.waitForIdleSync()
        main {
            assertEquals(android.view.View.VISIBLE, sheet.findViewById<android.view.View>(R.id.settings_reload_notice)!!.visibility)
            assertFalse("Changing the control must not reload or enable scripts yet", web.settings.javaScriptEnabled)
            sheet.findViewById<android.view.View>(R.id.settings_reload_now)!!.performClick()
        }
        await(web, blocked, true)
        main {
            assertTrue("Top page should reload without leaving Settings", sheet.isShowing)
            assertEquals(android.view.View.GONE, sheet.findViewById<android.view.View>(R.id.settings_reload_notice)!!.visibility)
            sheet.dismiss()
        }
        instrumentation.waitForIdleSync()
    }

    @Test fun backAndForwardReapplyEachOriginsScriptPolicy() = fixture { activity, web, _ ->
        main { invoke(activity, "loadBrowserUrl", String::class.java, allowed) }
        await(web, allowed, true)
        main { invoke(activity, "loadBrowserUrl", String::class.java, blocked) }
        await(web, blocked, false)
        main { invoke(activity, "navigateBrowserHistory", Int::class.javaPrimitiveType!!, -1) }
        await(web, allowed, true)
        main { invoke(activity, "navigateBrowserHistory", Int::class.javaPrimitiveType!!, 1) }
        await(web, blocked, false)
    }

    @Test fun externalHostBlockDoesNotClaimToBlockInlineScripts_andAllowRestoresTheRequest() = fixture { activity, web, profile ->
        val site = SiteKey.fromUrl(blocked)!!
        val host = ResourceHost.from("blocked.example.test")!!
        main {
            profile.setNoScriptMode(site, null, SiteMode.ENABLE, false)
            profile.setContentPermission(site, null, ControlledContent.SCRIPT, ContentPermission.ALLOW, false)
            profile.setContentPermission(site, null, ControlledContent.SCRIPT, ContentPermission.BLOCK, false, host)
            invoke(activity, "loadBrowserUrl", String::class.java, blocked)
        }
        var settled = false
        for (attempt in 0 until 150) {
            main { settled = web.progress == 100 && web.title.orEmpty().contains("event") }
            if (settled) break
            Thread.sleep(100)
        }
        assertTrue(settled)
        main {
            assertTrue(web.title!!.contains("inline"))
            assertFalse(web.title!!.contains("external"))
            val rows = profile.observedResources.snapshot().rows
            assertTrue(rows.any { it.key.type == FilterResourceType.SCRIPT && it.noScriptBlocked > 0 })
            profile.setContentPermission(site, null, ControlledContent.SCRIPT, ContentPermission.ALLOW, false, host)
            MainActivity::class.java.getDeclaredMethod("reloadBrowserPage").apply { isAccessible = true }.invoke(activity)
        }
        await(web, blocked, true)
    }
}
