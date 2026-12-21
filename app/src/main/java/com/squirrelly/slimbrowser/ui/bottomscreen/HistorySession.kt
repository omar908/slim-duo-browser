package com.squirrelly.slimbrowser.ui.bottomscreen

import android.os.Bundle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.squirrelly.slimbrowser.data.HistoryManager
import com.squirrelly.slimbrowser.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val historyWordSeparator = Regex("\\s+")
internal fun historyTitleSection(title: String): String? {
    val text = title.trim()
    val separator = listOf(" - ", " | ", " : ").firstOrNull { it in text }
    return if (separator != null) text.substringBefore(separator).trim()
    else text.split(historyWordSeparator, limit = 3).take(2).takeIf { it.size == 2 }?.joinToString(" ")
}

internal class HistoryListing(saved: Bundle? = null) {
    var input by mutableStateOf(saved?.getString("query").orEmpty().let { TextFieldValue(it, TextRange(it.length)) })
    var position by mutableStateOf(LazyListState(saved?.getInt("index") ?: 0, saved?.getInt("offset") ?: 0))
        private set
    var collapsed by mutableStateOf(saved?.getStringArrayList("collapsed")?.toSet().orEmpty())
    var selecting by mutableStateOf(false)
    var selected by mutableStateOf(emptySet<Long>())
    var groups by mutableStateOf(emptyList<HistoryManager.DomainGroup>())
    var pages by mutableStateOf(emptyList<HistoryManager.HistoryItem>())
    var groupCursor: HistoryManager.DomainCursor? = null
    var pageCursor: HistoryManager.PageCursor? = null
    var more by mutableStateOf(false)
    var total by mutableStateOf(0L)
    var loading by mutableStateOf(false)
    var error by mutableStateOf(false)
    var requestedBatches = (saved?.getInt("batches") ?: 1).coerceIn(1, 1000)
    var loadedRevision = -1L
    var loadedQuery: String? = null
    var loadedHost: String? = null
    var loadedBatches = 0
    fun snapshot() = Bundle().apply {
        putString("query", input.text.take(2048)); putInt("index", position.firstVisibleItemIndex)
        putInt("offset", position.firstVisibleItemScrollOffset); putInt("batches", requestedBatches)
        putStringArrayList("collapsed", ArrayList(collapsed.filter { it.length <= 256 }.take(32)))
    }
    fun stopSelecting() { selecting = false; selected = emptySet() }
    fun resetPosition() { position = LazyListState() }
    fun toggle(id: Long) { selected = if (id in selected) selected - id else selected + id }
}

/** Owns navigation separately from disposable sheets/presentations. No deleted rows enter saved state. */
internal class HistorySession(val history: HistoryManager, saved: Bundle? = null) : AutoCloseable {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var domain by mutableStateOf(saved?.getString("domain"))
    var domains by mutableStateOf(HistoryListing(saved?.getBundle("domains")))
        private set
    var search by mutableStateOf(HistoryListing(saved?.getBundle("search")))
        private set
    private var leftByUser = saved?.getBoolean("left_by_user") ?: false
    private val domainStates = linkedMapOf<String, HistoryListing>().apply {
        saved?.getBundle("detail")?.let { details ->
            for (host in details.keySet().take(32)) put(host, HistoryListing(details.getBundle(host)))
        }
    }
    val listing: HistoryListing get() = domain?.let { domainStates.getOrPut(it) { HistoryListing() } }
        ?: if (search.input.text.isBlank()) domains else search
    val grouped: Boolean get() = domain == null && search.input.text.isBlank()
    var busy by mutableStateOf(false)
        private set
    var undoToken by mutableStateOf<HistoryManager.DeletedHistory?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var configurationRevision by mutableStateOf(0)
        private set

