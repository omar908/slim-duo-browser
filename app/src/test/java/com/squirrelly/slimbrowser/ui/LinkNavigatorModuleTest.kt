package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.view.ContextThemeWrapper
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputEditText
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
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val context = ContextThemeWrapper(controller.get(), R.style.Theme_SlimBrowser)
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val pageData = MutableLiveData(BrowserPageState(links = listOf(
            ExtractedLink("Documentation", "https://example.com/docs", "Help", false),
            ExtractedLink("News", "https://example.com/news", "Updates", false)
        ), status = BrowserPageState.Status.READY))
        var opened: String? = null
        val services = object : BottomScreenServices {
            override val page = pageData
            override fun openUrl(url: String) { opened = url }
        }
        val viewModel = LinkNavigatorViewModel()
        val module = LinkNavigatorModule(viewModel)
        fun create() = BottomScreenModuleHost(context, owner, listOf(module), services, module.id) {}
        val first = create()
        try {
            assertEquals(View.GONE, first.findViewById<View>(R.id.btnCloseNavigator).visibility)
            assertEquals(View.GONE, first.findViewById<View>(R.id.sheetDragHandle).visibility)
            first.findViewById<TextInputEditText>(R.id.etLinkSearch).setText("Documentation")
            assertEquals(1, viewModel.displayItems.value!!.size)
            first.close()
            assertFalse(pageData.hasObservers())
            val restored = create()
            try {
                assertEquals("Documentation", restored.findViewById<TextInputEditText>(R.id.etLinkSearch).text.toString())
                val recycler = restored.findViewById<RecyclerView>(R.id.rvLinks)
                val adapter = recycler.adapter as LinkNavigatorAdapter
                val holder = adapter.onCreateViewHolder(recycler, adapter.getItemViewType(0))
                adapter.onBindViewHolder(holder, 0)
                holder.itemView.performClick()
                assertEquals("https://example.com/docs", opened)
                pageData.value = BrowserPageState(status = BrowserPageState.Status.LOADING)
                assertEquals(View.VISIBLE, restored.findViewById<View>(R.id.shimmerGroup).visibility)
                assertTrue(viewModel.displayItems.value!!.isEmpty())
                pageData.value = BrowserPageState(status = BrowserPageState.Status.SCRIPTS_DISABLED)
                assertEquals(View.GONE, restored.findViewById<View>(R.id.shimmerGroup).visibility)
                assertEquals(View.VISIBLE, restored.findViewById<View>(R.id.tvScriptsDisabledNotice).visibility)
                pageData.value = BrowserPageState(status = BrowserPageState.Status.READY)
                assertEquals(View.GONE, restored.findViewById<View>(R.id.tvScriptsDisabledNotice).visibility)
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
