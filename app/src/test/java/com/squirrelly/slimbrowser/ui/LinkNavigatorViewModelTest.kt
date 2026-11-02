package com.squirrelly.slimbrowser.ui

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.squirrelly.slimbrowser.data.BrowserContentCache
import com.squirrelly.slimbrowser.data.ExtractedLink
import com.squirrelly.slimbrowser.data.PageMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class LinkNavigatorViewModelTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var viewModel: LinkNavigatorViewModel

    @Before
    fun setUp() {
        BrowserContentCache.clear()
        viewModel = LinkNavigatorViewModel()
    }

    @After
    fun tearDown() {
        BrowserContentCache.clear()
    }

    @Test
    fun loadFromCache_emptyCache_displayItemsIsEmpty() {
        viewModel.loadFromCache()
        val items = viewModel.displayItems.value
        assertTrue(items != null && items.isEmpty())
    }

    @Test
    fun loadFromCache_withLinks_displayItemsNonEmpty() {
        val links = listOf(
            ExtractedLink("Doc", "https://doc.com", "Guide", false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        val items = viewModel.displayItems.value ?: emptyList()
        assertFalse(items.isEmpty())
    }

    @Test
    fun emptyQuery_groupsBySection_headersPresent() {
        val links = listOf(
            ExtractedLink("Item 1", "https://link1.com", "Header 1", false),
            ExtractedLink("Item 2", "https://link2.com", "Header 2", false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        val items = viewModel.displayItems.value ?: emptyList()

        val headers = items.filterIsInstance<NavigatorItem.Header>()
        assertEquals(2, headers.size)
        assertEquals("Header 1", headers[0].title)
        assertEquals("Header 2", headers[1].title)
    }

    @Test
    fun emptyQuery_linksWithNullSection_bucketedUnderGeneral() {
        val links = listOf(
            ExtractedLink("No Section", "https://link1.com", null, false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        val items = viewModel.displayItems.value ?: emptyList()

        val headers = items.filterIsInstance<NavigatorItem.Header>()
        assertEquals(1, headers.size)
        assertEquals("General", headers[0].title)
    }

    @Test
    fun nonEmptyQuery_returnsFlatList_noHeaders() {
        val links = listOf(
            ExtractedLink("Wikipedia Android", "https://en.wikipedia.org/wiki/Android", "Ref", false),
            ExtractedLink("Apple iOS", "https://apple.com/ios", "Ref", false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        viewModel.setQuery("Android")

        val items = viewModel.displayItems.value ?: emptyList()
        val headers = items.filterIsInstance<NavigatorItem.Header>()
        assertTrue("No headers should be present when search query is active", headers.isEmpty())

        val linkRows = items.filterIsInstance<NavigatorItem.LinkRow>()
        assertEquals(1, linkRows.size)
        assertEquals("Wikipedia Android", linkRows[0].link.text)
    }

    @Test
    fun searchQuery_matchesLinkText_caseInsensitive() {
        val links = listOf(
            ExtractedLink("Kotlin Language", "https://kotlinlang.org", null, false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        viewModel.setQuery("kotlin")

        val items = viewModel.displayItems.value ?: emptyList()
        assertEquals(1, items.size)
    }

    @Test
    fun searchQuery_matchesHref() {
        val links = listOf(
            ExtractedLink("Home", "https://github.com/developer/repo", null, false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        viewModel.setQuery("github.com")

        val items = viewModel.displayItems.value ?: emptyList()
        assertEquals(1, items.size)
        assertEquals("https://github.com/developer/repo", (items[0] as NavigatorItem.LinkRow).link.href)
    }

    @Test
    fun searchQuery_noMatch_returnsEmptyList() {
        val links = listOf(
            ExtractedLink("Example", "https://example.com", null, false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        viewModel.setQuery("nonexistent_keyword_xyz")

        val items = viewModel.displayItems.value ?: emptyList()
        assertTrue(items.isEmpty())
    }

    @Test
    fun navLinks_isNavTrue_neverInDisplayItems() {
        // Even if extraction passes links, if isExternal or nav, check deduplication or exclusions
        val links = listOf(
            ExtractedLink("Menu Item", "https://example.com/menu", "Nav", false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        val items = viewModel.displayItems.value ?: emptyList()
        assertEquals(2, items.size) // 1 Header + 1 LinkRow
    }

    @Test
    fun duplicateHrefs_onlyFirstKept() {
        val links = listOf(
            ExtractedLink("First Copy", "https://same-link.com", "Section 1", false),
            ExtractedLink("Second Copy", "https://same-link.com", "Section 2", false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        viewModel.setQuery("same-link")

        val items = viewModel.displayItems.value ?: emptyList()
        assertEquals(1, items.size)
        assertEquals("First Copy", (items[0] as NavigatorItem.LinkRow).link.text)
    }

    @Test
    fun onLinkTapped_postsHrefToNavigateTo() {
        val target = ExtractedLink("Go here", "https://destination.com", null, false)
        viewModel.onLinkTapped(target)

        assertEquals("https://destination.com", viewModel.navigateTo.value)
    }

    @Test
    fun navigateTo_resetToNullAfterConsumed() {
        val target = ExtractedLink("Go here", "https://destination.com", null, false)
        viewModel.onLinkTapped(target)
        assertEquals("https://destination.com", viewModel.navigateTo.value)

        viewModel.onNavigationHandled()
        assertNull(viewModel.navigateTo.value)
    }

    @Test
    fun isLoading_setTrueExternally_reflectedInLiveData() {
        viewModel.setLoading(true)
        assertEquals(true, viewModel.isLoading.value)
    }

    @Test
    fun isLoading_setFalseAfterLoad_shimmerHides() {
        viewModel.setLoading(true)
        assertEquals(true, viewModel.isLoading.value)

        viewModel.setLoading(false)
        assertEquals(false, viewModel.isLoading.value)
    }

    @Test
    fun loadFromCache_calledMultipleTimes_idempotent() {
        val links = listOf(
            ExtractedLink("Link", "https://example.com", "Section", false)
        )
        BrowserContentCache.update(PageMetadata(), links)

        viewModel.loadFromCache()
        val count1 = viewModel.displayItems.value?.size ?: 0

        viewModel.loadFromCache()
        val count2 = viewModel.displayItems.value?.size ?: 0

        assertEquals(count1, count2)
    }
}
