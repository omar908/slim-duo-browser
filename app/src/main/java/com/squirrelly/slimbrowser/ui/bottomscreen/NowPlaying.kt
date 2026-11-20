package com.squirrelly.slimbrowser.ui.bottomscreen

import android.net.Uri
import org.json.JSONObject

/** A user-requested snapshot of the primary page. It never changes playback or list progress. */
data class NowPlayingPage(
    val url: String,
    val title: String,
    val headings: List<String> = emptyList(),
    val mediaTitle: String = "",
    val episodeLabel: String = "",
    val playing: Boolean = false
)

internal data class NowPlayingSuggestion(val title: String, val episode: Int?)

internal object NowPlaying {
    private val episode = Regex("(?i)\\b(?:episode|ep\\.?)[\\s:#_-]*(\\d{1,5})\\b")
    private val watch = Regex("(?i)^\\s*(?:watch|watching)\\s+")
    private val suffix = Regex("(?i)\\s+(?:english\\s+)?(?:subbed|dubbed|sub|dub|online|streaming|watch online)(?:\\s+.*)?$")

    fun suggestions(page: NowPlayingPage): List<NowPlayingSuggestion> {
        val sources = page.headings + listOf(page.mediaTitle, page.title)
        val episodeNumber = episode.find(page.episodeLabel)?.groupValues?.get(1)?.toIntOrNull()
            ?: sources.firstNotNullOfOrNull { episode.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val host = Uri.parse(page.url).host.orEmpty().removePrefix("www.")
        val siteName = host.substringBefore('.')
        return sources.mapNotNull { raw ->
            var name = raw.take(300).trim()
            // Strip recognizable site suffixes while preserving season numbers and title punctuation.
            val parts = name.split(Regex("\\s+[|–—]\\s+|\\s+-\\s+"))
            name = parts.filterNot { parts.size > 1 && (
                it.trim().equals(host, ignoreCase = true) && host.isNotEmpty() ||
                    siteName.length >= 3 && it.trim().equals(siteName, ignoreCase = true))
            }.joinToString(" - ")
            name = watch.replace(name, "")
            name = episode.find(name)?.let { name.substring(0, it.range.first) } ?: name
            name = suffix.replace(name, "").trim(' ', '-', ':', '|', '–', '—')
            name.takeIf { it.length >= 2 }
                ?.let { NowPlayingSuggestion(it.take(64), episodeNumber) }
        }.distinctBy { it.title.lowercase() }.take(5)
    }

    fun decode(url: String, title: String, raw: String?, playing: Boolean): NowPlayingPage {
        val data = runCatching {
            val decoded = org.json.JSONTokener(raw.orEmpty()).nextValue() as? String
            JSONObject(decoded.orEmpty())
        }.getOrNull()
        val headings = data?.optJSONArray("headings")
        return NowPlayingPage(url, title,
            headings = List(minOf(headings?.length() ?: 0, 5)) { headings!!.optString(it).take(300) },
            mediaTitle = data?.optString("mediaTitle").orEmpty().take(300),
            episodeLabel = data?.optString("episode").orEmpty().take(120), playing = playing)
    }

    val script = """
        (function() {
          function text(node) { return node ? (node.textContent || '').trim().slice(0,300) : ''; }
          var headings = Array.from(document.querySelectorAll('h1')).slice(0,4).map(text);
          var og = document.querySelector('meta[property="og:title"]');
          if (og) headings.push((og.content || '').slice(0,300));
          var media = navigator.mediaSession && navigator.mediaSession.metadata;
          var selected = document.querySelector('[aria-current="page"], [aria-selected="true"]');
          return JSON.stringify({headings:headings, mediaTitle:media ? media.title : '', episode:text(selected)});
        })()
    """.trimIndent()
}
