package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class TrackerGridTest {
    @Test fun autoAndMaximumColumnsRespectReadableWidths() {
        assertEquals(2,trackerGridColumns(80f,0))
        assertEquals(2,trackerGridColumns(330f,1))
        assertEquals(2,trackerGridColumns(330f,0))
        assertEquals(4,trackerGridColumns(500f,0))
        assertEquals(3,trackerGridColumns(330f,6))
        assertEquals(2,trackerGridColumns(800f,2))
        assertEquals(6,trackerGridColumns(1200f,6))
    }
    @Test fun layoutAndColumnChoicesPersistIndependentlyOfMinimalFull() {
        val context=RuntimeEnvironment.getApplication()
        val preferences=context.getSharedPreferences("myanimelist_tracker",0)
        preferences.edit().clear().putBoolean("full_view",false).commit()
        val display=TrackerGridPreferences(context)
        assertFalse(display.grid);assertEquals(0,display.columns)
        display.chooseGrid(true);display.chooseColumns(4)
        val again=TrackerGridPreferences(context)
        assertTrue(again.grid);assertEquals(4,again.columns)
        assertFalse(preferences.getBoolean("full_view",true))
        again.chooseColumns(1);assertEquals(2,again.columns)
        again.chooseColumns(4)
        again.chooseGrid(false);assertEquals(4,TrackerGridPreferences(context).columns)
    }
    @Test fun gridPositionsAreSeparateAndSurviveDestinationsDetailsAndDensitySwitches() {
        val nav=TrackerNavigationState();nav.bindAccount("Fixture")
        val rows=nav.position(TrackerTab.WATCHING)
        val first=nav.gridPosition(3)
        assertNotSame(rows,first);assertNotSame(first,nav.gridPosition(4))
        nav.selectTab(TrackerTab.RATED);assertNotSame(first,nav.gridPosition(3))
        nav.selectTab(TrackerTab.WATCHING);assertSame(first,nav.gridPosition(3))
        nav.openDetails(TrackedAnime(1,"Show",12,3,"watching",2025));nav.closeDetails()
        assertSame(first,nav.gridPosition(3))
        nav.bindAccount("Other");assertNotSame(first,nav.gridPosition(3))
    }
    @Test fun midpointPagingChecksEveryVisibleGridCellAndRetainsRowCompatibility() {
        val key=TrackerGridRowKey(11)
        val trailing=trackerPrefetchIds((1..25).toList())
        assertTrue(trackerPageNearEnd(listOf(key),trailing,mapOf(key to (11..15).toList())))
        assertFalse(trackerPageNearEnd(listOf(TrackerGridRowKey(6)),trailing,mapOf(TrackerGridRowKey(6) to (6..10).toList())))
        assertTrue(trackerPageNearEnd(listOf(13),trailing,emptyMap()))
        assertFalse(trackerPageNearEnd(listOf("controls"),trailing,emptyMap()))
        assertEquals(TrackerGridRowKey(11),key)
    }
}
