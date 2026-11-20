package com.squirrelly.slimbrowser.ui

import androidx.compose.ui.text.input.TextFieldValue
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
    @Test fun sidebarNavigationKeepsDraftsQueriesAndListPositionsWhileLeavingDetails() {
        val navigation = TrackerNavigationState()
        navigation.bindAccount("viewer")
        navigation.query = TextFieldValue("Example")
        navigation.catalogText = TextFieldValue("Studio")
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
        assertEquals("Studio", navigation.catalogText.text)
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
