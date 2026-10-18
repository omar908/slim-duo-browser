package com.squirrelly.slimbrowser.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.ExtractedLink

class LinkNavigatorAdapter(
    private val onLinkClicked: (ExtractedLink) -> Unit
) : ListAdapter<NavigatorItem, RecyclerView.ViewHolder>(NavigatorDiffCallback()) {

    companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_LINK = 1
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is NavigatorItem.Header -> VIEW_TYPE_HEADER
            is NavigatorItem.LinkRow -> VIEW_TYPE_LINK
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> {
                val view = inflater.inflate(R.layout.item_navigator_header, parent, false)
                HeaderViewHolder(view)
            }
            VIEW_TYPE_LINK -> {
                val view = inflater.inflate(R.layout.item_navigator_link, parent, false)
                LinkViewHolder(view, onLinkClicked)
            }
            else -> throw IllegalArgumentException("Unknown viewType: $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is NavigatorItem.Header -> (holder as HeaderViewHolder).bind(item)
            is NavigatorItem.LinkRow -> (holder as LinkViewHolder).bind(item.link)
        }
    }

    class HeaderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvSectionTitle: TextView = itemView.findViewById(R.id.tvSectionTitle)

        fun bind(item: NavigatorItem.Header) {
            tvSectionTitle.text = item.title
        }
    }

    class LinkViewHolder(
        itemView: View,
        private val onLinkClicked: (ExtractedLink) -> Unit
    ) : RecyclerView.ViewHolder(itemView) {
        private val tvLinkText: TextView = itemView.findViewById(R.id.tvLinkText)
        private val tvLinkHref: TextView = itemView.findViewById(R.id.tvLinkHref)
        private val ivExternalIcon: TextView = itemView.findViewById(R.id.ivExternalIcon)

        fun bind(link: ExtractedLink) {
            tvLinkText.text = link.text.ifEmpty { link.href }
            tvLinkHref.text = link.href
            ivExternalIcon.visibility = if (link.isExternal) View.VISIBLE else View.GONE

            itemView.setOnClickListener {
                onLinkClicked(link)
            }
        }
    }

    class NavigatorDiffCallback : DiffUtil.ItemCallback<NavigatorItem>() {
        override fun areItemsTheSame(oldItem: NavigatorItem, newItem: NavigatorItem): Boolean {
            return when {
                oldItem is NavigatorItem.Header && newItem is NavigatorItem.Header ->
                    oldItem.title == newItem.title
                oldItem is NavigatorItem.LinkRow && newItem is NavigatorItem.LinkRow ->
                    oldItem.link.href == newItem.link.href
                else -> false
            }
        }

        override fun areContentsTheSame(oldItem: NavigatorItem, newItem: NavigatorItem): Boolean {
            return oldItem == newItem
        }
    }
}
