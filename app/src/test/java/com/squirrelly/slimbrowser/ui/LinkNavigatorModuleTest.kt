package com.squirrelly.slimbrowser.ui

import androidx.activity.ComponentActivity
import android.view.ContextThemeWrapper
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.ExtractedLink
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LinkNavigatorModuleTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun linkModule_usesSharedPageData_andRestoresSearchWhenRemounted() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val context = ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser)
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val pageData = MutableLiveData(BrowserPageState(links = listOf(
            ExtractedLink("Documentation", "https://example.com/docs", "Help", false),
            ExtractedLink("News", "https://example.com/news", "Updates", false)
        ), status = BrowserPageState.Status.READY))
        val services = object : BottomScreenServices {
            override val page = pageData
            override fun openUrl(url: String) = Unit
        }
        val viewModel = LinkNavigatorViewModel()
        val module = LinkNavigatorModule(viewModel, controller.get())
        fun create() = BottomScreenModuleHost(context, owner, listOf(module), services, module.id) {}
        val first = create()
        try {
            assertNotNull(first.findViewWithTag<View>(LinkNavigatorModule.ID))
            assertEquals(4, viewModel.displayItems.value!!.size)
            viewModel.setQuery("Documentation")
            assertEquals(1, viewModel.displayItems.value!!.size)
            first.close()
            assertFalse(pageData.hasObservers())
            val restored = create()
            try {
                assertNotNull(restored.findViewWithTag<View>(LinkNavigatorModule.ID))
                assertEquals("Documentation", viewModel.query)
                assertEquals(1, viewModel.displayItems.value!!.size)
                pageData.value = BrowserPageState(status = BrowserPageState.Status.LOADING)
                assertTrue(viewModel.isLoading.value == true)
                assertTrue(viewModel.displayItems.value!!.isEmpty())
                pageData.value = BrowserPageState(status = BrowserPageState.Status.SCRIPTS_DISABLED)
                assertFalse(viewModel.isLoading.value == true)

            } finally {
                restored.close()
            }
            assertFalse(pageData.hasObservers())
        } finally {
            first.close()
            controller.pause().stop().destroy()
        }
    }
}
