package com.squirrelly.slimbrowser.privacy

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.*
import com.squirrelly.slimbrowser.network.WebResponseHeaders
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

data class CspProbeResult(val passed: Boolean, val message: String)

interface ScriptPolicyProbe : AutoCloseable {
    val view: WebView
    fun start()
}

/** Synthetic offline probe. Never attaches to a browsing WebView or trusts user page content. */
class CspScriptProbe(context: Context, private val complete: (CspProbeResult) -> Unit) : ScriptPolicyProbe {
    override val view = WebView(context)
    private val handler = Handler(Looper.getMainLooper())
    private val trusted = AtomicInteger()
    private val untrusted = AtomicInteger()
    private var closed = false
    private var finished = false
    private val url = "https://publisher.example.invalid/csp-probe"
    private val plan = StrictScriptPolicy.propose(ContentPolicySnapshot(
        GlobalContentPolicy(noScriptEnabledByDefault = true), mapOf(SiteKey.fromUrl(url)!! to SiteContentPolicy(
            resourceOverrides = mapOf(ResourcePermissionKey(ResourceHost.from("trusted.example.invalid")!!, ControlledContent.SCRIPT) to ContentPermission.ALLOW)))) ,
        BrowserPageContext("probe", url))

    init {
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = false
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                // Every URL gets a local response, including unexpected targets. No native fallback.
                val body: String
                val mime: String
                val headers: Map<String, String>
                when (request.url.host) {
                    "trusted.example.invalid" -> { trusted.incrementAndGet(); body = "document.title=window.inlineRan ? 'inline-ran' : 'trusted-only';"; mime = "application/javascript"; headers = mapOf("Cache-Control" to "no-store") }
                    "untrusted.example.invalid" -> { untrusted.incrementAndGet(); body = "document.title='untrusted-ran';"; mime = "application/javascript"; headers = mapOf("Cache-Control" to "no-store") }
                    "publisher.example.invalid" -> {
                        body = """<html><head><title>not-run</title><script>window.inlineRan=true;document.title='inline-ran';</script><script src='https://trusted.example.invalid/allowed.js'></script><script src='https://untrusted.example.invalid/denied.js'></script></head><body onload="document.title='event-ran'">Synthetic script policy check. No website data is used.</body></html>"""
                        mime = "text/html"
                        val gate = CspDelivery.check(CspDeliveryPath.CONTROLLED_RESPONSE, request.method, 200, url, url, true)
                        check(gate.available)
                        headers = WebResponseHeaders.withEnforcedPolicy(listOf("Cache-Control" to "no-store"), requireNotNull(plan.csp))
                    }
                    else -> { body = ""; mime = "text/plain"; headers = mapOf("Cache-Control" to "no-store") }
                }
                return WebResourceResponse(mime, "UTF-8", 200, "OK", headers, ByteArrayInputStream(body.toByteArray()))
            }
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
            override fun onPageFinished(view: WebView, url: String?) {
                if (url != this@CspScriptProbe.url || finished || closed) return
                val passed = view.title == "trusted-only" && trusted.get() == 1 && untrusted.get() == 0
                finish(CspProbeResult(passed, if (passed) "Controlled-response CSP passed: trusted external script ran; inline, event-handler and untrusted-host scripts were denied."
                    else "Controlled-response CSP check failed on this WebView. Strict browsing permissions remain unavailable."))
            }
        }
    }
    override fun start() {
        check(!closed && !finished)
        handler.postDelayed({ finish(CspProbeResult(false, "Script policy check timed out. Strict browsing permissions remain unavailable.")) }, 10_000)
        view.loadUrl(url)
    }
    private fun finish(result: CspProbeResult) {
        if (closed || finished) return
        finished = true; handler.removeCallbacksAndMessages(null); complete(result)
    }
    override fun close() {
        if (closed) return
        closed = true; handler.removeCallbacksAndMessages(null)
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        view.stopLoading(); view.destroy()
    }
}
