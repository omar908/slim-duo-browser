package com.squirrelly.slimbrowser.ui

import com.google.gson.Gson
import com.squirrelly.slimbrowser.data.BrowserContentCache
import com.squirrelly.slimbrowser.data.ExtractedLink
import com.squirrelly.slimbrowser.data.PageMetadata
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * JVM unit tests for the JSON extraction parsing logic used in [MainActivity.extractPageContent].
 *
 * These tests verify the Gson parsing directly — feeding in JSON strings and asserting
 * that the resulting [PageMetadata] and [ExtractedLink] objects are correct.
 *
 * We extract the parsing logic into a standalone helper function here to keep it testable
 * without instantiating an Activity.
 */
class JsonExtractionParserTest {

    @Before
    fun setUp() {
        BrowserContentCache.clear()
    }

    @After
    fun tearDown() {
        BrowserContentCache.clear()
    }

    // -------------------------------------------------------------------------
    // Helper: mirrors extractPageContent parsing logic
    // -------------------------------------------------------------------------

    data class RawLink(
        val text: String = "",
        val href: String = "",
        val section: String? = null,
        val isExternal: Boolean = false
    )

    data class RawMeta(
        val url: String = "",
        val title: String = "",
        val lang: String = "en",
        val wordCount: Int = 0,
        val bodyPreview: String = ""
    )

    data class ExtractionResult(
        val meta: RawMeta = RawMeta(),
        val links: List<RawLink> = emptyList()
    )

    private val gson = Gson()

    /**
     * Simulates the MainActivity parsing pipeline:
     * robust unescape with JsonParser -> Gson parse -> map to domain types -> update cache.
     *
     * Returns the parsed [ExtractionResult] or null on failure.
     */
    private fun parseAndUpdate(rawJson: String, pageUrl: String = "https://fallback.com"): ExtractionResult? {
        if (rawJson == "null") return null
        return try {
            val jsonStr = try {
                val parsedElement = com.google.gson.JsonParser.parseString(rawJson)
                if (parsedElement.isJsonPrimitive && parsedElement.asJsonPrimitive.isString) {
                    parsedElement.asString
                } else {
                    rawJson
                }
            } catch (e: Exception) {
                rawJson.removePrefix("\"").removeSuffix("\"").replace("\\\"", "\"").replace("\\\\", "\\")
            }

            val result = gson.fromJson(jsonStr, ExtractionResult::class.java)

            val metadata = PageMetadata(
                url = result.meta.url.ifEmpty { pageUrl },
                title = result.meta.title,
                lang = result.meta.lang,
                wordCount = result.meta.wordCount,
                bodyPreview = result.meta.bodyPreview
            )
            val extractedLinks = result.links.map { l ->
                ExtractedLink(
                    text = l.text,
                    href = l.href,
                    section = l.section,
                    isExternal = l.isExternal
                )
            }
            BrowserContentCache.update(metadata, extractedLinks)
            result
        } catch (e: Exception) {
            null
        }
    }

    // -------------------------------------------------------------------------
    // Happy path
    // -------------------------------------------------------------------------

    @Test
    fun `valid JSON produces correct PageMetadata in cache`() {
        val json = """{"meta":{"url":"https://example.com","title":"Example Domain","lang":"en","wordCount":99,"bodyPreview":"Hello world"},"links":[]}"""

        parseAndUpdate(json)

        val meta = BrowserContentCache.metadata
        assertEquals("https://example.com", meta.url)
        assertEquals("Example Domain", meta.title)
        assertEquals("en", meta.lang)
        assertEquals(99, meta.wordCount)
        assertEquals("Hello world", meta.bodyPreview)
    }

    @Test
    fun `valid JSON with links populates cache links correctly`() {
        val json = """
            {"meta":{"url":"https://example.com","title":"Test","lang":"en","wordCount":5,"bodyPreview":"Short"},
             "links":[
               {"text":"Click","href":"https://other.com","section":null,"isExternal":true},
               {"text":"Internal","href":"https://example.com/page","section":"Nav","isExternal":false}
             ]}
        """.trimIndent()

        parseAndUpdate(json)

        val links = BrowserContentCache.links
        assertEquals(2, links.size)
        assertEquals("https://other.com", links[0].href)
        assertTrue(links[0].isExternal)
        assertEquals("Nav", links[1].section)
        assertFalse(links[1].isExternal)
    }

