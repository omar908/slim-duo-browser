package com.squirrelly.slimbrowser.ui

import android.webkit.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class FullscreenVideoInputRepairTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var web: WebView
    private lateinit var repair: FullscreenVideoInputRepair
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun js(expression: String): String {
        val latch = CountDownLatch(1); val result = AtomicReference<String>()
        main { web.evaluateJavascript(expression) { result.set(it); latch.countDown() } }
        assertTrue("JavaScript result timed out", latch.await(10, TimeUnit.SECONDS))
        return result.get()
    }
    private fun page(test: () -> Unit) {
        val loaded = CountDownLatch(1)
        main {
            web = WebView(instrumentation.targetContext)
            web.settings.javaScriptEnabled = true
            repair = FullscreenVideoInputRepair(web)
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                    val html = if (request.url.path == "/child") child else fixture
                    return WebResourceResponse("text/html", "UTF-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(html.toByteArray()))
                }
                override fun onPageFinished(view: WebView?, url: String?) { repair.synchronize(); loaded.countDown() }
            }
            web.loadUrl("https://fullscreen-input.example.test/page")
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            assertEquals("true", js("!!window.__slimFullscreenVideoInput"))
            test()
        } finally { main { repair.close(); repair.close(); web.destroy() } }
    }

    @Test fun repairsOnlyDisabledRawVideoAndRestoresExactInlinePriority() = page {
        assertEquals("true", js("""(() => {
            const v=document.getElementById('disabled');
            v.style.setProperty('pointer-events','none','important');v.style.color='red';
            window.chooseFullscreen(v);
            if(getComputedStyle(v).pointerEvents!=='auto'||document.getElementById('normal').hasAttribute('style'))return 'entry:'+v.outerHTML;
            window.chooseFullscreen(null);
            if(v.style.getPropertyValue('pointer-events')!=='none'||v.style.getPropertyPriority('pointer-events')!=='important'||v.style.color!=='red')return 'restore:'+v.outerHTML;
            v.removeAttribute('style');window.chooseFullscreen(v);window.chooseFullscreen(null);
            if(v.hasAttribute('style')||getComputedStyle(v).pointerEvents!=='none')return 'css-restore:'+v.outerHTML;
            const n=document.getElementById('normal');window.chooseFullscreen(n);
            return !n.hasAttribute('style')&&getComputedStyle(n).pointerEvents==='auto';
        })()"""))
    }

    @Test fun wrapperPlayersAndNewerPlayerStyleChangesArePreserved() = page {
        assertEquals("true", js("""(() => {
            const v=document.getElementById('disabled'),wrapper=document.getElementById('wrapper');
            window.chooseFullscreen(wrapper);
            if(v.hasAttribute('style')||wrapper.hasAttribute('style'))return false;
            window.chooseFullscreen(v);v.style.setProperty('pointer-events','all');
            window.chooseFullscreen(null);
            return v.style.getPropertyValue('pointer-events')==='all'&&v.style.getPropertyPriority('pointer-events')==='';
        })()"""))
    }

    @Test fun switchingVideosPagehideReentryAndCloseRestoreOwnedChanges() = page {
        assertEquals("true", js("""(() => {
            const a=document.getElementById('disabled'),b=document.getElementById('second');
            window.chooseFullscreen(a);window.__slimFullscreenVideoInput.sync();window.chooseFullscreen(b);
            if(a.hasAttribute('style')||getComputedStyle(b).pointerEvents!=='auto')return 'switch:'+a.outerHTML+b.outerHTML;
            window.dispatchEvent(new Event('pagehide'));
            if(b.hasAttribute('style'))return 'pagehide:'+b.outerHTML;
            window.dispatchEvent(new Event('pageshow'));
            if(getComputedStyle(b).pointerEvents!=='auto')return 'pageshow:'+b.outerHTML;
            window.__slimFullscreenVideoInput.close();
            window.chooseFullscreen(a);
            return !b.hasAttribute('style')&&!a.hasAttribute('style')&&!window.__slimFullscreenVideoInput;
        })()"""))
    }

    @Test fun documentStartRepairRunsInSameAndCrossOriginPlayerFrames() = page {
        org.junit.Assume.assumeTrue(androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
        assertEquals("2", js("window.frameResults.length"))
        assertEquals("true", js("window.frameResults.every(r=>r.repaired&&r.restored)"))
    }

    @Test fun repairNeverEnablesPageJavascript() {
        main {
            web=WebView(instrumentation.targetContext)
            web.settings.javaScriptEnabled=false
            repair=FullscreenVideoInputRepair(web)
            try { repair.synchronize(); assertFalse(web.settings.javaScriptEnabled) }
            finally { repair.close(); web.destroy() }
        }
    }

    @Test fun realFullscreenThroughMainBrowserRepairsHitTestingAndRestoresOnExit() {
        val context=instrumentation.targetContext
        val intent=android.content.Intent(context,MainActivity::class.java).setAction(android.content.Intent.ACTION_VIEW)
            .setData(android.net.Uri.parse("about:blank"))
        androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { web=it.findViewById(com.squirrelly.slimbrowser.R.id.webView) }
            fun waitFor(expression: String) {
                repeat(150) { if(js(expression)=="true")return;Thread.sleep(50) }
                fail("Fullscreen condition timed out: ${'$'}expression")
            }
            waitFor("location.href==='about:blank' && document.readyState==='complete'")
            val loaded=CountDownLatch(1)
            main {
                val production=web.webViewClient
                web.webViewClient=object:WebViewClient(){
                    override fun shouldInterceptRequest(view:WebView?,request:WebResourceRequest)=WebResourceResponse(
                        "text/html","UTF-8",ByteArrayInputStream("""<html><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0'>
                        <button style='width:150px;height:80px' onclick="document.querySelector('video').requestFullscreen()">Enter</button>
                        <video controls style='pointer-events:none!important'></video></body></html>""".toByteArray()))
                    override fun onPageStarted(view:WebView?,url:String?,favicon:android.graphics.Bitmap?){production.onPageStarted(view,url,favicon)}
                    override fun onPageFinished(view:WebView?,url:String?){production.onPageFinished(view,url);loaded.countDown()}
                }
                web.loadUrl("https://fullscreen-real.example.test/page")
            }
            assertTrue(loaded.await(15,TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
            var x=0f;var y=0f
            main { val origin=IntArray(2);web.getLocationOnScreen(origin);x=origin[0]+40f;y=origin[1]+40f }
            val now=android.os.SystemClock.uptimeMillis()
            for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)){
                val event=android.view.MotionEvent.obtain(now,android.os.SystemClock.uptimeMillis(),action,x,y,0)
                    .apply{source=android.view.InputDevice.SOURCE_TOUCHSCREEN}
                instrumentation.uiAutomation.injectInputEvent(event,true);event.recycle()
            }
            waitFor("document.fullscreenElement?.tagName==='VIDEO' && getComputedStyle(document.fullscreenElement).pointerEvents==='auto'")
            assertEquals("true",js("document.elementFromPoint(innerWidth/2,innerHeight/2)===document.fullscreenElement"))
            js("document.exitFullscreen();true")
            waitFor("!document.fullscreenElement && document.querySelector('video').style.getPropertyValue('pointer-events')==='none'")
            assertEquals("\"important\"",js("document.querySelector('video').style.getPropertyPriority('pointer-events')"))
        }
    }

    private val fixture = """<html><style>#disabled,#second{pointer-events:none}</style>
        <div id='wrapper'><video id='disabled'></video></div><video id='second'></video><video id='normal'></video>
        <script>let selected=null;Object.defineProperty(document,'fullscreenElement',{get:()=>selected});
        window.chooseFullscreen=v=>{selected=v;document.dispatchEvent(new Event('fullscreenchange'))};
        window.frameResults=[];addEventListener('message',e=>{if(e.data?.kind==='input-repair-test')frameResults.push(e.data)});</script>
        <iframe src='https://fullscreen-input.example.test/child'></iframe><iframe src='https://cross-origin.example.test/child'></iframe></html>"""
    private val child = """<html><style>video{pointer-events:none}</style><video></video><script>
        const v=document.querySelector('video');let selected=v;
        Object.defineProperty(document,'fullscreenElement',{get:()=>selected});
        document.dispatchEvent(new Event('fullscreenchange'));
        const repaired=getComputedStyle(v).pointerEvents==='auto';selected=null;
        document.dispatchEvent(new Event('fullscreenchange'));
        parent.postMessage({kind:'input-repair-test',repaired,restored:!v.hasAttribute('style')},'*');
        </script></html>"""
}
