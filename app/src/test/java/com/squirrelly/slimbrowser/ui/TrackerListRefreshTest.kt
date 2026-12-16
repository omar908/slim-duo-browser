package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],shadows=[com.squirrelly.slimbrowser.testutil.PosixAtomicFileShadow::class])
class TrackerListRefreshTest {
    private fun row(id:Int)=TrackedAnime(id,"Show $id",12,3,"watching",2025)
    private fun fixture(test:(TrackerListCache,MutableStateFlow<MyAnimeListTracker.State>)->Unit) {
        val tracker=MyAnimeListTracker
        val cacheField=tracker.javaClass.getDeclaredField("listCache").apply{isAccessible=true}
        val progressField=tracker.javaClass.getDeclaredField("progressCache").apply{isAccessible=true}
        val updatesField=tracker.javaClass.getDeclaredField("updates").apply{isAccessible=true}
        @Suppress("UNCHECKED_CAST") val updates=updatesField.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val oldCache=cacheField.get(tracker);val oldProgress=progressField.get(tracker);val previous=updates.value
        val context=RuntimeEnvironment.getApplication()
        val cache=TrackerListCache(context);cache.clear();cache.setEnabled(true);cache.open(42,"Test")
        val progress=MyAnimeListProgressCache(context);progress.open(42)
        cacheField.set(tracker,cache);progressField.set(tracker,progress)
        try {test(cache,updates)}finally{cache.clear();cacheField.set(tracker,oldCache);progressField.set(tracker,oldProgress);updates.value=previous}
    }
    private fun accept(state:MyAnimeListTracker.State,rows:List<TrackedAnime>,next:Int?=25,offset:Int=0,stage:Boolean=true):MyAnimeListTracker.State {
        val method=MyAnimeListTracker.javaClass.getDeclaredMethod("acceptPage",MyAnimeListTracker.State::class.java,
            String::class.java,List::class.java,Integer::class.java,Int::class.javaPrimitiveType,Boolean::class.javaPrimitiveType).apply{isAccessible=true}
        return method.invoke(MyAnimeListTracker,state,"home:watching",rows,next,offset,stage) as MyAnimeListTracker.State
    }
    @Test fun structuralChangeStagesResultsAndExplicitApplyUsesAlreadyFetchedRows()=fixture { cache,updates ->
        val original=(1..50).map(::row)
        cache.put("home:completed",TrackerListSnapshot(listOf(row(99)),null,listOf(99),1000))
        val state=MyAnimeListTracker.State(account="Test",loadedList=true,listEntries=original,nextOffset=50)
        val fresh=listOf(row(51))+original.take(24)
        val staged=accept(state,fresh)
        assertEquals(original,staged.listEntries);assertEquals(50,staged.nextOffset)
        assertEquals(fresh,staged.pendingLists["home:watching"]!!.entries)
        assertEquals(fresh,cache.get("home:watching")!!.entries)
        assertNotNull(cache.get("home:completed"))
        updates.value=staged;MyAnimeListTracker.applyPending("home:watching")
        assertEquals(fresh,updates.value.listEntries);assertTrue(updates.value.pendingLists.isEmpty())
        assertEquals(25,updates.value.nextOffset)
    }
    @Test fun unchangedPrefixHasNoNoticeAndKeepsContiguousRowsAndCursor()=fixture { cache,_ ->
        val original=(1..50).map(::row)
        val state=MyAnimeListTracker.State(account="Test",loadedList=true,listEntries=original,nextOffset=50,listPageIds=(26..50).toList())
        val refreshed=accept(state,original.take(25))
        assertTrue(refreshed.pendingLists.isEmpty());assertEquals(original,refreshed.listEntries)
        assertEquals(50,cache.get("home:watching")!!.entries.size)
        assertEquals(50,refreshed.nextOffset)
        assertEquals((26..50).toList(),refreshed.listPageIds)
    }
    @Test fun progressOnlyApplyKeepsLaterRowsAndPagingAppendsNewValuesWithoutDuplicates()=fixture { _,updates ->
        val original=(1..50).map(::row)
        val state=MyAnimeListTracker.State(account="Test",loadedList=true,listEntries=original,nextOffset=50)
        updates.value=accept(state,original.take(25).map{it.copy(watched=4)})
        assertTrue(updates.value.pendingLists.isNotEmpty())
        MyAnimeListTracker.applyPending("home:watching")
        assertEquals(50,updates.value.listEntries.size);assertEquals(4,updates.value.listEntries.first().watched)
        val appended=accept(updates.value,(26..60).map(::row),75,25)
        assertEquals((1..60).toList(),appended.listEntries.map{it.id})
        assertEquals(75,appended.nextOffset)
    }
    @Test fun explicitRefreshReplacesOnlyItsListAndDiscardsOldLaterPages()=fixture { cache,_ ->
        val original=(1..50).map(::row)
        cache.put("search:Other",TrackerListSnapshot(listOf(row(90)),null,listOf(90),1000))
        val state=MyAnimeListTracker.State(account="Test",loadedList=true,listEntries=original,nextOffset=50)
        val fresh=accept(state,original.take(25),stage=false)
        assertEquals(original.take(25),fresh.listEntries)
        assertEquals(25,fresh.nextOffset);assertTrue(fresh.pendingLists.isEmpty())
        assertNotNull(cache.get("search:Other"))
    }
    @Test fun switchingStatusHydratesSavedRowsAndFailureDoesNotClearStoredList()=fixture { cache,updates ->
        val snapshot=TrackerListSnapshot(listOf(row(9).copy(status="completed")),null,listOf(9),1000)
        cache.put("home:completed",snapshot)
        updates.value=MyAnimeListTracker.State(account="Test",loadedList=true,listEntries=listOf(row(1)))
        MyAnimeListTracker.selectList("completed")
        assertEquals(snapshot.entries,updates.value.listEntries)
        assertTrue("home:completed" in updates.value.savedLists)
        assertEquals(1000L,updates.value.cacheTimes["home:completed"])
        val read=MyAnimeListTracker.javaClass.getDeclaredMethod("readList",MyAnimeListTracker.State::class.java,
            Int::class.javaPrimitiveType,Boolean::class.javaPrimitiveType).apply{isAccessible=true}
        assertThrows(java.lang.reflect.InvocationTargetException::class.java){read.invoke(MyAnimeListTracker,updates.value,0,true)}
        assertEquals(snapshot,cache.get("home:completed"))
    }
}
