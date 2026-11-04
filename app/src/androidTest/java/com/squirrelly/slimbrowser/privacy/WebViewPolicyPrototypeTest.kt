package com.squirrelly.slimbrowser.privacy

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Real WebView, synthetic pages only. Not a production navigation/enforcement adapter. */
@RunWith(AndroidJUnit4::class)
class WebViewPolicyPrototypeTest {
    @Test fun disablingJavaScriptBeforeLoadPreventsInlineExecution() {
        assertEquals("not-run", load(jsEnabled = false, blockExternal = false).first)
    }

    @Test fun enablingJavaScriptAllowsInlineExecution() {
        assertEquals("inline-ran", load(jsEnabled = true, blockExternal = false).first)
    }

    @Test fun blockingExternalScriptsDoesNotBlockInlineScripts() {
        val result = load(jsEnabled = true, blockExternal = true)
        assertEquals("inline-ran", result.first)
        assertEquals("The synthetic external script must reach interception", 1, result.second)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun load(jsEnabled: Boolean, blockExternal: Boolean): Pair<String, Int> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val finished = CountDownLatch(1)
        val title = AtomicReference<String>()
        val externalRequests = AtomicInteger()
        val reference = AtomicReference<WebView>()
        instrumentation.runOnMainSync {
            val view = WebView(instrumentation.targetContext)
            reference.set(view)
            view.settings.javaScriptEnabled = jsEnabled
            view.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse {
                    // Return local content for every request; never contact a real host.
                    if (request?.url?.host == "cdn.example.test") externalRequests.incrementAndGet()
                    return WebResourceResponse("application/javascript", "UTF-8", ByteArrayInputStream(byteArrayOf()))
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    title.set(view.title)
                    finished.countDown()
                }
            }
            val external = if (blockExternal) "<script src='https://cdn.example.test/player.js'></script>" else ""
            view.loadDataWithBaseURL("https://publisher.example.test/",
                "<html><head><title>not-run</title>$external<script>document.title='inline-ran';</script></head><body>Policy prototype</body></html>",
                "text/html", "UTF-8", null)
        }
        try {
            assertTrue("Synthetic page must finish loading", finished.await(15, TimeUnit.SECONDS))
            return title.get() to externalRequests.get()
        } finally {
            instrumentation.runOnMainSync { reference.get().destroy() }
        }
    }
}
