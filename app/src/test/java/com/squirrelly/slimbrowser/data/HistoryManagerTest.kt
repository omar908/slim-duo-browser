package com.squirrelly.slimbrowser.data

import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HistoryManagerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "h-${UUID.randomUUID().toString().take(8)}.db"
    private lateinit var history: HistoryManager
    @Before fun prepare() = runBlocking { history = HistoryManager(context, name); history.configure(0, 100); Unit }
    @After fun close() { history.close(); context.deleteDatabase(name) }
    private fun seed(count: Int, domain: (Int) -> String = { "example.test" }, title: (Int) -> String = { "Match Series - $it" }, timestamp: (Int) -> Long = { it.toLong() }) {
        val db = history.writableDatabase
        db.beginTransaction()
        try {
            repeat(count) { index -> db.insertOrThrow("history", null, ContentValues().apply {
                put("url", "https://${domain(index)}/$index"); put("title", title(index)); put("domain", domain(index)); put("timestamp", timestamp(index))
            }) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    @Test fun groupsCountAllRowsAndIncludeDomainsOutsideTheOld500RowWindow() {
        seed(1250, domain = { if (it < 650) "old-$it.test" else "busy.test" })
        val groups = history.getGroupedHistory()
        assertEquals(651, groups.size)
        assertEquals(600, groups.first().visitCount)
        assertEquals("Match Series - 1249", groups.first().lastTitle)
        assertTrue(groups.any { it.domain == "old-0.test" })
    }
    @Test fun domainPaginationDoesNotSkipEqualTimestampGroups() {
        seed(525, domain = { "host-$it.test" }, timestamp = { 100 })
        val domains = mutableListOf<String>(); var cursor: HistoryManager.DomainCursor? = null
        do {
            assertTrue("Domain cursor did not advance", domains.size < 600)
            val page = history.domainPage(cursor, 50); domains += page.entries.map { it.domain }; cursor = page.next
        } while (cursor != null)
        assertEquals(525, domains.size); assertEquals(525, domains.toSet().size)
    }
    @Test fun globalSearchHasNo200ResultCutoffAndPagesThroughTimestampTies() {
        seed(625, timestamp = { 10 })
        assertEquals(625, history.searchHistory("Match").size)
        val ids = mutableListOf<Long>(); var cursor: HistoryManager.PageCursor? = null
        do {
            assertTrue("Page cursor did not advance", ids.size < 700)
            val page = history.page(query = "Match", after = cursor, size = 100); ids += page.entries.map { it.id }; cursor = page.next
        } while (cursor != null)
        assertEquals(625, ids.size); assertEquals(625, ids.toSet().size)
        assertEquals(ids.sortedDescending(), ids)
    }
    @Test fun perDomainSearchIsLiteralAndDoesNotIncludeOtherHosts() {
        seed(4, domain = { if (it < 2) "example.test" else "sub.example.test" }, title = { if (it % 2 == 0) "100%_Special" else "100XXSpecial" })
        assertEquals(1L, history.count("example.test", "%_"))
        assertEquals("https://example.test/0", history.page("example.test", "%_").entries.single().url)
        assertEquals(0L, history.count("example.test", "' OR 1=1 --"))
    }
    @Test fun queuedVisitsAndClearRemainOrderedAcrossHelpers() = runBlocking {
        val second = HistoryManager(context, name)
        try {
            history.logVisit("https://example.test/old", "Old")
            second.clearHistory()
            history.logVisit("https://example.test/new", "New")
            history.awaitWrites()
            assertEquals(listOf("New"), history.getHistoryForDomain("example.test").map { it.title })
        } finally { second.close() }
    }
    @Test fun singleAndBulkDeletionUndoRestoreOriginalMetadataAndOrdering() = runBlocking {
        seed(1150)
        val before = history.getHistoryForDomain("example.test")
        val token = history.deleteEntries(before.take(1100).map { it.id }.toSet())
        assertEquals(1100, token.count); assertEquals(50L, history.count())
        assertEquals(1100, history.undo(token)); assertEquals(before, history.getHistoryForDomain("example.test"))
        val single = history.deleteEntries(setOf(before.last().id))
        assertEquals(1, single.count); assertEquals(1, history.undo(single))
    }
    @Test fun undoNeverOverwritesANewerVisitToTheSameURL() = runBlocking {
        history.recordVisit("https://example.test/a", "Old", 10)
        val old = history.getHistoryForDomain("example.test").single()
        val token = history.deleteEntries(setOf(old.id))
        history.recordVisit(old.url, "New visit", 100)
        assertEquals(0, history.undo(token))
        val actual = history.getHistoryForDomain("example.test").single()
        assertEquals("New visit", actual.title); assertEquals(100L, actual.timestamp)
    }
    @Test fun deletingAnOldSelectedIDDoesNotDeleteAReplacementVisit() = runBlocking {
        history.recordVisit("https://example.test/a", "Old", 10)
        val old = history.getHistoryForDomain("example.test").single()
        history.recordVisit(old.url, "New", 20)
        assertEquals(0, history.deleteEntries(setOf(old.id)).count)
        assertEquals("New", history.getHistoryForDomain("example.test").single().title)
    }
    @Test fun fullClearInvalidatesUndoEvenWhenAnotherHelperClearsIt() = runBlocking {
        seed(3)
        val token = history.deleteDomainAndWait("example.test")
        val second = HistoryManager(context, name)
        try { second.clearHistoryAndWait() } finally { second.close() }
        assertEquals(0, history.undo(token)); assertEquals(0L, history.count())
    }
    @Test fun domainDeletionIsExactAndUndoCannotCrossDatabases() = runBlocking {
        seed(4, domain = { if (it < 2) "example.test" else "sub.example.test" })
        val token = history.deleteDomainAndWait("example.test")
        assertEquals(2, token.count); assertEquals(2L, history.count("sub.example.test"))
        val private = HistoryManager(context, "history_incognito.db")
        try { assertTrue(private.privateSession); assertEquals(0, private.undo(token)); assertEquals(0L, private.count()) }
        finally { private.close(); context.deleteDatabase("history_incognito.db") }
        assertEquals(2, history.undo(token))
    }
    @Test fun unlimitedDefaultDoesNotPruneAndExplicitCapsKeepTheNewestPages() = runBlocking {
        assertEquals(0, history.options.retention)
        seed(12050)
        history.recordVisit("https://example.test/new", "Newest", 99999)
        assertEquals(12051L, history.count())
        assertEquals(2051, history.configure(10000, 50))
        assertEquals(10000L, history.count()); assertEquals(50, history.page().entries.size)
        assertEquals("Newest", history.page().entries.first().title)
        history.recordVisit("https://example.test/another", "Another", 100000)
        assertEquals(10000L, history.count())
        assertEquals(0, history.configure(0, 200)); assertEquals(200, history.page().entries.size)
    }
    @Test fun versionOneUpgradePreservesHistoryRatherThanDroppingTheTable() {
        val migration = "m-${UUID.randomUUID().toString().take(8)}.db"
        context.openOrCreateDatabase(migration, 0, null).use { db ->
            db.execSQL("CREATE TABLE history (_id INTEGER PRIMARY KEY AUTOINCREMENT,url TEXT,title TEXT,domain TEXT,timestamp INTEGER)")
            db.execSQL("INSERT INTO history(url,title,domain,timestamp) VALUES ('https://old.test/a','Keep me','old.test',42)")
            db.version = 1
        }
        HistoryManager(context, migration).use { migrated ->
            assertEquals("Keep me", migrated.getHistoryForDomain("old.test").single().title)
            assertEquals(2, migrated.readableDatabase.version)
        }
        context.deleteDatabase(migration)
    }
    @Test fun closedPrivateHelpersCannotRecreateDeletedPrivateHistory() = runBlocking {
        val private = HistoryManager(context, "history_incognito.db")
        private.recordVisit("https://private.test/a", "Private", 1)
        private.close(); context.deleteDatabase("history_incognito.db")
        private.logVisit("https://private.test/late", "Late")
        val barrier = HistoryManager(context, "history_incognito.db")
        try { barrier.awaitWrites(); assertFalse(context.getDatabasePath("history_incognito.db").exists()) }
        finally { barrier.close() }
    }
    @Test fun regularAndPrivateOptionsAreIndependent() = runBlocking {
        history.configure(50000, 50)
        val private = HistoryManager(context, "history_incognito.db")
        try { private.configure(10000, 200); assertEquals(50000, history.options.retention); assertEquals(50, history.options.batchSize) }
        finally { private.close(); context.deleteDatabase("history_incognito.db") }
    }
    @Test fun privateExitClosesHelpersRetainedAcrossRecreationWithoutAffectingRegularHistory() = runBlocking {
        history.recordVisit("https://regular.test/keep", "Keep", 1)
        val older = HistoryManager(context, "history_incognito.db")
        val current = HistoryManager(context, "history_incognito.db")
        older.recordVisit("https://private.test/a", "Private", 1)
        current.endPrivateSession(); context.deleteDatabase("history_incognito.db")
        older.logVisit("https://private.test/late", "Late")
        val barrier = HistoryManager(context, "history_incognito.db")
        try {
            barrier.awaitWrites()
            assertFalse(context.getDatabasePath("history_incognito.db").exists())
            assertEquals(1L, history.count())
        } finally { barrier.close() }
    }
}


