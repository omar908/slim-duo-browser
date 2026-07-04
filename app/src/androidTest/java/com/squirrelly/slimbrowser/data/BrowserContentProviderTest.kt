package com.squirrelly.slimbrowser.data

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented integration tests for [BrowserContentProvider].
 *
 * Requires a connected device or emulator.
 * Run with: ./gradlew connectedDebugAndroidTest
 *
 * These tests pre-seed [BrowserContentCache] with known data and assert
 * that the Content Provider returns correctly shaped cursors.
 */
@RunWith(AndroidJUnit4::class)
class BrowserContentProviderTest {

    private lateinit var resolver: ContentResolver
    private val baseUri = Uri.parse("content://${BrowserContentProvider.AUTHORITY}")

    @Before
    fun setUp() {
        resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        BrowserContentCache.clear()
    }

    @After
    fun tearDown() {
        BrowserContentCache.clear()
    }

    // -------------------------------------------------------------------------
    // /currentpage endpoint
    // -------------------------------------------------------------------------

    @Test
    fun currentpage_returns_correct_column_names() {
        val uri = Uri.withAppendedPath(baseUri, "currentpage")
        val cursor = resolver.query(uri, null, null, null, null)

        assertNotNull("Cursor should not be null", cursor)
        cursor!!.use {
            val columns = it.columnNames.toList()
            assertTrue("url column missing", columns.contains("url"))
            assertTrue("title column missing", columns.contains("title"))
            assertTrue("lang column missing", columns.contains("lang"))
            assertTrue("word_count column missing", columns.contains("word_count"))
            assertTrue("body_preview column missing", columns.contains("body_preview"))
        }
    }

    @Test
    fun currentpage_returns_seeded_metadata_values() {
        val expectedMeta = PageMetadata(
            url = "https://test.com",
            title = "Test Page",
            lang = "fr",
            wordCount = 123,
            bodyPreview = "Preview text here"
        )
        BrowserContentCache.update(expectedMeta, emptyList())

        val uri = Uri.withAppendedPath(baseUri, "currentpage")
        val cursor = resolver.query(uri, null, null, null, null)!!
        cursor.use {
            assertTrue("Cursor should have at least one row", it.moveToFirst())
            assertEquals("https://test.com", it.getString(it.getColumnIndexOrThrow("url")))
            assertEquals("Test Page", it.getString(it.getColumnIndexOrThrow("title")))
            assertEquals("fr", it.getString(it.getColumnIndexOrThrow("lang")))
            assertEquals(123, it.getInt(it.getColumnIndexOrThrow("word_count")))
            assertEquals("Preview text here", it.getString(it.getColumnIndexOrThrow("body_preview")))
        }
    }

    // -------------------------------------------------------------------------
    // /links endpoint
    // -------------------------------------------------------------------------

    @Test
    fun links_returns_one_row_per_seeded_link() {
        val testLinks = listOf(
            ExtractedLink("Link 1", "https://one.com", null, true),
            ExtractedLink("Link 2", "https://two.com", "Section A", false),
            ExtractedLink("Link 3", "https://three.com", "Section B", true)
        )
        BrowserContentCache.update(PageMetadata(), testLinks)

        val uri = Uri.withAppendedPath(baseUri, "links")
        val cursor = resolver.query(uri, null, null, null, null)!!
        cursor.use {
            assertEquals("Should return exactly 3 rows", 3, it.count)

            it.moveToFirst()
            assertEquals("https://one.com", it.getString(it.getColumnIndexOrThrow("href")))
            assertTrue("is_external should be 1", it.getInt(it.getColumnIndexOrThrow("is_external")) == 1)

            it.moveToNext()
            assertEquals("Section A", it.getString(it.getColumnIndexOrThrow("section")))
            assertEquals(0, it.getInt(it.getColumnIndexOrThrow("is_external")))

            it.moveToNext()
            assertEquals("https://three.com", it.getString(it.getColumnIndexOrThrow("href")))
        }
    }

    @Test
    fun links_returns_correct_column_names() {
        val uri = Uri.withAppendedPath(baseUri, "links")
        val cursor = resolver.query(uri, null, null, null, null)!!
        cursor.use {
            val columns = it.columnNames.toList()
            assertTrue(columns.contains("text"))
            assertTrue(columns.contains("href"))
            assertTrue(columns.contains("section"))
            assertTrue(columns.contains("is_external"))
        }
    }

    // -------------------------------------------------------------------------
    // /body endpoint
    // -------------------------------------------------------------------------

    @Test
    fun body_returns_seeded_body_preview() {
        BrowserContentCache.update(
            PageMetadata(bodyPreview = "This is the body text preview."),
            emptyList()
        )

        val uri = Uri.withAppendedPath(baseUri, "body")
        val cursor = resolver.query(uri, null, null, null, null)!!
        cursor.use {
            assertTrue(it.moveToFirst())
            assertEquals(
                "This is the body text preview.",
                it.getString(it.getColumnIndexOrThrow("body_preview"))
            )
        }
    }

    // -------------------------------------------------------------------------
    // Error cases
    // -------------------------------------------------------------------------

    @Test(expected = IllegalArgumentException::class)
    fun unknown_uri_throws_illegal_argument_exception() {
        val uri = Uri.withAppendedPath(baseUri, "unknown_path_that_does_not_exist")
        resolver.query(uri, null, null, null, null)
    }

    @Test(expected = UnsupportedOperationException::class)
    fun insert_throws_unsupported_operation() {
        val uri = Uri.withAppendedPath(baseUri, "currentpage")
        resolver.insert(uri, ContentValues())
    }

    @Test(expected = UnsupportedOperationException::class)
    fun update_throws_unsupported_operation() {
        val uri = Uri.withAppendedPath(baseUri, "currentpage")
        resolver.update(uri, ContentValues(), null, null)
    }

    @Test(expected = UnsupportedOperationException::class)
    fun delete_throws_unsupported_operation() {
        val uri = Uri.withAppendedPath(baseUri, "currentpage")
        resolver.delete(uri, null, null)
    }
}
