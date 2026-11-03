package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Compact exact-only HOSTS index; no full ABP Rule object/list/map per hostname. */
class ExactHostsRules private constructor(
    private val names: Array<String>, private val sourceIndexes: IntArray, private val lines: IntArray,
    private val sources: List<String>, override val acceptedRules: Int, override val skippedRules: Int,
    override val skipped: List<SkippedFilterRule>
) : FilterRules {
    override val canActivate = true
    override fun evaluate(request: FilterRequest): AdBlockRuleDecision {
        val host = request.url.toHttpUrlOrNull()?.host?.trimEnd('.') ?: return AdBlockRuleDecision(false)
        val index = names.binarySearch(host)
        if (index < 0) return AdBlockRuleDecision(false)
        val source = sources[sourceIndexes[index]]
        return AdBlockRuleDecision(true, "$source:${lines[index]}", source)
    }
    companion object {
        private data class Entry(val host: String, val source: Int, val line: Int)
        fun compile(inputs: List<FilterRuleInput>, validationOnly: Boolean = false): ExactHostsRules {
            val entries = ArrayList<Entry>()
            val skipped = ArrayList<SkippedFilterRule>()
            var accepted = 0
            var omitted = 0
            inputs.forEachIndexed { source, input ->
                input.lineSequence().forEachIndexed line@ { index, original ->
                    val text = original.trim()
                    if (text.isBlank() || text.startsWith('#') || text.startsWith('!') || text.startsWith('[')) return@line
                    try {
                        val tokens = text.substringBefore('#').trim().split(Regex("\\s+"))
                        val hosts = if (tokens.size == 1) tokens else {
                            require(tokens.first() in setOf("0.0.0.0", "127.0.0.1", "::")) { "Unsupported hosts address" }
                            tokens.drop(1)
                        }
                        val normalized = hosts.map { requireNotNull(ResourceHost.from(it)) { "Invalid hostname" }.value }
                        require(normalized.none { it == "localhost" || '.' !in it && ':' !in it }) { "Local or unqualified hostname" }
                        accepted += normalized.size
                        if (!validationOnly) normalized.forEach { entries.add(Entry(it, source, index + 1)) }
                    } catch (error: IllegalArgumentException) {
                        omitted++
                        if (skipped.size < 20) skipped.add(SkippedFilterRule(input.sourceId, index + 1, error.message ?: "Invalid hosts rule"))
                    }
                }
            }
            // Stable sorting preserves the original source/line when duplicates occur.
            entries.sortBy { it.host }
            var unique = 0
            var previous: String? = null
            entries.forEach { if (it.host != previous) { unique++; previous = it.host } }
            val names = Array(unique) { "" }
            val sourceIndexes = IntArray(unique)
            val lines = IntArray(unique)
            var target = 0
            previous = null
            entries.forEach {
                if (it.host != previous) {
                    names[target] = it.host; sourceIndexes[target] = it.source; lines[target] = it.line
                    target++; previous = it.host
                }
            }
            return ExactHostsRules(names, sourceIndexes, lines, inputs.map { it.sourceId }, accepted, omitted, skipped)
        }
    }
}
