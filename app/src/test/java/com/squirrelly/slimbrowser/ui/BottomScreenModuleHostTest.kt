package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BottomScreenModuleHostTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private class Services : BottomScreenServices {
        override val page = MutableLiveData(BrowserPageState())
        var openedUrl: String? = null
        override fun openUrl(url: String) { openedUrl = url }
    }

    private class Module(override val id: String) : BottomScreenModule {
        override val titleRes = R.string.bottom_screen_links
        var updates = 0
        lateinit var owner: LifecycleOwner
        override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                                services: BottomScreenServices): View {
            owner = lifecycleOwner
            val text = TextView(context)
            services.page.observe(lifecycleOwner) {
                updates++
                text.text = it.metadata.title
            }
            text.setOnClickListener { services.openUrl("https://example.com/$id") }
            return text
        }
    }

    @Test
    fun switchingModules_releasesObserversAndRoutesBrowserActions() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val services = Services()
        val first = Module("first")
        val second = Module("second")
        var selected = ""
        val host = BottomScreenModuleHost(ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser),
            owner, listOf(first, second), services, first.id) { selected = it }
        try {
            assertEquals(1, first.updates)
            assertTrue(host.selectModule(second.id))
            assertEquals(Lifecycle.State.DESTROYED, first.owner.lifecycle.currentState)
            services.page.value = BrowserPageState(status = BrowserPageState.Status.READY)
            assertEquals("Inactive module must stop receiving page updates", 1, first.updates)
            assertEquals(2, second.updates)
            assertEquals(second.id, selected)
            val content = host.getChildAt(1) as ViewGroup
            content.getChildAt(0).performClick()
            assertEquals("https://example.com/second", services.openedUrl)
            assertFalse(host.selectModule("missing"))

            owner.registry.currentState = Lifecycle.State.CREATED
            services.page.value = BrowserPageState(status = BrowserPageState.Status.LOADING)
            assertEquals("Background module must not receive updates", 2, second.updates)
            owner.registry.currentState = Lifecycle.State.STARTED
            assertEquals(3, second.updates)
            host.close()
            assertEquals(Lifecycle.State.DESTROYED, second.owner.lifecycle.currentState)
            assertFalse(services.page.hasObservers())
        } finally {
            host.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun defaultButtonPersistsTheChosenModule() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val context = ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser)
        val prefs = ModulePreferences(context)
        val previous = prefs.defaultModule
        val host = BottomScreenModuleHost(context, owner, listOf(Module("first"), Module("second")),
            Services(), "first") {}
        try {
            assertTrue(host.selectModule("second"))
            val star = host.findViewWithText("Default")
            assertEquals("Default", (star as android.widget.TextView).text.toString())
            star.performClick()
            assertEquals("second", ModulePreferences(context).defaultModule)
            assertTrue(star.isSelected)
            host.selectModule("first")
            assertFalse(star.isSelected)
            assertEquals("second", ModulePreferences(context).defaultModule)
        } finally {
            host.close()
            prefs.defaultModule = previous
            controller.pause().stop().destroy()
        }
    }

    @Test fun narrowSheetKeepsTheLauncherVisibleAndCanReturnToTheSameMount() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val context = ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser)
        val first = Module("first")
        val host = BottomScreenModuleHost(context, owner, listOf(first, SingleDisplayBrowseModule),
            Services(), first.id) {}
        try {
            host.setCloseAction {}
            val width = (320 * context.resources.displayMetrics.density).toInt()
            host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(width * 2, View.MeasureSpec.EXACTLY))
            val header = host.getChildAt(0) as ViewGroup
            val toolbar = header.getChildAt(0) as ViewGroup
            val selector = toolbar.getChildAt(0)
            assertEquals(2, header.childCount)
            assertTrue(selector.measuredWidth in 1 until width / 2)
            assertEquals(context.getString(R.string.bottom_screen_module_selector, "Links"), selector.contentDescription)
            val content = host.getChildAt(1) as ViewGroup
            val mounted = content.getChildAt(0)
            selector.performClick()
            assertEquals(2, content.childCount)
            assertEquals(View.GONE, mounted.visibility)
            assertEquals(Lifecycle.State.STARTED, first.owner.lifecycle.currentState)
            assertTrue(host.selectModule(first.id))
            assertEquals(1, content.childCount)
            assertSame(mounted, content.getChildAt(0))
            assertEquals(View.VISIBLE, mounted.visibility)
            assertTrue(host.selectModule(BrowseModule.ID))
            assertEquals(context.getString(R.string.bottom_screen_browse_requires_secondary),
                (content.getChildAt(0) as TextView).text.toString())
        } finally {
            host.close()
            controller.pause().stop().destroy()
        }
    }

    private fun View.findViewWithText(text: String): TextView {
        val matches = arrayListOf<View>()
        findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT)
        return matches.filterIsInstance<TextView>().single { it.text.toString() == text }
    }

    @Test fun tileOrderPersistsWithNewAndRemovedModulesAndKeepsDefault() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        val preferences = ModulePreferences(context)
        preferences.defaultModule = "settings"
        val original = listOf("links", "settings", "browse", MyAnimeListTrackerModule.ID)
        val moved = moveModuleTile(original, MyAnimeListTrackerModule.ID, "settings")
        assertEquals(listOf("links", MyAnimeListTrackerModule.ID, "settings", "browse"), moved)
        preferences.saveOrder(moved)
        val reopened = ModulePreferences(context)
        assertEquals(moved, reopened.orderedIds(original))
        assertEquals(listOf("links", MyAnimeListTrackerModule.ID, "settings", "history"),
            reopened.orderedIds(listOf("links", "settings", MyAnimeListTrackerModule.ID, "history")))
        assertEquals("settings", reopened.defaultModule)
    }

    @Test
    fun savedSelectionIsRestored_andUnknownSelectionFallsBackToFirstModule() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val context = ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser)
        val modules = listOf(Module("first"), Module("second"))
        var selected = ""
        val host = BottomScreenModuleHost(context, owner, modules, Services(), "second") { selected = it }
        assertEquals("second", selected)
        host.close()
        val fallback = BottomScreenModuleHost(context, owner, modules, Services(), "removed") { selected = it }
        assertEquals("first", selected)
        fallback.close()
        val single = BottomScreenModuleHost(context, owner, listOf(modules[0]), Services(), "first") {}
        assertEquals(View.GONE, single.getChildAt(0).visibility)
        single.close()
        controller.pause().stop().destroy()
    }
}
