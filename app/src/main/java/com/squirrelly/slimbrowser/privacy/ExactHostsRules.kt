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
    internal fun writeCompiled(output: java.io.DataOutput) {
        check(names.isNotEmpty() || acceptedRules == 0) { "Validation metadata is not a compiled HOSTS index" }
        output.writeUTF("VBHOSTS1")
        output.writeInt(acceptedRules); output.writeInt(skippedRules)
        output.writeInt(sources.size); sources.forEach { output.writeUTF(it) }
        output.writeInt(skipped.size)
        skipped.forEach { output.writeUTF(it.sourceId); output.writeInt(it.line); output.writeUTF(it.reason) }
        output.writeInt(names.size)
        names.indices.forEach { index -> output.writeUTF(names[index]); output.writeInt(sourceIndexes[index]); output.writeInt(lines[index]) }
    }
    companion object {
        internal fun readCompiled(input: java.io.DataInput): ExactHostsRules {
            require(input.readUTF() == "VBHOSTS1")
            val accepted = input.readInt().also { require(it in 0..FilterSourceRepository.MAX_ACTIVE_RULES) }
            val omitted = input.readInt().also { require(it in 0..16_000_000) }
            val sources = List(input.readInt().also { require(it in 0..40) }) { input.readUTF().also { require(it.isNotBlank()) } }
            val skipped = List(input.readInt().also { require(it in 0..20) }) {
                SkippedFilterRule(input.readUTF(), input.readInt(), input.readUTF())
            }
            val count = input.readInt().also { require(it in 0..accepted) }
            val names = Array(count) { "" }
            val indexes = IntArray(count)
            val lines = IntArray(count)
            repeat(count) { index ->
                names[index] = input.readUTF().also { require(it.isNotEmpty() && it.length <= 253) }
                require(index == 0 || names[index - 1] < names[index])
                indexes[index] = input.readInt().also { require(it in sources.indices) }
                lines[index] = input.readInt().also { require(it in 1..FilterSourceRepository.MAX_SOURCE_LINES) }
            }
            return ExactHostsRules(names, indexes, lines, sources, accepted, omitted, skipped)
        }
        private val whitespace = Regex("\\s+")
        private val addresses = setOf("0.0.0.0", "127.0.0.1", "::")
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
                        val tokens = text.substringBefore('#').trim().split(whitespace)
                        val hosts = if (tokens.size == 1) tokens else {
                            require(tokens.first() in addresses) { "Unsupported hosts address" }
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
