package com.squirrelly.slimbrowser.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.net.Uri

class HistoryManager(context: Context, dbName: String = DATABASE_NAME) : SQLiteOpenHelper(context, dbName, null, DATABASE_VERSION) {

    companion object {
        private const val DATABASE_NAME = "history.db"
        private const val DATABASE_VERSION = 1
        private const val TABLE_HISTORY = "history"
        private const val COLUMN_ID = "_id"
        private const val COLUMN_URL = "url"
        private const val COLUMN_TITLE = "title"
        private const val COLUMN_DOMAIN = "domain"
        private const val COLUMN_TIMESTAMP = "timestamp"
    }

    override fun onCreate(db: SQLiteDatabase) {
        val createTable = "CREATE TABLE $TABLE_HISTORY (" +
                "$COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT," +
                "$COLUMN_URL TEXT," +
                "$COLUMN_TITLE TEXT," +
                "$COLUMN_DOMAIN TEXT," +
                "$COLUMN_TIMESTAMP INTEGER)"
        db.execSQL(createTable)
        
        // Index for faster grouping
        db.execSQL("CREATE INDEX idx_domain ON $TABLE_HISTORY($COLUMN_DOMAIN)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_HISTORY")
        onCreate(db)
    }

    private val mutex = kotlinx.coroutines.sync.Mutex()

