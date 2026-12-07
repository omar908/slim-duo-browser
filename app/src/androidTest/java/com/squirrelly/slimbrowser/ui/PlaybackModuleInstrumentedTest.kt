package com.squirrelly.slimbrowser.ui

import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.View
import android.view.ViewGroup
import android.content.Context
import android.view.ContextThemeWrapper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowserPlayback.Action
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackModuleInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun controlsActiveFrameVideoAndModuleSwitchLeavesItPlaying() {
        lateinit var view: WebView
        lateinit var playback: BrowserPlayback
        lateinit var host: BottomScreenModuleHost
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            playback = BrowserPlayback { view }
            val owner = object : androidx.savedstate.SavedStateRegistryOwner {
                override val lifecycle = LifecycleRegistry(this)
                private val savedState = androidx.savedstate.SavedStateRegistryController.create(this)
                override val savedStateRegistry get() = savedState.savedStateRegistry

                init {
                    savedState.performRestore(null)
                    lifecycle.currentState = Lifecycle.State.STARTED
                }
            }
            val services = object : BottomScreenServices {
                override val page = MutableLiveData(BrowserPageState())
                override fun openUrl(url: String) = error("Module switching must not navigate")
            }
            val links = object : BottomScreenModule {
                override val id = "links"
                override val titleRes = R.string.bottom_screen_links
                override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                                        services: BottomScreenServices): View = View(context)
            }
            host = BottomScreenModuleHost(ContextThemeWrapper(view.context, R.style.Theme_SlimBrowser),
                owner, listOf(PlaybackModule(playback, owner), links), services, "playback") {}
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            view.loadDataWithBaseURL("https://playback.example.test/",
                "<video></video><iframe></iframe>", "text/html", "UTF-8", null)
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            assertEquals(BrowserPlayback.State(null, false), runAction(playback, Action.STATUS))
            eval(view, """
                const frame = document.querySelector('iframe').contentDocument;
                const root = frame.body.attachShadow({mode: 'open'});
                root.innerHTML = '<video></video>';
                const v = root.querySelector('video');
                Object.defineProperties(v, {
                    readyState: {value: 4}, paused: {value: false, writable: true},
                    currentTime: {value: 25, writable: true},
                    seekable: {value: {length: 1, start: () => 0, end: () => 30}}
                });
                v.play = () => { v.paused = false; return Promise.resolve(); };
                v.pause = () => { v.paused = true; };
            """.trimIndent())
            assertEquals(false, runAction(playback, Action.STATUS)?.paused)
            assertEquals(true, runAction(playback, Action.TOGGLE)?.paused)
            assertEquals(false, runAction(playback, Action.TOGGLE)?.paused)
            runAction(playback, Action.BACK)
            assertEquals("15", eval(view, time))
            runAction(playback, Action.FORWARD)
            assertEquals("25", eval(view, time))
            runAction(playback, Action.FORWARD)
            assertEquals("30", eval(view, time))
            instrumentation.runOnMainSync {
                assertTrue(host.selectModule("links"))
                assertTrue(host.selectModule("playback"))
            }
            assertEquals(false, runAction(playback, Action.STATUS)?.paused)
            assertEquals("30", eval(view, time))
            instrumentation.runOnMainSync { view.settings.javaScriptEnabled = false }
            assertNull(runAction(playback, Action.TOGGLE))
        } finally {
            instrumentation.runOnMainSync {
                host.close()
                view.destroy()
            }
        }
    }

    @Test fun crossOriginVideoAcceptsPlaybackCommands() {
        crossOriginVideoAcceptsPlaybackCommands(shadowFrames = false)
    }

    @Test fun nestedCrossOriginShadowFramesAcceptCommandsAndRecoverAfterPlayerReplacement() {
        crossOriginVideoAcceptsPlaybackCommands(shadowFrames = true)
    }

    private fun crossOriginVideoAcceptsPlaybackCommands(shadowFrames: Boolean) {
        lateinit var view: WebView
        lateinit var playback: BrowserPlayback
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            playback = BrowserPlayback { view }
            playback.install(view)
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView, request: android.webkit.WebResourceRequest
                ): android.webkit.WebResourceResponse {
                    val html = if (request.url.host == "frame.example.test") """
                        <div class="jwplayer" id="player"><video></video><button>Site controls</button>
                        <div id="skip-controls"></div></div><script>
                        const v = document.querySelector('video');
                        let quality = 0;
                        let caption = 0;
                        window.jwplayer = () => ({
                            getContainer: () => v.parentElement,
                            getQualityLevels: () => [{label: 'Auto'}, {label: '720p'}],
                            getCurrentQuality: () => quality,
                            setCurrentQuality: index => { quality = index; },
                            getCaptionsList: () => [{label: 'Off'}, {label: 'English'}],
                            getCurrentCaptions: () => caption,
                            setCurrentCaptions: index => { caption = index; }
                        });
                        let position = 25;
                        Object.defineProperties(v, {
                            readyState: {value: 4}, paused: {value: false, writable: true},
                            duration: {value: 90},
                            currentTime: {
                                get: () => position,
                                set: value => { position = value; parent.postMessage(value, '*'); }
                            },
                            seekable: {value: {length: 1, start: () => 0, end: () => 60}}
                        });
                        v.play = () => { v.paused = false; return Promise.resolve(); };
                        const controls = document.querySelector('#skip-controls').attachShadow({mode: 'open'});
                        controls.innerHTML = '<div class="skip-btn" title="Skip the intro">Skip</div>';
                        controls.querySelector('.skip-btn').onclick = event => {
                            v.currentTime = 55;
                            event.currentTarget.remove();
                        };
                        v.pause = () => { v.paused = true; };
                        v.parentElement.requestFullscreen = () => {
                            parent.postMessage('fullscreen requested', '*');
                            return Promise.resolve();
                        };
                        v.getVideoPlaybackQuality = () => ({droppedVideoFrames: 7, totalVideoFrames: 120});
                        Object.defineProperty(v, 'buffered', {
                            value: {length: 2, start: i => [0, 40][i], end: i => [30, 60][i]}
                        });
                        </script>
                    """.trimIndent() else if (request.url.host == "relay.example.test") """
                        <div id="relay"></div><script>
                        const root=document.getElementById('relay').attachShadow({mode:'open'});
                        root.innerHTML='<iframe src="https://frame.example.test/player"></iframe>';
                        addEventListener('message',event=>{
                            if(typeof event.data==='number'||event.data==='fullscreen requested')parent.postMessage(event.data,'*');
                        });
                        </script>
                    """.trimIndent() else """
                        <script>addEventListener('message', e => { if (typeof e.data === 'number' || e.data === 'fullscreen requested') document.title = e.data; });</script>
                        <button onclick="document.title = 'host skip clicked'">Skip Outro</button>
                        ${if (shadowFrames) """
                            <div id="embed"></div><script>
                            const root=document.getElementById('embed').attachShadow({mode:'open'});
                            window.mountPlayer=()=>{root.innerHTML='<iframe src="https://relay.example.test/player"></iframe>'};
                            mountPlayer();
                            </script>
                        """ else """<iframe src="https://frame.example.test/player"></iframe>"""}
                    """.trimIndent()
                    return android.webkit.WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
                }

                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            view.loadUrl("https://page.example.test/")
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            if (shadowFrames) {
                assertEquals("0", eval(view, "window.frames.length"))
                assertEquals("true", eval(view, "document.querySelector('#embed').shadowRoot.querySelector('iframe').contentDocument===null"))
            } else assertEquals("true", eval(view, "document.querySelector('iframe').contentDocument === null"))
            assertEquals(false, runAction(playback, Action.STATUS)?.paused)
            runAction(playback, Action.TOGGLE)
            assertEquals(true, runAction(playback, Action.STATUS)?.paused)
            runAction(playback, Action.TOGGLE)
            assertEquals(false, runAction(playback, Action.STATUS)?.paused)
            runAction(playback, Action.BACK)
            runAction(playback, Action.STATUS)
            assertEquals("\"15\"", eval(view, "document.title"))
            runAction(playback, Action.FORWARD)
            runAction(playback, Action.STATUS)
            assertEquals("\"25\"", eval(view, "document.title"))
            val timeline = runAction(playback, Action.STATUS)
            assertEquals(25.0, timeline?.position)
            assertEquals(7L, timeline?.droppedFrames)
            assertEquals(120L, timeline?.totalFrames)
            assertEquals(5.0, timeline?.bufferedAhead)
            assertEquals(90.0, timeline?.duration)
            assertEquals(listOf("Auto", "720p"), timeline?.qualityLevels)
            assertEquals(0, timeline?.currentQuality)
            runAction(playback, Action.QUALITY, 1.0)
            assertEquals(1, runAction(playback, Action.STATUS)?.currentQuality)
            assertEquals(listOf("Off", "English"), timeline?.captionTracks)
            runAction(playback, Action.CAPTIONS, 1.0)
            assertEquals(1, runAction(playback, Action.STATUS)?.currentCaption)
            runAction(playback, Action.CAPTIONS, 0.0)
            assertEquals(0, runAction(playback, Action.STATUS)?.currentCaption)
            assertEquals(0.0, timeline?.start)
            assertEquals(60.0, timeline?.end)
            runAction(playback, Action.SEEK, 45.0)
            assertEquals(45.0, runAction(playback, Action.STATUS)?.position)
            runAction(playback, Action.FINE_BACK)
            assertEquals(44.0, runAction(playback, Action.STATUS)?.position)
            runAction(playback, Action.FINE_FORWARD)
            assertEquals(45.0, runAction(playback, Action.STATUS)?.position)
            runAction(playback, Action.SPEED, 3.0)
            assertEquals(3.0, runAction(playback, Action.STATUS)?.speed)
            assertEquals(false, runAction(playback, Action.STATUS)?.muted)
            runAction(playback, Action.TOGGLE_MUTE)
            assertEquals(true, runAction(playback, Action.STATUS)?.muted)
            runAction(playback, Action.TOGGLE_MUTE)
            assertEquals(false, runAction(playback, Action.STATUS)?.muted)
            runAction(playback, Action.FULLSCREEN)
            runAction(playback, Action.STATUS)
            assertEquals("\"fullscreen requested\"", eval(view, "document.title"))
            assertEquals(true, runAction(playback, Action.STATUS)?.canSkipScene)
            runAction(playback, Action.SKIP_SCENE)
            val skipped = runAction(playback, Action.STATUS)
            assertEquals(55.0, skipped?.position)
            assertEquals(false, skipped?.canSkipScene)
            assertEquals(BrowserPlayback.SkipScene.HOST_PAGE, skipped?.skipScene)
            runAction(playback, Action.SKIP_SCENE)
            assertEquals(55.0, runAction(playback, Action.STATUS)?.position)
            assertEquals("\"55\"", eval(view, "document.title"))
            if (shadowFrames) {
                eval(view, "mountPlayer()")
                var replacement: BrowserPlayback.State? = null
                for (attempt in 0 until 30) {
                    replacement = runAction(playback, Action.STATUS)
                    if (replacement?.position == 25.0) break
                    Thread.sleep(50)
                }
                assertEquals("Replacement shadow-frame player must be detected without reloading", 25.0, replacement?.position)
                runAction(playback, Action.TOGGLE)
                assertEquals(true, runAction(playback, Action.STATUS)?.paused)
            }
        } finally {
            instrumentation.runOnMainSync { view.destroy() }
        }
    }

    @Test fun vidstackQualitySelectionUsesTheOwningCrossOriginPlayerAndRespectsReadonlyAndBounds() {
        lateinit var view: WebView
        lateinit var playback: BrowserPlayback
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            playback = BrowserPlayback { view }
            playback.install(view)
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse {
                    val html = if (request.url.host == "vidstack.example.test") """
                        <media-player id="unrelated"><video></video></media-player>
                        <media-player id="active"><media-provider><video></video></media-provider></media-player>
                        <script>
                        document.querySelector('#unrelated').qualities = {readonly:false,toArray:()=>[{height:144},{height:240}]};
                        const player = document.querySelector('#active');
                        const v = player.querySelector('video');
                        Object.defineProperties(v, {
                            readyState:{value:4}, paused:{value:false,writable:true}, currentTime:{value:20,writable:true},
                            seekable:{value:{length:1,start:()=>0,end:()=>120}}
                        });
                        v.play=()=>{v.paused=false;return Promise.resolve();};v.pause=()=>{v.paused=true;};
                        let auto=true, selected=2, writes=0;
                        const fullscreenRequests=[];
                        let providerFullscreen=0;
                        player.enterFullscreen=target=>{fullscreenRequests.push(target);return Promise.resolve();};
                        v.requestFullscreen=()=>{providerFullscreen++;return Promise.resolve();};
                        const makeLevels=count=>Array.from({length:count},(_,i)=>({height:[360,720,1080][i]||1440+i,
                            get selected(){return selected===i;},set selected(value){if(value){selected=i;auto=false;writes++;}}}));
                        let levels=makeLevels(3);
                        const list={readonly:false,toArray:()=>levels,get auto(){return auto;},autoSelect(){auto=true;writes++;}};
                        player.qualities=list;
                        addEventListener('message',event=>{
                            if(event.data==='fixture:readonly')list.readonly=true;
                            if(event.data==='fixture:loading'){list.readonly=false;levels=[];}
                            if(event.data==='fixture:many'){levels=makeLevels(30);selected=29;auto=false;}
                            if(event.data==='fixture:shadow'){
                                const host=document.createElement('div');player.appendChild(host);host.attachShadow({mode:'open'}).appendChild(v);
                            }
                            if(event.data==='fixture:report')parent.postMessage({writes,auto,selected,time:v.currentTime,paused:v.paused,
                                fullscreenRequests,providerFullscreen},'*');
                        });
                        </script>
                    """.trimIndent() else """
                        <script>addEventListener('message',event=>{if(event.data&&typeof event.data==='object')window.fixtureReport=event.data;});</script>
                        <iframe src="https://vidstack.example.test/player"></iframe>
                    """.trimIndent()
                    return android.webkit.WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
                }
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            view.loadUrl("https://host.example.test/")
        }
        fun message(command: String) {
            eval(view, "document.querySelector('iframe').contentWindow.postMessage('fixture:$command','*')")
            // A status round trip waits for frame-local commands before checking their effects.
            runAction(playback, Action.STATUS)
        }
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            assertEquals("true", eval(view, "document.querySelector('iframe').contentDocument===null"))
            val initial = runAction(playback, Action.STATUS)!!
            assertEquals(listOf("Auto", "360p", "720p", "1080p"), initial.qualityLevels)
            assertEquals(0, initial.currentQuality)
            runAction(playback, Action.QUALITY, 2.0)
            assertEquals(2, runAction(playback, Action.STATUS)?.currentQuality)
            runAction(playback, Action.QUALITY, 15.0) // Valid transport index, absent player choice.
            assertEquals(2, runAction(playback, Action.STATUS)?.currentQuality)
            runAction(playback, Action.QUALITY, 0.0)
            assertEquals(0, runAction(playback, Action.STATUS)?.currentQuality)
            message("report")
            assertEquals("2", eval(view, "window.fixtureReport.writes"))
            assertEquals("20", eval(view, "window.fixtureReport.time"))
            assertEquals("false", eval(view, "window.fixtureReport.paused"))
            runAction(playback, Action.FULLSCREEN)
            message("shadow")
            runAction(playback, Action.FULLSCREEN)
            message("report")
            assertEquals("[\"media\",\"media\"]", eval(view, "window.fixtureReport.fullscreenRequests"))
            assertEquals("0", eval(view, "window.fixtureReport.providerFullscreen"))
            message("readonly")
            assertTrue(runAction(playback, Action.STATUS)!!.qualityLevels.isEmpty())
            runAction(playback, Action.QUALITY, 1.0)
            message("report")
            assertEquals("2", eval(view, "window.fixtureReport.writes"))
            message("loading")
            assertTrue(runAction(playback, Action.STATUS)!!.qualityLevels.isEmpty())
            message("many")
            val bounded = runAction(playback, Action.STATUS)!!
            assertEquals(16, bounded.qualityLevels.size)
            assertNull("An unlisted selected level must not highlight another choice", bounded.currentQuality)
            runAction(playback, Action.QUALITY, 15.0)
            assertEquals(15, runAction(playback, Action.STATUS)?.currentQuality)
        } finally { instrumentation.runOnMainSync { view.destroy() } }
    }

    @Test fun fullscreenKeepsVidstackControlsAndPreservesLegacyWrapperAndBareVideoFallbacks() {
        lateinit var view: WebView
        lateinit var playback: BrowserPlayback
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view = WebView(instrumentation.targetContext)
            view.settings.javaScriptEnabled = true
            playback = BrowserPlayback { view }
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) { loaded.countDown() }
            }
            view.loadDataWithBaseURL("https://fullscreen.example.test/",
                "<media-player id='player'><media-provider><video></video></media-provider><button>Site controls</button></media-player>",
                "text/html", "UTF-8", null)
        }
        fun entered() = eval(view, "JSON.stringify(window.entered)")
        try {
            assertTrue(loaded.await(15, TimeUnit.SECONDS))
            eval(view, """
                const v=document.querySelector('video'), player=document.querySelector('#player');
                Object.defineProperties(v,{readyState:{value:4},paused:{value:false},currentTime:{value:20}});
                window.entered=[];
                v.requestFullscreen=()=>{entered.push('video');return Promise.resolve();};
                player.requestFullscreen=()=>{entered.push('wrapper');return Promise.resolve();};
                player.enterFullscreen=target=>{entered.push('vidstack:'+target);return Promise.resolve();};
            """.trimIndent())
            runAction(playback, Action.FULLSCREEN)
            assertEquals("\"[\\\"vidstack:media\\\"]\"", entered())
            eval(view, "delete player.enterFullscreen")
            runAction(playback, Action.FULLSCREEN)
            assertEquals("\"[\\\"vidstack:media\\\",\\\"wrapper\\\"]\"", entered())
            // A legacy wrapper must keep its existing wrapper target.
            eval(view, "const legacy=document.createElement('div');legacy.className='plyr';legacy.requestFullscreen=()=>{entered.push('legacy');return Promise.resolve();};document.body.appendChild(legacy);legacy.appendChild(v);")
            runAction(playback, Action.FULLSCREEN)
            assertEquals("\"legacy\"", eval(view, "entered.at(-1)"))
            eval(view, "document.body.appendChild(v)")
            runAction(playback, Action.FULLSCREEN)
            assertEquals("\"video\"", eval(view, "entered.at(-1)"))
            assertEquals("false", eval(view, "v.controls"))
        } finally { instrumentation.runOnMainSync { view.destroy() } }
    }

    private val time = "document.querySelector('iframe').contentDocument.body.shadowRoot.querySelector('video').currentTime"

    private fun eval(view: WebView, script: String): String? = await { result ->
        view.evaluateJavascript(script) { result(it) }
    }

    private fun runAction(playback: BrowserPlayback, action: Action, value: Double? = null): BrowserPlayback.State? =
        await { playback.update(action, value, it) }

    private fun <T> await(start: ((T?) -> Unit) -> Unit): T? {
        val done = CountDownLatch(1)
        var value: T? = null
        instrumentation.runOnMainSync {
            start { value = it; done.countDown() }
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return value
    }
}
