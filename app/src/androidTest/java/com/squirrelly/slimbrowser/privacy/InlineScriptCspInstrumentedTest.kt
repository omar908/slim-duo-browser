package com.squirrelly.slimbrowser.privacy

import android.webkit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class InlineScriptCspInstrumentedTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val origin = "https://inline.csp.invalid"
    private val approved = "window.approved=true;window.unicode='日本語';"
    private fun main(block: () -> Unit) = instrument.runOnMainSync(block)
    @Test fun selectedBlockRunsBeforePageCodeWhileOtherBlocksHandlersAndFramesRemainDenied() {
        var supported = false; main { supported = DocumentStartCsp.available() }; assumeTrue(supported)
        lateinit var view: WebView
        lateinit var delivery: MainBrowserCsp
        var loaded = CountDownLatch(1)
        var expectedUrl = ""
        main {
            view = WebView(instrument.targetContext).apply { settings.javaScriptEnabled = true; settings.cacheMode = WebSettings.LOAD_NO_CACHE }
            delivery = MainBrowserCsp(view)
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView?, request: WebResourceRequest): WebResourceResponse {
                    val helper = request.url.path == "/helper.js"
                    val code = approved + if (request.url.path == "/changed") " " else ""
                    val body = if (helper) """window.fixtureExternal=true;if(window===top){window.reports={};addEventListener('message',e=>{if(e.data.host)reports[e.data.host]=e.data.allowed;});}else addEventListener('load',()=>top.postMessage({host:location.host,allowed:!!window.approved},'*'));"""
                    else """<!doctype html><script>$code</script><script>window.denied=true;</script>
                        <script type='application/json'>{"private":"not executable"}</script>
                        <script src='$origin/helper.js'></script><body onload='window.handler=true'>
                        ${if (request.url.path in listOf("/main", "/publisher", "/changed")) "<iframe src='$origin/frame'></iframe><iframe src='https://child.csp.invalid/frame'></iframe>" else ""}</body>"""
                    val headers = mutableMapOf("Cache-Control" to "no-store")
                    if (request.url.path == "/publisher") headers["Content-Security-Policy"] = "script-src 'none'"
                    return WebResourceResponse(if (helper) "application/javascript" else "text/html", "UTF-8", 200, "OK", headers, ByteArrayInputStream(body.toByteArray()))
                }
                override fun onPageFinished(v: WebView, url: String?) { if (url == expectedUrl && url == view.url) loaded.countDown() }
            }
        }
        fun js(code: String): String {
            val done = CountDownLatch(1); val result = AtomicReference<String>()
            main { view.evaluateJavascript(code) { result.set(it); done.countDown() } }
            assertTrue(done.await(5, TimeUnit.SECONDS)); return result.get()
        }
        fun load(path: String) {
            loaded = CountDownLatch(1); main { expectedUrl = origin + path; view.loadUrl(expectedUrl) }
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
        }
        fun flags() = JSONObject(JSONTokener(js("JSON.stringify({approved:!!window.approved,denied:!!window.denied,handler:!!window.handler,external:!!window.fixtureExternal})")).nextValue() as String)
        try {
            val site = SiteKey.fromUrl(origin)!!
            main { assertTrue(delivery.synchronize(mapOf(site to MainCspLevel.CUSTOM), custom = mapOf(site to CustomScriptPermissions(false, true, setOf(InlineScriptHash.of(approved)))))) }
            load("/main")
            val state = flags()
            assertTrue(state.getBoolean("approved")); assertTrue(state.getBoolean("external"))
            assertFalse(state.getBoolean("denied")); assertFalse(state.getBoolean("handler"))
            repeat(40) { if (js("Object.keys(window.reports||{}).length") != "2") Thread.sleep(50) }
            assertEquals("2", js("Object.keys(window.reports).length"))
            assertEquals("true", js("Object.values(window.reports).every(v=>v===false)"))
            val scanned = CountDownLatch(1); var catalog: InlineScriptCatalog? = null
            main { InlineScriptCatalog.scan(view) { catalog = it; scanned.countDown() } }
            assertTrue(scanned.await(5, TimeUnit.SECONDS))
            assertEquals(2, catalog!!.entries.size)
            assertTrue(catalog!!.entries.any { it.hash == InlineScriptHash.of(approved) })
            load("/changed"); assertFalse(flags().getBoolean("approved"))
            load("/publisher")
            val publisher = flags()
            assertFalse("Publisher must deny approved inline: $publisher", publisher.getBoolean("approved"))
            assertFalse("Publisher must deny external: $publisher", publisher.getBoolean("external"))
            main { assertTrue(delivery.synchronize(emptyMap())) }
            load("/main")
            val reset = flags()
            assertTrue(reset.getBoolean("approved")); assertTrue(reset.getBoolean("denied")); assertTrue(reset.getBoolean("handler"))
        } finally { main { delivery.close(); view.destroy() } }
    }
}