    // "Fire and Forget" - Zero UI impact
    // Uses Mutex to prevent race conditions (duplicates) during rapid updates (e.g. Load + Title Parse)
    fun logVisit(url: String, title: String?) {
        CoroutineScope(Dispatchers.IO).launch {
            mutex.withLock {
                try {
                    // Ignore internal pages or empty
                    if (url.isBlank() || url == "about:blank") return@withLock
                    
                    val domain = try {
                        Uri.parse(url).host ?: "Unknown"
                    } catch (e: Exception) {
                        "Unknown"
                    }

                    val db = writableDatabase
                    
                    // "Compaction" Logic:
                    // We delete any previous entry for this URL so that we only keep the LATEST visit.
                    // This keeps the DB size small (one row per unique URL) and prevents clutter.
                    db.delete(TABLE_HISTORY, "$COLUMN_URL = ?", arrayOf(url))
                    
                    val values = ContentValues().apply {
                        put(COLUMN_URL, url)
                        put(COLUMN_TITLE, title ?: domain)
                        put(COLUMN_DOMAIN, domain)
                        put(COLUMN_TIMESTAMP, System.currentTimeMillis())
                    }
                    db.insert(TABLE_HISTORY, null, values)
                    
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }
    
    fun clearHistory() {
        CoroutineScope(Dispatchers.IO).launch {
             mutex.withLock {
                 try {
                     writableDatabase.delete(TABLE_HISTORY, null, null)
                 } catch (e: Exception) { e.printStackTrace() }
             }
        }
    }

    // Lazy Load: Group by Domain
    data class DomainGroup(val domain: String, val lastTitle: String, val visitCount: Int, val lastTime: Long)
    
    fun getGroupedHistory(): List<DomainGroup> {
        val list = ArrayList<DomainGroup>()
        val db = readableDatabase
        // Query: Group by Domain, get Count, Max Time. 
        // For "Last Title", standard SQL group by doesn't guarantee which title row is picked.
        // We might need a subquery or two steps.
        // "Minimal Overhead" -> Let's just do a simple query and maybe picking an arbitrary title is fine, 
        // OR we do: SELECT domain, COUNT(*), MAX(timestamp) FROM history GROUP BY domain ORDER BY MAX(timestamp) DESC
        // Then for the subtitle, we might just display "X visits". Quick Peek title is tricky in one pure SQL query without window functions (common in older Android SQLite).
        
        // Let's try to get the title of the latest entry using a Max ID trick:
        // SELECT domain, title, COUNT(*), MAX(timestamp) FROM history WHERE _id IN (SELECT MAX(_id) FROM history GROUP BY domain) ...
        // Complex.
        
        // Simpler approach for "Slim": 
        // Just fetch all Recent items, and group them in memory (Kotlin).
        // Since we prune to ~500, loading 500 items into memory is trivial and faster than complex SQL.
        
        val cursor = db.query(TABLE_HISTORY, null, null, null, null, null, "$COLUMN_TIMESTAMP DESC LIMIT 500")
        
        val rawList = ArrayList<Triple<String, String, Long>>() // Domain, Title, Time
        
        if (cursor.moveToFirst()) {
            val idxDomain = cursor.getColumnIndex(COLUMN_DOMAIN)
            val idxTitle = cursor.getColumnIndex(COLUMN_TITLE)
            val idxTime = cursor.getColumnIndex(COLUMN_TIMESTAMP)
            
            do {
                if (idxDomain != -1) {
                    val d = cursor.getString(idxDomain)
                    val t = cursor.getString(idxTitle)
                    val time = cursor.getLong(idxTime)
                    rawList.add(Triple(d, t, time))
                }
            } while (cursor.moveToNext())
        }
        cursor.close()
        
        // In-Memory Grouping
        val grouped = rawList.groupBy { it.first } // Map<Domain, List<Items>>
        
        // Convert to UI model
        grouped.forEach { (domain, items) ->
            if (items.isNotEmpty()) {
                // Items matches are naturally sorted by time DESC because rawList was.
                val latest = items.first()
                list.add(DomainGroup(domain, latest.second, items.size, latest.third))
            }
        }
        
        // Sort groups by latest timestamp
        return list.sortedByDescending { it.lastTime }
    }
    
    // Drill Down
    data class HistoryItem(val url: String, val title: String, val timestamp: Long)
    
    fun getHistoryForDomain(domain: String): List<HistoryItem> {
        val list = ArrayList<HistoryItem>()
        val db = readableDatabase
        val cursor = db.query(TABLE_HISTORY, null, "$COLUMN_DOMAIN=?", arrayOf(domain), null, null, "$COLUMN_TIMESTAMP DESC")
        
        if (cursor.moveToFirst()) {
             val idxUrl = cursor.getColumnIndex(COLUMN_URL)
             val idxTitle = cursor.getColumnIndex(COLUMN_TITLE)
             val idxTime = cursor.getColumnIndex(COLUMN_TIMESTAMP)
             do {
                 list.add(HistoryItem(cursor.getString(idxUrl), cursor.getString(idxTitle), cursor.getLong(idxTime)))
             } while(cursor.moveToNext())
        }
        cursor.close()
        return list
    }
    fun deleteDomain(domain: String) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                writableDatabase.delete(TABLE_HISTORY, "$COLUMN_DOMAIN = ?", arrayOf(domain))
            } catch (e: Exception) { e.printStackTrace() }
        }
    }
    
    fun searchHistory(query: String): List<HistoryItem> {
        val list = ArrayList<HistoryItem>()
        if (query.isBlank()) return list
        
        val db = readableDatabase
        val pattern = "%$query%"
        val cursor = db.query(
            TABLE_HISTORY, 
            null, 
            "$COLUMN_TITLE LIKE ? OR $COLUMN_URL LIKE ? OR $COLUMN_DOMAIN LIKE ?", 
            arrayOf(pattern, pattern, pattern), 
            null, 
            null, 
            "$COLUMN_TIMESTAMP DESC LIMIT 200"
        )
        
        if (cursor.moveToFirst()) {
             val idxUrl = cursor.getColumnIndex(COLUMN_URL)
             val idxTitle = cursor.getColumnIndex(COLUMN_TITLE)
             val idxTime = cursor.getColumnIndex(COLUMN_TIMESTAMP)
             do {
                 list.add(HistoryItem(cursor.getString(idxUrl), cursor.getString(idxTitle), cursor.getLong(idxTime)))
             } while(cursor.moveToNext())
        }
        cursor.close()
        return list
    }
}
