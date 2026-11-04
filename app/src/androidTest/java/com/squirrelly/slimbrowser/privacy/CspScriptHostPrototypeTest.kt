package com.squirrelly.slimbrowser.privacy

import android.webkit.*
import com.squirrelly.slimbrowser.network.WebResponseHeaders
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
    @Test fun responseCspAllowsTrustedExternalScriptWhileDenyingInlineEventsAndOtherHosts() =
        runProbe(emptyList(), "trusted-only", 1)
    @Test fun publisherDenyCannotBeWeakenedByAnAppHostAllowance() =
        runProbe(listOf("Content-Security-Policy" to "script-src 'none'"), "not-run", 0)
    @Test fun differentlyCasedPublisherPoliciesStillAllApply() =
        runProbe(listOf("Content-Security-Policy" to "script-src https://trusted.example.test", "content-security-policy" to "script-src 'none'"), "not-run", 0)
    @Test fun reportOnlyPolicyIsNotPromotedToEnforcement() =
        runProbe(listOf("Content-Security-Policy-Report-Only" to "script-src 'none'"), "trusted-only", 1)

    private fun runProbe(publisherHeaders: List<Pair<String, String>>, expected: String, trustedCount: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val reference = AtomicReference<WebView>()
        val title = AtomicReference<String>()
        val trusted = AtomicInteger()
        val untrusted = AtomicInteger()
        val workers = AtomicInteger()
        val page = BrowserPageContext("test", "https://publisher.example.test/csp-probe")
        val plan = StrictScriptPolicy.propose(ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true),
            mapOf(SiteKey.fromUrl(page.url!!)!! to SiteContentPolicy(resourceOverrides = mapOf(
                ResourcePermissionKey(ResourceHost.from("trusted.example.test")!!, ControlledContent.SCRIPT) to ContentPermission.ALLOW)))), page)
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
                        "trusted.example.test" -> { trusted.incrementAndGet(); body = "document.title=window.inlineRan ? 'inline-ran' : 'trusted-only'; try { new Worker('/worker.js'); } catch(e) {}"; mime = "application/javascript"; headers = emptyMap() }
                        "untrusted.example.test" -> { untrusted.incrementAndGet(); body = "document.title='untrusted-ran';"; mime = "application/javascript"; headers = emptyMap() }
                        else -> {
                            body = when (request.url.path) {
                                "/child" -> "<html><script>parent.document.title='frame-inline-ran';</script></html>"
                                "/worker.js" -> { workers.incrementAndGet(); "postMessage('worker-ran');" }
                                else -> """<html><head><title>not-run</title><script>window.inlineRan=true;document.title='inline-ran';</script><script src='https://trusted.example.test/allowed.js'></script><script src='https://untrusted.example.test/denied.js'></script></head><body onload="document.title='event-ran'"><iframe src='/child'></iframe>CSP probe</body></html>"""
                            }
                            mime = if (request.url.path == "/worker.js") "application/javascript" else "text/html"
                            headers = WebResponseHeaders.withEnforcedPolicy(publisherHeaders + ("Cache-Control" to "no-store"), requireNotNull(plan.csp))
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
            assertEquals(expected, title.get())
            assertEquals(trustedCount, trusted.get())
            assertEquals(0, untrusted.get())
            assertEquals(0, workers.get())
        } finally { instrumentation.runOnMainSync { reference.get().destroy() } }
    }
}
