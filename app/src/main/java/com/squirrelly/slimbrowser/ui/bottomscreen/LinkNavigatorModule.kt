package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputEditText
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.LinkNavigatorAdapter
import com.squirrelly.slimbrowser.ui.LinkNavigatorViewModel

/** First host module: page links, grouped search, and navigation on the main display. */
class LinkNavigatorModule(private val viewModel: LinkNavigatorViewModel) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.bottom_screen_links

    override fun createView(
        context: Context,
        parent: ViewGroup,
        lifecycleOwner: LifecycleOwner,
        services: BottomScreenServices
    ): View {
        val themedContext = moduleThemeContext(context)
        val panel = LayoutInflater.from(themedContext).inflate(R.layout.panel_link_navigator, parent, false)
        panel.findViewById<View>(R.id.sheetDragHandle).visibility = View.GONE
        panel.findViewById<View>(R.id.btnCloseNavigator).visibility = View.GONE
        val adapter = LinkNavigatorAdapter { services.openUrl(it.href) }
        panel.findViewById<RecyclerView>(R.id.rvLinks).apply {
            layoutManager = LinearLayoutManager(themedContext)
            this.adapter = adapter
        }
        panel.findViewById<TextInputEditText>(R.id.etLinkSearch).apply {
            setText(viewModel.query)
            doAfterTextChanged { viewModel.setQuery(it?.toString() ?: "") }
        }
        services.page.observe(lifecycleOwner) { page ->
            panel.findViewById<View>(R.id.tvScriptsDisabledNotice).visibility =
                if (page.status == BrowserPageState.Status.SCRIPTS_DISABLED) View.VISIBLE else View.GONE
            viewModel.setLoading(page.status == BrowserPageState.Status.LOADING)
            viewModel.loadLinks(page.links)
        }
        viewModel.displayItems.observe(lifecycleOwner) { adapter.submitList(it) }
        viewModel.isLoading.observe(lifecycleOwner) { loading ->
            panel.findViewById<View>(R.id.shimmerGroup).visibility = if (loading) View.VISIBLE else View.GONE
        }
        return panel
    }

    companion object { const val ID = "links" }
}
