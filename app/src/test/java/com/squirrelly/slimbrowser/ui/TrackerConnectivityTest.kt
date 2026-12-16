package com.squirrelly.slimbrowser.ui

import android.net.NetworkCapabilities
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class TrackerConnectivityTest {
    @Test fun openingRequiresInternetButLossDoesNotRevokeAnAdmittedVisit() {
        val session=TrackerEntrySession()
        session.accept(false);assertFalse(session.admitted)
        session.accept(true);assertTrue(session.admitted)
        session.accept(false);assertTrue(session.admitted)
        session.leave();assertFalse(session.admitted)
        session.accept(false);assertFalse(session.admitted)
        session.accept(true);assertTrue(session.admitted)
    }
    @Test fun localOrCaptiveNetworkDoesNotCountAsValidatedInternet() {
        assertFalse(trackerInternetAvailable(null))
        val caps=NetworkCapabilities()
        // Capabilities are framework-populated; their setters are hidden from the app SDK.
        fun capability(method:String,value:Int) {
            NetworkCapabilities::class.java.getDeclaredMethod(method,Int::class.javaPrimitiveType)
                .apply{isAccessible=true}.invoke(caps,value)
        }
        capability("addCapability",NetworkCapabilities.NET_CAPABILITY_INTERNET)
        assertFalse(trackerInternetAvailable(caps))
        capability("addCapability",NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        assertTrue(trackerInternetAvailable(caps))
        capability("removeCapability",NetworkCapabilities.NET_CAPABILITY_INTERNET)
        assertFalse(trackerInternetAvailable(caps))
    }
    @Test fun offlineSaveRetainsRowsAndProgressAndDoesNotReplayWhenConnectionReturns() {
        val tracker=MyAnimeListTracker
        val network=tracker.javaClass.getDeclaredField("networkAvailable").apply{isAccessible=true}
        val field=tracker.javaClass.getDeclaredField("updates").apply{isAccessible=true}
        @Suppress("UNCHECKED_CAST") val updates=field.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val previous=updates.value;val check=network.get(tracker)
        var online=false;var confirmations=0
        val anime=TrackedAnime(42,"Test",12,3,"watching",2025)
        val original=MyAnimeListTracker.State(account="Fixture",loadedList=true,listEntries=listOf(anime),
            progress=mapOf(42 to MyAnimeListProgress("watching",3)))
        try {
            updates.value=original;network.set(tracker,{online})
            tracker.save(anime,4,onSaved={confirmations++})
            assertEquals(original.listEntries,updates.value.listEntries)
            assertEquals(original.progress,updates.value.progress)
            assertFalse(updates.value.busy);assertTrue(updates.value.error!!.contains("not queued"))
            tracker.selectList("completed")
            assertEquals("watching",updates.value.listStatus);assertEquals(original.listEntries,updates.value.listEntries)
            tracker.search("New query")
            assertNull(updates.value.searchQuery);assertNull(updates.value.searchResults)
            online=true
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            assertEquals(0,confirmations);assertEquals(3,updates.value.listEntries.single().watched)
            assertEquals(original.progress,updates.value.progress)
        } finally {network.set(tracker,check);updates.value=previous}
    }
}
