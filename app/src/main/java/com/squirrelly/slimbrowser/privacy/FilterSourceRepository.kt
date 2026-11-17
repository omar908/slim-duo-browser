package com.squirrelly.slimbrowser.privacy

import java.util.concurrent.CancellationException

data class FilterSourceSpec(val id: String, val format: FilterListFormat? = null, val bundledText: String? = null)
data class CachedFilterSource(val id: String, val format: FilterListFormat, val text: String, val downloadedAt: Long) {
    val byteCount: Int by lazy { text.toByteArray(Charsets.UTF_8).size }
}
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
class FilterSourceRepository(private val cache: FilterSourceCache,
    private val compiler: (List<FilterRuleInput>, Boolean) -> FilterRules = { inputs, validation -> MaintainedFilterRules.compile(inputs, validation) },
    private val compiledCache: CompiledFilterCache? = null,
    private val progress: (FilterLoadProgress) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()
    private var generation = 0L
    // Reuse validation only for identical source content; never cache a combined engine here.
    private val validated = java.util.concurrent.ConcurrentHashMap<String, Pair<CachedFilterSource, FilterSourceReport>>()
    @Volatile private var sources: List<FilterSourceSpec> = emptyList()
    @Volatile var snapshot = compose(emptyMap(), emptyMap())
        private set

    @Volatile var startupTimings = FilterStartupTimings(); private set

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
        val start = System.nanoTime()
        var readNs = 0L; var validateNs = 0L; var compileNs = 0L; var restoreNs = 0L; var saveNs = 0L
        var restored = false
        try {
            val state = cache.state()
            if (resumeAfterClear && state.cleared) cache.writeState(state.copy(cleared = false))
            if (state.cleared && !resumeAfterClear) {
                snapshot = compose(emptyMap(), emptyMap())
                return@synchronized
            }
            val candidates = linkedMapOf<String, CachedFilterSource>()
            val reports = linkedMapOf<String, FilterSourceReport>()
            for ((index, source) in sources.withIndex()) {
                progress(FilterLoadProgress(FilterLoadStage.READING, index, sources.size))
                val reading = System.nanoTime()
                try {
                    val record = if (source.bundledText != null) candidate(source, source.bundledText, 0) else cache.read(source.id)
                    if (record == null) reports[source.id] = FilterSourceReport(source.id, FilterSourceStatus.UNAVAILABLE, message = "No validated cached rules")
                    else candidates[source.id] = record
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { reports[source.id] = FilterSourceReport(source.id, FilterSourceStatus.REJECTED, message = error.message) }
                finally { readNs += System.nanoTime() - reading }
            }
            var key: String? = null
            if (compiledCache != null) {
                progress(FilterLoadProgress(FilterLoadStage.RESTORING, sources.size, sources.size))
                val restoring = System.nanoTime()
                try {
                    key = compiledCache.key(sources, candidates)
                    val cached = compiledCache.read(key, sources, candidates)
                    if (cached != null) {
                        val reused = if (cached.rules.healthError == null)
                            reuseSnapshot(cached.records, cached.reports) else null
                        snapshot = reused ?: cached
                        if (reused != null && cached.rules !== reused.rules) cached.rules.close()
                        cached.records.forEach { (id, record) -> validated[id] = record to cached.reports.getValue(id) }
                        restored = true
                        return@synchronized
                    }
                } catch (_: Exception) { /* A disposable cache never prevents raw-source validation. */ }
                finally { restoreNs += System.nanoTime() - restoring }
            }
            val records = linkedMapOf<String, CachedFilterSource>()
            for ((index, source) in sources.withIndex()) {
                val record = candidates[source.id] ?: continue
                progress(FilterLoadProgress(FilterLoadStage.VALIDATING, index, sources.size))
                val validating = System.nanoTime()
                try {
                    reports[source.id] = validate(record, records, if (source.bundledText != null) FilterSourceStatus.BUNDLED else FilterSourceStatus.CACHED)
                    records[source.id] = record
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { reports[source.id] = FilterSourceReport(source.id, FilterSourceStatus.REJECTED, message = error.message) }
                finally { validateNs += System.nanoTime() - validating }
            }
            progress(FilterLoadProgress(FilterLoadStage.COMPILING, sources.size, sources.size))
            val compiling = System.nanoTime()
            snapshot = composeOrReuse(records, reports)
            compileNs += System.nanoTime() - compiling
            if (key != null && compiledCache?.writable == true) {
                progress(FilterLoadProgress(FilterLoadStage.SAVING, sources.size, sources.size))
                val saving = System.nanoTime()
                saveCompiled(key, snapshot)
                saveNs += System.nanoTime() - saving
            }
        } catch (error: OutOfMemoryError) { recoverCompilation("Not enough memory to load filter lists") }
        catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { recoverCompilation("Filter lists could not be loaded") }
        finally {
            startupTimings = FilterStartupTimings(readNs / 1_000_000, validateNs / 1_000_000,
                compileNs / 1_000_000, restoreNs / 1_000_000, saveNs / 1_000_000,
                (System.nanoTime() - start) / 1_000_000, restored)
            progress(FilterLoadProgress(FilterLoadStage.READY, sources.size, sources.size))
        }
    }

    /** Fetch outside the publication lock. Clear/reconfiguration invalidates in-flight results. */
    fun refresh(expectedRevision: Long? = null, fetch: (FilterSourceSpec) -> String): ActiveFilterSnapshot {
        var attemptToken: Long? = null
        return try { refreshInternal(expectedRevision, { attemptToken = it }, fetch) }
        catch (error: OutOfMemoryError) {
            synchronized(lock) {
                // Clear or a newer selection must not be undone by a stale failure.
                val token = attemptToken ?: throw error
                checkCurrent(token)
                recoverCompilation("Not enough memory to update filter lists")
                snapshot
            }
        }
    }
    private fun refreshInternal(expectedRevision: Long?, started: (Long) -> Unit, fetch: (FilterSourceSpec) -> String): ActiveFilterSnapshot {
        val (token, selected) = synchronized(lock) {
            if (expectedRevision != null) checkCurrent(expectedRevision)
            generation++
            started(generation)
            cache.writeState(FilterCacheState(false, clock()))
            generation to sources.toList()
        }
        val records = linkedMapOf<String, CachedFilterSource>()
        val reports = linkedMapOf<String, FilterSourceReport>()
        for (source in selected) {
            checkCurrent(token)
            var old: CachedFilterSource? = null
            try {
                old = if (source.bundledText != null) candidate(source, source.bundledText, 0) else snapshot.records[source.id] ?: cache.read(source.id)
                if (old != null) validate(old, records, FilterSourceStatus.CACHED)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { old = null }
            try {
                val downloaded = candidate(source, source.bundledText ?: fetch(source), if (source.bundledText != null) 0 else clock())
                val record = if (old?.text == downloaded.text) downloaded.copy(text = old!!.text) else downloaded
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
            composeOrReuse(records, reports).also {
                snapshot = it
                if (compiledCache != null && it.rules.healthError == null) {
                    val candidates = sources.mapNotNull { source ->
                        val record = records[source.id] ?: try { cache.read(source.id) } catch (_: Exception) { null }
                        record?.let { source.id to it }
                    }.toMap()
                    try { saveCompiled(compiledCache.key(sources, candidates), it) } catch (_: Exception) {}
                }
            }
        }
    }

    fun clear() = synchronized(lock) {
        generation++
        // Persist the tombstone first, so termination during cache cleanup cannot resurrect rules.
        cache.writeState(FilterCacheState(cleared = true))
        validated.clear()
        snapshot = compose(emptyMap(), emptyMap())
        try { compiledCache?.clear() } catch (_: Exception) { /* The raw Clear tombstone is authoritative. */ }
        finally { cache.clear() }
    }

    private fun saveCompiled(key: String, active: ActiveFilterSnapshot) {
        try { compiledCache?.write(key, active) }
        catch (_: Exception) { /* The active rules remain valid when writing an optimization fails. */ }
        catch (_: OutOfMemoryError) { /* Cache serialization must not turn a successful compile into failure. */ }
    }

    fun lastAttemptAt(): Long = cache.state().lastAttemptAt
    fun lastCompleteUpdate(): Long {
        val active = snapshot
        val remote = sources.filter { it.bundledText == null }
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

    private fun selectedRuleCount(selected: Map<String, CachedFilterSource>, except: String): Int =
        selected.filterKeys { it != except }.values.sumOf { record ->
            validated[record.id]?.takeIf { it.first.format == record.format && it.first.text == record.text }
                ?.second?.accepted ?: record.text.lineSequence().count()
        }

    private fun validate(record: CachedFilterSource, selected: Map<String, CachedFilterSource>, status: FilterSourceStatus): FilterSourceReport {
        var count = 0
        record.text.lineSequence().forEach { line ->
            count++
            require(count <= MAX_SOURCE_LINES) { "Source has more than $MAX_SOURCE_LINES lines; maximum is $MAX_SOURCE_LINES" }
            require(line.length <= MAX_LINE_CHARS) { "Source line $count has ${line.length} characters; maximum is $MAX_LINE_CHARS" }
        }
        val bytes = record.byteCount
        require(bytes <= MAX_SOURCE_BYTES) { "Source exceeds download limit" }
        require(bytes + selected.filterKeys { it != record.id }.values.sumOf { it.byteCount } <= MAX_ACTIVE_BYTES) { "Active source budget exceeded" }
        validated[record.id]?.takeIf { it.first.format == record.format && it.first.text == record.text }?.let { (_, report) ->
            require(report.accepted + selectedRuleCount(selected, record.id) <= MAX_ACTIVE_RULES) { "Active rule budget exceeded" }
            return report.copy(status = status, downloadedAt = record.downloadedAt).also { validated[record.id] = record to it }
        }
        val rules = compiler(listOf(FilterRuleInput(record.id, record.format, rawText = record.text)), true)
        return rules.use {
            require(rules.canActivate) {
                val issue = rules.skipped.firstOrNull { it.exceptionRule }
                "Unsupported resource allow exception or list directive" +
                    (issue?.let { " at line ${it.line}: ${it.reason}" } ?: "") + "; candidate cannot safely activate"
            }
            require(rules.acceptedRules > 0) { "Source contains no supported rules" }
            require(rules.acceptedRules + selectedRuleCount(selected, record.id) <= MAX_ACTIVE_RULES) { "Active rule budget exceeded" }
            FilterSourceReport(record.id, status, record.downloadedAt, rules.acceptedRules, rules.skippedRules, rules.compatibilityNotes).also {
                if (!validated.containsKey(record.id) && validated.size >= MAX_SOURCES) validated.keys.firstOrNull()?.let { key -> validated.remove(key) }
                validated[record.id] = record to it
            }
        }
    }

    private fun compose(records: Map<String, CachedFilterSource>, reports: Map<String, FilterSourceReport>) = ActiveFilterSnapshot(
        compiler(records.values.map { FilterRuleInput(it.id, it.format, rawText = it.text) }, false), records, reports)

    private fun composeOrReuse(records: Map<String, CachedFilterSource>, reports: Map<String, FilterSourceReport>) =
        reuseSnapshot(records, reports) ?: compose(records, reports)

    private fun reuseSnapshot(records: Map<String, CachedFilterSource>, reports: Map<String, FilterSourceReport>): ActiveFilterSnapshot? {
        val current = snapshot
        val sameContent = current.rules.healthError == null && current.records.keys.toList() == records.keys.toList() && records.all { (id, value) ->
            current.records[id]?.let { it.format == value.format && it.text == value.text } == true
        }
        return if (sameContent) ActiveFilterSnapshot(current.rules, records, reports) else null
    }
    private fun recoverCompilation(reason: String) {
        validated.clear()
        val current = snapshot
        val retained = current.rules.acceptedRules > 0
        val message = reason + if (retained) "; previous rules remain active. Disable some lists or clear downloaded rules, then retry."
            else "; AdBlock rules are unavailable. Disable some lists or clear downloaded rules, then retry."
        val rules = object : FilterRules by current.rules { override val healthError = message }
        val reports = sources.associate { source ->
            val old = current.reports[source.id]
            source.id to FilterSourceReport(source.id, FilterSourceStatus.FAILED, old?.downloadedAt ?: 0,
                old?.accepted ?: 0, old?.skipped ?: 0, message)
        }
        snapshot = ActiveFilterSnapshot(rules, current.records, reports)
    }

    companion object {
        const val MAX_SOURCES = 40
        const val MAX_SOURCE_BYTES = 12 * 1024 * 1024
        const val MAX_ACTIVE_BYTES = 64 * 1024 * 1024
        const val MAX_SOURCE_LINES = 400_000
        const val MAX_ACTIVE_RULES = 1_000_000
        // Real ABP lists contain long domain scopes/selectors. Never truncate a rule.
        const val MAX_LINE_CHARS = 64 * 1024

        fun detectFormat(text: String): FilterListFormat {
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(200).toList()
            return if (lines.any { it.startsWith("[Adblock") || it.startsWith('!') || it.startsWith("||") || it.startsWith("@@") || "##" in it })
                FilterListFormat.ABP else FilterListFormat.HOSTS
        }

    }
}
