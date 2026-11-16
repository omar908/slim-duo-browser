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
    @Test fun sameAccountKeepsOpenDetailsAndListStateWhenTrackerReopens() {
        val navigation = TrackerNavigationState()
        navigation.bindAccount("viewer")
        navigation.visible = true
        navigation.tab = TrackerTab.DISCOVER
        navigation.genre = "Action"
        navigation.query = TextFieldValue("Example")
        val list = navigation.position(TrackerTab.DISCOVER)
        val anime = TrackedAnime(42, "Example", 12, 3, "watching", 2026)
        navigation.openDetails(anime)
        val details = navigation.detailsPosition
        navigation.drafts[42] = EpisodeDraft(3, TextFieldValue("4"))

        navigation.visible = false
        navigation.visible = true
        navigation.bindAccount("viewer")

        assertEquals(TrackerTab.DISCOVER, navigation.tab)
        assertEquals("Action", navigation.genre)
        assertEquals("Example", navigation.query.text)
        assertEquals(anime, navigation.selected)
        assertSame(details, navigation.detailsPosition)
        assertEquals("4", navigation.drafts.getValue(42).input.text)
        navigation.closeDetails()
        assertSame(list, navigation.position(TrackerTab.DISCOVER))

        navigation.bindAccount(null)
        assertEquals(TrackerTab.WATCHING, navigation.tab)
        assertNull(navigation.genre)
        assertTrue(navigation.query.text.isEmpty())
        assertTrue(navigation.drafts.isEmpty())
        assertNotSame(list, navigation.position(TrackerTab.DISCOVER))
    }
}
