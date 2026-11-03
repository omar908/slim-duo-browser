package com.squirrelly.slimbrowser.privacy

import java.util.concurrent.CancellationException

data class FilterSourceSpec(val id: String, val format: FilterListFormat? = null, val bundledText: String? = null)
data class CachedFilterSource(val id: String, val format: FilterListFormat, val text: String, val downloadedAt: Long)
data class FilterCacheState(val cleared: Boolean = false, val lastAttemptAt: Long = 0)
enum class FilterSourceStatus { BUNDLED, CACHED, UPDATED, UNAVAILABLE, REJECTED, FAILED }
data class FilterSourceReport(val id: String, val status: FilterSourceStatus, val downloadedAt: Long = 0,
    val accepted: Int = 0, val skipped: Int = 0, val message: String? = null)

interface FilterSourceCache {
    fun read(id: String): CachedFilterSource?
    fun write(source: CachedFilterSource)
    fun state(): FilterCacheState
    fun writeState(state: FilterCacheState)
    fun clear()
}

class ActiveFilterSnapshot internal constructor(
    val rules: FilterRules,
    records: Map<String, CachedFilterSource>,
    reports: Map<String, FilterSourceReport>
) {
    val records = immutableMap(records)
    val reports = immutableMap(reports)
}

/** Validated, original-rule caches. No flattened legacy cache is imported. */
class FilterSourceRepository(private val cache: FilterSourceCache, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var generation = 0L
    private var sources: List<FilterSourceSpec> = emptyList()
    @Volatile var snapshot = compose(emptyMap(), emptyMap())
        private set

    val revision: Long get() = synchronized(lock) { generation }
    fun applyWriterReports(reports: List<FilterSourceReport>) = synchronized(lock) {
        val remote = reports.associateBy { it.id }
        val merged = snapshot.reports.mapValues { (id, local) ->
            remote[id]?.takeIf { it.downloadedAt == local.downloadedAt && local.status != FilterSourceStatus.REJECTED } ?: local
        }
        snapshot = ActiveFilterSnapshot(snapshot.rules, snapshot.records, merged)
    }
    fun cancelRefresh() = synchronized(lock) { generation++ }

    fun configure(enabled: List<FilterSourceSpec>, resumeAfterClear: Boolean = false) = synchronized(lock) {
        require(enabled.size <= MAX_SOURCES && enabled.all { it.id.isNotBlank() } && enabled.map { it.id }.distinct().size == enabled.size)
        generation++
        sources = enabled.toList()
        val state = cache.state()
        if (resumeAfterClear && state.cleared) cache.writeState(state.copy(cleared = false))
        if (state.cleared && !resumeAfterClear) {
            snapshot = compose(emptyMap(), emptyMap())
            return@synchronized
        }
        val records = linkedMapOf<String, CachedFilterSource>()
        val reports = linkedMapOf<String, FilterSourceReport>()
        for (source in sources) {
            try {
                val record = if (source.bundledText != null) candidate(source, source.bundledText, 0)
                    else cache.read(source.id)
                if (record == null) reports[source.id] = FilterSourceReport(source.id, FilterSourceStatus.UNAVAILABLE, message = "No validated cached rules")
                else {
                    val report = validate(record, records, if (source.bundledText != null) FilterSourceStatus.BUNDLED else FilterSourceStatus.CACHED)
                    records[source.id] = record
                    reports[source.id] = report
                }
            } catch (error: Exception) {
                reports[source.id] = FilterSourceReport(source.id, FilterSourceStatus.REJECTED, message = error.message)
            }
        }
        snapshot = compose(records, reports)
    }

    /** Fetch outside the publication lock. Clear/reconfiguration invalidates in-flight results. */
    fun refresh(expectedRevision: Long? = null, fetch: (FilterSourceSpec) -> String): ActiveFilterSnapshot {
        val (token, selected) = synchronized(lock) {
            if (expectedRevision != null) checkCurrent(expectedRevision)
            cache.writeState(FilterCacheState(false, clock()))
            generation++
            generation to sources.toList()
        }
        val records = linkedMapOf<String, CachedFilterSource>()
        val reports = linkedMapOf<String, FilterSourceReport>()
        for (source in selected) {
            checkCurrent(token)
            var old: CachedFilterSource? = null
            try {
                old = if (source.bundledText != null) candidate(source, source.bundledText, 0) else cache.read(source.id)
                if (old != null) validate(old, records, FilterSourceStatus.CACHED)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { old = null }
            try {
                val record = candidate(source, source.bundledText ?: fetch(source), if (source.bundledText != null) 0 else clock())
                val status = if (source.bundledText != null) FilterSourceStatus.BUNDLED else FilterSourceStatus.UPDATED
                val report = validate(record, records, status)
                synchronized(lock) {
                    checkCurrent(token)
                    if (source.bundledText == null) cache.write(record)
                }
                records[source.id] = record
                reports[source.id] = report
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                if (old != null) records[source.id] = old
                val fallback = old?.let { validate(it, records, FilterSourceStatus.CACHED) }
                reports[source.id] = FilterSourceReport(source.id, if (error is IllegalArgumentException) FilterSourceStatus.REJECTED else FilterSourceStatus.FAILED,
                    old?.downloadedAt ?: 0, fallback?.accepted ?: 0, fallback?.skipped ?: 0,
                    message = "${error.message ?: "Source update failed"}; ${if (old != null) "retained last good rules" else "no cached fallback"}")
            }
        }
        return synchronized(lock) {
            checkCurrent(token)
            compose(records, reports).also { snapshot = it }
        }
    }

    fun clear() = synchronized(lock) {
        generation++
        // Persist the tombstone first, so termination during cache cleanup cannot resurrect rules.
        cache.writeState(FilterCacheState(cleared = true))
        snapshot = compose(emptyMap(), emptyMap())
        cache.clear()
    }

    fun lastAttemptAt(): Long = cache.state().lastAttemptAt
    fun lastCompleteUpdate(): Long {
        val active = snapshot
        val remote = synchronized(lock) { sources.filter { it.bundledText == null } }
        if (remote.isEmpty() || remote.any { it.id !in active.records }) return 0
        return remote.minOf { active.records.getValue(it.id).downloadedAt }
    }

    private fun checkCurrent(token: Long) = synchronized(lock) {
        if (generation != token) throw CancellationException("Source selection changed or rules cleared")
    }

    private fun candidate(source: FilterSourceSpec, text: String, timestamp: Long): CachedFilterSource {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_SOURCE_BYTES) { "Source exceeds download limit" }
        require(!text.trimStart().startsWith('<')) { "HTML/XML is not a filter list" }
        val format = source.format ?: detectFormat(text)
        return CachedFilterSource(source.id, format, text, timestamp)
    }

    private fun validate(record: CachedFilterSource, selected: Map<String, CachedFilterSource>, status: FilterSourceStatus): FilterSourceReport {
        val lines = record.text.lineSequence().toList()
        require(lines.size <= MAX_SOURCE_LINES) { "Source has ${lines.size} lines; maximum is $MAX_SOURCE_LINES" }
        val oversized = lines.indexOfFirst { it.length > MAX_LINE_CHARS }
        require(oversized < 0) {
            "Source line ${oversized + 1} has ${lines[oversized].length} characters; maximum is $MAX_LINE_CHARS"
        }
        val bytes = record.text.toByteArray(Charsets.UTF_8).size
        require(bytes <= MAX_SOURCE_BYTES) { "Source exceeds download limit" }
        require(bytes + selected.filterKeys { it != record.id }.values.sumOf { it.text.toByteArray(Charsets.UTF_8).size } <= MAX_ACTIVE_BYTES) { "Active source budget exceeded" }
        val rules = MaintainedFilterRules.compile(listOf(FilterRuleInput(record.id, record.format, lines)))
        return rules.use {
            require(rules.canActivate) {
                val issue = rules.skipped.firstOrNull { it.exceptionRule }
                "Unsupported resource allow exception or list directive" +
                    (issue?.let { " at line ${it.line}: ${it.reason}" } ?: "") + "; candidate cannot safely activate"
            }
            require(rules.acceptedRules > 0) { "Source contains no supported rules" }
            require(rules.acceptedRules + selected.filterKeys { it != record.id }.values.sumOf { it.text.lineSequence().count() } <= MAX_ACTIVE_RULES) { "Active rule budget exceeded" }
            FilterSourceReport(record.id, status, record.downloadedAt, rules.acceptedRules, rules.skippedRules)
        }
    }

    companion object {
        const val MAX_SOURCES = 40
        const val MAX_SOURCE_BYTES = 6 * 1024 * 1024
        const val MAX_ACTIVE_BYTES = 16 * 1024 * 1024
        const val MAX_SOURCE_LINES = 150_000
        const val MAX_ACTIVE_RULES = 250_000
        // Real ABP lists contain long domain scopes/selectors. Never truncate a rule.
        const val MAX_LINE_CHARS = 64 * 1024

        fun detectFormat(text: String): FilterListFormat {
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(200).toList()
            return if (lines.any { it.startsWith("[Adblock") || it.startsWith('!') || it.startsWith("||") || it.startsWith("@@") || "##" in it })
                FilterListFormat.ABP else FilterListFormat.HOSTS
        }

        private fun compose(records: Map<String, CachedFilterSource>, reports: Map<String, FilterSourceReport>) = ActiveFilterSnapshot(
            MaintainedFilterRules.compile(records.values.map { FilterRuleInput(it.id, it.format, it.text.lines()) }), records, reports)
    }
}
