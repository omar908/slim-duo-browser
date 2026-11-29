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
class MainBrowserCspInstrumentedTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val a = "https://owner.csp.invalid"
    private val b = "https://other.csp.invalid"
    private val site = SiteKey.fromUrl(a)!!
    private lateinit var view: WebView
    private lateinit var delivery: MainBrowserCsp
    private var waitForUrl = ""
    private var loaded = CountDownLatch(1)

    private fun withBrowser(test: () -> Unit) {
        var supported = false
        instrument.runOnMainSync { supported = DocumentStartCsp.available() }
        assumeTrue(supported)
        instrument.runOnMainSync {
            view = WebView(instrument.targetContext)
            view.settings.javaScriptEnabled = true
            view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            delivery = MainBrowserCsp(view)
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                    val path = request.url.path
                    val script = path == "/trusted.js" || path == "/foreign.js" || path == "/selected-helper.js"
                    val body = when (path) {
                        "/trusted.js" -> """window.trusted=true;
                            try{eval('window.evaluated=true')}catch(e){}
                            if(window===top){window.reports={};addEventListener('message',function(e){if(e.data&&e.data.fixture)window.reports[e.data.host]=e.data.value;});}
                            else addEventListener('load',function(){setTimeout(function(){if(window.helper)return;top.postMessage({fixture:true,host:location.host,value:{early:!!window.early,foreign:!!window.foreign,trusted:!!window.trusted,denied:!!window.denied}},'*');},50);});
                        """.trimIndent()
                        "/foreign.js" -> if (request.url.host == "sub.other.csp.invalid") "window.denied=true" else "window.foreign=true"
                        "/selected-helper.js" -> """window.helper=true;try{eval('window.evaluated=true')}catch(e){}
                            if(window===top){window.reports={};addEventListener('message',function(e){if(e.data&&e.data.fixture)window.reports[e.data.host]=e.data.value;});}
                            else addEventListener('load',function(){setTimeout(function(){top.postMessage({fixture:true,host:location.host,value:{early:!!window.early,event:!!window.event,trusted:!!window.trusted,foreign:!!window.foreign,helper:!!window.helper}},'*');},50);});
                        """.trimIndent()
                        else -> """<!doctype html><script>window.early=true;${if(path == "/redirect") "location.replace('$a/frames')" else ""}</script>
                            <html><head><script src='$a/trusted.js'></script><script src='$b/foreign.js'></script><script src='https://sub.other.csp.invalid/foreign.js'></script>
                            ${if (path in setOf("/customframes", "/customsame", "/customchild", "/customnested")) "<script src='$b/selected-helper.js'></script>" else ""}
                            </head><body onload="window.event=true">
                            <p>content</p>${when(path) {
                                "/frames" -> "<iframe src='$a/same'></iframe><iframe src='$b/child'></iframe>"
                                "/child" -> "<iframe src='https://nested.csp.invalid/nested'></iframe>"
                                "/customframes" -> "<iframe src='$a/customsame'></iframe><iframe src='$b/customchild'></iframe>"
                                "/customchild" -> "<iframe src='https://nested.csp.invalid/customnested'></iframe>"
                                else -> ""
                            }}</body></html>"""
                    }
                    val headers = mutableMapOf("Cache-Control" to "no-store")
                    if (path == "/publisher") headers["Content-Security-Policy"] = "script-src 'none'"
                    return WebResourceResponse(if (script) "application/javascript" else "text/html", "UTF-8", 200, "OK", headers,
                        ByteArrayInputStream(body.toByteArray()))
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    if (url == waitForUrl && view.url == waitForUrl) loaded.countDown()
                }
            }
        }
        try { test() } finally { instrument.runOnMainSync { delivery.close(); delivery.close(); view.destroy() } }
    }
    private fun sync(level: MainCspLevel) = instrument.runOnMainSync {
        assertTrue(delivery.synchronize(if (level == MainCspLevel.OFF) emptyMap() else mapOf(site to level)))
    }
    private fun navigate(expected: String, action: () -> Unit = { view.loadUrl(expected) }): JSONObject {
        loaded = CountDownLatch(1)
        instrument.runOnMainSync { waitForUrl = expected; action() }
        assertTrue("Navigation did not finish: $expected", loaded.await(15, TimeUnit.SECONDS))
        var result = JSONObject()
        // Wait for nested-frame reports, without interpreting speculative downloads as execution.
        repeat(30) {
            val done = CountDownLatch(1)
            val raw = AtomicReference<String>()
            instrument.runOnMainSync {
                view.evaluateJavascript("JSON.stringify({early:!!window.early,event:!!window.event,foreign:!!window.foreign,denied:!!window.denied,trusted:!!window.trusted,helper:!!window.helper,evaluated:!!window.evaluated,reports:window.reports||{},complete:document.readyState==='complete'})") {
                    raw.set(it); done.countDown()
                }
            }
            assertTrue(done.await(5, TimeUnit.SECONDS))
            result = JSONObject(JSONTokener(raw.get()).nextValue() as String)
            if (result.optBoolean("complete") && (!(expected.endsWith("/frames") || expected.endsWith("/customframes")) || result.getJSONObject("reports").length() == 3)) return result
            Thread.sleep(50)
        }
        fail("Incomplete fixture: $result")
        return result
    }
    private fun flags(value: JSONObject, inline: Boolean, foreign: Boolean, eval: Boolean, trusted: Boolean = true) {
        assertEquals(value.toString(), inline, value.getBoolean("early"))
        assertEquals(value.toString(), foreign, value.getBoolean("foreign"))
        assertEquals(value.toString(), eval, value.getBoolean("evaluated"))
        assertEquals(value.toString(), trusted, value.getBoolean("trusted"))
    }
    @Test fun navigationFramesRedirectHistoryReloadAndResetUseCurrentTopPolicy() = withBrowser {
        sync(MainCspLevel.EXTERNAL_ONLY)
        val first = navigate("$a/frames")
        flags(first, false, false, false)
        val frames = first.getJSONObject("reports")
        for(host in listOf("owner.csp.invalid", "other.csp.invalid", "nested.csp.invalid")) {
            val child = frames.getJSONObject(host)
            assertFalse(child.toString(), child.getBoolean("early"))
            assertFalse(child.toString(), child.getBoolean("foreign"))
            assertTrue(child.toString(), child.getBoolean("trusted"))
        }
        flags(navigate("$b/page"), true, true, true) // No policy leakage from previous top page.
        flags(navigate("$a/frames") { view.goBack() }, false, false, false)
        flags(navigate("$b/page") { view.goForward() }, true, true, true)
        flags(navigate("$a/frames") { view.loadUrl("$b/redirect") }, false, false, false)
        sync(MainCspLevel.SAME_ORIGIN)
        flags(navigate("$a/frames") { view.reload() }, true, false, false)
        sync(MainCspLevel.OFF)
        flags(navigate("$a/frames") { view.reload() }, true, true, true)
    }
    @Test fun lighterLevelRetainsInlineAndForeignScriptsAndPublisherDenialStaysStronger() = withBrowser {
        sync(MainCspLevel.NO_EVAL)
        flags(navigate("$a/page"), true, true, false)
        flags(navigate("$a/publisher"), false, false, false, trusted = false)
        instrument.runOnMainSync { delivery.close() }
        flags(navigate("$a/page"), true, true, true)
    }
    @Test fun customHostsApplyToFramesAndHostOnlyEditsRevokeExecutionOnReload() = withBrowser {
        sync(MainCspLevel.CUSTOM)
        flags(navigate("$a/frames"), true, false, false)
        instrument.runOnMainSync {
            assertTrue(delivery.synchronize(mapOf(site to MainCspLevel.CUSTOM),
                mapOf(site to setOf(ResourceHost.from("other.csp.invalid")!!))))
        }
        val allowed = navigate("$a/frames") { view.reload() }
        flags(allowed, true, true, false)
        assertFalse(allowed.getBoolean("denied"))
        val frames = allowed.getJSONObject("reports")
        for (host in listOf("owner.csp.invalid", "other.csp.invalid", "nested.csp.invalid")) {
            val child = frames.getJSONObject(host)
            assertTrue(child.getBoolean("early")); assertTrue(child.getBoolean("foreign"))
            assertTrue(child.getBoolean("trusted")); assertFalse(child.getBoolean("denied"))
        }
        flags(navigate("$a/publisher"), false, false, false, trusted = false)
        flags(navigate("$b/page"), true, true, true)
        sync(MainCspLevel.CUSTOM) // Only host selection changed: registration still must be replaced.
        flags(navigate("$a/frames"), true, false, false)
        sync(MainCspLevel.OFF)
        val reset = navigate("$a/frames") { view.reload() }
        flags(reset, true, true, true)
        assertTrue(reset.getBoolean("denied"))
    }
    @Test fun customInlineAndOwnOriginFlagsAreIndependentIncludingNestedFrames() = withBrowser {
        val levels = mapOf(site to MainCspLevel.CUSTOM)
        val selected = mapOf(site to setOf(ResourceHost.from("other.csp.invalid")!!, ResourceHost.from("owner.csp.invalid")!!))
        for (inline in listOf(false, true)) for (own in listOf(false, true)) {
            instrument.runOnMainSync {
                assertTrue(delivery.synchronize(levels, selected, mapOf(site to CustomScriptPermissions(inline, own))))
            }
            val value = navigate("$a/customframes")
            flags(value, inline, true, false, trusted = own)
            assertEquals(inline, value.getBoolean("event"))
            assertTrue(value.getBoolean("helper"))
            for (host in listOf("owner.csp.invalid", "other.csp.invalid", "nested.csp.invalid")) {
                val child = value.getJSONObject("reports").getJSONObject(host)
                assertEquals(child.toString(), inline, child.getBoolean("early"))
                assertEquals(child.toString(), inline, child.getBoolean("event"))
                assertEquals(child.toString(), own, child.getBoolean("trusted"))
                assertTrue(child.getBoolean("foreign")); assertTrue(child.getBoolean("helper"))
            }
        }
        instrument.runOnMainSync {
            assertTrue(delivery.synchronize(levels, emptyMap(), mapOf(site to CustomScriptPermissions(false, false))))
        }
        flags(navigate("$a/page"), false, false, false, trusted = false)
        sync(MainCspLevel.OFF)
        flags(navigate("$a/page") { view.reload() }, true, true, true)
    }
}
