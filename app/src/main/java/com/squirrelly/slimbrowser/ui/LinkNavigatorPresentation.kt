package com.squirrelly.slimbrowser.ui

import android.app.Presentation
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.Bundle
import android.view.Display
import android.view.View
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputEditText
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.ExtractedLink

/**
 * A [Presentation] that renders the Link Navigator companion UI natively on a secondary physical
 * display (e.g., the AYN Thor's bottom 4" screen).
 *
 * Key design choices:
 * - Context is wrapped with [R.style.Theme_SlimBrowser] so Material Components inflate correctly.
 *   Without this, [android.app.Presentation] uses the secondary display's bare system theme,
 *   causing [IllegalArgumentException] when inflating [TextInputLayout] or [TextInputEditText].
 * - Lifecycle observation is guarded to skip updates if the owner is no longer STARTED, preventing
 *   crashes when the Presentation is dismissed mid-delivery.
 */
class LinkNavigatorPresentation(
    outerContext: Context,
    display: Display,
    private val lifecycleOwner: LifecycleOwner,
    private val viewModel: LinkNavigatorViewModel,
    private val onLinkTapped: (ExtractedLink) -> Unit
) : Presentation(wrapWithAppTheme(outerContext), display) {

    private lateinit var adapter: LinkNavigatorAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.panel_link_navigator)

        // On the dedicated physical bottom screen:
        // - Hide the drag handle pill (not a bottom sheet)
        // - Hide the close button (permanent companion, user doesn't dismiss it)
        findViewById<View>(R.id.sheetDragHandle)?.visibility = View.GONE
        findViewById<View>(R.id.btnCloseNavigator)?.visibility = View.GONE

        adapter = LinkNavigatorAdapter { link -> onLinkTapped(link) }

        val rvLinks = findViewById<RecyclerView>(R.id.rvLinks)
        rvLinks.layoutManager = LinearLayoutManager(context)
        rvLinks.adapter = adapter

        val etSearch = findViewById<TextInputEditText>(R.id.etLinkSearch)
        etSearch?.doAfterTextChanged { text ->
            viewModel.setQuery(text?.toString() ?: "")
        }

        // Guard: only observe while the host Activity lifecycle is at least STARTED.
        // Presentation.show() is called from onResume so this is normally satisfied, but
        // defensive guarding prevents edge-case crashes during rapid rotation/display changes.
        viewModel.displayItems.observe(lifecycleOwner) { items ->
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                adapter.submitList(items)
            }
        }

        viewModel.isLoading.observe(lifecycleOwner) { loading ->
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                findViewById<View>(R.id.shimmerGroup)?.visibility =
                    if (loading) View.VISIBLE else View.GONE
            }
        }
    }

    companion object {
        /**
         * Wraps [context] with [R.style.Theme_SlimBrowser] so that Material Components
         * (TextInputLayout, TextInputEditText, etc.) can resolve their required theme attributes
         * when inflated inside a [Presentation] on a secondary display.
         */
        private fun wrapWithAppTheme(context: Context): Context =
            object : ContextWrapper(context) {
                override fun getTheme(): android.content.res.Resources.Theme {
                    val theme = super.getTheme()
                    theme.applyStyle(R.style.Theme_SlimBrowser, true)
                    return theme
                }
            }
    }
}
