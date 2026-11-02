package com.squirrelly.slimbrowser.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BrowserContentCacheSnapshotTest {

    @Before
    fun setUp() {
        BrowserContentCache.clear()
    }

    @After
    fun tearDown() {
        BrowserContentCache.clear()
    }

    @Test
    fun snapshot_emptyCache_returnsEmptyList() {
        val snapshot = BrowserContentCache.snapshot()
        assertTrue("Snapshot of empty cache should be empty", snapshot.isEmpty())
    }

    @Test
    fun snapshot_populatedCache_returnsAllLinks() {
        val links = listOf(
            ExtractedLink("Link 1", "https://example.com/1", "Section A", false),
            ExtractedLink("Link 2", "https://example.com/2", "Section B", true)
        )
        BrowserContentCache.update(PageMetadata(url = "https://example.com"), links)

        val snapshot = BrowserContentCache.snapshot()
        assertEquals(2, snapshot.size)
        assertEquals("https://example.com/1", snapshot[0].href)
        assertEquals("https://example.com/2", snapshot[1].href)
    }

    @Test
    fun snapshot_returnsImmutableCopy_notSameReference() {
        val originalLinks = listOf(
            ExtractedLink("Link 1", "https://example.com/1", null, false)
        )
        BrowserContentCache.update(PageMetadata(), originalLinks)

        val snapshot = BrowserContentCache.snapshot()
        // Mutating the cache afterwards should not affect the previously taken snapshot
        BrowserContentCache.clear()

        assertEquals(1, snapshot.size)
        assertEquals("https://example.com/1", snapshot[0].href)
        assertTrue(BrowserContentCache.snapshot().isEmpty())
    }

    @Test
    fun snapshot_afterClear_returnsEmptyList() {
        val links = listOf(ExtractedLink("Test", "https://test.com", null, false))
        BrowserContentCache.update(PageMetadata(), links)
        BrowserContentCache.clear()

        val snapshot = BrowserContentCache.snapshot()
        assertTrue(snapshot.isEmpty())
    }
}
