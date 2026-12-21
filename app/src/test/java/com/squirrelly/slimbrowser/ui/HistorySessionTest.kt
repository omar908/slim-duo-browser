package com.squirrelly.slimbrowser.ui

import android.content.ContentValues
import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.data.HistoryManager
import com.squirrelly.slimbrowser.ui.bottomscreen.HistorySession
import com.squirrelly.slimbrowser.ui.bottomscreen.historyTitleSection
import com.squirrelly.slimbrowser.ui.bottomscreen.HistoryModule
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenServices
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowserPageState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistorySessionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = "s-${UUID.randomUUID().toString().take(8)}.db"
    private lateinit var history: HistoryManager
    private val sessions = mutableListOf<HistorySession>()
    @Before fun prepare() = runBlocking { history = HistoryManager(context, file); history.configure(0, 100); Unit }
    @After fun finish() { sessions.forEach { it.close() }; history.close(); context.deleteDatabase(file) }
    private fun session(bundle: Bundle? = null) = HistorySession(history, bundle).also { sessions += it }
    private fun seed(count: Int) {
        val db = history.writableDatabase
        db.beginTransaction()
        try {
            repeat(count) { index -> db.insertOrThrow("history", null, ContentValues().apply {
                put("url", "https://example.test/$index"); put("title", "Series Name - Episode $index")
                put("domain", "example.test"); put("timestamp", index.toLong())
            }) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    @Test fun titleSectionRulesKeepTheExistingUsefulGrouping() {
        assertEquals("Series Name", historyTitleSection("Series Name - Episode 5"))
        assertEquals("Series Name", historyTitleSection("Series Name | Episode 5"))
        assertEquals("Series Name", historyTitleSection("Series Name : Episode 5"))
        assertEquals("Series Name", historyTitleSection("Series Name Episode 5"))
        assertNull(historyTitleSection("Single")); assertNull(historyTitleSection(""))
    }
    @Test fun navigationSnapshotRestoresDomainSearchCollapseAndScrollButNotSelection() {
        val saved = Bundle().apply {
            putString("domain", "example.test")
            putBundle("domains", Bundle().apply { putInt("index", 7); putInt("offset", 13) })
            putBundle("detail", Bundle().apply { putBundle("example.test", Bundle().apply {
                putString("query", "Episode 5"); putInt("index", 4); putInt("offset", 23)
                putStringArrayList("collapsed", arrayListOf("Series Name")); putInt("batches", 3)
            }) })
        }
        val first = session(saved)
        first.listing.selecting = true; first.listing.selected = setOf(99)
        val restored = session(first.snapshot())
        assertEquals("example.test", restored.domain); assertEquals("Episode 5", restored.listing.input.text)
        assertEquals(setOf("Series Name"), restored.listing.collapsed)
        assertEquals(4, restored.listing.position.firstVisibleItemIndex)
        assertEquals(23, restored.listing.position.firstVisibleItemScrollOffset)
        assertEquals(3, restored.listing.requestedBatches)
        assertFalse(restored.listing.selecting); assertTrue(restored.listing.selected.isEmpty())
        restored.back(); assertEquals(7, restored.listing.position.firstVisibleItemIndex)
    }
    @Test fun eachDomainKeepsItsOwnQueryAndCollapseStateWhenNavigatingBack() {
        val state = session()
        state.updateQuery(TextFieldValue("global"))
        state.openDomain("one.test"); state.updateQuery(TextFieldValue("one", TextRange(0)))
        state.listing.collapsed = setOf("First Group")
        state.back(); assertEquals("global", state.search.input.text)
        state.openDomain("two.test"); state.updateQuery(TextFieldValue("two"))
        state.openDomain("one.test")
        assertEquals("one", state.listing.input.text); assertEquals(setOf("First Group"), state.listing.collapsed)
        state.updateQuery(TextFieldValue("")); assertEquals("", state.listing.input.text)
    }
    @Test fun loadMoreAppendsAndRefreshPreservesTheLoadedWindowAndTitleGroups() = runBlocking {
        seed(275)
        val state = session(); state.openDomain("example.test")
        val listing = state.listing
        state.load(listing, state.domain, "", false)
        assertEquals(100, listing.pages.size); assertTrue(listing.more); assertEquals(275L, listing.total)
        val ids = listing.pages.map { it.id }
        listing.requestedBatches++
        state.load(listing, state.domain, "", false)
        assertEquals(200, listing.pages.size); assertEquals(ids, listing.pages.take(100).map { it.id })
        listing.collapsed = setOf("Series Name")
        history.recordVisit("https://example.test/new", "Series Name - New", 999)
        state.load(listing, state.domain, "", false)
        assertEquals(200, listing.pages.size); assertEquals("Series Name - New", listing.pages.first().title)
        assertEquals(setOf("Series Name"), listing.collapsed)
        listing.requestedBatches++
        state.load(listing, state.domain, "", false)
        assertEquals(276, listing.pages.size); assertFalse(listing.more)
        assertEquals(276, listing.pages.map { it.id }.toSet().size)
    }
    @Test fun undoSurvivesUnmountedViewsAndCannotResurrectAFullClear() = runBlocking {
        seed(5)
        val state = session(); state.openDomain("example.test")
        state.remove(host = "example.test"); awaitIdle(state)
        assertEquals(0L, history.count()); assertEquals(5, state.undoToken!!.count)
        // The session is owned by the module, so disposing a view does not replace it.
        assertEquals("example.test", state.domain)
        state.undo(); awaitIdle(state); assertEquals(5L, history.count())
        state.remove(host = "example.test"); awaitIdle(state)
        history.clearHistoryAndWait(); state.expireUndo()
        assertNull(state.undoToken)
        assertEquals(0L, history.count())
        assertFalse(state.snapshot()!!.keySet().any { it.contains("undo", true) })
    }
    @Test fun privateNavigationAndDeletedRowsNeverEnterSavedState() = runBlocking {
        val private = HistoryManager(context, "history_incognito.db")
        val state = HistorySession(private)
        try {
            private.recordVisit("https://private.test/a", "Private", 1)
            state.openDomain("private.test"); state.updateQuery(TextFieldValue("private query"))
            assertNull(state.snapshot())
        } finally { state.close(); private.close(); context.deleteDatabase("history_incognito.db") }
    }

    @Test fun optionalDomainCleanupRunsOnceAndUndoRestoresOnlyHistory() = runBlocking {
        seed(5)
        history.recordVisit("https://other.test/keep", "Keep", 10)
        val state = session()
        var cleanups = 0
        state.remove(host = "example.test", clearSiteData = {
            assertEquals(0L, history.count(domain = "example.test"))
            cleanups++
        })
        awaitIdle(state)
        assertEquals(1, cleanups)
        assertEquals(1L, history.count(domain = "other.test"))
        state.undo()
        awaitIdle(state)
        assertEquals(5L, history.count(domain = "example.test"))
        assertEquals(1, cleanups)
    }
    @Test fun activityRetainedModelKeepsSelectionAndUndoAcrossNewModuleOwners() = runBlocking {
        val store = androidx.lifecycle.ViewModelStore()
        class Owner : androidx.savedstate.SavedStateRegistryOwner, androidx.lifecycle.ViewModelStoreOwner {
            val registry = androidx.lifecycle.LifecycleRegistry(this)
            private val saved = androidx.savedstate.SavedStateRegistryController.create(this)
            override val lifecycle get() = registry
            override val savedStateRegistry get() = saved.savedStateRegistry
            override val viewModelStore get() = store
            init { saved.performRestore(null); registry.currentState = androidx.lifecycle.Lifecycle.State.CREATED }
        }
        val services = object : BottomScreenServices {
            override val page = androidx.lifecycle.MutableLiveData(BrowserPageState())
            override fun openUrl(url: String) = Unit
        }
        val themed = android.view.ContextThemeWrapper(context, com.squirrelly.slimbrowser.R.style.Theme_SlimBrowser)
        val parent = android.widget.FrameLayout(themed)
        val firstOwner = Owner()
        val first = HistoryModule({ history }, firstOwner)
        first.createView(themed, parent, firstOwner, services)
        val state = first.session!!
        seed(3)
        state.openDomain("example.test"); state.updateQuery(TextFieldValue("Episode"))
        state.remove(ids = setOf(history.getHistoryForDomain("example.test").last().id)); awaitIdle(state)
        state.listing.selecting = true; state.listing.selected = setOf(2)
        val token = state.undoToken
        firstOwner.registry.currentState = androidx.lifecycle.Lifecycle.State.DESTROYED
        val nextOwner = Owner()
        val next = HistoryModule({ history }, nextOwner)
        next.createView(themed, parent, nextOwner, services)
        assertSame(state, next.session)
        assertEquals("Episode", next.session!!.listing.input.text)
        assertEquals(setOf(2L), next.session!!.listing.selected)
        assertSame(token, next.session!!.undoToken)
        store.clear()
        assertNull(state.undoToken)
    }
    @Test fun savedNavigationHasABoundedSizeEvenWithManyExpandedContexts() {
        val state = session()
        repeat(40) { index ->
            state.openDomain("host-$index.test")
            state.updateQuery(TextFieldValue("q".repeat(2000)))
            state.listing.collapsed = (0 until 32).map { "$it-" + "x".repeat(250) }.toSet()
        }
        val saved = state.snapshot()!!
        assertTrue(saved.getBundle("detail")!!.containsKey("host-39.test"))
        val parcel = android.os.Parcel.obtain()
        try {
            parcel.writeBundle(saved)
            assertTrue("Navigation must not fill Android's saved-state transaction", parcel.dataSize() < 100 * 1024)
        } finally { parcel.recycle() }
        assertEquals("q".repeat(2000), session(saved).listing.input.text)
    }
    @Test fun globalQueryResetDoesNotScrollAnUnattachedListOrResetDomainOverviewPosition() {
        val state = session(Bundle().apply {
            putBundle("domains", Bundle().apply { putInt("index", 8); putInt("offset", 17) })
        })
        val overview = state.domains.position
        val initialSearch = state.search.position
        state.updateQuery(TextFieldValue("Fixture"))
        val firstQuery = state.search.position
        assertNotSame(initialSearch, firstQuery)
        assertEquals(0, firstQuery.firstVisibleItemIndex)
        state.updateQuery(TextFieldValue("Fixture", TextRange(2)))
        assertSame("Moving the cursor must not discard scroll state", firstQuery, state.search.position)
        state.updateQuery(TextFieldValue("Episode"))
        assertNotSame(firstQuery, state.search.position)
        state.updateQuery(TextFieldValue(""))
        assertSame(overview, state.listing.position)
        assertEquals(8, state.listing.position.firstVisibleItemIndex)
        assertEquals(17, state.listing.position.firstVisibleItemScrollOffset)
    }
    @Test fun defaultReopenStartsAtOverviewButLifecycleRestoreKeepsTheCurrentView() {
        assertFalse(history.options.rememberPosition)
        val state = session(Bundle().apply {
            putString("domain", "example.test")
            putBundle("domains", Bundle().apply { putInt("index", 7); putInt("offset", 13) })
            putBundle("detail", Bundle().apply { putBundle("example.test", Bundle().apply {
                putString("query", "Episode"); putInt("index", 4); putInt("offset", 23)
            }) })
        })
        state.onEnter() // Background/rotation did not mark an intentional departure.
        assertEquals("example.test", state.domain); assertEquals("Episode", state.listing.input.text)
        assertEquals(4, state.listing.position.firstVisibleItemIndex)
        state.back()
        assertEquals(7, state.listing.position.firstVisibleItemIndex)
        state.openDomain("example.test")
        state.onUserLeave()
        val savedWhileAway = state.snapshot()
        state.onEnter()
        assertNull(state.domain); assertEquals("", state.search.input.text)
        assertEquals(0, state.listing.position.firstVisibleItemIndex)
        state.openDomain("example.test"); assertEquals("", state.listing.input.text)
        val restoredWhileAway = session(savedWhileAway)
        restoredWhileAway.onEnter()
        assertNull(restoredWhileAway.domain)
    }
    @Test fun rememberPositionOptInRestoresThePreviousListingAndIsProfileScoped() = runBlocking {
        history.configureRememberPosition(true)
        val state = session()
        state.openDomain("example.test"); state.updateQuery(TextFieldValue("Episode"))
        state.listing.collapsed = setOf("Series Name")
        val listing = state.listing
        state.onUserLeave(); state.onEnter()
        assertSame(listing, state.listing)
        assertEquals("Episode", state.listing.input.text)
        assertEquals(setOf("Series Name"), state.listing.collapsed)
        val private = HistoryManager(context, "history_incognito.db")
        try { assertFalse(private.options.rememberPosition) }
        finally { private.close(); context.deleteDatabase("history_incognito.db") }
        history.configureRememberPosition(false)
        assertEquals("example.test", state.domain) // Setting changes take effect on the next entry.
        state.onUserLeave(); state.onEnter()
        assertNull(state.domain)
    }
    @Test fun returningToOverviewDoesNotDiscardPendingUndo() = runBlocking {
        seed(3)
        val state = session(); state.openDomain("example.test")
        state.remove(host = "example.test"); awaitIdle(state)
        val token = state.undoToken
        state.onUserLeave(); state.onEnter()
        assertNull(state.domain); assertSame(token, state.undoToken)
        state.undo(); awaitIdle(state)
        assertEquals(3L, history.count())
    }
    private fun awaitIdle(state: HistorySession) {
        val until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
        while (state.busy && System.nanoTime() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertFalse("History operation did not finish", state.busy)
    }
}

