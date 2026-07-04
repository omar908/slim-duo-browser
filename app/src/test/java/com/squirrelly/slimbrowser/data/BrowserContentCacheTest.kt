package com.squirrelly.slimbrowser.data

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class BrowserContentCacheTest {

    @Before
    fun setUp() {
        BrowserContentCache.clear()
    }

    @After
    fun tearDown() {
        BrowserContentCache.clear()
    }

    // -------------------------------------------------------------------------
    // update() tests
    // -------------------------------------------------------------------------

    @Test
    fun `update replaces metadata with new values`() {
        val newMeta = PageMetadata(
            url = "https://example.com",
            title = "Example Domain",
            lang = "en",
            wordCount = 42,
            bodyPreview = "This domain is for use in illustrative examples."
        )
        BrowserContentCache.update(newMeta, emptyList())

        val cached = BrowserContentCache.metadata
        assertEquals("https://example.com", cached.url)
        assertEquals("Example Domain", cached.title)
        assertEquals("en", cached.lang)
        assertEquals(42, cached.wordCount)
        assertTrue(cached.bodyPreview.startsWith("This domain"))
    }

    @Test
    fun `update replaces links with new list`() {
        val link1 = ExtractedLink("Link A", "https://a.com", null, true)
        val link2 = ExtractedLink("Link B", "https://b.com", "Section 1", false)
        BrowserContentCache.update(PageMetadata(url = "https://example.com"), listOf(link1, link2))

        assertEquals(2, BrowserContentCache.links.size)
        assertEquals("https://a.com", BrowserContentCache.links[0].href)
        assertEquals("https://b.com", BrowserContentCache.links[1].href)
    }

    @Test
    fun `update called twice keeps only the latest values`() {
        BrowserContentCache.update(
            PageMetadata(url = "https://first.com", title = "First"),
            listOf(ExtractedLink("old", "https://old.com", null, false))
        )
        BrowserContentCache.update(
            PageMetadata(url = "https://second.com", title = "Second"),
            listOf(ExtractedLink("new", "https://new.com", null, true))
        )

        assertEquals("https://second.com", BrowserContentCache.metadata.url)
        assertEquals(1, BrowserContentCache.links.size)
        assertEquals("https://new.com", BrowserContentCache.links[0].href)
    }

    // -------------------------------------------------------------------------
    // clear() tests
    // -------------------------------------------------------------------------

    @Test
    fun `clear resets metadata to empty defaults`() {
        BrowserContentCache.update(PageMetadata(url = "https://example.com", title = "Test"), emptyList())
        BrowserContentCache.clear()

        val meta = BrowserContentCache.metadata
        assertEquals("", meta.url)
        assertEquals("", meta.title)
        assertEquals("en", meta.lang) // Default lang
        assertEquals(0, meta.wordCount)
        assertEquals("", meta.bodyPreview)
    }

    @Test
    fun `clear empties links list`() {
        BrowserContentCache.update(
            PageMetadata(),
            listOf(ExtractedLink("A", "https://a.com", null, false))
        )
        BrowserContentCache.clear()

        assertTrue("Links should be empty after clear", BrowserContentCache.links.isEmpty())
    }

    @Test
    fun `clear on already-empty cache does not throw`() {
        // Already cleared in setUp; calling again should be a no-op
        assertDoesNotThrow { BrowserContentCache.clear() }
        assertTrue(BrowserContentCache.links.isEmpty())
    }

    // -------------------------------------------------------------------------
    // Concurrency tests
    // -------------------------------------------------------------------------

    @Test
    fun `concurrent updates do not corrupt state or throw`() {
        val threadCount = 50
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(threadCount)
        val errors = mutableListOf<Throwable>()

        repeat(threadCount) { i ->
            executor.submit {
                try {
                    BrowserContentCache.update(
                        PageMetadata(url = "https://page$i.com", title = "Page $i"),
                        listOf(ExtractedLink("Link $i", "https://link$i.com", null, i % 2 == 0))
                    )
                } catch (t: Throwable) {
                    synchronized(errors) { errors.add(t) }
                } finally {
                    latch.countDown()
                }
            }
        }

        assertTrue("All threads should complete within 5s", latch.await(5, TimeUnit.SECONDS))
        executor.shutdown()

        assertTrue("No exceptions should be thrown during concurrent updates: $errors", errors.isEmpty())

        // Final state should be internally consistent (some valid page, 1 link per update)
        val finalMeta = BrowserContentCache.metadata
        assertTrue("URL should be set to one of the pages", finalMeta.url.startsWith("https://page"))
        assertTrue("Links list should have 1 entry (last update wins)", BrowserContentCache.links.size <= 1)
    }

    // Helper to assert no exception is thrown
    private fun assertDoesNotThrow(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            fail("Expected no exception but got: ${t.javaClass.simpleName}: ${t.message}")
        }
    }
}
