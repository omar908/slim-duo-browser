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
class TrackerRatingsCacheTest {
    private val context get()=RuntimeEnvironment.getApplication()
    private fun row(id:Int,score:Int?)=TrackedAnime(id,"Show $id",12,3,"watching",2025,personalScore=score)
    @Test fun legacyProgressStaysUnknownAndNewScoresRoundTripIncludingUnrated() {
        val prefs=context.getSharedPreferences("myanimelist_progress",0)
        prefs.edit().clear().putLong("account",42).putString("1","watching:3").commit()
        val cache=MyAnimeListProgressCache(context)
        assertNull(cache.open(42)[1]!!.personalScore)
        cache.update(mapOf(1 to MyAnimeListProgress("watching",3,9)))
        assertEquals(9,MyAnimeListProgressCache(context).open(42)[1]!!.personalScore)
        cache.update(mapOf(1 to MyAnimeListProgress("watching",3,0)))
        assertEquals(0,cache.open(42)[1]!!.personalScore)
    }
    @Test fun ratedSnapshotsPreserveScoresAndWritesReorderOrRemoveWithoutTouchingHomeSelection() {
        val cache=TrackerListCache(context);cache.clear();cache.setEnabled(true);cache.open(42,"Fixture")
        cache.put("rated",TrackerListSnapshot(listOf(row(1,10),row(2,8)),25,listOf(1,2),1000))
        cache.put("home:watching",TrackerListSnapshot(listOf(row(1,10),row(2,8)),25,listOf(1,2),1000))
        val reopened=TrackerListCache(context);reopened.restore()
        assertEquals(listOf(10,8),reopened.get("rated")!!.entries.map{it.personalScore})
        reopened.update(row(2,10).copy(status="completed"))
        assertEquals(0L,reopened.get("rated")!!.checkedAt)
        assertEquals(10,reopened.get("rated")!!.entries.single{it.id==2}.personalScore)
        assertFalse(reopened.get("home:watching")!!.entries.any{it.id==2})
        reopened.update(row(1,0))
        assertEquals(listOf(2),reopened.get("rated")!!.entries.map{it.id})
        reopened.open(43,"Other");assertNull(reopened.get("rated"))
    }
    @Test fun unknownScoresDoNotBecomeValidCachedRatedRows() {
        val cache=TrackerListCache(context);cache.clear();cache.setEnabled(true);cache.open(42,"Fixture")
        cache.put("rated",TrackerListSnapshot(listOf(row(1,null)),25,listOf(1),1000))
        val next=TrackerListCache(context);next.restore();assertNull(next.get("rated"))
    }
}
