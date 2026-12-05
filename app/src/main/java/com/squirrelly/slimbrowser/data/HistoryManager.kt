package com.squirrelly.slimbrowser.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** One latest visit per URL. Queries are off-thread; writes are ordered across helpers for the same DB. */
class HistoryManager(context: Context, val databaseFile: String = "history.db") :
    SQLiteOpenHelper(context.applicationContext, databaseFile, null, 2) {
    val privateSession = databaseFile == "history_incognito.db"
    val options = HistoryOptions(context.applicationContext, privateSession)
    private val databaseKey = context.getDatabasePath(databaseFile).absolutePath
    private val store = stores.computeIfAbsent(databaseKey) { Store() }
    @Volatile private var closed = false
    val changes: StateFlow<Long> get() = store.revision
    val clearEpoch: Long get() = store.epoch
    init {
        synchronized(store.lock) {
            store.helpers.removeAll { it.get() == null }
            store.helpers += java.lang.ref.WeakReference(this)
        }
    }

    private class Store {
        val lock = Any()
        val revision = MutableStateFlow(0L)
        @Volatile var epoch = 0L
        val helpers = mutableListOf<java.lang.ref.WeakReference<HistoryManager>>()
        val queue = Channel<() -> Unit>(Channel.UNLIMITED)
        init { CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { for (task in queue) task() } }
    }
    companion object { private val stores = ConcurrentHashMap<String, Store>() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE history (_id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT, title TEXT, domain TEXT, timestamp INTEGER)")
        indexes(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 histories are retained; migration only adds query indexes.
        indexes(db)
    }
    private fun indexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_domain ON history(domain)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_history_order ON history(timestamp DESC, _id DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_history_domain_order ON history(domain, timestamp DESC, _id DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_history_url ON history(url)")
    }
    private fun <T> enqueue(block: () -> T): CompletableDeferred<T> {
        val reply = CompletableDeferred<T>()
        store.queue.trySend {
            try { synchronized(store.lock) { check(!closed) { "History is closed" }; reply.complete(block()) } }
            catch (error: Exception) { reply.completeExceptionally(error) }
        }.getOrThrow()
        return reply
    }
    private fun <T> transaction(block: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        return try { val result = block(db); db.setTransactionSuccessful(); result }
        finally { db.endTransaction() }
    }
    private fun changed() { store.revision.value++ }
    suspend fun awaitWrites() { enqueue {}.await() }

    fun logVisit(url: String, title: String?) { record(url, title, System.currentTimeMillis()) }
    internal suspend fun recordVisit(url: String, title: String?, timestamp: Long) { record(url, title, timestamp).await() }
    private fun record(url: String, title: String?, timestamp: Long) = enqueue {
        if (url.isBlank() || url == "about:blank") return@enqueue
        val domain = runCatching { Uri.parse(url).host }.getOrNull() ?: "Unknown"
        transaction { db ->
            db.delete("history", "url=?", arrayOf(url))
            db.insertOrThrow("history", null, ContentValues().apply {
                put("url", url); put("title", title ?: domain); put("domain", domain); put("timestamp", timestamp)
            })
            prune(db, options.retention)
        }
        changed()
    }
    fun clearHistory() { enqueue { clearNow() } }
    suspend fun clearHistoryAndWait() { enqueue { clearNow() }.await() }
    private fun clearNow() {
        transaction { it.delete("history", null, null) }
        store.epoch++; changed()
    }

    data class DomainGroup(val domain: String, val lastTitle: String, val visitCount: Int, val lastTime: Long)
    data class HistoryItem(val url: String, val title: String, val timestamp: Long, val id: Long = 0)
    data class PageCursor(val time: Long, val id: Long)
    data class DomainCursor(val time: Long, val domain: String)
    data class Page<T, C>(val entries: List<T>, val next: C?)
    data class DeletedHistory internal constructor(internal val database: String, internal val epoch: Long,
        internal val rows: List<SavedRow>) { val count: Int get() = rows.size }
    data class SavedRow(val item: HistoryItem, val domain: String)

    private val databaseForReads: SQLiteDatabase get() = synchronized(store.lock) { check(!closed) { "History is closed" }; readableDatabase }
    private fun Cursor.item() = HistoryItem(getString(getColumnIndexOrThrow("url")).orEmpty(),
        getString(getColumnIndexOrThrow("title")).orEmpty(), getLong(getColumnIndexOrThrow("timestamp")),
        getLong(getColumnIndexOrThrow("_id")))
    private fun groups(after: DomainCursor?, limit: Int?): Page<DomainGroup, DomainCursor> {
        val args = mutableListOf<String>()
        val where = if (after == null) "" else {
            args += listOf(after.time.toString(), after.time.toString(), after.domain)
            // Aggregate results have no column affinity: bindArgs are strings, so
            // explicitly cast time parameters before comparing the MAX(timestamp).
            "WHERE g.last_time < CAST(? AS INTEGER) OR (g.last_time = CAST(? AS INTEGER) AND g.domain > ?)"
        }
        val sql = """SELECT g.domain, g.visit_count, g.last_time,
            (SELECT h.title FROM history h WHERE h.domain=g.domain ORDER BY h.timestamp DESC,h._id DESC LIMIT 1) AS last_title
            FROM (SELECT domain,COUNT(*) AS visit_count,MAX(timestamp) AS last_time FROM history GROUP BY domain) g
            $where ORDER BY g.last_time DESC,g.domain ASC ${if (limit == null) "" else "LIMIT ${limit + 1}"}"""
        val rows = databaseForReads.rawQuery(sql, args.toTypedArray()).use { c ->
            buildList { while (c.moveToNext()) add(DomainGroup(c.getString(0), c.getString(3).orEmpty(), c.getInt(1), c.getLong(2))) }
        }
        val entries = if (limit == null) rows else rows.take(limit)
        return Page(entries, if (limit != null && rows.size > limit) entries.last().let { DomainCursor(it.lastTime, it.domain) } else null)
    }
    fun getGroupedHistory(): List<DomainGroup> = groups(null, null).entries
    fun domainPage(after: DomainCursor? = null, size: Int = options.batchSize): Page<DomainGroup, DomainCursor> =
        groups(after, size.coerceIn(1, 200))
    fun domainCount(): Long = DatabaseUtils.longForQuery(databaseForReads, "SELECT COUNT(DISTINCT domain) FROM history", null)

    private fun filter(domain: String?, query: String): Pair<String, List<String>> {
        val clauses = mutableListOf<String>(); val args = mutableListOf<String>()
        if (domain != null) { clauses += "domain=?"; args += domain }
        if (query.isNotBlank()) {
            val literal = query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
            clauses += "(title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\' OR domain LIKE ? ESCAPE '\\')"
            repeat(3) { args += "%$literal%" }
        }
        return clauses.joinToString(" AND ") to args
    }
    private fun pages(domain: String?, query: String, after: PageCursor?, size: Int?): Page<HistoryItem, PageCursor> {
        val (base, values) = filter(domain, query)
        val args = values.toMutableList(); val clauses = mutableListOf<String>()
        if (base.isNotEmpty()) clauses += base
        if (after != null) { clauses += "(timestamp < ? OR (timestamp = ? AND _id < ?))"; args += listOf(after.time.toString(), after.time.toString(), after.id.toString()) }
        val rows = databaseForReads.query("history", null, clauses.joinToString(" AND ").ifEmpty { null },
            args.toTypedArray(), null, null, "timestamp DESC,_id DESC", size?.let { (it + 1).toString() }).use { c ->
            buildList { while (c.moveToNext()) add(c.item()) }
        }
        val entries = if (size == null) rows else rows.take(size)
        return Page(entries, if (size != null && rows.size > size) entries.last().let { PageCursor(it.timestamp, it.id) } else null)
    }
    fun page(domain: String? = null, query: String = "", after: PageCursor? = null, size: Int = options.batchSize): Page<HistoryItem, PageCursor> =
        pages(domain, query, after, size.coerceIn(1, 200))
    fun count(domain: String? = null, query: String = ""): Long {
        val (where, args) = filter(domain, query)
        return DatabaseUtils.queryNumEntries(databaseForReads, "history", where.ifEmpty { null }, args.toTypedArray())
    }
    // Compatibility for the older standalone screen: no hidden display limits.
    fun getHistoryForDomain(domain: String): List<HistoryItem> = pages(domain, "", null, null).entries
    fun searchHistory(query: String): List<HistoryItem> = if (query.isBlank()) emptyList() else pages(null, query, null, null).entries

    suspend fun deleteEntries(ids: Set<Long>): DeletedHistory = enqueue {
        val rows = transaction { db ->
            val saved = mutableListOf<SavedRow>()
            for (chunk in ids.filter { it > 0 }.chunked(900)) {
                val where = "_id IN (${chunk.joinToString { "?" }})"; val args = chunk.map(Long::toString).toTypedArray()
                db.query("history", null, where, args, null, null, null).use { c ->
                    while (c.moveToNext()) saved += SavedRow(c.item(), c.getString(c.getColumnIndexOrThrow("domain")))
                }
                db.delete("history", where, args)
            }
            saved
        }
        changed(); DeletedHistory(databaseKey, store.epoch, rows)
    }.await()
    suspend fun deleteDomainAndWait(domain: String): DeletedHistory = enqueue { deleteDomainNow(domain) }.await()
    fun deleteDomain(domain: String) { enqueue { deleteDomainNow(domain) } }
    private fun deleteDomainNow(domain: String): DeletedHistory {
        val rows = transaction { db ->
            val saved = db.query("history", null, "domain=?", arrayOf(domain), null, null, null).use { c ->
                buildList { while (c.moveToNext()) add(SavedRow(c.item(), domain)) }
            }
            db.delete("history", "domain=?", arrayOf(domain)); saved
        }
        changed(); return DeletedHistory(databaseKey, store.epoch, rows)
    }
    suspend fun undo(deleted: DeletedHistory): Int = enqueue {
        if (deleted.database != databaseKey || deleted.epoch != store.epoch) return@enqueue 0
        val inserted = mutableListOf<Long>()
        transaction { db ->
            for ((item, domain) in deleted.rows.sortedWith(compareByDescending<SavedRow> { it.item.timestamp }.thenByDescending { it.item.id })) {
                if (DatabaseUtils.queryNumEntries(db, "history", "url=?", arrayOf(item.url)) != 0L) continue
                val id = db.insertWithOnConflict("history", null, ContentValues().apply {
                    put("_id", item.id); put("url", item.url); put("title", item.title)
                    put("timestamp", item.timestamp); put("domain", domain)
                }, SQLiteDatabase.CONFLICT_IGNORE)
                if (id != -1L) inserted += id
            }
            prune(db, options.retention)
        }
        val retained = inserted.chunked(900).sumOf { chunk -> DatabaseUtils.queryNumEntries(databaseForReads,
            "history", "_id IN (${chunk.joinToString { "?" }})", chunk.map(Long::toString).toTypedArray()).toInt() }
        changed(); retained
    }.await()
    suspend fun configure(retention: Int, batchSize: Int): Int = enqueue {
        require(retention in HistoryOptions.RETENTION_CHOICES && batchSize in HistoryOptions.BATCH_CHOICES)
        val removed = transaction { prune(it, retention) }
        options.save(retention, batchSize)
        if (removed > 0) store.epoch++ // Explicit retention cleanup must not be undone from an earlier token.
        changed(); removed
    }.await()
    suspend fun configureRememberPosition(enabled: Boolean) = enqueue {
        options.saveRememberPosition(enabled)
        changed()
    }.await()
    private fun prune(db: SQLiteDatabase, retention: Int): Int {
        if (retention == 0 || DatabaseUtils.queryNumEntries(db, "history") <= retention) return 0
        return db.delete("history", "_id IN (SELECT _id FROM history ORDER BY timestamp DESC,_id DESC LIMIT -1 OFFSET ?)", arrayOf(retention.toString()))
    }
    fun endPrivateSession() = synchronized(store.lock) {
        check(privateSession)
        // Rotation can leave an activity-retained History session using an older
        // helper. Close every helper before the caller deletes this private DB.
        store.epoch++
        store.helpers.mapNotNull { it.get() }.forEach { it.close() }
        changed()
    }
    override fun close() = synchronized(store.lock) { closed = true; super.close() }
}

class HistoryOptions(context: Context, privateSession: Boolean) {
    private val prefs = context.getSharedPreferences(if (privateSession) "history_incognito_options" else "history_options", Context.MODE_PRIVATE)
    val retention get() = prefs.getInt("retention", 0).takeIf { it in RETENTION_CHOICES } ?: 0
    val batchSize get() = prefs.getInt("batch_size", 100).takeIf { it in BATCH_CHOICES } ?: 100
    val rememberPosition get() = prefs.getBoolean("remember_position", false)
    internal fun saveRememberPosition(enabled: Boolean) { prefs.edit().putBoolean("remember_position", enabled).apply() }
    internal fun save(retention: Int, batchSize: Int) { prefs.edit().putInt("retention", retention).putInt("batch_size", batchSize).apply() }
    companion object {
        val RETENTION_CHOICES = listOf(0, 10_000, 50_000, 100_000)
        val BATCH_CHOICES = listOf(50, 100, 200)
    }
}
