package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class ObservationPage(val tabId: String?, val site: SiteKey?, val navigationId: Long) {
    companion object {
        fun from(page: BrowserPageContext) = ObservationPage(page.tabId, page.url?.let { SiteKey.fromUrl(it) }, page.navigationId)
    }
}
data class ObservedResourceKey(val host: ResourceHost, val type: FilterResourceType,
                               val evidence: FilterRequestClassifier.Evidence)
data class ObservedResource(val key: ObservedResourceKey, val observed: Long = 0,
    val adBlockBlocked: Long = 0, val noScriptBlocked: Long = 0, val bothBlocked: Long = 0,
    val lastAdBlockReason: AdBlockRequestReason, val lastNoScript: ContentPolicyDecision,
    val source: String? = null, val line: Int? = null)
data class ObservedResourceSnapshot(val page: ObservationPage?, val rows: List<ObservedResource>, val omitted: Long)

/** Current navigation only, bounded aggregates. No paths, queries, headers or raw rules retained. */
class ObservedResources(private val limit: Int = 128) {
    private var page: ObservationPage? = null
    private val rows = linkedMapOf<ObservedResourceKey, ObservedResource>()
    private var omitted = 0L
    @Synchronized fun begin(context: BrowserPageContext): Boolean {
        val next = ObservationPage.from(context)
        if (next == page) return false
        page = next; rows.clear(); omitted = 0
        return true
    }
    @Synchronized fun clear() { page = null; rows.clear(); omitted = 0 }
    @Synchronized fun snapshot() = ObservedResourceSnapshot(page, rows.values.toList(), omitted)
    @Synchronized fun record(context: BrowserPageContext, url: String,
        classification: FilterRequestClassifier.Classification, adBlock: BrowserAdBlockDecision,
        noScript: ContentPolicyDecision, rule: AdBlockRuleDecision?): Boolean {
        if (page != ObservationPage.from(context)) return false
        val host = url.toHttpUrlOrNull()?.host?.takeIf { it.length <= 253 }?.let { ResourceHost.from(it) } ?: return false
        val key = ObservedResourceKey(host, classification.type, classification.evidence)
        val previous = rows[key]
        if (previous == null && rows.size >= limit) { omitted = increment(omitted); return true }
        val blocked = noScript.permission == ContentPermission.BLOCK
        rows[key] = ObservedResource(key, increment(previous?.observed ?: 0),
            (previous?.adBlockBlocked ?: 0).let { if (adBlock.blocked) increment(it) else it },
            (previous?.noScriptBlocked ?: 0).let { if (blocked) increment(it) else it },
            (previous?.bothBlocked ?: 0).let { if (blocked && adBlock.blocked) increment(it) else it },
            adBlock.reason, noScript, rule?.sourceId?.let { RequestTrace.sourceLabel(it) },
            rule?.ruleId?.substringAfterLast(':')?.toIntOrNull()?.takeIf { it > 0 })
        return true
    }
    private fun increment(value: Long) = if (value == Long.MAX_VALUE) value else value + 1
}
