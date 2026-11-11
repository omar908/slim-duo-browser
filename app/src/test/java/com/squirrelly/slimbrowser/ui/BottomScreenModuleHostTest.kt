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
            val toolbar = host.getChildAt(0) as ViewGroup
            val star = toolbar.getChildAt(3)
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
