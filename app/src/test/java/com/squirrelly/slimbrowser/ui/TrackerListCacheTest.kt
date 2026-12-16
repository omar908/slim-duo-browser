package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],shadows=[com.squirrelly.slimbrowser.testutil.PosixAtomicFileShadow::class])
class TrackerListCacheTest {
    private val context get()=RuntimeEnvironment.getApplication()
    private fun anime(id:Int=1,status:String?="watching",watched:Int=3)=TrackedAnime(id,"Show $id",12,watched,status,2025,
        poster="https://example.test/$id.jpg",largePoster="https://example.test/$id-large.jpg",
        alternatives=listOf("Other $id"),genres=listOf("Action"),genreIds=mapOf("Action" to 1),season="winter")
    private fun snapshot(entries:List<TrackedAnime> = listOf(anime()),next:Int?=25,time:Long=1000L)=
        TrackerListSnapshot(entries,next,entries.map{it.id},time)
    @Test fun persistsAccountListsCursorsAndSummaryFieldsAcrossInstances() {
        val cache=TrackerListCache(context);cache.clear();cache.setEnabled(true);cache.open(42,"User")
        val first=snapshot();cache.put("home:watching",first)
        cache.put("home:completed",snapshot(listOf(anime(2,"completed",12)),null))
        cache.put("search:Name",snapshot(listOf(anime(3,null,0)),null))
        val reopened=TrackerListCache(context)
        assertEquals(TrackerCachedAccount(42,"User"),reopened.restore())
        assertEquals(first,reopened.get("home:watching"))
        assertEquals("completed",reopened.get("home:completed")!!.entries.single().status)
        assertEquals(null,reopened.get("search:Name")!!.entries.single().status)
        reopened.open(43,"Other");assertNull(reopened.get("home:watching"))
        assertEquals(43L,TrackerListCache(context).restore()!!.id)
        reopened.clear();assertNull(TrackerListCache(context).restore())
    }
    @Test fun enabledByDefaultAndDisablingClearsPersistedDataWithoutChangingMembershipCache() {
        context.getSharedPreferences("myanimelist_tracker",0).edit().remove("cache_lists").commit()
        val cache=TrackerListCache(context);cache.clear();assertTrue(cache.enabled);cache.open(42,"User")
        val progress=MyAnimeListProgressCache(context);progress.open(42);progress.update(mapOf(1 to MyAnimeListProgress("watching",3)))
        cache.put("home:watching",snapshot());cache.setEnabled(false)
        assertNull(cache.get("home:watching"));assertNull(TrackerListCache(context).restore())
        assertEquals(MyAnimeListProgress("watching",3),progress.open(42)[1])
        cache.put("home:completed",snapshot());cache.setEnabled(true)
        assertNull(cache.get("home:completed"));assertNull(cache.get("home:watching"))
    }
    @Test fun freshnessIsFiveMinutesAndClockRollbackDoesNotMakeDataFresh() {
        val value=snapshot()
        assertTrue(value.fresh(1000));assertTrue(value.fresh(300999))
        assertFalse(value.fresh(301000));assertFalse(value.fresh(999));assertFalse(value.copy(checkedAt=0).fresh(1))
    }
    @Test fun confirmedChangesUpdateAllKnownListsAndMarkThemStale() {
        val cache=TrackerListCache(context);cache.clear();cache.setEnabled(true);cache.open(42,"User")
        cache.put("home:watching",snapshot())
        cache.put("home:completed",snapshot(emptyList(),null))
        cache.put("search:Name",snapshot())
        cache.update(anime(status="completed",watched=12))
        assertTrue(cache.get("home:watching")!!.entries.isEmpty())
        assertEquals(24,cache.get("home:watching")!!.nextOffset)
        assertEquals(12,cache.get("home:completed")!!.entries.single().watched)
        assertEquals("completed",cache.get("search:Name")!!.entries.single().status)
        assertEquals(0L,cache.get("search:Name")!!.checkedAt)
        cache.update(anime(status=null,watched=0))
        assertTrue(cache.get("home:completed")!!.entries.isEmpty())
        assertNull(cache.get("search:Name")!!.entries.single().status)
    }
    @Test fun unchangedPrefixDoesNotAnnounceAnUpdateButOrderAndProgressChangesAreDetected() {
        val rows=(1..50).map{anime(it)}
        val fresh=snapshot(rows.take(25))
        assertFalse(trackerListChanged(rows,fresh))
        assertFalse(trackerListOrderChanged(rows,fresh))
        assertTrue(trackerListChanged(rows,fresh.copy(entries=fresh.entries.reversed())))
        assertTrue(trackerListOrderChanged(rows,fresh.copy(entries=fresh.entries.reversed())))
        val progress=fresh.copy(entries=fresh.entries.map{it.copy(watched=4)})
        assertTrue(trackerListChanged(rows,progress));assertFalse(trackerListOrderChanged(rows,progress))
        assertTrue(trackerListOrderChanged(rows,fresh.copy(nextOffset=null)))
    }
    @Test fun updateNoticeOnlyDefersDisruptiveChangesOrProtectsDraftsAndHiddenViews() {
        val rows=(1..25).map{anime(it)}
        val reordered=snapshot(rows.reversed())
        val progress=snapshot(rows.map{it.copy(watched=4)})
        assertTrue(trackerShouldDeferListUpdate(rows,reordered,true,false,true))
        assertFalse(trackerShouldDeferListUpdate(rows,reordered,false,false,true))
        assertFalse(trackerShouldDeferListUpdate(rows,progress,true,false,true))
        assertTrue(trackerShouldDeferListUpdate(rows,progress,false,true,true))
        assertTrue(trackerShouldDeferListUpdate(rows,progress,false,false,false))
    }
    @Test fun deferredPersistenceCannotOverwriteNewerEditsDisconnectOrCacheDisable() {
        val cache=TrackerListCache(context);cache.clear();cache.setEnabled(true);cache.open(42,"User")
        val pending=snapshot();val complete=pending.copy(entries=listOf(anime(),anime(2)))
        cache.put("home:watching",pending);cache.complete("home:watching",pending,complete)
        assertEquals(complete,cache.get("home:watching"))
        cache.put("home:watching",pending);cache.update(anime(watched=4))
        cache.complete("home:watching",pending,complete)
        assertEquals(4,cache.get("home:watching")!!.entries.first().watched)
        cache.put("home:watching",pending);cache.open(43,"Other")
        cache.complete("home:watching",pending,complete);assertNull(cache.get("home:watching"))
        cache.put("home:watching",pending);cache.setEnabled(false)
        cache.complete("home:watching",pending,complete);cache.setEnabled(true)
        assertNull(cache.get("home:watching"))
    }
    @Test fun limitsCachedQueriesAndMalformedDiskIsAnOptionalMiss() {
        val cache=TrackerListCache(context);cache.clear();cache.setEnabled(true);cache.open(42,"User")
        repeat(25){cache.put("search:$it",snapshot(listOf(anime(it+1))))}
        assertNull(cache.get("search:0"));assertNotNull(cache.get("search:24"))
        java.io.File(context.noBackupFilesDir,"mal-lists-v1.json").writeText("broken")
        assertNull(TrackerListCache(context).restore())
    }
}
