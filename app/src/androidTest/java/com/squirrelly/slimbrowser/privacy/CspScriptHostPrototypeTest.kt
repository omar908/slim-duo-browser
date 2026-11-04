package com.squirrelly.slimbrowser.privacy

import android.webkit.*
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

/** Research only: CSP delivery in controlled responses, not a production page proxy. */
@RunWith(AndroidJUnit4::class)
class CspScriptHostPrototypeTest {
    @Test fun responseCspAllowsTrustedExternalScriptWhileDenyingInlineEventsAndOtherHosts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val reference = AtomicReference<WebView>()
        val title = AtomicReference<String>()
        val trusted = AtomicInteger()
        val untrusted = AtomicInteger()
        val finished = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val view = WebView(instrumentation.targetContext)
            reference.set(view)
            view.settings.javaScriptEnabled = true
            view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                    val host = request.url.host
                    val body: String
                    val headers: Map<String, String>
                    val mime: String
                    when (host) {
                        "trusted.example.test" -> { trusted.incrementAndGet(); body = "document.title='trusted-only';"; mime = "application/javascript"; headers = emptyMap() }
                        "untrusted.example.test" -> { untrusted.incrementAndGet(); body = "document.title='untrusted-ran';"; mime = "application/javascript"; headers = emptyMap() }
                        else -> {
                            body = """<html><head><title>not-run</title><script>document.title='inline-ran';</script><script src='https://trusted.example.test/allowed.js'></script><script src='https://untrusted.example.test/denied.js'></script></head><body onload="document.title='event-ran'">CSP probe</body></html>"""
                            mime = "text/html"
                            headers = mapOf("Content-Security-Policy" to "script-src https://trusted.example.test; object-src 'none'; base-uri 'none'", "Cache-Control" to "no-store")
                        }
                    }
                    return WebResourceResponse(mime, "UTF-8", 200, "OK", headers, ByteArrayInputStream(body.toByteArray()))
                }
                override fun onPageFinished(view: WebView, url: String?) { title.set(view.title); finished.countDown() }
            }
            view.loadUrl("https://publisher.example.test/csp-probe")
        }
        try {
            assertTrue(finished.await(15, TimeUnit.SECONDS))
            assertEquals("trusted-only", title.get())
            assertEquals(1, trusted.get())
            assertEquals(0, untrusted.get())
        } finally { instrumentation.runOnMainSync { reference.get().destroy() } }
    }
}
