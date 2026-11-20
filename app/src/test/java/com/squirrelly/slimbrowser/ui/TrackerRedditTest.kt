package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class TrackerRedditTest {
    private val show = TrackedAnime(42, "Show & friends", 12, 7, "watching", 2026,
        alternatives = listOf("English title", "別名"))

    @Test fun discussionUsesDetectedEpisodeThenSavedProgressWithoutAssumingTheNextEpisode() {
        assertEquals(8, trackerDiscussionEpisode(show, 8))
        assertEquals(7, trackerDiscussionEpisode(show, null))
        assertEquals(7, trackerDiscussionEpisode(show, 0))
        assertEquals(12, trackerDiscussionEpisode(show, 99))
        assertEquals(1, trackerDiscussionEpisode(show.copy(watched = 0), null))
    }

    @Test fun searchUsesPrimaryTitleAndEpisodeWithoutRequiredAliasesOrFlair() {
        val url = trackerRedditUrl(show, 7).toHttpUrl()
        assertEquals("www.reddit.com", url.host)
        assertEquals("/r/anime/search/", url.encodedPath)
        assertEquals("on", url.queryParameter("restrict_sr"))
        assertEquals("all", url.queryParameter("t"))
        assertEquals("Show & friends episode 7 discussion", url.queryParameter("q"))
        assertEquals(4, url.querySize)
    }

    @Test fun invalidEpisodesCannotOpenSearchAndTitlePunctuationStaysInTheQueryParameter() {
        listOf(-1, 0, 13).forEach { episode ->
            assertThrows(IllegalArgumentException::class.java) { trackerRedditUrl(show, episode) }
        }
        val url = trackerRedditUrl(show.copy(title = "  Re:ゼロ & Friends? #2\n Special  "), 1).toHttpUrl()
        assertEquals("Re:ゼロ & Friends? #2 Special episode 1 discussion", url.queryParameter("q"))
        assertEquals(null, url.fragment)
        assertEquals(4, url.querySize)
        assertNotNull(trackerRedditUrl(show.copy(total = 0), 99))
    }
}
