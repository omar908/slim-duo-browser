package com.squirrelly.slimbrowser.ui

import android.webkit.*
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class ElementInspectorEngineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var view: WebView
    private lateinit var engine: ElementInspectorEngine
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun withPage(test: () -> Unit) {
        val loaded = CountDownLatch(1)
        main {
            view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 800, 1000)
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest) = WebResourceResponse(
                    "text/html", "UTF-8", 200, "OK", mapOf("Content-Security-Policy" to "script-src 'none'", "Cache-Control" to "no-store"),
                    ByteArrayInputStream(fixture.toByteArray()))
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            view.loadUrl("https://inspector.example.invalid/fixture?private-query=value")
        }
        assertTrue(loaded.await(15, TimeUnit.SECONDS))
        main { engine = ElementInspectorEngine(view) }
        try {
            val started = await { engine.start(it) }
            assertNotNull(started)
            test()
        } finally { main { engine.close(); engine.close(); view.destroy() } }
    }
    private fun await(call: ((ElementInspectorReport?) -> Unit) -> Unit): ElementInspectorReport? {
        val finished = CountDownLatch(1)
        val result = AtomicReference<ElementInspectorReport?>()
        main { call { result.set(it); finished.countDown() } }
        assertTrue("Inspector timed out", finished.await(8, TimeUnit.SECONDS))
        return result.get()
    }
    private fun action(action: ElementInspectorEngine.Action): ElementInspectorReport =
        await { engine.perform(action, .5f, .5f, it) } ?: error("Missing inspector result for $action")
    private fun js(source: String): String {
        val finished = CountDownLatch(1)
        val result = AtomicReference<String>()
        main { view.evaluateJavascript(source) { result.set(it); finished.countDown() } }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        return result.get()
    }
    @Test fun pickParentHideAndRepairWorkUnderCspWithoutSavingRulesAndUndoRestores() = withPage {
        val picked = action(ElementInspectorEngine.Action.PICK)
        assertEquals("card", picked.diagnostic.getJSONObject("selected").getString("id"))
        assertEquals(listOf("div#card"), picked.hideCandidate!!.path)
        assertFalse(picked.copyText().contains("private-query")); assertFalse(picked.copyText().contains("PRIVATE_TEXT"))
        val parent = action(ElementInspectorEngine.Action.PARENT)
        assertEquals("overlay", parent.diagnostic.getJSONObject("selected").getString("id"))
        action(ElementInspectorEngine.Action.HIDE)
        assertEquals("\"none\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        val backdrop = action(ElementInspectorEngine.Action.PICK)
        assertEquals("backdrop", backdrop.diagnostic.getJSONObject("selected").getString("id"))
        action(ElementInspectorEngine.Action.HIDE)
        js("document.documentElement.setAttribute('inert','');document.body.setAttribute('inert','');")
        val repaired = action(ElementInspectorEngine.Action.REPAIR)
        assertTrue(repaired.edits >= 6)
        assertEquals("false", js("document.body.hasAttribute('inert')||document.documentElement.hasAttribute('inert')"))
        assertEquals("\"auto\"", js("getComputedStyle(document.body).pointerEvents"))
        action(ElementInspectorEngine.Action.UNDO)
        assertEquals("\"flex\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        assertEquals("true", js("document.body.hasAttribute('inert')&&document.documentElement.hasAttribute('inert')"))
        assertEquals("\"hidden\"", js("getComputedStyle(document.documentElement).overflowY"))
    }
    @Test fun undoDoesNotOverwritePageChangesAndDetachedTargetsAreNotRetargeted() = withPage {
        action(ElementInspectorEngine.Action.PICK); action(ElementInspectorEngine.Action.PARENT)
        action(ElementInspectorEngine.Action.HIDE)
        js("document.getElementById('overlay').style.setProperty('display','grid');")
        val undone = action(ElementInspectorEngine.Action.UNDO)
        assertTrue(undone.message.contains("1 page changes"))
        assertEquals("\"grid\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        js("document.getElementById('overlay').remove();")
        val hidden = action(ElementInspectorEngine.Action.HIDE)
        assertFalse(hidden.hasSelection); assertTrue(hidden.message.contains("disappeared")); assertEquals(0, hidden.edits)
    }
    @Test fun documentRootsCannotBeHiddenAndCloseRestoresPreviewEdits() = withPage {
        action(ElementInspectorEngine.Action.PICK)
        repeat(4) { action(ElementInspectorEngine.Action.PARENT) }
        val root = action(ElementInspectorEngine.Action.HIDE)
        assertTrue(root.protected); assertEquals(0, root.edits)
        action(ElementInspectorEngine.Action.PICK); action(ElementInspectorEngine.Action.PARENT); action(ElementInspectorEngine.Action.HIDE)
        main { engine.close() }
        assertEquals("\"flex\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        assertEquals("undefined", js("typeof window.__slimElementInspector").let { JSONTokener(it).nextValue() })
    }
    @Test fun parentSelectionCanReturnFromProtectedRootAndNewPickResetsHistory() = withPage {
        action(ElementInspectorEngine.Action.PICK)
        repeat(3) { action(ElementInspectorEngine.Action.PARENT) }
        val root = action(ElementInspectorEngine.Action.STATUS)
        assertTrue(root.protected); assertFalse(root.canParent); assertTrue(root.canPrevious)
        for (tag in listOf("body", "div", "div")) {
            assertEquals(tag, action(ElementInspectorEngine.Action.PREVIOUS).diagnostic.getJSONObject("selected").getString("tag"))
        }
        assertFalse(action(ElementInspectorEngine.Action.STATUS).canPrevious)
        action(ElementInspectorEngine.Action.PARENT)
        action(ElementInspectorEngine.Action.PICK)
        assertFalse(action(ElementInspectorEngine.Action.STATUS).canPrevious)
    }
    @Test fun oldSessionCannotModifyANewDocument() = withPage {
        val loaded = CountDownLatch(1)
        main {
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            view.loadDataWithBaseURL("https://other.example.invalid/new", "<html><body>New page</body></html>", "text/html", "UTF-8", null)
        }
        assertTrue(loaded.await(10, TimeUnit.SECONDS))
        assertNull(await { engine.perform(ElementInspectorEngine.Action.HIDE, result = it) })
        assertEquals("\"\"", js("document.body.style.display"))
    }
    @Test fun pageHideRestoresEditsAndExpiresTheSessionBeforeCachedRestoration() = withPage {
        action(ElementInspectorEngine.Action.PICK); action(ElementInspectorEngine.Action.PARENT); action(ElementInspectorEngine.Action.HIDE)
        js("window.dispatchEvent(new PageTransitionEvent('pagehide',{persisted:true}));")
        assertEquals("\"flex\"", js("getComputedStyle(document.getElementById('overlay')).display"))
        assertNull(await { engine.perform(ElementInspectorEngine.Action.HIDE, result = it) })
    }
    @Test fun iframeContentsAreNotInspectedAndOpenShadowSelectionCanReturnToItsHost() = withPage {
        js("""var f=document.createElement('iframe');f.id='frame';f.srcdoc='<body>PRIVATE_FRAME_TEXT</body>';f.style.cssText='position:fixed;inset:0;width:100%;height:100%;z-index:1000;pointer-events:auto';document.body.appendChild(f);""")
        val frame = action(ElementInspectorEngine.Action.PICK)
        assertTrue(frame.diagnostic.getJSONObject("selected").getBoolean("iframe"))
        assertFalse(frame.copyText().contains("PRIVATE_FRAME_TEXT"))
        action(ElementInspectorEngine.Action.HIDE)
        js("""var h=document.createElement('div');h.id='shadow-host';h.style.cssText='position:fixed;inset:0;z-index:1001;pointer-events:auto';document.body.appendChild(h);h.attachShadow({mode:'open'}).innerHTML='<div id="shadow-card" style="height:100%">Private shadow text</div>';""")
        val shadow = action(ElementInspectorEngine.Action.PICK)
        assertEquals("shadow-card", shadow.diagnostic.getJSONObject("selected").getString("id"))
        assertEquals(listOf("div#shadow-host", "div#shadow-card"), shadow.hideCandidate!!.path)
        val host = action(ElementInspectorEngine.Action.PARENT)
        assertEquals("shadow-host", host.diagnostic.getJSONObject("selected").getString("id"))
        assertFalse(host.copyText().contains("Private shadow text"))
    }
    companion object {
        private val fixture = """<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>
          <style>html,body{margin:0;overflow:hidden;touch-action:none}body{pointer-events:none}
          #overlay{position:fixed;inset:0;z-index:99;pointer-events:auto;display:flex}
          #card{width:100%;height:100%}#backdrop{position:fixed;inset:0;z-index:98;pointer-events:auto}
          main{height:3000px}</style></head><body><main>PRIVATE_TEXT<input value='PRIVATE_VALUE'></main>
          <div id='backdrop'></div><div id='overlay' role='dialog'><div id='card'>Prompt</div></div></body></html>"""
    }
}
