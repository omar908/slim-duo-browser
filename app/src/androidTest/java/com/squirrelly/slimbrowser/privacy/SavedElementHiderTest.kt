package com.squirrelly.slimbrowser.privacy

import android.webkit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class SavedElementHiderTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private lateinit var view: WebView
    private lateinit var hider: SavedElementHider
    private val origin = "https://saved-hide.example.invalid"
    private val site = SiteKey.fromUrl(origin)!!
    private var loaded = CountDownLatch(1)
    private fun main(block: () -> Unit) = instrument.runOnMainSync(block)
    private fun withBrowser(block: () -> Unit) {
        var supported = false; main { supported = DocumentStartCsp.available() }; assumeTrue(supported)
        main {
            view = WebView(instrument.targetContext); view.settings.javaScriptEnabled = true
            view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                    val body = """<html><head><style>body{overflow:hidden}#overlay,#backdrop,#login{display:block}</style></head><body>
                        <div id='overlay'>Prompt</div><div id='backdrop'>Backdrop</div><div id='login'>Intentional login</div>
                        ${if (request.url.path == "/main") "<iframe id='child' src='$origin/child'></iframe>" else ""}</body></html>"""
                    return WebResourceResponse("text/html", "UTF-8", 200, "OK", mapOf("Content-Security-Policy" to "script-src 'none'", "Cache-Control" to "no-store"), ByteArrayInputStream(body.toByteArray()))
                }
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            hider = SavedElementHider(view)
        }
        try { block() } finally { main { hider.close(); view.destroy() } }
    }
    private fun js(source: String): String {
        val done = CountDownLatch(1); val result = AtomicReference<String>()
        main { view.evaluateJavascript(source) { result.set(it); done.countDown() } }
        assertTrue(done.await(5, TimeUnit.SECONDS)); return result.get()
    }
    private fun waitFor(source: String) {
        repeat(40) { if (js(source) == "true") return; Thread.sleep(50) }
        fail("Condition did not become true: $source")
    }
    private fun load(url: String) {
        loaded = CountDownLatch(1); main { view.loadUrl(url) }; assertTrue(loaded.await(15, TimeUnit.SECONDS))
    }
    private fun sync(rules: List<SavedHideRule>, enabled: Boolean = true, restore: Boolean = false) = main {
        assertTrue(hider.synchronize(if (rules.isEmpty() && !restore) emptyMap() else mapOf(site to SavedHideSite(enabled, rules, restore))))
    }
    @Test fun redditPresetAppliesAllNineHidesAndRepairButStaysScopedAndCanBeDisabled() = withBrowser {
        val reddit = SiteKey.fromUrl(RedditPageFix.ORIGIN)!!
        val fixture = """
            document.body.insertAdjacentHTML('beforeend',`
                <div data-reddit-fixture id="configured-xpromo-e3a2efa4_e1ac_11f1_a1ee_dad18a81ba75"></div>
                <a data-reddit-fixture class="app-link">App</a>
                <img data-reddit-fixture class="m-0 rounded-4" alt="App image">
                <p data-reddit-fixture class="text-body-1">App copy</p>
                <div data-reddit-fixture class="flex gap-md">App actions</div>
                <h1 data-reddit-fixture class="text-title-1">App title</h1>
                <div data-reddit-fixture id="configured-xpromo-d7677970_dd77_11f1_a8d2_8689a1946182"></div>
                <rpl-modal-card data-reddit-fixture class="bg-transparent">App card</rpl-modal-card>
                <div data-reddit-fixture class="rpl-bottom-sheet configured-xpromo"></div>
            `);
            for(const host of document.querySelectorAll('[id^="configured-xpromo-"],.rpl-bottom-sheet.configured-xpromo'))
                host.attachShadow({mode:'open'}).innerHTML='<div class="dialog-overlay">App overlay</div>';
            window.redditTargets=()=>Array.from(document.querySelectorAll('[data-reddit-fixture]')).map(e=>e.shadowRoot?.firstElementChild||e);
        """.trimIndent()
        main { assertTrue(hider.synchronize(mapOf(reddit to SavedHideSite(true, RedditPageFix.rules, true)))) }
        load("${RedditPageFix.ORIGIN}/main"); js(fixture)
        waitFor("redditTargets().length===9&&redditTargets().every(e=>getComputedStyle(e).display==='none')&&getComputedStyle(document.body).overflowY==='auto'")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('login')).display"))
        js("var frame=document.createElement('iframe');frame.id='reddit-child';frame.src='${RedditPageFix.ORIGIN}/child';document.body.appendChild(frame);")
        waitFor("document.getElementById('reddit-child').contentDocument?.getElementById('login')!==null&&document.getElementById('reddit-child').contentDocument?.readyState==='complete'")
        js("document.getElementById('reddit-child').contentDocument.body.insertAdjacentHTML('beforeend','<p class=\"text-body-1\">Child copy</p>');")
        assertEquals("\"\"", js("document.getElementById('reddit-child').contentDocument.querySelector('p.text-body-1').style.display"))
        assertEquals("\"hidden\"", js("getComputedStyle(document.getElementById('reddit-child').contentDocument.body).overflowY"))
        main { assertTrue(hider.synchronize(mapOf(reddit to SavedHideSite(false, RedditPageFix.rules, true)))) }
        // Policy edits affect the next document, not the already loaded page.
        assertEquals("true", js("redditTargets().every(e=>getComputedStyle(e).display==='none')"))
        load("${RedditPageFix.ORIGIN}/disabled"); js(fixture)
        assertEquals("true", js("redditTargets().every(e=>getComputedStyle(e).display!=='none')"))
        assertEquals("\"hidden\"", js("getComputedStyle(document.body).overflowY"))
        main { assertTrue(hider.synchronize(mapOf(reddit to SavedHideSite(true, RedditPageFix.rules, true)))) }
        load("https://other.example.invalid/main"); js(fixture)
        assertEquals("true", js("redditTargets().every(e=>getComputedStyle(e).display!=='none')"))
        assertEquals("\"hidden\"", js("getComputedStyle(document.body).overflowY"))
    }
    @Test fun fullRuleCapacityAppliesAndRestoresEveryElementWithoutTruncation() = withBrowser {
        val count = SavedElementHides.MAX_HIDES_PER_ORIGIN
        sync((1..count).map { SavedHideRule.from(listOf("div#bulk$it"))!! })
        load("$origin/main")
        js("for(let i=1;i<=$count;i++){const e=document.createElement('div');e.id='bulk'+i;document.body.appendChild(e);}")
        waitFor("Array.from(document.querySelectorAll('[id^=bulk]')).filter(e=>e.style.display==='none').length===$count")
        js("window.dispatchEvent(new PageTransitionEvent('pagehide',{persisted:true}));")
        assertEquals("$count", js("Array.from(document.querySelectorAll('[id^=bulk]')).filter(e=>e.style.display!=='none').length"))
    }
    @Test fun reappliesDelayedAndRecreatedElementsButNeverFramesOtherOriginsOrRootRepairs() = withBrowser {
        val overlay = SavedHideRule.from(listOf("div#overlay"))!!
        val backdrop = SavedHideRule.from(listOf("div#backdrop"))!!
        sync(listOf(overlay, backdrop)); load("$origin/main")
        waitFor("getComputedStyle(document.getElementById('overlay')).display==='none'&&getComputedStyle(document.getElementById('backdrop')).display==='none'")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('login')).display"))
        assertEquals("\"hidden\"", js("getComputedStyle(document.body).overflowY"))
        waitFor("document.getElementById('child').contentDocument?.readyState==='complete'")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('child').contentDocument.getElementById('overlay')).display"))
        js("document.getElementById('overlay').remove();var e=document.createElement('div');e.id='overlay';document.body.appendChild(e);")
        waitFor("document.getElementById('overlay').style.display==='none'")
        js("var e=document.createElement('div');e.id='overlay';document.body.appendChild(e);")
        waitFor("Array.from(document.querySelectorAll('#overlay')).every(e=>e.style.display!=='none')")
        load("https://other.example.invalid/main")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        sync(listOf(overlay), false); load("$origin/main")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('overlay')).display"))
    }
    @Test fun openShadowPathsObserveReplacementsAndPageHideRestoresOwnedStyles() = withBrowser {
        val rule = SavedHideRule.from(listOf("x-prompt#host", "div#banner"))!!
        sync(listOf(rule)); load("$origin/main")
        js("var h=document.createElement('x-prompt');h.id='host';document.body.appendChild(h);h.attachShadow({mode:'open'}).innerHTML='<div id=\"banner\">Banner</div>';")
        waitFor("document.getElementById('host').shadowRoot.getElementById('banner').style.display==='none'")
        js("document.getElementById('host').shadowRoot.innerHTML='<div id=\"banner\">Replacement</div>';")
        waitFor("document.getElementById('host').shadowRoot.getElementById('banner').style.display==='none'")
        js("window.dispatchEvent(new PageTransitionEvent('pagehide',{persisted:true}));")
        assertEquals("\"\"", js("document.getElementById('host').shadowRoot.getElementById('banner').style.display"))
        assertEquals("\"undefined\"", js("typeof window.__slimSavedElementHides"))
    }
    @Test fun savedInteractionOnlyRepairHandlesRelockingAndStaysScopedToTopOrigin() = withBrowser {
        sync(emptyList(), restore = true); load("$origin/main")
        waitFor("getComputedStyle(document.body).overflowY==='auto'")
        js("document.body.style.overflow='hidden';document.body.style.pointerEvents='none';document.body.style.touchAction='none';document.body.setAttribute('inert','');document.getElementById('login').setAttribute('inert','');")
        waitFor("getComputedStyle(document.body).overflowY==='auto'&&getComputedStyle(document.body).pointerEvents==='auto'&&getComputedStyle(document.body).touchAction==='auto'&&!document.body.hasAttribute('inert')")
        assertEquals("true", js("document.getElementById('login').hasAttribute('inert')"))
        waitFor("document.getElementById('child').contentDocument?.readyState==='complete'")
        assertEquals("\"hidden\"", js("getComputedStyle(document.getElementById('child').contentDocument.body).overflowY"))
        load("https://other.example.invalid/main")
        assertEquals("\"hidden\"", js("getComputedStyle(document.body).overflowY"))
        sync(emptyList()); load("$origin/main")
        assertEquals("\"hidden\"", js("getComputedStyle(document.body).overflowY"))
    }
    @Test fun inspectorKeepsSavedActionsActiveUnlessExplicitlyRevealedAndCloseResumesThem() = withBrowser {
        val overlay = SavedHideRule.from(listOf("div#overlay"))!!
        sync(listOf(overlay), restore = true); load("$origin/main")
        waitFor("getComputedStyle(document.getElementById('overlay')).display==='none'&&getComputedStyle(document.body).overflowY==='auto'")
        lateinit var inspector: com.squirrelly.slimbrowser.ui.ElementInspectorEngine
        val ready = CountDownLatch(1)
        main {
            inspector = com.squirrelly.slimbrowser.ui.ElementInspectorEngine(view)
            inspector.start { assertNotNull(it); ready.countDown() }
        }
        assertTrue(ready.await(8, TimeUnit.SECONDS))
        assertEquals("\"none\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        assertEquals("\"auto\"", js("getComputedStyle(document.body).overflowY"))
        fun reveal() {
            val done = CountDownLatch(1)
            main { inspector.perform(com.squirrelly.slimbrowser.ui.ElementInspectorEngine.Action.REVEAL) { assertNotNull(it); done.countDown() } }
            assertTrue(done.await(8, TimeUnit.SECONDS))
        }
        reveal()
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        assertEquals("\"hidden\"", js("getComputedStyle(document.body).overflowY"))
        reveal()
        waitFor("getComputedStyle(document.getElementById('overlay')).display==='none'")
        reveal()
        main { inspector.close() }
        waitFor("getComputedStyle(document.getElementById('overlay')).display==='none'&&getComputedStyle(document.body).overflowY==='auto'")
    }
}
