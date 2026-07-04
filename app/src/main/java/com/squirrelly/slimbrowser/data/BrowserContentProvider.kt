package com.squirrelly.slimbrowser.data

import android.content.*
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * Content Provider that exposes the current browser page content to companion apps.
 *
 * Authority: com.squirrelly.slimbrowser.provider
 *
 * Supported URIs (read-only):
 *   /currentpage  — PageMetadata for the active tab (url, title, lang, word_count, body_preview)
 *   /links        — All extracted links (text, href, section, is_external)
 *   /body         — Convenience single-column body preview (body_preview)
 *
 * Phase 1: exported=true, no permissions enforced (open for companion development).
 * Phase 2 (planned): Add android:permission / android:readPermission for production hardening.
 */
class BrowserContentProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.squirrelly.slimbrowser.provider"

        private const val MATCH_CURRENT_PAGE = 1
        private const val MATCH_LINKS = 2
        private const val MATCH_BODY = 3

        private val URI_MATCHER = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, "currentpage", MATCH_CURRENT_PAGE)
            addURI(AUTHORITY, "links", MATCH_LINKS)
            addURI(AUTHORITY, "body", MATCH_BODY)
        }

        // Column name constants — use these in companion apps for forward-compat
        val COLUMNS_CURRENT_PAGE = arrayOf("url", "title", "lang", "word_count", "body_preview")
        val COLUMNS_LINKS = arrayOf("text", "href", "section", "is_external")
        val COLUMNS_BODY = arrayOf("body_preview")
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = when (URI_MATCHER.match(uri)) {
        MATCH_CURRENT_PAGE -> "vnd.android.cursor.item/vnd.$AUTHORITY.currentpage"
        MATCH_LINKS        -> "vnd.android.cursor.dir/vnd.$AUTHORITY.links"
        MATCH_BODY         -> "vnd.android.cursor.item/vnd.$AUTHORITY.body"
        else               -> null
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor {
        return when (URI_MATCHER.match(uri)) {

            MATCH_CURRENT_PAGE -> {
                val cursor = MatrixCursor(COLUMNS_CURRENT_PAGE)
                val meta = BrowserContentCache.metadata
                cursor.addRow(arrayOf(
                    meta.url,
                    meta.title,
                    meta.lang,
                    meta.wordCount,
                    meta.bodyPreview
                ))
                cursor
            }

            MATCH_LINKS -> {
                val cursor = MatrixCursor(COLUMNS_LINKS)
                // Snapshot the list to avoid ConcurrentModificationException
                val snapshot = synchronized(BrowserContentCache.links) {
                    BrowserContentCache.links.toList()
                }
                for (link in snapshot) {
                    cursor.addRow(arrayOf(
                        link.text,
                        link.href,
                        link.section,
                        if (link.isExternal) 1 else 0
                    ))
                }
                cursor
            }

            MATCH_BODY -> {
                val cursor = MatrixCursor(COLUMNS_BODY)
                cursor.addRow(arrayOf(BrowserContentCache.metadata.bodyPreview))
                cursor
            }

            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
    }

    // --- Write operations are intentionally unsupported (read-only contract) ---

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("BrowserContentProvider is read-only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException("BrowserContentProvider is read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException("BrowserContentProvider is read-only")
}
