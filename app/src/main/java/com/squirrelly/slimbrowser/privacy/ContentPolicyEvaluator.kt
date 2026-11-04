package com.squirrelly.slimbrowser.privacy

/** Capture the page/tab identity before handing work to request threads. */
data class PolicyRequestContext(
    val tabId: String?,
    val site: SiteKey?,
    val resourceHost: ResourceHost?,
    val content: ControlledContent?
)

/** Rule identifiers are diagnostics, not raw signed URLs or request headers. */
data class AdBlockRuleDecision(val blocked: Boolean, val ruleId: String? = null, val sourceId: String? = null)

data class CombinedPolicyDecision(
    val adBlockMode: EnginePolicyDecision,
    val noScriptMode: EnginePolicyDecision,
    val adBlockRule: AdBlockRuleDecision?,
    val content: ContentPolicyDecision
) {
    val blockedBy: Set<BlockingEngine> get() = buildSet {
        if (adBlockRule?.blocked == true) add(BlockingEngine.ADBLOCK)
        if (content.permission == ContentPermission.BLOCK) add(BlockingEngine.NOSCRIPT)
    }
    val blocked: Boolean get() = blockedBy.isNotEmpty()
}

/** One decision contract for future WebView/proxy adapters. No network or WebView side effects. */
object ContentPolicyEvaluator {
    fun evaluate(
        snapshot: ContentPolicySnapshot,
        request: PolicyRequestContext,
        matchAdBlock: () -> AdBlockRuleDecision
    ): CombinedPolicyDecision {
        val adBlockMode = ContentPolicyResolver.mode(snapshot, request.site, request.tabId, BlockingEngine.ADBLOCK)
        val noScriptMode = ContentPolicyResolver.mode(snapshot, request.site, request.tabId, BlockingEngine.NOSCRIPT)
        val rule = if (ContentPolicyResolver.shouldEvaluateAdBlock(snapshot, request.site, request.tabId, request.resourceHost))
            matchAdBlock() else null
        // Resolve both engines so diagnostics can show when an exception in one will not suffice.
        val content = ContentPolicyResolver.content(snapshot, request.site, request.tabId, request.resourceHost, request.content)
        return CombinedPolicyDecision(adBlockMode, noScriptMode, rule, content)
    }
}
