package com.squirrelly.slimbrowser.privacy

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.*
import androidx.webkit.WebViewCompat
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Offline main-browser delivery experiment. Never attached to a browsing WebView or profile. */
class DocumentStartCspProbe(context: Context, private val complete: (CspProbeResult) -> Unit) : ScriptPolicyProbe {
    override val view = WebView(context)
    private val timer = Handler(Looper.getMainLooper())
    private var session: DocumentStartCsp? = null
    private var closed = false
    private var finished = false
    private var index = -1
    private var sequence = 0
    private var polling = false
    private var activeUrl = ""
    private val requests = ConcurrentHashMap<String, AtomicInteger>()
    private val results = mutableListOf<String>()
    private data class Case(val label: String, val restricted: Boolean, val publisherDenies: Boolean = false,
                            val reportOnly: Boolean = false, val frames: Boolean = false)
    private val cases = listOf(
        Case("Unrestricted control", false),
        Case("Earliest inline, handlers, sources, eval and blob worker", true),
        Case("Repeated navigation", true),
        Case("Same- and cross-origin child documents", true, frames = true),
        Case("Publisher denial remains stronger", true, publisherDenies = true),
        Case("Report-only stays report-only", true, reportOnly = true),
        Case("Unrestricted after handler removal", false))
    private val plan = StrictScriptPolicy.propose(ContentPolicySnapshot(
        GlobalContentPolicy(noScriptEnabledByDefault = true), mapOf(SiteKey.fromUrl(PUBLISHER)!! to SiteContentPolicy(
            resourceOverrides = mapOf(ResourcePermissionKey(ResourceHost.from(TRUSTED)!!, ControlledContent.SCRIPT) to ContentPermission.ALLOW)))),
        BrowserPageContext("synthetic", PUBLISHER))

