package com.squirrelly.slimbrowser.privacy

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.network.NetworkManager
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FilterStartupInstrumentedTest {
    /** Opt-in to reuse an emulator's existing selection, without downloads or changing selection. */
    @Test fun existingLargeSelectionRestartsFromCompiledRulesWithIdenticalDecisions() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("useExistingFilterCache") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NetworkManager.initializeFilters(context)
        assertTrue(NetworkManager.getBlocklistCount() > 100_000)
        assertNull(NetworkManager.activeRules().healthError)
        val requests = listOf(
            FilterRequest("https://doubleclick.net/pagead/ads", "https://publisher.example/", FilterResourceType.SCRIPT, "GET"),
            FilterRequest("https://graph.facebook.com/player.js", "https://publisher.example/", FilterResourceType.SCRIPT, "GET"),
            FilterRequest("https://example.org/content.css", "https://publisher.example/", FilterResourceType.STYLESHEET, "GET"))
        val old = NetworkManager.activeRules()
        val decisions = requests.map { old.evaluate(it) }
        val count = old.acceptedRules
        // No Activity/request thread is active in this test. Retire its handle before a new reader.
        old.close()
        NetworkManager::class.java.getDeclaredField("repository").apply { isAccessible = true }.set(NetworkManager, null)
        NetworkManager.initializeFilters(context)
        assertTrue("Subsequent initialization must restore a compiled snapshot", NetworkManager.lastFilterStartupTimings.restored)
        assertEquals(0L, NetworkManager.lastFilterStartupTimings.validationMs)
        assertEquals(0L, NetworkManager.lastFilterStartupTimings.compilationMs)
        assertEquals(count, NetworkManager.getBlocklistCount())
        assertEquals(decisions, requests.map { NetworkManager.activeRules().evaluate(it) })
    }
}
