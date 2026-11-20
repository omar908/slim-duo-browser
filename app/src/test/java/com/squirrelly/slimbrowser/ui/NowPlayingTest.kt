package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlaying
import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingPage
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NowPlayingTest {
    @Test fun genericWatchTitlesKeepSeasonNumbersAndExtractEpisodes() {
        val page = NowPlayingPage("https://anikototv.to/watch/123",
            "Watch Example Season 2 Episode 7 English Subbed - Anikototv",
            headings = listOf("Example Season 2"))
        val suggestions = NowPlaying.suggestions(page)
        assertEquals(1, suggestions.size)
        assertEquals("Example Season 2", suggestions.single().title)
        assertEquals(7, suggestions.single().episode)
    }

    @Test fun unrelatedSitesAndMediaTitlesUseTheSameDetection() {
        val page = NowPlayingPage("https://video.example/watch",
            "Example Show | Video", mediaTitle = "Example Show Episode 12",
            episodeLabel = "Episode 12", playing = true)
        val suggestions = NowPlaying.suggestions(page)
        assertEquals("Example Show", suggestions.first().title)
        assertEquals(12, suggestions.first().episode)
        assertTrue(page.playing)
    }

    @Test fun unavailableScriptsFallBackToThePageTitleWithoutInventingEpisodeNumbers() {
        val page = NowPlaying.decode("https://example.org/watch", "86 Season 2", "null", false)
        val suggestion = NowPlaying.suggestions(page).single()
        assertEquals("86 Season 2", suggestion.title)
        assertNull(suggestion.episode)
        assertFalse(page.playing)
    }

    @Test fun encodedMetadataIsBoundedAndDuplicateCandidatesAreRemoved() {
        val raw = JSONObject.quote("""{"headings":["Example","Example"],"mediaTitle":"Example","episode":"EP. 3"}""")
        val page = NowPlaying.decode("https://example.org/watch", "Example", raw, true)
        assertEquals(1, NowPlaying.suggestions(page).size)
        assertEquals(3, NowPlaying.suggestions(page).single().episode)
        assertTrue(page.playing)
        assertTrue(NowPlaying.suggestions(NowPlayingPage("", "")).isEmpty())
    }
}
