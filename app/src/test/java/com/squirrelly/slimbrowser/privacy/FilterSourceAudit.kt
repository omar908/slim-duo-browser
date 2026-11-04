package com.squirrelly.slimbrowser.privacy

import java.io.File

/** Opt-in offline audit runner; does not download lists or run as a default unit test. */
object FilterSourceAudit {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 1) { "Pass one downloaded source file" }
        val target = File(args[0])
        val files = if (target.isDirectory) target.listFiles()!!.filter { it.extension == "list" }.sortedBy { it.name } else listOf(target)
        require(files.isNotEmpty()) { "No .list files to audit" }
        check(files.map { audit(it) }.all { it }) { "One or more source audits failed" }
        if (target.isDirectory) auditCombined(files)
    }
    private fun auditCombined(files: List<File>) {
        val records = mutableMapOf<String, CachedFilterSource>()
        val cache = object : FilterSourceCache {
            override fun read(id: String) = records[id]
            override fun write(source: CachedFilterSource) { records[source.id] = source }
            override fun state() = FilterCacheState()
            override fun writeState(state: FilterCacheState) {}
            override fun clear() { records.clear() }
        }
        val specs = files.map { FilterSourceSpec(it.absolutePath) }
        val repo = FilterSourceRepository(cache)
        repo.configure(specs)
        try {
            repo.refresh { File(it.id).readText(Charsets.UTF_8) }
            repo.snapshot.reports.values.forEach { check(it.status == FilterSourceStatus.UPDATED) { "Combined source failed: $it" } }
            println("Combined activation passed: ${files.size} sources; ${repo.snapshot.rules.acceptedRules} supported rules.")
        } finally { repo.snapshot.rules.close() }
    }
    private fun audit(file: File): Boolean {
        println("Source: ${file.name}")
        val text = file.readText(Charsets.UTF_8)
        val records = mutableMapOf<String, CachedFilterSource>()
        var manifest = FilterCacheState()
        val cache = object : FilterSourceCache {
            override fun read(id: String) = records[id]
            override fun write(source: CachedFilterSource) { records[source.id] = source }
            override fun state() = manifest
            override fun writeState(state: FilterCacheState) { manifest = state }
            override fun clear() { records.clear() }
        }
        val spec = FilterSourceSpec("local-audit", FilterSourceRepository.detectFormat(text))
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
            restored.snapshot.rules.close()
        }
        repo.snapshot.rules.close()
        return report.status == FilterSourceStatus.UPDATED
    }
}
