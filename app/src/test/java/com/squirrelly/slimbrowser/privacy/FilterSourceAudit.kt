package com.squirrelly.slimbrowser.privacy

import java.io.File

/** Opt-in offline audit runner; does not download lists or run as a default unit test. */
object FilterSourceAudit {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 1) { "Pass one downloaded source file" }
        val text = File(args[0]).readText(Charsets.UTF_8)
        val records = mutableMapOf<String, CachedFilterSource>()
        var manifest = FilterCacheState()
        val cache = object : FilterSourceCache {
            override fun read(id: String) = records[id]
            override fun write(source: CachedFilterSource) { records[source.id] = source }
            override fun state() = manifest
            override fun writeState(state: FilterCacheState) { manifest = state }
            override fun clear() { records.clear() }
        }
        val spec = FilterSourceSpec("local-audit", FilterListFormat.ABP)
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(spec))
        repo.refresh { text }
        val report = repo.snapshot.reports.getValue(spec.id)
        println("status=${report.status}; supported=${report.accepted}; skipped=${report.skipped}; ${report.message.orEmpty()}")
        if (report.status == FilterSourceStatus.UPDATED) {
            check(records.getValue(spec.id).text == text) { "Source text changed during caching" }
            val restored = FilterSourceRepository(cache)
            restored.configure(listOf(spec))
            check(restored.snapshot.reports.getValue(spec.id).status == FilterSourceStatus.CACHED)
            check(restored.snapshot.rules.acceptedRules == repo.snapshot.rules.acceptedRules)
            println("Cold-cache validation passed; source text preserved exactly.")
        }
    }
}
