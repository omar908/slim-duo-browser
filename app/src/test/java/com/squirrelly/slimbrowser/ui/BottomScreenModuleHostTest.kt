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
        var inspections = 0
        val nowPlaying = NowPlayingPage("https://example.com/watch", "Example Episode 7")
        override fun inspectNowPlaying(result: (NowPlayingPage?) -> Unit) {
            inspections++
            result(nowPlaying)
        }
        var openedUrl: String? = null
        override fun openUrl(url: String) { openedUrl = url }
    }

    private class Module(override val id: String) : BottomScreenModule {
        override val titleRes = R.string.bottom_screen_links
        var updates = 0
        var userLeaves = 0
        override fun onUserLeave() { userLeaves++ }
        lateinit var owner: LifecycleOwner
        lateinit var mountedServices: BottomScreenServices
        override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                                services: BottomScreenServices): View {
            owner = lifecycleOwner
            mountedServices = services
            val text = TextView(context)
            services.page.observe(lifecycleOwner) {
                updates++
                text.text = it.metadata.title
            }
            text.setOnClickListener { services.openUrl("https://example.com/$id") }
            return text
        }
    }

    @Test fun userSwitchAndForegroundCloseNotifyDepartureOnce() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val first = Module("first"); val second = Module("second")
        val host = BottomScreenModuleHost(ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser),
            owner, listOf(first, second), Services(), first.id) {}
        try {
            assertEquals(0, first.userLeaves)
            host.selectModule(first.id); assertEquals(0, first.userLeaves)
            host.selectModule(second.id); assertEquals(1, first.userLeaves)
            host.close(); assertEquals(1, second.userLeaves)
            host.close(); assertEquals(1, second.userLeaves)
        } finally { host.close(); controller.pause().stop().destroy() }
    }
    @Test fun backgroundAndDisplayRestorationDoNotNotifyUserDeparture() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val context = ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser)
        val first = Module("first")
        val host = BottomScreenModuleHost(context, owner, listOf(first), Services(), first.id) {}
        try {
            owner.registry.currentState = Lifecycle.State.CREATED
            host.close()
            assertEquals(0, first.userLeaves)
            owner.registry.currentState = Lifecycle.State.STARTED
            val replacement = BottomScreenModuleHost(context, owner, listOf(first), Services(), first.id) {}
            replacement.close(preserveModuleState = true)
            assertEquals(0, first.userLeaves)
        } finally { host.close(); controller.pause().stop().destroy() }
    }
    @Test fun nowPlayingUsesTheBrowserServiceThroughTheModuleHost() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val services = Services()
        val module = Module("tracker")
        val host = BottomScreenModuleHost(ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser),
            owner, listOf(module), services, module.id) {}
        try {
            var snapshot: NowPlayingPage? = null
            module.mountedServices.inspectNowPlaying { snapshot = it }
            assertEquals(1, services.inspections)
            assertSame(services.nowPlaying, snapshot)
        } finally {
            host.close()
            controller.pause().stop().destroy()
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
            val density = context.resources.displayMetrics.density
            val width = (320 * density).toInt()
            val toolbar = host.getChildAt(0) as ViewGroup
            val battery = (toolbar.getChildAt(2) as ViewGroup).getChildAt(2) as ModuleBatteryStatus
            fun measureHost(pixels: Int) {
                host.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(pixels * 2, View.MeasureSpec.EXACTLY))
                battery.measure(View.MeasureSpec.makeMeasureSpec(battery.widthBudget, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            }
            fun batteryLabel(field: String, value: String) {
                ModuleBatteryStatus::class.java.getDeclaredField(field).apply { isAccessible = true }.set(battery, value)
            }
            // Robolectric's legacy paint measures glyphs more narrowly than the device.
            val estimate = "~11h 29m left (observed) ".repeat(6).trim()
            batteryLabel("percent", "72%")
            batteryLabel("estimateLabel", estimate)
            battery.requestLayout()
            measureHost(width)
            val selector = toolbar.getChildAt(0)
            val selectorWidth = selector.measuredWidth
            assertTrue(selectorWidth in 1 until width / 2)
            assertNotNull((selector as TextView).compoundDrawablesRelative[2])
            assertEquals("72%", battery.text.toString())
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
            measureHost(width)
            assertEquals(selectorWidth, selector.measuredWidth)
            assertEquals("72%", battery.text.toString())
            measureHost((680 * density).toInt())
            assertEquals(context.getString(R.string.bottom_screen_battery_combined, "72%", estimate), battery.text.toString())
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
        val moved = moveTile(original, MyAnimeListTrackerModule.ID, "settings")
        assertEquals(listOf("links", MyAnimeListTrackerModule.ID, "settings", "browse"), moved)
        preferences.saveOrder(moved)
        val reopened = ModulePreferences(context)
        assertEquals(moved, reopened.orderedIds(original))
        assertEquals(listOf("links", MyAnimeListTrackerModule.ID, "settings", "history"),
            reopened.orderedIds(listOf("links", "settings", MyAnimeListTrackerModule.ID, "history")))
        assertEquals("settings", reopened.defaultModule)
    }

    @Test fun pinnedModuleOrderStaysSeparateFromRegularModulesAndDefault() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        val prefs = ModulePreferences(context)
        prefs.defaultModule = "settings"
        prefs.pinnedModules = setOf("links", "browse")
        val order = listOf("links", "settings", "browse", "history")
        val pinned = prefs.pinnedModules
        val moved = moveTileInGroup(order, "browse", "links") { it in pinned }
        assertEquals(listOf("browse", "settings", "links", "history"), moved)
        assertEquals(moved, moveTileInGroup(moved, "browse", "settings") { it in pinned })
        prefs.saveOrder(moved)

        val restored = ModulePreferences(context)
        assertEquals(pinned, restored.pinnedModules)
        assertEquals("settings", restored.defaultModule)
        val (top, rest) = restored.orderedIds(order).partition { it in restored.pinnedModules }
        assertEquals(listOf("browse", "links"), top)
        assertEquals(listOf("settings", "history"), rest)
    }

    @Test fun linkActionFeedbackAppearsInTheModuleHost() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val services = object : BottomScreenServices {
            override val page = MutableLiveData(BrowserPageState())
            override fun openUrl(url: String) = Unit
            override fun showLinkActions(url: String, text: String?, anchor: View,
                                         extra: List<ModuleLinkAction>, feedback: (Int) -> Unit) {
                assertEquals("https://example.com/", url)
                assertEquals("Saved page", text)
                assertEquals(R.string.shortcut_pin, extra.single().label)
                feedback(R.string.link_new_tab_opened)
            }
        }
        val module = object : BottomScreenModule {
            override val id = "links-test"
            override val titleRes = R.string.bottom_screen_links
            override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                                    services: BottomScreenServices): View = View(context).apply {
                setOnClickListener {
                    services.showLinkActions("https://example.com/", "Saved page", this,
                        listOf(ModuleLinkAction(R.string.shortcut_pin) {}))
                }
            }
        }
        val host = BottomScreenModuleHost(ContextThemeWrapper(activity, R.style.Theme_SlimBrowser),
            owner, listOf(module), services, module.id) {}
        activity.setContentView(host)
        controller.visible()
        try {
            val content = host.getChildAt(1) as ViewGroup
            content.getChildAt(0).performClick()
            assertEquals(activity.getString(R.string.link_new_tab_opened), (content.getChildAt(1) as TextView).text)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
            assertEquals(1, content.childCount)
        } finally {
            host.close()
            controller.pause().stop().destroy()
        }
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

    @Test fun centralDefaultPickerAndHeaderShortcutRoundTripThroughOnePreference() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val context = ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser)
        val prefs = ModulePreferences(context)
        val original = prefs.defaultModule
        val first = Module("first"); val second = Module("second")
        val host = BottomScreenModuleHost(context, owner, listOf(first, second), Services(), "first") {}
        controller.get().setContentView(host)
        controller.visible()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        try {
            first.mountedServices.showModuleSettings("default", host)
            var dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            dialog.listView.performItemClick(null, 1, 1)
            assertEquals("second", ModulePreferences(context).defaultModule)
            val star = BottomScreenModuleHost::class.java.getDeclaredField("defaultButton").apply { isAccessible = true }.get(host) as View
            assertFalse(star.isSelected)
            host.selectModule("second")
            assertTrue(star.isSelected)
            host.selectModule("first")
            star.performClick()
            first.mountedServices.showModuleSettings("default", host)
            dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            assertEquals(0, dialog.listView.checkedItemPosition)
            dialog.dismiss()
        } finally {
            host.close(); prefs.defaultModule = original
            controller.pause().stop().destroy()
        }
    }
}
