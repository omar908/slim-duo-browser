package com.squirrelly.slimbrowser.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * JVM unit tests for [TabManager] using Robolectric to provide a real
 * SharedPreferences implementation without a device.
 *
 * Focus: verifying that every tab mutation (add/close/switch/new-tab-button)
 * immediately persists state so the app can restore correctly after SIGKILL.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TabManagerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // Use a unique suffix per test run to avoid cross-test pollution
        TabManager.setStorageSuffix("_test")
        TabManager.clearTabs()
        TabManager.saveState(context)
    }

    @After
    fun tearDown() {
        // Clean up the test prefs file
        TabManager.clearTabs()
        TabManager.saveState(context)
    }

    // -------------------------------------------------------------------------
    // addTab persistence
    // -------------------------------------------------------------------------

    @Test
    fun `addTab followed by saveState persists the new URL`() {
        TabManager.addTab("https://example.com", "Example")
        TabManager.saveState(context)

        // Simulate process restart: restore into a fresh state
        TabManager.restoreState(context)

        val tabs = TabManager.getTabs()
        assertTrue("Should have at least one tab", tabs.isNotEmpty())
        assertTrue(
            "Restored tabs should contain example.com",
            tabs.any { it.url == "https://example.com" }
        )
    }

    @Test
    fun `addTab stores the correct title`() {
        TabManager.addTab("https://kotlin.org", "Kotlin Language")
        TabManager.saveState(context)
        TabManager.restoreState(context)

        val tab = TabManager.getTabs().find { it.url == "https://kotlin.org" }
        assertNotNull("Tab should survive restore", tab)
        assertEquals("Kotlin Language", tab!!.title)
    }

    // -------------------------------------------------------------------------
    // closeTab persistence
    // -------------------------------------------------------------------------

    @Test
    fun `closeTab followed by saveState removes the tab`() {
        TabManager.addTab("https://first.com", "First")
        TabManager.addTab("https://second.com", "Second")
        TabManager.saveState(context)

        // Close the first tab
        val firstTabIndex = TabManager.getTabs().indexOfFirst { it.url == "https://first.com" }
        TabManager.closeTab(firstTabIndex)
        TabManager.saveState(context)

        TabManager.restoreState(context)

        val tabs = TabManager.getTabs()
        assertFalse(
            "first.com should be gone after close+restore",
            tabs.any { it.url == "https://first.com" }
        )
        assertTrue(
            "second.com should still exist",
            tabs.any { it.url == "https://second.com" }
        )
    }

    @Test
    fun `closeTab on last tab auto-creates a default tab`() {
        // Start fresh with one tab
        TabManager.clearTabs()
        val originalSize = TabManager.getTabs().size
        assertEquals(1, originalSize) // clearTabs adds google.com

        TabManager.closeTab(0)
        TabManager.saveState(context)
        TabManager.restoreState(context)

        // Should still have exactly one tab after auto-creation
        assertEquals(1, TabManager.getTabs().size)
    }

    // -------------------------------------------------------------------------
    // switchTo persistence
    // -------------------------------------------------------------------------

    @Test
    fun `switchTo followed by saveState persists the active index`() {
        TabManager.addTab("https://tab-a.com", "Tab A") // index 0 initially (or after clear)
        TabManager.addTab("https://tab-b.com", "Tab B") // index 1

        // Tabs were added; clearTabs then addTab means indexes might be off. Let's check.
        val tabCount = TabManager.getTabs().size
        assertTrue("Should have ≥2 tabs", tabCount >= 2)

        // Switch to the last tab
        val lastIndex = TabManager.getTabs().lastIndex
        TabManager.switchTo(lastIndex)
        TabManager.saveState(context)

        TabManager.restoreState(context)

        assertEquals(
            "Restored active index should match what was saved",
            lastIndex,
            TabManager.currentTabIndex
        )
    }

    // -------------------------------------------------------------------------
    // State survives simulated process re-creation
    // -------------------------------------------------------------------------

    @Test
    fun `state survives simulated process re-creation with multiple tabs`() {
        val urls = listOf("https://a.com", "https://b.com", "https://c.com")
        urls.forEach { TabManager.addTab(it, it) }
        TabManager.saveState(context)

        // Simulate re-creation: in Robolectric we just call restoreState
        // which reads from the same SharedPreferences context.
        TabManager.restoreState(context)

        val restoredUrls = TabManager.getTabs().map { it.url }
        urls.forEach { expected ->
            assertTrue("$expected should be in restored tabs", restoredUrls.contains(expected))
        }
    }

    @Test
    fun `restoreState with empty prefs creates a default tab`() {
        // Clear shared prefs manually
        val prefs = context.getSharedPreferences("slimbrowser_tabs_test", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()

        TabManager.restoreState(context)

        val tabs = TabManager.getTabs()
        assertEquals(1, tabs.size)
        assertEquals("https://www.google.com", tabs[0].url)
    }
}
