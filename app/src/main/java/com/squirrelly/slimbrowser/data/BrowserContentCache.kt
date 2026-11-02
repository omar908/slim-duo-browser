package com.squirrelly.slimbrowser.data

/**
 * Represents a single extracted hyperlink from the current page.
 *
 * @param text      The visible anchor text.
 * @param href      The resolved absolute href URL.
 * @param section   Optional heading/section this link appeared under (may be null).
 * @param isExternal True if the href points to a different origin than the current page.
 */
data class ExtractedLink(
    val text: String,
    val href: String,
    val section: String?,
    val isExternal: Boolean
)

/**
 * Lightweight metadata snapshot of the currently visible page.
 *
 * @param url          The page URL at time of extraction.
 * @param title        The document title.
 * @param lang         The `<html lang>` attribute value (defaults to "en").
 * @param wordCount    Approximate visible word count from body text.
 * @param bodyPreview  First ~500 characters of body text for quick preview.
 */
data class PageMetadata(
    val url: String = "",
    val title: String = "",
    val lang: String = "en",
    val wordCount: Int = 0,
    val bodyPreview: String = ""
)

/**
 * Thread-safe in-memory cache holding the most recently extracted page content.
 *
 * Updated atomically by [MainActivity] in [onPageFinished] after single-pass JS extraction.
 * Read by [BrowserContentProvider] to serve companion app queries via Content Provider.
 *
 * Thread safety notes:
 * - [metadata] is @Volatile so reads always see the latest write.
 * - [links] is wrapped in Collections.synchronizedList; bulk operations use [update] / [clear]
 *   which synchronize on the list object itself via clear()+addAll().
 */
object BrowserContentCache {

    @Volatile
    var metadata: PageMetadata = PageMetadata()
        private set

    val links: MutableList<ExtractedLink> =
        java.util.Collections.synchronizedList(mutableListOf())

    /**
     * Atomically replace all cached content with newly extracted data.
     * Always called on the main thread (JS callback), but marked synchronized for safety.
     */
    @Synchronized
    fun update(newMetadata: PageMetadata, newLinks: List<ExtractedLink>) {
        metadata = newMetadata
        synchronized(links) {
            links.clear()
            links.addAll(newLinks)
        }
    }

    /**
     * Reset the cache to its empty default state (e.g. on new page load start).
     */
    @Synchronized
    fun clear() {
        metadata = PageMetadata()
        synchronized(links) {
            links.clear()
        }
    }

    /**
     * Returns an immutable copy of the current cached links.
     * Thread-safe snapshot for UI consumers (e.g. LinkNavigatorViewModel).
     */
    fun snapshot(): List<ExtractedLink> {
        return synchronized(links) {
            links.toList()
        }
    }
}