    // -------------------------------------------------------------------------
    // Missing / optional fields
    // -------------------------------------------------------------------------

    @Test
    fun `missing lang field uses default 'en'`() {
        val json = """{"meta":{"url":"https://x.com","title":"X","wordCount":1,"bodyPreview":""},"links":[]}"""

        parseAndUpdate(json)

        assertEquals("en", BrowserContentCache.metadata.lang)
    }

    @Test
    fun `missing wordCount defaults to 0`() {
        val json = """{"meta":{"url":"https://x.com","title":"X","lang":"fr","bodyPreview":""},"links":[]}"""

        parseAndUpdate(json)

        assertEquals(0, BrowserContentCache.metadata.wordCount)
    }

    @Test
    fun `empty url falls back to provided page url`() {
        val json = """{"meta":{"url":"","title":"Empty URL","lang":"en","wordCount":0,"bodyPreview":""},"links":[]}"""

        parseAndUpdate(json, pageUrl = "https://fallback-page.com")

        assertEquals("https://fallback-page.com", BrowserContentCache.metadata.url)
    }

    @Test
    fun `section null for link is preserved correctly`() {
        val json = """{"meta":{"url":"https://a.com","title":"A","lang":"en","wordCount":1,"bodyPreview":""},"links":[{"text":"L","href":"https://b.com","section":null,"isExternal":true}]}"""

        parseAndUpdate(json)

        assertNull(BrowserContentCache.links[0].section)
    }

    // -------------------------------------------------------------------------
    // Error handling
    // -------------------------------------------------------------------------

    @Test
    fun `malformed JSON returns null and does not update cache`() {
        BrowserContentCache.update(
            PageMetadata(url = "https://old.com", title = "Old"),
            emptyList()
        )

        val result = parseAndUpdate("{broken json !!}")

        assertNull("Malformed JSON should return null", result)
        // Cache should retain old value
        assertEquals("https://old.com", BrowserContentCache.metadata.url)
    }

    @Test
    fun `null rawJson string returns null without crashing`() {
        val result = parseAndUpdate("null")
        assertNull(result)
        // Cache should still be in cleared/default state
        assertEquals("", BrowserContentCache.metadata.url)
    }

    @Test
    fun `partial JSON with missing links key does not crash`() {
        val json = """{"meta":{"url":"https://partial.com","title":"Partial","lang":"en","wordCount":1,"bodyPreview":"x"}}"""

        val result = parseAndUpdate(json)

        // Gson sets links to null → mapped to emptyList, or the parser handles it gracefully
        // Either way cache should have valid metadata and empty links
        assertNotNull("Partial JSON should still parse meta", result)
        assertEquals("https://partial.com", BrowserContentCache.metadata.url)
        assertTrue("Links should be empty for partial JSON", BrowserContentCache.links.isEmpty())
    }

    @Test
    fun `real world evaluateJavascript output with quotes and escapes parses cleanly`() {
        // Simulates evaluateJavascript wrapping a stringified JSON containing escaped quotes and newlines
        val rawWrappedJson = "\"{\\\"meta\\\":{\\\"url\\\":\\\"https://example.com\\\",\\\"title\\\":\\\"Article \\\\\\\"Breaking News\\\\\\\"\\\",\\\"lang\\\":\\\"en\\\",\\\"wordCount\\\":10,\\\"bodyPreview\\\":\\\"Line 1\\\\nLine 2\\\"},\\\"links\\\":[{\\\"text\\\":\\\"Click \\\\\\\"Here\\\\\\\"\\\",\\\"href\\\":\\\"https://example.com/page\\\",\\\"section\\\":\\\"Main\\\\nSection\\\",\\\"isExternal\\\":false}]}\""

        val result = parseAndUpdate(rawWrappedJson)

        assertNotNull("Complex escaped JSON from evaluateJavascript should parse without throwing", result)
        assertEquals("Article \"Breaking News\"", BrowserContentCache.metadata.title)
        assertEquals(1, BrowserContentCache.links.size)
        assertEquals("Click \"Here\"", BrowserContentCache.links[0].text)
        assertEquals("Main\nSection", BrowserContentCache.links[0].section)
    }
}