    init {
        view.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = false; allowFileAccess = false; allowContentAccess = false
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                val path = request.url.path.orEmpty()
                requests.getOrPut(request.url.host.orEmpty() + path) { AtomicInteger() }.incrementAndGet()
                val scenario = request.url.getQueryParameter("case")?.toIntOrNull()?.let { cases.getOrNull(it) }
                val headers = mutableMapOf("Cache-Control" to "no-store")
                var mime = "text/html"
                val body = when {
                    request.url.host == TRUSTED && path == "/trusted.js" -> { mime = "application/javascript"; trustedScript }
                    request.url.host == UNTRUSTED && path == "/untrusted.js" -> { mime = "application/javascript"; "window.untrustedRan=true;" }
                    request.url.host in setOf(PUBLISHER_HOST, FRAME_HOST) && path == "/worker.js" -> {
                        mime = "application/javascript"; "postMessage('worker-ran');"
                    }
                    request.url.host in setOf(PUBLISHER_HOST, FRAME_HOST) && path in setOf("/page", "/child") -> {
                        if (scenario?.publisherDenies == true) headers["Content-Security-Policy"] = "script-src 'none'"
                        if (scenario?.reportOnly == true) headers["Content-Security-Policy-Report-Only"] = "script-src 'none'"
                        fixture(scenario?.frames == true && path == "/page", request.url.getQueryParameter("case").orEmpty())
                    }
                    else -> { mime = "text/plain"; "" } // Never fall through to native networking.
                }
                return WebResourceResponse(mime, "UTF-8", 200, "OK", headers, ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)))
            }
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest): Boolean =
                request.url.scheme != "https" || request.url.host !in setOf(PUBLISHER_HOST, FRAME_HOST)
            override fun onPageFinished(view: WebView, url: String?) {
                if (!closed && !finished && url == activeUrl && !polling) { polling = true; poll(sequence, 0) }
            }
        }
    }

    override fun start() {
        check(index == -1 && !closed)
        if (!DocumentStartCsp.available()) {
            finish(false, "UNAVAILABLE: this WebView does not support document-start injection. No late fallback was used."); return
        }
        timer.postDelayed({ finish(false, "TIMEOUT: document-start CSP did not complete all controlled cases.") }, 30_000)
        next()
    }

    private fun next() {
        if (closed || finished) return
        index++
        if (index == cases.size) { finish(true, "Document-start CSP passed all ${cases.size} controlled cases."); return }
        val scenario = cases[index]
        requests.clear(); polling = false; sequence++
        if (scenario.restricted && session == null) {
            try {
                session = DocumentStartCsp.install(view,
                    mapOf(SiteKey.fromUrl(PUBLISHER)!! to plan, SiteKey.fromUrl("https://$FRAME_HOST")!! to plan))
                if (session == null) {
                    finish(false, "UNAVAILABLE: document-start registration is unavailable."); return
                }
            } catch (failure: RuntimeException) {
                finish(false, "FAIL: document-start registration failed (${failure.javaClass.simpleName})."); return
            }
        } else if (!scenario.restricted) {
            session?.close(); session = null
        }
        activeUrl = "$PUBLISHER/page?case=$index"
        view.loadUrl(activeUrl)
    }

    private fun poll(run: Int, attempt: Int) {
        if (closed || finished || run != sequence) return
        val scenario = cases[index]
        view.evaluateJavascript(snapshot) { raw ->
            if (closed || finished || run != sequence) return@evaluateJavascript
            val value = try { JSONObject(JSONTokener(raw ?: "null").nextValue() as? String ?: "{}") } catch (_: Exception) { JSONObject() }
            if (matches(value, scenario)) {
                results += "PASS · ${scenario.label}"
                if (scenario.restricted && !scenario.publisherDenies) {
                    val fetches = requests["$UNTRUSTED/untrusted.js"]?.get() ?: 0
                    if (fetches > 0) results += "NOTE · $fetches untrusted fetch(es) observed; execution stayed blocked."
                }
                timer.post { next() }
            } else if (attempt >= 25) {
                finish(false, "FAIL · ${scenario.label}\nObserved: $value\nRequests: ${requests.entries.sortedBy { it.key }.joinToString { "${it.key}=${it.value.get()}" }}")
            } else timer.postDelayed({ poll(run, attempt + 1) }, 100)
        }
    }

    private fun matches(value: JSONObject, scenario: Case): Boolean {
        fun flag(name: String) = value.optBoolean(name)
        if (!flag("content") || !flag("complete")) return false
        if (scenario.publisherDenies) return flag("installed") && !flag("trusted") && !flag("early") && !flag("event") && !flag("untrusted")
        if (!flag("trusted")) return false
        if (!scenario.restricted) return flag("early") && flag("event") && flag("untrusted") && flag("dynamicInline") && flag("eval") && flag("worker")
        if (!flag("installed") || flag("early") || flag("event") || flag("untrusted") || flag("dynamicInline") || flag("eval") || flag("worker") || !flag("workerDenied")) return false
        // A speculative fetch is not execution. Always return the real fixture payload,
        // even for denied hosts, so request blocking cannot mask a failed execution policy.
        if (scenario.frames) {
            val frames = value.optJSONObject("frames") ?: return false
            for (host in listOf(PUBLISHER_HOST, FRAME_HOST)) {
                val child = frames.optJSONObject(host) ?: return false
                if (!child.optBoolean("installed") || !child.optBoolean("trusted") || !child.optBoolean("content") || !child.optBoolean("complete") ||
                    child.optBoolean("early") || child.optBoolean("event") || child.optBoolean("dynamicInline") ||
                    child.optBoolean("untrusted") || child.optBoolean("eval") || child.optBoolean("worker") || !child.optBoolean("workerDenied")) return false
            }
        }
        return true
    }

    private fun finish(passed: Boolean, detail: String) {
        if (closed || finished) return
        finished = true; timer.removeCallbacksAndMessages(null)
        session?.close(); session = null
        val provider = WebViewCompat.getCurrentWebViewPackage(view.context)
        complete(CspProbeResult(passed, (results + detail + "WebView: ${provider?.packageName ?: "unknown"} ${provider?.versionName.orEmpty()}").joinToString("\n")))
    }
    override fun close() {
        if (closed) return
        closed = true; timer.removeCallbacksAndMessages(null); session?.close(); session = null
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        view.stopLoading(); view.destroy()
    }

    companion object {
        private const val PUBLISHER_HOST = "publisher.csp.example.invalid"
        private const val FRAME_HOST = "frame.csp.example.invalid"
        private const val TRUSTED = "trusted.csp.example.invalid"
        private const val UNTRUSTED = "untrusted.csp.example.invalid"
        private const val PUBLISHER = "https://$PUBLISHER_HOST"
        private val snapshot = """JSON.stringify({installed:!!(window.__slimDocumentStartCsp&&window.__slimDocumentStartCsp.installed),
            early:!!window.earlyRan,event:!!window.eventRan,trusted:!!window.trustedRan,untrusted:!!window.untrustedRan,
            dynamicInline:!!window.dynamicInlineRan,eval:!!window.evalRan,worker:!!window.workerRan,workerDenied:!!window.workerDenied,
            complete:document.readyState==='complete',content:!!document.getElementById('fixture-content'),frames:window.frameResults||{},
            injection:window.__slimDocumentStartCsp||null})""".trimIndent()
        private val trustedScript = """
            window.trustedRan=true; window.frameResults={};
            try { eval('window.evalRan=true'); } catch(e) {}
            var workerUrl;
            try { workerUrl=URL.createObjectURL(new Blob(["postMessage('worker-ran')"],{type:'application/javascript'}));
              var w=new Worker(workerUrl); w.onmessage=function(){window.workerRan=true;w.terminate();URL.revokeObjectURL(workerUrl);};
              w.onerror=function(){window.workerDenied=true;URL.revokeObjectURL(workerUrl);};
            } catch(e) { window.workerDenied=true;if(workerUrl)URL.revokeObjectURL(workerUrl); }
            window.addEventListener('message',function(e){
              if (e.origin==='https://$PUBLISHER_HOST'||e.origin==='https://$FRAME_HOST') {
                if(e.data&&e.data.kind==='fixture-frame') window.frameResults[e.data.host]=e.data.report;
              }
            });
            document.addEventListener('DOMContentLoaded',function(){
              var s=document.createElement('script');s.textContent='window.dynamicInlineRan=true';document.body.appendChild(s);
              if(window!==window.top) setTimeout(function(){parent.postMessage({kind:'fixture-frame',host:location.hostname,report:JSON.parse($snapshot)},'$PUBLISHER');},250);
            });
        """.trimIndent()
        private fun fixture(frames: Boolean, case: String) = """<!doctype html><script>window.earlyRan=true;</script>
            <html><head><title>CSP delivery fixture</title><script src="https://$TRUSTED/trusted.js"></script>
            <script src="https://$UNTRUSTED/untrusted.js"></script></head>
            <body onload="window.eventRan=true"><p id="fixture-content">Offline document-start CSP experiment. No browsing data is used.</p>
            ${if (frames) "<iframe src='$PUBLISHER/child?case=$case'></iframe><iframe src='https://$FRAME_HOST/child?case=$case'></iframe>" else ""}</body></html>"""
    }
}
