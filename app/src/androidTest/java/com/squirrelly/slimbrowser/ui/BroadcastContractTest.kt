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
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Exercise real WebView callbacks without depending on public sites or Internet latency. */
@RunWith(AndroidJUnit4::class)
class BroadcastContractTest {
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

    private fun listen(action: String, url: String, received: (Intent) -> Unit): CountDownLatch {
        val latch = CountDownLatch(1)
        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getStringExtra(MainActivity.EXTRA_URL) == url) { received(intent); latch.countDown() }
            }
        }
        // Preserve the public broadcast-contract listener behavior from the legacy test.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_EXPORTED)
        return latch
    }
    private fun loadFixture() = activityRule.scenario.onActivity { activity ->
        val web = activity.findViewById<WebView>(com.squirrelly.slimbrowser.R.id.webView)
        val delegate = web.webViewClient
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse =
                WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream("<html><head><title>Broadcast fixture</title></head><body>Ready</body></html>".toByteArray()))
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
    @Test fun page_loading_broadcast_is_received_with_url_extra() {
        var received: Intent? = null
        val latch = listen(MainActivity.ACTION_PAGE_LOADING, fixture) { received = it }
        loadFixture()
        assertTrue("PAGE_LOADING for the fixture", latch.await(10, TimeUnit.SECONDS))
        assertEquals(fixture, received!!.getStringExtra(MainActivity.EXTRA_URL))
    }
    @Test fun page_finished_broadcast_carries_url_title_and_timestamp() {
        var received: Intent? = null
        val latch = listen(MainActivity.ACTION_PAGE_FINISHED, fixture) { received = it }
        loadFixture()
        assertTrue("PAGE_FINISHED for the fixture", latch.await(10, TimeUnit.SECONDS))
        assertEquals(fixture, received!!.getStringExtra(MainActivity.EXTRA_URL))
        assertNotNull(received!!.getStringExtra(MainActivity.EXTRA_TITLE))
        assertTrue(received!!.getLongExtra(MainActivity.EXTRA_TIMESTAMP, -1) > 0)
    }
    @Test fun page_failed_broadcast_is_received_for_unreachable_url() {
        // A closed loopback port fails immediately; no external host or long TCP timeout.
        val url = "http://127.0.0.1:1/broadcast-failure"
        var received: Intent? = null
        val latch = listen(MainActivity.ACTION_PAGE_FAILED, url) { received = it }
        activityRule.scenario.onActivity { it.findViewById<WebView>(com.squirrelly.slimbrowser.R.id.webView).loadUrl(url) }
        assertTrue("PAGE_FAILED for the refused local connection", latch.await(10, TimeUnit.SECONDS))
        assertEquals(url, received!!.getStringExtra(MainActivity.EXTRA_URL))
    }
}
