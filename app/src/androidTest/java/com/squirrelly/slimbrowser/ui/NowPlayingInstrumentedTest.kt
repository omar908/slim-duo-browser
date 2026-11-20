package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.core.view.descendants
import androidx.lifecycle.setViewTreeLifecycleOwner
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListTracker
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListTrackerModule
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogState
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogGenre
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogQuery
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogKind
import com.squirrelly.slimbrowser.ui.bottomscreen.AnimeSeason
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackedAnime
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenServices
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingDialog
import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingPage
import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingSuggestion
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerInlineEditText
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleComposeView
import com.squirrelly.slimbrowser.ui.bottomscreen.showTrackerReddit
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerEntry
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerDetailsOverflow
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleMaterialTheme
import org.hamcrest.Matchers.allOf
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class NowPlayingInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java, false, false)

    @Test fun asynchronousPageResponseOpensEditableSearchOnAndroid() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("slimbrowser_tabs", Context.MODE_PRIVATE)
        val originalTabs = prefs.getString("open_tabs", null)
        val originalIndex = prefs.getInt("current_tab_index", 0)
        val submitted = AtomicReference<NowPlayingSuggestion>()
        try {
            val activity = rule.launchActivity(Intent(context, MainActivity::class.java).setData(Uri.parse("about:blank")))
            instrumentation.runOnMainSync {
                val view = moduleComposeView(activity, "now-playing-test", activity, activity) {
                    NowPlayingDialog(
                        inspect = { callback ->
                            Handler(Looper.getMainLooper()).post {
                                callback(NowPlayingPage("https://anikototv.to/watch",
                                    "Watch Example Episode 7", headings = listOf("Example"), playing = true))
                            }
                        },
                        onDismiss = {},
                        search = { submitted.set(it) })
                }
                // Keep browser chrome attached while its asynchronous WebView callbacks finish.
                activity.addContentView(view, ViewGroup.LayoutParams(-1, -1))
            }
            instrumentation.waitForIdleSync()
            onView(allOf(isAssignableFrom(TrackerInlineEditText::class.java), isDisplayed()))
                .check(matches(withText("Example")))
            assertNull(submitted.get())
            onView(allOf(withText("Search"), isDisplayed())).perform(click())
            assertEquals(NowPlayingSuggestion("Example", 7), submitted.get())
        } finally {
            rule.finishActivity()
            prefs.edit().apply {
                if (originalTabs == null) remove("open_tabs") else putString("open_tabs", originalTabs)
                putInt("current_tab_index", originalIndex)
            }.commit()
        }
    }
    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun trackerButtonInspectsTheActualTopWebViewAndOpensConfirmation() {
        inspectTopPage(secondary = false)
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun trackerButtonOpensConfirmationOnASecondaryDisplay() {
        inspectTopPage(secondary = true)
    }

    private fun inspectTopPage(secondary: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("slimbrowser_tabs", Context.MODE_PRIVATE)
        val originalTabs = prefs.getString("open_tabs", null)
        val originalIndex = prefs.getInt("current_tab_index", 0)
        val tracker = MyAnimeListTracker
        val field = tracker.javaClass.getDeclaredField("updates").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val updates = field.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val restored = tracker.javaClass.getDeclaredField("restored").apply { isAccessible = true }
        val previous = updates.value
        val wasRestored = restored.getBoolean(tracker)
        val displayPreferences = context.getSharedPreferences("myanimelist_tracker", Context.MODE_PRIVATE)
        val originalFull = displayPreferences.getBoolean("full_view", false)
        var mountedHost: BottomScreenModuleHost? = null
        var presentation: android.app.Presentation? = null
        var virtualDisplay: android.hardware.display.VirtualDisplay? = null
        var reader: android.media.ImageReader? = null
        try {
            val activity = rule.launchActivity(Intent(context, MainActivity::class.java).setData(Uri.parse("about:blank")))
            lateinit var web: WebView
            instrumentation.runOnMainSync {
                web = MainActivity::class.java.getDeclaredField("webView").apply { isAccessible = true }
                    .get(activity) as WebView
            }
            val initialNavigation = MainActivity::class.java.getDeclaredField("navigationJob").apply { isAccessible = true }
            var ready = false
            for (attempt in 0 until 500) {
                instrumentation.runOnMainSync {
                    val navigation = initialNavigation.get(activity) as? kotlinx.coroutines.Job
                    ready = navigation?.isActive != true
                }
                if (ready) break
                Thread.sleep(20)
            }
            assertTrue("Initial browser navigation must finish before installing the controlled page", ready)
            instrumentation.runOnMainSync {
                // The fixture replaces the initial page; do not depend on that page's
                // network progress or WebView's transient about:blank reporting.
                web.stopLoading()
                web.loadDataWithBaseURL("https://fixture.example/watch",
                    "<html><head><title>Watch Example Episode 7</title></head><body><h1>Example</h1><video></video></body></html>",
                    "text/html", "utf-8", "https://fixture.example/watch")
            }
            var loaded = false
            for (attempt in 0 until 100) {
                instrumentation.runOnMainSync { loaded = web.title == "Watch Example Episode 7" }
                if (loaded) break
                Thread.sleep(50)
            }
            assertTrue("Controlled top page must load", loaded)
            lateinit var view: androidx.compose.ui.platform.ComposeView
            val snapshot = AtomicReference<NowPlayingPage>()
            val inspected = java.util.concurrent.atomic.AtomicBoolean(false)
            instrumentation.runOnMainSync {
                val services = MainActivity::class.java.getDeclaredMethod("getBottomScreenServices")
                    .apply { isAccessible = true }.invoke(activity) as BottomScreenServices
                restored.setBoolean(tracker, true)
                val anime = TrackedAnime(42, "Example", 12, 3, "watching", 2026)
                updates.value = MyAnimeListTracker.State(account = "fixture", loadedList = true,
                    listEntries = listOf(anime), searchResults = listOf(anime),
                    season = AnimeSeason.current(), seasonal = listOf(anime),
                    catalogGenres = listOf(CatalogGenre(1, "Action")),
                    catalogBrowse = CatalogState(query = CatalogQuery(CatalogKind.TITLE, ""),
                        entries = listOf(anime)))
                if (secondary) {
                    reader = android.media.ImageReader.newInstance(1080, 1240, android.graphics.PixelFormat.RGBA_8888, 2)
                    reader!!.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper()))
                    virtualDisplay = activity.getSystemService(android.hardware.display.DisplayManager::class.java)
                        .createVirtualDisplay("Tracker sidebar test", 1080, 1240, 369, reader!!.surface,
                            android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                                android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
                    presentation = android.app.Presentation(activity, virtualDisplay!!.display)
                    presentation!!.window!!.decorView.setViewTreeLifecycleOwner(activity)
                }
                val moduleContext = presentation?.context ?: activity
                val routed = object : BottomScreenServices {
                    override val page = services.page
                    override fun openUrl(url: String) = services.openUrl(url)
                    override fun inspectNowPlaying(result: (NowPlayingPage?) -> Unit) {
                        inspected.set(true)
                        services.inspectNowPlaying { data -> snapshot.set(data); result(data) }
                    }
                }
                val module = MyAnimeListTrackerModule(false, activity)
                val host = BottomScreenModuleHost(moduleContext, activity, listOf(module), routed, module.id) {}
                mountedHost = host
                if (secondary) {
                    presentation!!.setContentView(host)
                    presentation!!.show()
                } else activity.addContentView(host, ViewGroup.LayoutParams(-1, -1))
                view = host.findViewWithTag(module.id)
            }
            instrumentation.waitForIdleSync()
            fun clickAction(label: String) {
                // Main-loop idleness alone does not wait for Compose's next frame.
                for (attempt in 0 until 100) {
                    var clicked = false
                    instrumentation.runOnMainSync { clicked = invokeTrackerAction(view, label) }
                    if (clicked) {
                        instrumentation.waitForIdleSync()
                        return
                    }
                    Thread.sleep(20)
                }
                fail("$label must become clickable")
            }
            clickAction("Tracker settings")
            clickAction("Full")
            assertTrue(displayPreferences.getBoolean("full_view", false))
            clickAction("Minimal")
            assertFalse(displayPreferences.getBoolean("full_view", true))
            clickAction("Search")
            clickAction("Discover")
            clickAction("Catalog")
            clickAction("Filters")
            clickAction("Seasonal")
            clickAction("Home")
            clickAction("Now Playing")
            for (attempt in 0 until 100) {
                instrumentation.waitForIdleSync()
                if (snapshot.get() != null) break
                Thread.sleep(50)
            }
            instrumentation.waitForIdleSync()
            assertTrue("Inspection service must be called", inspected.get())
            instrumentation.runOnMainSync {
                assertNotNull("Snapshot missing; top URL=${web.url}, title=${web.title}", snapshot.get())
                assertEquals("Watch Example Episode 7", snapshot.get().title)
            }
            if (secondary) {
                instrumentation.runOnMainSync {
                    val roots = android.view.inspector.WindowInspector.getGlobalWindowViews()
                        .filter { it.display?.displayId == virtualDisplay!!.display.displayId }
                    val views = roots.filterIsInstance<ViewGroup>().flatMap { it.descendants.toList() }
                    val editor = views.filterIsInstance<TrackerInlineEditText>().single()
                    assertTrue("Secondary dialog editor must be visible", editor.isShown)
                    assertEquals("Example", editor.text.toString())
                    val cancel = views.filterIsInstance<android.widget.Button>().single { it.text.toString() == "Cancel" }
                    assertTrue(cancel.performClick())
                }
            } else {
                onView(allOf(isAssignableFrom(TrackerInlineEditText::class.java), isDisplayed()))
                    .check(matches(withText("Example")))
                onView(allOf(withText("Cancel"), isDisplayed())).perform(click())
            }
            val discussion = AtomicReference<String>()
            instrumentation.runOnMainSync {
                showTrackerReddit(view, TrackedAnime(42, "Example", 12, 3, "watching", 2026), 7) {
                    discussion.set(it)
                }
            }
            instrumentation.waitForIdleSync()
            assertNull("Opening the confirmation must not navigate", discussion.get())
            if (secondary) {
                instrumentation.runOnMainSync {
                    val roots = android.view.inspector.WindowInspector.getGlobalWindowViews()
                        .filter { it.display?.displayId == virtualDisplay!!.display.displayId }
                    val views = roots.filterIsInstance<ViewGroup>().flatMap { it.descendants.toList() }
                    val editor = views.filterIsInstance<TrackerInlineEditText>().single()
                    assertTrue(editor.isShown)
                    assertEquals("7", editor.text.toString())
                    editor.setText("6")
                    assertTrue(views.filterIsInstance<android.widget.Button>()
                        .single { it.text.toString() == "Search r/anime" }.performClick())
                }
            } else {
                onView(allOf(isAssignableFrom(TrackerInlineEditText::class.java), isDisplayed()))
                    .check(matches(withText("7")))
                    .perform(androidx.test.espresso.action.ViewActions.replaceText("6"))
                onView(allOf(withText("Search r/anime"), isDisplayed())).perform(click())
            }
            assertTrue(discussion.get().contains("Example%20episode%206%20discussion"))
            val removed = java.util.concurrent.atomic.AtomicInteger()
            val openedDetails = java.util.concurrent.atomic.AtomicBoolean()
            val actionsReady = java.util.concurrent.atomic.AtomicBoolean()
            instrumentation.runOnMainSync {
                val anime = TrackedAnime(42, "Example", 12, 3, "watching", 2026)
                view.setContent {
                    androidx.compose.runtime.SideEffect { actionsReady.set(true) }
                    ModuleMaterialTheme {
                        androidx.compose.foundation.layout.Column {
                            TrackerEntry(anime, full = secondary, busy = false, draft = null, setDraft = {},
                                openMal = { discussion.set(it) }, viewPoster = {}, detectedEpisode = 7,
                                openDetails = { openedDetails.set(true) })
                            TrackerDetailsOverflow(anime, busy = false) { removed.incrementAndGet() }
                        }
                    }
                }
            }
            for (attempt in 0 until 100) {
                instrumentation.waitForIdleSync()
                if (actionsReady.get()) break
                Thread.sleep(20)
            }
            assertTrue("Entry action fixture must finish composing", actionsReady.get())
            fun dialogViews(): List<android.view.View> = android.view.inspector.WindowInspector.getGlobalWindowViews()
                .filter { it.display?.displayId == (virtualDisplay?.display?.displayId ?: view.display.displayId) }
                .filterIsInstance<ViewGroup>().flatMap { it.descendants.toList() }
            instrumentation.runOnMainSync {
                assertTrue(invokeTrackerOwnerAction(view.getChildAt(0), "Reddit discussion", longPress = true))
            }
            var tooltipVisible = false
            for (attempt in 0 until 100) {
                instrumentation.runOnMainSync {
                    tooltipVisible = dialogViews().any { trackerOwnerHasText(it, "Reddit discussion") }
                }
                if (tooltipVisible) break
                Thread.sleep(20)
            }
            assertTrue("Reddit long press must show its tooltip on the module display", tooltipVisible)
            instrumentation.runOnMainSync {
                assertTrue("Tooltip must not open the episode editor", dialogViews().filterIsInstance<TrackerInlineEditText>().isEmpty())
                assertFalse(openedDetails.get())
            }
            clickAction("Reddit discussion")
            instrumentation.runOnMainSync {
                val views = dialogViews()
                assertEquals("7", views.filterIsInstance<TrackerInlineEditText>().single().text.toString())
                assertFalse(openedDetails.get())
                views.filterIsInstance<android.widget.Button>().single { it.text.toString() == "Cancel" }.performClick()
            }
            clickAction("Show actions")
            var menuClicked = false
            for (attempt in 0 until 100) {
                instrumentation.runOnMainSync {
                    menuClicked = dialogViews().any { invokeTrackerOwnerAction(it, "Remove from My List") }
                }
                if (menuClicked) break
                Thread.sleep(20)
            }
            assertTrue("Overflow must expose Remove from My List", menuClicked)
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val views = dialogViews()
                assertEquals(0, removed.get())
                assertTrue(views.filterIsInstance<android.widget.TextView>().any { it.text.toString().contains("Example") })
                views.filterIsInstance<android.widget.Button>().single { it.text.toString() == "Cancel" }.performClick()
                assertEquals(0, removed.get())
            }
        } finally {
            instrumentation.runOnMainSync {
                mountedHost?.close()
                presentation?.dismiss()
                virtualDisplay?.release()
                reader?.close()
            }
            rule.finishActivity()
            updates.value = previous
            restored.setBoolean(tracker, wasRestored)
            displayPreferences.edit().putBoolean("full_view", originalFull).commit()
            prefs.edit().apply {
                if (originalTabs == null) remove("open_tabs") else putString("open_tabs", originalTabs)
                putInt("current_tab_index", originalIndex)
            }.commit()
        }
    }
    private fun invokeTrackerAction(view: androidx.compose.ui.platform.ComposeView, label: String): Boolean {
        return invokeTrackerOwnerAction(view.getChildAt(0), label)
    }

    private fun invokeTrackerOwnerAction(owner: android.view.View, label: String, longPress: Boolean = false): Boolean {
        val method = owner.javaClass.methods.firstOrNull { it.name.startsWith("getSemanticsOwner") } ?: return false
        val semantics = method
            .invoke(owner) as SemanticsOwner
        fun clickNode(node: SemanticsNode): Boolean {
            val matches = node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            if (matches) node.config.getOrNull(if (longPress) SemanticsActions.OnLongClick else SemanticsActions.OnClick)
                ?.action?.let { return it.invoke() }
            return node.children.any { clickNode(it) }
        }
        return clickNode(semantics.rootSemanticsNode)
    }

    private fun trackerOwnerHasText(owner: android.view.View, label: String): Boolean {
        val method = owner.javaClass.methods.firstOrNull { it.name.startsWith("getSemanticsOwner") } ?: return false
        val semantics = method.invoke(owner) as SemanticsOwner
        fun contains(node: SemanticsNode): Boolean =
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true || node.children.any(::contains)
        return contains(semantics.rootSemanticsNode)
    }
}
