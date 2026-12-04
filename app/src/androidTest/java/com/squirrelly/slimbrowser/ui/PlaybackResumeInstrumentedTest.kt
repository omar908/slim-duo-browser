package com.squirrelly.slimbrowser.ui

import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.PlaybackResumeRecovery
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PlaybackResumeInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun storageRecipesPassInTheActualWebViewJavaScriptEngine() {
        lateinit var view: WebView
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            view.loadDataWithBaseURL("https://resume-cases.test/", "<body>Controlled storage tests</body>", "text/html", "UTF-8", null)
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            val source = instrumentation.targetContext.assets.open("playback_resume.js").bufferedReader().use { it.readText() }
            val cases = instrumentation.context.assets.open("resume_recovery_cases.js").bufferedReader().use { it.readText() }
            val result = eval(view, "JSON.stringify(($cases)(${JSONObject.quote(source)}))")
            val names = JSONArray(JSONArray("[$result]").getString(0))
            assertEquals(21, names.length())
        } finally { instrumentation.runOnMainSync { view.destroy() } }
    }

    @Test fun crossOriginResetRunsBeforeReadersAndIsOneShotWhileCancelAndNavigationDoNotWrite() {
        val suffix = UUID.randomUUID().toString().replace("-", "")
        val host = "r$suffix.test"
        val player = "p$suffix.test"
        lateinit var view: WebView
        lateinit var recovery: PlaybackResumeRecovery
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            recovery = PlaybackResumeRecovery { view }
            recovery.install(view)
            view.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, icon: android.graphics.Bitmap?) { recovery.onPageStarted(view, url) }
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val html = if (request.url.host == host) """
                        <script>
                        if(!localStorage.marker){localStorage.marker='keep';localStorage.setItem('playing.160','{"id":3055,"position":70,"custom":"keep"}');
                          localStorage.setItem('user.playing','{"160":[3055,"70"],"999":[888,"44"]}');}
                        window.beforeReader=JSON.parse(localStorage.getItem('playing.160')).position;
                        window.addEventListener('message',e=>{if(e.source===document.querySelector('iframe')?.contentWindow && e.data?.testReport)window.frameReport=e.data.testReport;});
                        </script>
                        <div id='watch-main' data-id='160'></div>
                        <div id='w-episodes'><a class='active' data-id='3055'></a></div>
                        <div id='w-servers'><div class='servers'><div class='type'><li class='active' data-ep-id='3055'></li></div></div></div>
                        <div id='player'><iframe src='https://$player/stream/s-2/72668/sub'></iframe></div>
                    """.trimIndent() else """
                        <div id='megaplay-player'><video></video></div><script>
                        const realId=72668;
                        if(!localStorage.marker){localStorage.marker='keep';localStorage.vc_72668_time='70';localStorage.vc_999_time='88';localStorage.volume='0.4';}
                        window.beforeReader=localStorage.getItem('vc_72668_time');
                        const v=document.querySelector('video');
                        Object.defineProperties(v,{readyState:{value:4},paused:{value:false},currentTime:{value:70},currentSrc:{value:'https://cdn.fixture.test/video.mp4'}});
                        window.addEventListener('message',e=>{if(e.source===parent && e.data==='fixture:report')parent.postMessage({testReport:{before:window.beforeReader,other:localStorage.vc_999_time,volume:localStorage.volume}},'*');});
                        </script>
                    """.trimIndent()
                    return WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
                }
            }
            view.loadUrl("https://$host/watch/show/ep-1")
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            val first = inspect(recovery)
            assertNotNull(first)
            assertEquals(2, first!!.documents.size)
            assertEquals("70", eval(view, "window.beforeReader"))
            // Inspect/cancel have no write side effects.
            instrumentation.runOnMainSync { recovery.cancel() }
            assertEquals("70", eval(view, "JSON.parse(localStorage.getItem('playing.160')).position"))
            // A review from a previous document cannot authorize a reset.
            instrumentation.runOnMainSync { recovery.onPageStarted(view, view.url); recovery.reset(first) }
            assertEquals(R.string.playback_fix_changed, recovery.message)
            assertEquals("70", eval(view, "JSON.parse(localStorage.getItem('playing.160')).position"))
            val fresh = inspect(recovery)!!
            instrumentation.runOnMainSync { recovery.reset(fresh) }
            waitFor { recovery.message == R.string.playback_fix_done }
            assertEquals("0", eval(view, "window.beforeReader"))
            assertEquals("\"keep\"", eval(view, "JSON.parse(localStorage.getItem('playing.160')).custom"))
            assertEquals("\"44\"", eval(view, "JSON.parse(localStorage.getItem('user.playing'))['999'][1]"))
            assertEquals("false", eval(view, "Object.hasOwn(JSON.parse(localStorage.getItem('user.playing')),'160')"))
            eval(view, "document.querySelector('iframe').contentWindow.postMessage('fixture:report','*')")
            waitFor { eval(view, "!!window.frameReport") == "true" }
            assertEquals("null", eval(view, "window.frameReport.before"))
            assertEquals("\"88\"", eval(view, "window.frameReport.other"))
            assertEquals("\"0.4\"", eval(view, "window.frameReport.volume"))
            assertNull(inspect(recovery))
            assertEquals(R.string.playback_fix_no_resume, recovery.message)
            val cancelled = CountDownLatch(1)
            instrumentation.runOnMainSync {
                recovery.inspect { assertNull(it); cancelled.countDown() }
                recovery.cancel(R.string.playback_fix_cancelled)
            }
            assertTrue(cancelled.await(5, TimeUnit.SECONDS))
            assertEquals(R.string.playback_fix_cancelled, recovery.message)
            // The reset script is retired; a later reload must not keep resetting the page.
            eval(view, "const p=JSON.parse(localStorage.getItem('playing.160'));p.position=25;localStorage.setItem('playing.160',JSON.stringify(p));")
            instrumentation.runOnMainSync { view.reload() }
            waitFor { eval(view, "window.beforeReader") == "25" }
            assertEquals("25", eval(view, "JSON.parse(localStorage.getItem('playing.160')).position"))
        } finally { instrumentation.runOnMainSync { recovery.cancel(); view.destroy() } }
    }

    private fun inspect(recovery: PlaybackResumeRecovery): PlaybackResumeRecovery.Review? {
        val latch = CountDownLatch(1)
        var review: PlaybackResumeRecovery.Review? = null
        instrumentation.runOnMainSync { recovery.inspect { review = it; latch.countDown() } }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        return review
    }
    private fun eval(view: WebView, script: String): String? {
        val latch = CountDownLatch(1)
        var result: String? = null
        instrumentation.runOnMainSync { view.evaluateJavascript(script) { result = it; latch.countDown() } }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        return result
    }
    private fun waitFor(condition: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (System.nanoTime() < until) { if (condition()) return; Thread.sleep(100) }
        fail("Recovery did not reach the expected state")
    }
}

