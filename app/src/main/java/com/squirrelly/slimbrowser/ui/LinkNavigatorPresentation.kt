package com.squirrelly.slimbrowser.ui

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.view.View
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.LifecycleOwner
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputEditText
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.ExtractedLink

class LinkNavigatorPresentation(
    outerContext: Context,
    display: Display,
    private val lifecycleOwner: LifecycleOwner,
    private val viewModel: LinkNavigatorViewModel,
    private val onLinkTapped: (ExtractedLink) -> Unit
) : Presentation(outerContext, display) {

    private lateinit var adapter: LinkNavigatorAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.panel_link_navigator)

        // On a dedicated physical bottom screen:
        // - Hide the bottom-sheet drag handle pill
        // - Hide the close button (it functions as a permanent companion screen)
        findViewById<View>(R.id.sheetDragHandle)?.visibility = View.GONE
        findViewById<View>(R.id.btnCloseNavigator)?.visibility = View.GONE

        adapter = LinkNavigatorAdapter { link ->
            onLinkTapped(link)
        }

        val rvLinks = findViewById<RecyclerView>(R.id.rvLinks)
        rvLinks.layoutManager = LinearLayoutManager(context)
        rvLinks.adapter = adapter

        val etSearch = findViewById<TextInputEditText>(R.id.etLinkSearch)
        etSearch?.doAfterTextChanged { text ->
            viewModel.setQuery(text?.toString() ?: "")
        }

        viewModel.displayItems.observe(lifecycleOwner) { items ->
            adapter.submitList(items)
        }

        viewModel.isLoading.observe(lifecycleOwner) { loading ->
            findViewById<View>(R.id.shimmerGroup)?.visibility =
                if (loading) View.VISIBLE else View.GONE
        }
    }
}
