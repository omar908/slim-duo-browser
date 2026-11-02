package com.squirrelly.slimbrowser.ui

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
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
 * - Uses the 3-argument [Presentation] constructor with [R.style.Theme_SlimBrowser] so that
 *   Material Components resolve their required theme attributes correctly. The default 2-arg
 *   constructor uses the secondary display's bare system theme via the internal
 *   [android.app.Presentation.createPresentationContext] path, which resolves `presentationTheme`
 *   from the system — not our app theme. Passing the theme ID directly bypasses that lookup.
 * - Lifecycle observation is guarded to skip updates if the owner is no longer STARTED.
 */
class LinkNavigatorPresentation(
    outerContext: Context,
    display: Display,
    private val lifecycleOwner: LifecycleOwner,
    private val viewModel: LinkNavigatorViewModel,
    private val onLinkTapped: (ExtractedLink) -> Unit
) : Presentation(outerContext, display, R.style.Theme_SlimBrowser) {

    private lateinit var adapter: LinkNavigatorAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            setContentView(R.layout.panel_link_navigator)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to inflate panel_link_navigator on secondary display", e)
            return
        }

        // On the dedicated physical bottom screen:
        // - Hide the drag handle pill (not a bottom sheet)
        // - Hide the close button (permanent companion, user never dismisses it)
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
        private const val TAG = "LinkNavPresentation"

        /**
         * Shows a [LinkNavigatorPresentation] safely by deferring [show] to the next main-thread
         * message loop iteration. This avoids a race where the host Activity window has not yet
         * been fully attached to the WindowManager at the point [setupNavigatorForMode] is called
         * inside [android.app.Activity.onCreate].
         *
         * @return The created presentation (already queued to show).
         */
        fun createAndShow(
            outerContext: Context,
            display: Display,
            lifecycleOwner: LifecycleOwner,
            viewModel: LinkNavigatorViewModel,
            onLinkTapped: (ExtractedLink) -> Unit
        ): LinkNavigatorPresentation {
            val presentation = LinkNavigatorPresentation(
                outerContext, display, lifecycleOwner, viewModel, onLinkTapped
            )
            // Post to next looper cycle so the Activity window is fully ready
            Handler(Looper.getMainLooper()).post {
                // The Activity may have stopped before this queued show runs.
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    return@post
                }
                try {
                    if (!presentation.isShowing) {
                        presentation.show()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to show LinkNavigatorPresentation on display ${display.displayId}", e)
                }
            }
            return presentation
        }
    }
}
