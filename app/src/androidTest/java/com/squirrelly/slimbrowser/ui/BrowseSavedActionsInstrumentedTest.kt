package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class BrowseSavedActionsInstrumentedTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val origin = "https://browse-hides.example.invalid"
    private val site = SiteKey.fromUrl(origin)!!
    private val rule = SavedHideRule.from(listOf("div#overlay"))!!
    private lateinit var profile: PrivacyProfile
    private lateinit var browse: BrowseModule
    private lateinit var host: BottomScreenModuleHost
    private lateinit var scope: CoroutineScope
    private fun main(action: () -> Unit) = instrument.runOnMainSync(action)
    private fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    private fun lower() = descendants(host).filterIsInstance<WebView>().single()
    private fun js(script: String, navigating: Boolean = false): String {
        val done = CountDownLatch(1); val value = AtomicReference<String>()
        main { lower().evaluateJavascript(script) { value.set(it); done.countDown() } }
        if (!done.await(5, TimeUnit.SECONDS)) {
            // A navigation can discard an evaluation queued in the departing renderer context.
            if (navigating) return "null"
            fail("No JavaScript reply: $script")
        }
        return value.get()
    }
    private fun waitFor(script: String) {
        repeat(40) { if (js(script, navigating = true) == "true") return; Thread.sleep(50) }
        fail("Condition did not become true: $script")
    }
    private fun navigate(url: String, reload: Boolean = false) {
        js("document.documentElement.dataset.fixture='old'")
        main { if (reload) lower().reload() else browse.open(url) }
        waitFor("location.href==='$url'&&document.readyState==='complete'&&document.documentElement.dataset.fixture==='ready'")
    }
    private fun assertActions(active: Boolean) {
        waitFor("getComputedStyle(document.getElementById('overlay')).display==='${if (active) "none" else "block"}'&&" +
            "getComputedStyle(document.body).overflowY==='${if (active) "auto" else "hidden"}'")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('content')).display"))
    }
    private fun withBrowse(privateSession: Boolean = false, test: (Context) -> Unit) {
        var supported = false; main { supported = DocumentStartCsp.available() }; assumeTrue(supported)
        val context = instrument.targetContext
        main {
            val prefs = context.getSharedPreferences("browse-saved-actions-fixture", 0)
            prefs.edit().clear().commit()
            PrivacyProfile(prefs, false).savedHides.saveActions(site, rule, true)
            profile = PrivacyProfile(prefs, privateSession)
            val owner = object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.STARTED }
            }
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            browse = BrowseModule(profile, "Browse fixture", scope, {}) { request, _ ->
                val child = if (request.url.path == "/main") "<iframe id='child' src='$origin/child'></iframe>" else ""
                val html = """<html data-fixture='ready'><head><style>
                    body{overflow:hidden}#overlay,#content{display:block}
                    </style></head><body><div id='overlay'>Prompt</div><div id='content'>Content</div>$child</body></html>"""
                WebResourceResponse("text/html", "UTF-8", 200, "OK",
                    mapOf("Cache-Control" to "no-store", "Content-Security-Policy" to "script-src 'none'"),
                    ByteArrayInputStream(html.toByteArray()))
            }
            val other = object : BottomScreenModule {
                override val id = "other"
                override val titleRes = R.string.bottom_screen_links
                override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                    services: BottomScreenServices) = View(context)
            }
            val services = object : BottomScreenServices {
                override val page = MutableLiveData(BrowserPageState())
                override fun openUrl(url: String) = error("Browse must not navigate the top screen")
            }
            host = BottomScreenModuleHost(ContextThemeWrapper(context, R.style.Theme_SlimBrowser),
                owner, listOf(browse, other), services, browse.id) {}
        }
        try { test(context) } finally { main {
            host.close(); browse.close(); scope.cancel()
            context.getSharedPreferences("browse-saved-actions-fixture", 0).edit().clear().commit()
        } }
    }

    @Test fun savedActionsApplyInBrowseAndUpdatesWaitForNextDocument() = withBrowse {
        navigate("$origin/main")
        assertActions(true)
        waitFor("document.getElementById('child').contentDocument?.readyState==='complete'")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('child').contentDocument.getElementById('overlay')).display"))
        assertEquals("\"hidden\"", js("getComputedStyle(document.getElementById('child').contentDocument.body).overflowY"))
        lateinit var retained: WebView
        main { retained = lower(); assertTrue(host.selectModule("other")); assertTrue(host.selectModule(browse.id)); assertSame(retained, lower()) }
        assertActions(true)
        main { profile.savedHides.setEnabled(site, false) }
        assertActions(true) // No current-document injection or forced reload on edits.
        navigate("$origin/main", reload = true) // Direct renderer reload bypasses Browse.open/prepare.
        assertActions(false)
        main { profile.savedHides.setEnabled(site, true) }
        assertActions(false)
        navigate("$origin/next")
        assertActions(true)
        main { lower().goBack() }
        waitFor("location.href==='$origin/main'&&document.readyState==='complete'")
        assertActions(true)
        main { lower().goForward() }
        waitFor("location.href==='$origin/next'&&document.readyState==='complete'")
        assertActions(true)
        navigate("https://unrelated.example.invalid/other")
        assertActions(false)
        main { profile.savedHides.reset(site) }
        navigate("$origin/main")
        assertActions(false)
        main { profile.savedHides.saveActions(site, null, true) }
        navigate("$origin/repair-only")
        waitFor("getComputedStyle(document.body).overflowY==='auto'")
        assertEquals("\"block\"", js("getComputedStyle(document.getElementById('overlay')).display"))
    }

    @Test fun privateBrowseUsesItsOwnSessionRulesAndRecreatedViewsRestoreCurrentRules() = withBrowse(true) { context ->
        navigate("$origin/private")
        assertActions(true)
        main { profile.savedHides.reset(site) }
        navigate("$origin/private", reload = true)
        assertActions(false)
        main {
            val regular = PrivacyProfile(context.getSharedPreferences("browse-saved-actions-fixture", 0), false)
            assertEquals(listOf(rule), regular.savedHides.site(site).rules)
            assertTrue(regular.savedHides.site(site).restoreInteraction)
            // Close/recreate the lower page through the actual toolbar; its old handler/listener
            // must be released, and the replacement gets current private-session rules.
            val close = descendants(host).filterIsInstance<android.widget.Button>()
                .single { it.contentDescription == context.getString(R.string.bottom_screen_browse_close) }
            close.performClick()
        }
        main { profile.savedHides.saveActions(site, rule, true) }
        navigate("$origin/recreated")
        assertActions(true)
    }
}
