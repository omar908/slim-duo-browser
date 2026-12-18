package com.squirrelly.slimbrowser.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.data.BrowserContentCache
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList

/** Exercise real WebView callbacks without depending on public sites or Internet latency. */
@RunWith(AndroidJUnit4::class)
class PageContentPrivacyInstrumentedTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val activityRule = ActivityScenarioRule<MainActivity>(
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("about:blank")))
    private var receiver: BroadcastReceiver? = null
    private val fixture = "https://broadcast.example.test/page"

    @Before fun initialNavigationSettles() {
        val deadline = android.os.SystemClock.uptimeMillis() + 15_000
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            var ready = false
            activityRule.scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(com.squirrelly.slimbrowser.R.id.webView)
                ready = web.url == "about:blank" && web.progress == 100
            }
            if (ready) return
            Thread.sleep(50)
        }
        fail("Initial blank navigation did not settle")
    }
    @After fun tearDown() { receiver?.let(context::unregisterReceiver); receiver = null }

    private fun loadFixture() = activityRule.scenario.onActivity { activity ->
        val web = activity.findViewById<WebView>(com.squirrelly.slimbrowser.R.id.webView)
        val delegate = web.webViewClient
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse =
                WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(
                    """<html><head><title>Private page fixture</title></head>
                       <body><a href="/next">Next article</a></body></html>""".toByteArray()
                ))
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                delegate.onPageStarted(view, url, favicon)
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                delegate.onPageFinished(view, url)
            }
            override fun onPageCommitVisible(view: WebView?, url: String?) = delegate.onPageCommitVisible(view, url)
        }
        web.loadUrl(fixture)
    }
    @Test fun navigationPopulatesInternalLinksWithoutBroadcastingPageData() {
        val events = CopyOnWriteArrayList<String>()
        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getStringExtra("url") == fixture) intent.action?.let(events::add)
            }
        }
        val filter = IntentFilter().apply {
            addAction("com.squirrelly.slimbrowser.PAGE_LOADING")
            addAction("com.squirrelly.slimbrowser.PAGE_FINISHED")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        loadFixture()
        val deadline = android.os.SystemClock.uptimeMillis() + 15_000
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            var ready = false
            activityRule.scenario.onActivity {
                ready = BrowserContentCache.metadata.url == fixture &&
                    BrowserContentCache.links.any { it.href == "https://broadcast.example.test/next" }
            }
            if (ready) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertTrue("Page events escaped the browser: $events", events.isEmpty())
                return
            }
            Thread.sleep(50)
        }
        fail("The page and its link did not reach the internal cache")
    }
}
