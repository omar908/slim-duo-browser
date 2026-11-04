package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest

enum class TraceAction { RESOURCE, NAVIGATION_ALLOWED, NAVIGATION_QUEUED, VIDEO_ACTION }
data class TraceEntry(val sequence: Long, val action: TraceAction, val pageHost: String?,
    val resourceHost: String?, val type: FilterResourceType, val reason: AdBlockRequestReason?,
    val ruleBlocked: Boolean?, val source: String?, val line: Int?, val noScript: ContentPolicyDecision? = null)
data class TraceSnapshot(val recording: Boolean, val entries: List<TraceEntry>, val dropped: Long)

/** Opt-in, process-only ring buffer. No raw URLs or headers are retained. */
class RequestTrace(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val entries = ArrayDeque<TraceEntry>()
    private var deadline = 0L
    private var recording = false
    private var sequence = 0L
    private var dropped = 0L
    @Synchronized fun start() {
        entries.clear(); sequence = 0; dropped = 0
        deadline = clock() + RETENTION_MS; recording = true
    }
    @Synchronized fun stop() { expire(); recording = false }
    @Synchronized fun clear() { entries.clear(); recording = false; deadline = 0; dropped = 0; sequence = 0 }
    @Synchronized fun isRecording(): Boolean { expire(); return recording }
    @Synchronized fun snapshot(): TraceSnapshot {
        expire()
        return TraceSnapshot(recording, entries.toList(), dropped)
    }
    @Synchronized fun record(action: TraceAction, pageUrl: String?, resourceUrl: String,
        type: FilterResourceType, reason: AdBlockRequestReason?, rule: AdBlockRuleDecision?, noScript: ContentPolicyDecision? = null) {
        expire()
        if (!recording) return
        if (entries.size == MAX_ENTRIES) { entries.removeFirst(); dropped++ }
        entries.addLast(TraceEntry(++sequence, action, host(pageUrl), host(resourceUrl), type, reason,
            rule?.blocked, rule?.sourceId?.let { sourceLabel(it) },
            rule?.ruleId?.substringAfterLast(':')?.toIntOrNull()?.takeIf { it > 0 }, noScript))
    }
    private fun expire() { if (deadline != 0L && clock() >= deadline) clear() }
    private fun host(url: String?) = url?.toHttpUrlOrNull()?.host?.takeIf { it.length <= 253 }
    companion object {
        const val MAX_ENTRIES = 200
        const val RETENTION_MS = 10 * 60 * 1000L
        fun sourceLabel(id: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8))
                .take(4).joinToString("") { "%02x".format(it) }
            return "${id.toHttpUrlOrNull()?.host?.takeIf { it.length <= 253 } ?: "bundled"}#$digest"
        }
    }
}
