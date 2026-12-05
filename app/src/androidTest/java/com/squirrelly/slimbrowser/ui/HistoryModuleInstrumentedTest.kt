package com.squirrelly.slimbrowser.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.HistoryManager
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost
import com.squirrelly.slimbrowser.ui.bottomscreen.HistoryModule
import com.squirrelly.slimbrowser.ui.bottomscreen.HistorySession
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class HistoryModuleInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java, false, false)
    private val domain = "history-ui-fixture.test"
    private lateinit var history: HistoryManager
    private lateinit var host: BottomScreenModuleHost
    private lateinit var session: HistorySession
    private var originalRetention = 0
    private var originalBatch = 100
    @Before fun prepare() {
        rule.launchActivity(Intent(Intent.ACTION_VIEW, Uri.parse("about:blank")))
        main {
            history = MainActivity::class.java.getDeclaredField("historyManager").apply { isAccessible = true }.get(rule.activity) as HistoryManager
            originalRetention = history.options.retention; originalBatch = history.options.batchSize
        }
        runBlocking {
            history.configure(0, 100)
            history.deleteDomainAndWait(domain)
            repeat(225) { index -> history.recordVisit("https://$domain/$index", "Fixture Series - Episode $index", System.currentTimeMillis() + 100000 + index) }
        }
        main {
            rule.activity.findViewById<View>(R.id.btnPanelHistory).performClick()
            val sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }.get(rule.activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            host = findHost(sheet.window!!.decorView)!!
            val modules = BottomScreenModuleHost::class.java.getDeclaredField("modules").apply { isAccessible = true }.get(host) as List<*>
            session = (modules.first { it is HistoryModule } as HistoryModule).session!!
        }
        waitFor { !session.listing.loading && session.listing.groups.any { it.domain == domain } }
    }
    @After fun cleanup() {
        if (::history.isInitialized) runBlocking { history.deleteDomainAndWait(domain); history.configure(originalRetention, originalBatch) }
        rule.finishActivity()
    }
    @Test fun domainSearchTitleCollapseAndQuerySurviveModuleSwitchesAndSheetRecreation() {
        click(domain)
        waitFor { session.domain == domain && !session.listing.loading && session.listing.pages.size == 100 }
        click("▾ Fixture Series")
        waitFor { "Fixture Series" in session.listing.collapsed }
        // Test real EditText/IME updates, including erasing a pre-filled value.
        setSearch("Episode 22")
        waitFor { !session.listing.loading && session.listing.loadedQuery == "Episode 22" && session.listing.total == 6L }
        assertEquals("Episode 22", session.listing.input.text)
        setSearch("")
        waitFor { !session.listing.loading && session.listing.loadedQuery == "" }
        assertEquals("", session.listing.input.text)
        setSearch("Episode 22")
        waitFor { session.listing.loadedQuery == "Episode 22" && !session.listing.loading }
        main { assertTrue(host.selectModule("links")); assertTrue(host.selectModule("history")) }
        waitFor { session.listing.loadedQuery == "Episode 22" && !session.listing.loading }
        assertEquals(domain, session.domain)
        assertEquals("Episode 22", session.listing.input.text)
        assertTrue("Fixture Series" in session.listing.collapsed)
        main {
            val sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }.get(rule.activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            sheet.dismiss()
        }
        instrumentation.waitForIdleSync()
        main { rule.activity.findViewById<View>(R.id.btnPanelHistory).performClick() }
        waitFor { textNode("Search this domain", description = true) != null }
        assertEquals(domain, session.domain); assertEquals("Episode 22", session.listing.input.text)
    }
    @Test fun singleAndSelectedDeletionOfferUndoAndPagingHasNoSilentCutoff() {
        click(domain)
        waitFor { session.domain == domain && !session.listing.loading && session.listing.pages.size == 100 }
        // Load more without depending on whether the footer is currently visible.
        main { session.listing.requestedBatches++ }
        main { host.selectModule("links"); host.selectModule("history") }
        waitFor { !session.listing.loading && session.listing.pages.size == 200 }
        setSearch("Episode 22")
        waitFor { !session.listing.loading && session.listing.loadedQuery == "Episode 22" && session.listing.pages.size == 6 }
        click("Actions")
        click("Delete history entry")
        click("Delete")
        waitFor { !session.busy && session.undoToken?.count == 1 }
        assertEquals(224L, history.count(domain))
        click("Undo")
        waitFor { !session.busy && session.undoToken == null && history.count(domain) == 225L }
        click("Select entries")
        click("Select loaded")
        waitFor { session.listing.selected.size == 6 }
        click("Delete (6)")
        click("Delete")
        waitFor { !session.busy && session.undoToken?.count == 6 }
        assertEquals(219L, history.count(domain))
        // Undo remains available after disposing/recreating the module's view.
        main { host.selectModule("links"); host.selectModule("history") }
        click("Undo")
        waitFor { !session.busy && history.count(domain) == 225L }
    }
    @Test fun historyOptionsLoadMoreAndScrollPositionWorkInTheSharedSheet() {
        click(domain)
        waitFor { !session.listing.loading && session.listing.pages.size == 100 }
        click("History options", description = true)
        click("Load batch: 100 pages")
        click("50 pages")
        waitFor { history.options.batchSize == 50 && !session.listing.loading && session.listing.pages.size == 50 }
        click("▾ Fixture Series")
        click("Load more")
        waitFor { !session.listing.loading && session.listing.pages.size == 100 }
        click("▸ Fixture Series")
        fun scrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isScrollable && node.isVisibleToUser) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { scrollable(it)?.let { found -> return found } }
            return null
        }
        waitFor { instrumentation.uiAutomation.rootInActiveWindow?.let(::scrollable) != null }
        val list = instrumentation.uiAutomation.rootInActiveWindow?.let(::scrollable)
        assertNotNull(list)
        assertTrue(list!!.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
        waitFor { session.listing.position.firstVisibleItemIndex > 0 }
        Thread.sleep(500) // Let the accessibility scroll animation settle before comparing positions.
        val index = session.listing.position.firstVisibleItemIndex
        main { host.selectModule("links"); host.selectModule("history") }
        waitFor { !session.listing.loading && session.listing.position.firstVisibleItemIndex == index }
        click("History options", description = true)
        click("Saved page limit: Unlimited (default)")
        click("50,000 pages · heavy use")
        waitFor { history.options.retention == 50000 && !session.busy }
        assertEquals(225L, history.count(domain))
    }
    @Test fun globalSearchCanEnterEditClearAndReturnToDomainGroups() {
        listOf("F", "Fi", "Fix").forEach { setSearch(it, "Search all history") }
        setSearch("Fixture", "Search all history")
        waitFor { session.search.loadedQuery == "Fixture" && !session.search.loading && session.search.pages.size == 100 }
        assertNull(session.domain)
        setSearch("Episode 22", "Search all history")
        waitFor { session.search.loadedQuery == "Episode 22" && !session.search.loading && session.search.pages.size == 6 }
        setSearch("", "Search all history")
        waitFor { session.grouped && !session.domains.loading && session.domains.groups.any { it.domain == domain } }
        setSearch("does-not-exist-in-fixture", "Search all history")
        waitFor { !session.search.loading && session.search.loadedQuery == "does-not-exist-in-fixture" && session.search.pages.isEmpty() }
        setSearch(" ", "Search all history")
        waitFor { session.grouped && !session.domains.loading }
    }
    private fun setSearch(text: String, field: String = "Search this domain") {
        waitFor { textNode(field, description = true) != null }
        val node = textNode(field, description = true)!!
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }))
    }
    private fun click(text: String, description: Boolean = false) {
        waitFor { textNode(text, description) != null }
        var node: AccessibilityNodeInfo? = textNode(text, description)
        while (node != null && !node.isClickable) node = node.parent
        assertNotNull("No clickable node for $text", node)
        assertTrue("Could not click $text", node!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }
    private fun textNode(text: String, description: Boolean = false): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if ((if (description) node.contentDescription?.toString() else node.text?.toString())?.trim()?.equals(text, ignoreCase = true) == true && node.isVisibleToUser) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { search(it)?.let { found -> return found } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::search)
    }
    private fun findHost(view: View): BottomScreenModuleHost? {
        if (view is BottomScreenModuleHost) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) findHost(view.getChildAt(index))?.let { return it }
        return null
    }
    private fun waitFor(predicate: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (System.nanoTime() < end) { if (predicate()) return; Thread.sleep(100) }
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            java.io.File(context.cacheDir, "history-test-failure.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val lines = mutableListOf<String>()
        fun dump(node: AccessibilityNodeInfo) {
            lines += "${node.className}: text=${node.text} description=${node.contentDescription} visible=${node.isVisibleToUser} clickable=${node.isClickable}"
            for (index in 0 until node.childCount) node.getChild(index)?.let(::dump)
        }
        instrumentation.uiAutomation.rootInActiveWindow?.let(::dump)
        java.io.File(context.cacheDir, "history-test-failure.txt").writeText(lines.joinToString("\n"))
        fail("History UI did not reach expected state")
    }
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
}