    fun openDomain(host: String) { listing.stopSelecting(); domain = host; listing.stopSelecting() }
    fun back() { listing.stopSelecting(); domain = null }
    fun onUserLeave() { leftByUser = true }
    fun onEnter() {
        if (leftByUser && !history.options.rememberPosition) {
            domain = null
            domains = HistoryListing()
            search = HistoryListing()
            domainStates.clear()
        }
        leftByUser = false
    }
    fun updateQuery(value: TextFieldValue) {
        val target = if (domain == null) search else listing
        if (target.input.text != value.text) {
            target.requestedBatches = 1; target.stopSelecting()
            // Global search mounts a different list. A scrollToItem coroutine queued
            // before that list's first layout can reenter Compose's positioning pass.
            // Start the query with fresh scroll state instead of forcing remeasurement.
            target.resetPosition()
        }
        target.input = value
    }
    fun snapshot(): Bundle? = if (history.privateSession) null else Bundle().apply {
        putBoolean("left_by_user", leftByUser)
        putString("domain", domain?.takeIf { it.length <= 253 }); putBundle("domains", domains.snapshot()); putBundle("search", search.snapshot())
        putBundle("detail", Bundle().apply {
            // Save current detail first, then other recent contexts. Selection/undo are session-only.
            val hosts = listOfNotNull(domain) + domainStates.keys.toList().asReversed()
            for (host in hosts.distinct().filter { it.length <= 253 }.take(32)) {
                domainStates[host]?.let { putBundle(host, it.snapshot()) }
                val parcel = android.os.Parcel.obtain()
                val size = try { parcel.writeBundle(this); parcel.dataSize() } finally { parcel.recycle() }
                if (size > 48 * 1024) { remove(host); break }
            }
        })
    }
    suspend fun load(target: HistoryListing, host: String?, query: String, groups: Boolean) {
        target.loading = true; target.error = false
        try {
            history.awaitWrites()
            val revision = history.changes.value
            val append = target.loadedRevision == revision && target.loadedQuery == query && target.loadedHost == host &&
                target.loadedBatches in 1 until target.requestedBatches
            val batches = if (append) target.requestedBatches - target.loadedBatches else target.requestedBatches
            val result = withContext(Dispatchers.IO) {
                if (groups) {
                    val entries = if (append) target.groups.toMutableList() else mutableListOf()
                    var cursor: HistoryManager.DomainCursor? = if (append) target.groupCursor else null
                    for (index in 0 until batches) {
                        val page = history.domainPage(cursor); entries += page.entries; cursor = page.next
                        if (cursor == null) break
                    }
                    Loaded(entries, emptyList(), cursor, null, history.domainCount())
                } else {
                    val entries = if (append) target.pages.toMutableList() else mutableListOf()
                    var cursor: HistoryManager.PageCursor? = if (append) target.pageCursor else null
                    for (index in 0 until batches) {
                        val page = history.page(host, query, cursor); entries += page.entries; cursor = page.next
                        if (cursor == null) break
                    }
                    Loaded(emptyList(), entries, null, cursor, history.count(host, query))
                }
            }
            target.groups = result.groups; target.pages = result.pages
            target.groupCursor = result.groupCursor; target.pageCursor = result.pageCursor
            target.more = result.groupCursor != null || result.pageCursor != null; target.total = result.total
            target.loadedRevision = revision; target.loadedQuery = query; target.loadedHost = host
            target.loadedBatches = target.requestedBatches
            target.selected = target.selected.intersect(target.pages.map { it.id }.toSet())
            expireUndo()
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { target.error = true }
        finally { target.loading = false }
    }
    private data class Loaded(val groups: List<HistoryManager.DomainGroup>, val pages: List<HistoryManager.HistoryItem>,
        val groupCursor: HistoryManager.DomainCursor?, val pageCursor: HistoryManager.PageCursor?, val total: Long)

    fun remove(ids: Set<Long>? = null, host: String? = null, clearSiteData: (suspend () -> Unit)? = null) = operation {
        val deleted = if (host != null) history.deleteDomainAndWait(host) else history.deleteEntries(ids.orEmpty())
        undoToken = deleted.takeIf { it.count > 0 }
        listing.stopSelecting()
        message = if (deleted.count == 1) "1 history entry deleted" else "${deleted.count} history entries deleted"
        if (host != null && deleted.count > 0 && clearSiteData != null) {
            try {
                clearSiteData()
                message = "$message. Site data cleared. Undo restores history only."
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                message = "$message. Site data cleanup could not finish."
            }
        }
    }
    fun undo() = operation {
        val token = undoToken ?: return@operation
        val restored = history.undo(token)
        undoToken = null
        message = "$restored history entries restored. Newer visits are kept."
    }
    fun expireUndo() { if (undoToken?.let { it.epoch != history.clearEpoch } == true) undoToken = null }
    fun dismissUndo() { undoToken = null; message = null }
    fun reportError() { message = "History could not be updated. Please try again." }
    fun configure(retention: Int, batch: Int) = operation {
        val removed = history.configure(retention, batch)
        configurationRevision++
        if (removed > 0) { undoToken = null; message = "$removed oldest history entries removed to apply the limit." }
        else message = "History options saved"
    }
    fun rememberPosition(enabled: Boolean) = operation {
        history.configureRememberPosition(enabled)
        configurationRevision++
        message = "History options saved"
    }
    private fun operation(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { reportError() }
            finally { busy = false }
        }
    }
    override fun close() { scope.cancel(); undoToken = null }
}
