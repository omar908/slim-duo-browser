package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class BrowserPageContext(val tabId: String?, val url: String?, val navigationId: Long = 0)
enum class AdBlockRequestReason { DISABLED, SITE_EXCEPTION, FIRST_PARTY, FILTER_RULE, NO_MATCH, UNSUPPORTED_URL }
data class BrowserAdBlockDecision(val blocked: Boolean, val reason: AdBlockRequestReason)

/** The single application-level AdBlock gate, before native or proxied networking. */
object BrowserAdBlockPolicy {
    fun requiresReload(before: ContentPolicySnapshot, after: ContentPolicySnapshot, page: BrowserPageContext): Boolean {
        val site = page.url?.let { SiteKey.fromUrl(it) } ?: return false
        fun key(snapshot: ContentPolicySnapshot): List<Any?> {
            val temporary = page.tabId?.takeIf { it.isNotBlank() }?.let { snapshot.temporary[TemporaryPolicyKey(it, site)] }
            return listOf(ContentPolicyResolver.mode(snapshot, site, page.tabId, BlockingEngine.ADBLOCK).enabled,
                snapshot.sites[site]?.adBlockExceptions.orEmpty(), temporary?.adBlockExceptions.orEmpty())
        }
        return key(before) != key(after)
    }

    fun evaluate(snapshot: ContentPolicySnapshot, page: BrowserPageContext, resourceUrl: String,
                 isMainFrame: Boolean, matchHost: (String) -> Boolean): BrowserAdBlockDecision =
        evaluateScoped(snapshot, page, resourceUrl, isMainFrame, null, matchHost)

    fun evaluateScoped(snapshot: ContentPolicySnapshot, page: BrowserPageContext, resourceUrl: String,
                 isMainFrame: Boolean, firstPartyMatch: ((String) -> Boolean)?,
                 matchHost: (String) -> Boolean): BrowserAdBlockDecision {
        val resourceSite = SiteKey.fromUrl(resourceUrl)
            ?: return BrowserAdBlockDecision(false, AdBlockRequestReason.UNSUPPORTED_URL)
        val resource = resourceUrl.toHttpUrlOrNull()!!
        val host = ResourceHost.from(resource.host)!!
        val site = if (isMainFrame) resourceSite else page.url?.let { SiteKey.fromUrl(it) }
        val mode = ContentPolicyResolver.mode(snapshot, site, page.tabId, BlockingEngine.ADBLOCK)
        if (!mode.enabled) return BrowserAdBlockDecision(false, AdBlockRequestReason.DISABLED)
        if (!ContentPolicyResolver.shouldEvaluateAdBlock(snapshot, site, page.tabId, host))
            return BrowserAdBlockDecision(false, AdBlockRequestReason.SITE_EXCEPTION)
        // Preserve the existing first-party compatibility exemption for this integration slice.
        val mainHost = site?.origin?.toHttpUrlOrNull()?.host
        if (mainHost != null && (host.value == mainHost || host.value.endsWith(".$mainHost"))) {
            if (!isMainFrame && firstPartyMatch != null) {
                val blocked = firstPartyMatch(host.value)
                return BrowserAdBlockDecision(blocked, if (blocked) AdBlockRequestReason.FILTER_RULE else AdBlockRequestReason.NO_MATCH)
            }
            return BrowserAdBlockDecision(false, AdBlockRequestReason.FIRST_PARTY)
        }
        val blocked = matchHost(host.value)
        return BrowserAdBlockDecision(blocked, if (blocked) AdBlockRequestReason.FILTER_RULE else AdBlockRequestReason.NO_MATCH)
    }
}
