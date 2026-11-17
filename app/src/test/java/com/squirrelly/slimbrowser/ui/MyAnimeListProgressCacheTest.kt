package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListProgress
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListProgressCache
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyAnimeListProgressCacheTest {
    private fun cache() = MyAnimeListProgressCache(RuntimeEnvironment.getApplication())

    @Before fun clearCache() {
        cache().clear()
    }

    @Test fun reopenedCacheRetainsProgressAndDistinguishesAbsenceFromUnknown() {
        val first = cache()
        assertTrue(first.open(12).isEmpty())
        val watching = MyAnimeListProgress("watching", 4)
        val absent = MyAnimeListProgress(null, 0)
        first.update(mapOf(9 to watching, 10 to absent))

        val restored = cache().open(12)
        assertEquals(watching, restored[9])
        assertEquals(absent, restored[10])
        assertNull(restored[11])
    }

    @Test fun RefreshesMergeWithoutEvictingOmittedEntriesAndConfirmedAbsenceReplacesProgress() {
        val store = cache()
        store.open(12)
        val completed = MyAnimeListProgress("completed", 24)
        val watching = MyAnimeListProgress("watching", 3)
        store.update(mapOf(1 to completed, 2 to watching))
        store.update(mapOf(2 to watching.copy(watched = 4)))

        assertEquals(completed, cache().open(12)[1])
        assertEquals(4, cache().open(12).getValue(2).watched)

        store.update(mapOf(2 to MyAnimeListProgress(null, 0)))
        assertEquals(MyAnimeListProgress(null, 0), cache().open(12)[2])
    }

    @Test fun switchingAccountsAndDisconnectDiscardOldRecords() {
        val store = cache()
        store.open(12)
        store.update(mapOf(9 to MyAnimeListProgress("watching", 4)))
        assertTrue(cache().open(13).isEmpty())
        assertTrue(cache().open(12).isEmpty())

        store.update(mapOf(9 to MyAnimeListProgress("watching", 1)))
        store.clear()
        assertTrue(cache().open(12).isEmpty())
    }
}
