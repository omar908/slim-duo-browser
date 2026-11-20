package com.squirrelly.slimbrowser.ui

import androidx.compose.ui.text.input.TextFieldValue
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogKind
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogAiring
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogGenre
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogState
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogQuery
import com.squirrelly.slimbrowser.ui.bottomscreen.EpisodeDraft
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackedAnime
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerNavigationState
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerTab
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerNavigationStateTest {
    @Test fun relatedDetailsRestoreSourcePositionDraftAndEpisodeHintWithoutWritingProgress() {
        val navigation = TrackerNavigationState()
        val source = TrackedAnime(42, "Season one", 12, 3, "watching", 2026)
        val sequel = TrackedAnime(43, "Season two", 12, 0, null, 2026)
        navigation.openDetails(source)
        navigation.nowPlayingEpisode = 4
        navigation.expandedInformation = true
        val position = navigation.detailsPosition
        val draft = EpisodeDraft(3, TextFieldValue("4"))
        navigation.drafts[42] = draft
        navigation.openRelated(source, sequel)
        assertEquals(sequel, navigation.selected)
        assertNull(navigation.nowPlayingEpisode)
        assertFalse(navigation.expandedInformation)
        assertNotSame(position, navigation.detailsPosition)
        assertEquals(source, navigation.backFromDetails())
        assertEquals(source, navigation.restoredDetails)
        assertSame(position, navigation.detailsPosition)
        assertTrue(navigation.expandedInformation)
        assertEquals(4, navigation.nowPlayingEpisode)
        assertEquals(draft, navigation.drafts[42])
        assertNull(navigation.backFromDetails())
        assertNull(navigation.selected)
        assertNull(navigation.restoredDetails)
    }

    @Test fun changingDestinationsClearsRelatedNavigation() {
        val navigation = TrackerNavigationState()
        val source = TrackedAnime(42, "Season one", 12, 3, "watching", 2026)
        navigation.openDetails(source)
        navigation.openRelated(source, source.copy(id = 43))
        navigation.selectTab(TrackerTab.SEARCH)
        assertNull(navigation.backFromDetails())
        assertNull(navigation.selected)
    }

    @Test fun returningFromALookupRestoresTheSourceQueryAndFilterSnapshot() {
        val navigation = TrackerNavigationState()
        navigation.tab = TrackerTab.SEARCH
        navigation.searchKind = CatalogKind.STUDIO
        navigation.query = TextFieldValue("Sunrise")
        navigation.lookupAiring = CatalogAiring.FINISHED
        val original = CatalogState(query = CatalogQuery(CatalogKind.STUDIO, "Sunrise", 14), nextPage = 2)
        val show = TrackedAnime(42, "Example", 12, 3, "watching", 2026)
        navigation.openDetails(show)
        navigation.rememberCatalogOrigin(original)
        navigation.closeDetails()
        navigation.searchKind = CatalogKind.VOICE_ACTOR
        navigation.query = TextFieldValue("Megumi")
        assertEquals(CatalogKind.STUDIO to original, navigation.catalogOriginLookup)
        assertEquals(show, navigation.returnToCatalogOrigin())
        assertEquals(CatalogKind.STUDIO, navigation.searchKind)
        assertEquals("Sunrise", navigation.query.text)
        assertEquals(CatalogAiring.FINISHED, navigation.lookupAiring)
        assertNull(navigation.catalogOriginLookup)
    }

    @Test fun searchTypesAndDiscoverModesRetainIndependentFiltersAndPositions() {
        val navigation = TrackerNavigationState()
        navigation.bindAccount("viewer")
        navigation.searchKind = CatalogKind.STUDIO
        navigation.query = TextFieldValue("Sunrise")
        navigation.lookupAiring = CatalogAiring.FINISHED
        val studioPosition = navigation.position(TrackerTab.SEARCH)
        navigation.searchKind = CatalogKind.VOICE_ACTOR
        navigation.query = TextFieldValue("Megumi")
        val actorPosition = navigation.position(TrackerTab.SEARCH)
        assertNotSame(studioPosition, actorPosition)
        assertNull(navigation.lookupAiring)

        navigation.selectTab(TrackerTab.DISCOVER)
        navigation.genre = "Drama"
        navigation.catalogMode = true
        navigation.catalogGenre = CatalogGenre(1, "Action")
        navigation.catalogAiring = CatalogAiring.AIRING
        val catalogPosition = navigation.catalogPosition
        val seasonalPosition = navigation.position(TrackerTab.DISCOVER)
        navigation.catalogMode = false
        navigation.selectTab(TrackerTab.SEARCH)
        navigation.searchKind = CatalogKind.STUDIO
        assertEquals("Sunrise", navigation.query.text)
        assertEquals(CatalogAiring.FINISHED, navigation.lookupAiring)
        assertSame(studioPosition, navigation.position(TrackerTab.SEARCH))
        navigation.selectTab(TrackerTab.DISCOVER)
        assertFalse(navigation.catalogMode)
        assertEquals("Drama", navigation.genre)
        assertSame(seasonalPosition, navigation.position(TrackerTab.DISCOVER))
        navigation.catalogMode = true
        assertEquals(CatalogGenre(1, "Action"), navigation.catalogGenre)
        assertEquals(CatalogAiring.AIRING, navigation.catalogAiring)
        assertSame(catalogPosition, navigation.catalogPosition)
        navigation.bindAccount(null)
        assertNull(navigation.catalogGenre)
        assertNull(navigation.catalogAiring)
        assertEquals(CatalogKind.TITLE, navigation.searchKind)
    }

    @Test fun sidebarNavigationKeepsDraftsQueriesAndListPositionsWhileLeavingDetails() {
        val navigation = TrackerNavigationState()
        navigation.bindAccount("viewer")
        navigation.query = TextFieldValue("Example")
        navigation.searchKind = CatalogKind.STUDIO
        navigation.query = TextFieldValue("Studio")
        navigation.searchKind = CatalogKind.TITLE
        navigation.drafts[42] = EpisodeDraft(3, TextFieldValue("4"))
        val searchPosition = navigation.position(TrackerTab.SEARCH)
        navigation.openDetails(TrackedAnime(42, "Example", 12, 3, "watching", 2026))
        navigation.settingsOpen = true

        navigation.bindAccount("viewer")
        assertTrue(navigation.settingsOpen)
        assertNotNull(navigation.selected)

        navigation.selectTab(TrackerTab.SEARCH)
        assertFalse(navigation.settingsOpen)
        assertNull(navigation.selected)
        assertEquals(TrackerTab.SEARCH, navigation.tab)
        assertEquals("Example", navigation.query.text)
        navigation.searchKind = CatalogKind.STUDIO
        assertEquals("Studio", navigation.query.text)
        navigation.searchKind = CatalogKind.TITLE
        assertEquals("4", navigation.drafts.getValue(42).input.text)
        assertSame(searchPosition, navigation.position(TrackerTab.SEARCH))

        navigation.settingsOpen = true
        navigation.bindAccount(null)
        assertFalse(navigation.settingsOpen)
    }

    @Test fun catalogShortcutReturnsToSameShowAndDetailsPosition() {
        val navigation = TrackerNavigationState()
        navigation.tab = TrackerTab.SEARCH
        val anime = TrackedAnime(42, "Example", 12, 3, "watching", 2026)
        navigation.openDetails(anime)
        navigation.expandedCast = true
        navigation.expandedInformation = true
        val position = navigation.detailsPosition

        navigation.rememberCatalogOrigin()
        navigation.closeDetails()
        navigation.tab = TrackerTab.DISCOVER
        navigation.catalogMode = true

        assertEquals("Example", navigation.catalogOriginTitle)
        assertEquals(anime, navigation.returnToCatalogOrigin())
        assertEquals(anime, navigation.selected)
        assertEquals(TrackerTab.SEARCH, navigation.tab)
        assertFalse(navigation.catalogMode)
        assertTrue(navigation.expandedCast)
        assertTrue(navigation.expandedInformation)
        assertSame(position, navigation.detailsPosition)
        assertNull(navigation.catalogOriginTitle)
    }

    @Test fun sameAccountKeepsOpenDetailsAndListStateWhenTrackerReopens() {
        val navigation = TrackerNavigationState()
        navigation.bindAccount("viewer")
        navigation.tab = TrackerTab.DISCOVER
        navigation.genre = "Action"
        navigation.query = TextFieldValue("Example")
        val list = navigation.position(TrackerTab.DISCOVER)
        val anime = TrackedAnime(42, "Example", 12, 3, "watching", 2026)
        navigation.openDetails(anime)
        navigation.expandedInformation = true
        navigation.expandedCast = true
        val details = navigation.detailsPosition
        navigation.drafts[42] = EpisodeDraft(3, TextFieldValue("4"))

        navigation.bindAccount("viewer")

        assertEquals(TrackerTab.DISCOVER, navigation.tab)
        assertEquals("Action", navigation.genre)
        assertEquals("Example", navigation.query.text)
        assertEquals(anime, navigation.selected)
        assertTrue(navigation.expandedInformation)
        assertTrue(navigation.expandedCast)
        assertSame(details, navigation.detailsPosition)
        assertEquals("4", navigation.drafts.getValue(42).input.text)
        navigation.closeDetails()
        assertFalse(navigation.expandedInformation)
        assertFalse(navigation.expandedCast)
        assertSame(list, navigation.position(TrackerTab.DISCOVER))

        navigation.bindAccount(null)
        assertEquals(TrackerTab.WATCHING, navigation.tab)
        assertNull(navigation.genre)
        assertTrue(navigation.query.text.isEmpty())
        assertTrue(navigation.drafts.isEmpty())
        assertNotSame(list, navigation.position(TrackerTab.DISCOVER))
    }
}
