package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.ExtractedLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import android.view.ContextThemeWrapper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LinkNavigatorAdapterTest {

    private lateinit var context: Context
    private lateinit var adapter: LinkNavigatorAdapter
    private var clickedLink: ExtractedLink? = null

    @Before
    fun setUp() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        context = ContextThemeWrapper(baseContext, R.style.Theme_SlimBrowser)
        clickedLink = null
        adapter = LinkNavigatorAdapter { link ->
            clickedLink = link
        }
    }

    @Test
    fun getItemViewType_header_returnsHeaderType() {
        adapter.submitList(listOf(NavigatorItem.Header("Header Title")))
        assertEquals(LinkNavigatorAdapter.VIEW_TYPE_HEADER, adapter.getItemViewType(0))
    }

    @Test
    fun getItemViewType_linkRow_returnsLinkType() {
        val link = ExtractedLink("Click", "https://link.com", null, false)
        adapter.submitList(listOf(NavigatorItem.LinkRow(link)))
        assertEquals(LinkNavigatorAdapter.VIEW_TYPE_LINK, adapter.getItemViewType(0))
    }

    @Test
    fun bindHeaderViewHolder_setsSectionTitle() {
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, LinkNavigatorAdapter.VIEW_TYPE_HEADER) as LinkNavigatorAdapter.HeaderViewHolder

        holder.bind(NavigatorItem.Header("Navigation Links"))
        val tvSection = holder.itemView.findViewById<TextView>(R.id.tvSectionTitle)
        assertEquals("Navigation Links", tvSection.text.toString())
    }

    @Test
    fun bindLinkViewHolder_setsLinkText() {
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, LinkNavigatorAdapter.VIEW_TYPE_LINK) as LinkNavigatorAdapter.LinkViewHolder
        val link = ExtractedLink("Example Title", "https://example.com", null, false)

        holder.bind(link)
        val tvText = holder.itemView.findViewById<TextView>(R.id.tvLinkText)
        assertEquals("Example Title", tvText.text.toString())
    }

    @Test
    fun bindLinkViewHolder_setsHref() {
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, LinkNavigatorAdapter.VIEW_TYPE_LINK) as LinkNavigatorAdapter.LinkViewHolder
        val link = ExtractedLink("Example", "https://example.com/target", null, false)

        holder.bind(link)
        val tvHref = holder.itemView.findViewById<TextView>(R.id.tvLinkHref)
        assertEquals("https://example.com/target", tvHref.text.toString())
    }

    @Test
    fun bindLinkViewHolder_externalLink_iconVisible() {
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, LinkNavigatorAdapter.VIEW_TYPE_LINK) as LinkNavigatorAdapter.LinkViewHolder
        val link = ExtractedLink("External", "https://external.com", null, true)

        holder.bind(link)
        val ivIcon = holder.itemView.findViewById<TextView>(R.id.ivExternalIcon)
        assertEquals(View.VISIBLE, ivIcon.visibility)
    }

    @Test
    fun bindLinkViewHolder_internalLink_iconGone() {
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, LinkNavigatorAdapter.VIEW_TYPE_LINK) as LinkNavigatorAdapter.LinkViewHolder
        val link = ExtractedLink("Internal", "https://internal.com", null, false)

        holder.bind(link)
        val ivIcon = holder.itemView.findViewById<TextView>(R.id.ivExternalIcon)
        assertEquals(View.GONE, ivIcon.visibility)
    }

    @Test
    fun linkRowClick_invokesOnLinkClickedCallback() {
        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, LinkNavigatorAdapter.VIEW_TYPE_LINK) as LinkNavigatorAdapter.LinkViewHolder
        val link = ExtractedLink("Tappable", "https://tap.com", null, false)

        holder.bind(link)
        holder.itemView.performClick()

        assertEquals("https://tap.com", clickedLink?.href)
    }

    @Test
    fun diffUtil_sameList_noDispatchedUpdates() {
        val diffCallback = LinkNavigatorAdapter.NavigatorDiffCallback()
        val item1 = NavigatorItem.Header("Header")
        val item2 = NavigatorItem.Header("Header")
        assertTrue(diffCallback.areItemsTheSame(item1, item2))
        assertTrue(diffCallback.areContentsTheSame(item1, item2))
    }
}
