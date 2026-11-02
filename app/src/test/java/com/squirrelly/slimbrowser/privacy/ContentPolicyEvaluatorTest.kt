package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class ContentPolicyEvaluatorTest {
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    private val host = ResourceHost.from("player.example")!!
    private val request = PolicyRequestContext("tab", site, host, ControlledContent.SCRIPT)

    @Test fun allFourEngineCombinationsAreUsable_andDisabledAdBlockNeverInvokesTheFilter() {
        for (ad in listOf(false, true)) for (ns in listOf(false, true)) {
            val state = ContentPolicySnapshot(GlobalContentPolicy(ad, ns))
            var matches = 0
            val result = ContentPolicyEvaluator.evaluate(state, request) {
                matches++
                AdBlockRuleDecision(true, "rule-1", "source-1")
            }
            assertEquals(if (ad) 1 else 0, matches)
            assertEquals(ad || ns, result.blocked)
            assertEquals(ad, BlockingEngine.ADBLOCK in result.blockedBy)
            assertEquals(ns, BlockingEngine.NOSCRIPT in result.blockedBy)
        }
    }

    @Test fun siteAdBlockDisableCoversThirdPartyPlayerRequests_withoutEnablingScripts() {
        val state = ContentPolicySnapshot(GlobalContentPolicy(true, true),
            mapOf(site to SiteContentPolicy(adBlockMode = SiteMode.DISABLE)))
        val result = ContentPolicyEvaluator.evaluate(state, request) { error("Disabled site must skip every AdBlock rule path") }
        assertEquals(setOf(BlockingEngine.NOSCRIPT), result.blockedBy)
    }

    @Test fun temporaryAdBlockDisableDoesNotLeakIntoAnotherTabOrSite() {
        val state = ContentPolicySnapshot(temporary = mapOf(TemporaryPolicyKey("tab", site) to
            SiteContentPolicy(adBlockMode = SiteMode.DISABLE)))
        assertFalse(ContentPolicyEvaluator.evaluate(state, request) { error("Must skip") }.blocked)
        for (other in listOf(request.copy(tabId = "other"), request.copy(site = SiteKey.fromUrl("https://other.example")))) {
            assertTrue(ContentPolicyEvaluator.evaluate(state, other) { AdBlockRuleDecision(true) }.blocked)
        }
    }

    @Test fun allowingScriptDoesNotOverrideAnAdRule_andBothReasonsAreAvailableBeforeAllowing() {
        val base = GlobalContentPolicy(true, true)
        val both = ContentPolicyEvaluator.evaluate(ContentPolicySnapshot(base), request) { AdBlockRuleDecision(true, "rule", "source") }
        assertEquals(setOf(BlockingEngine.ADBLOCK, BlockingEngine.NOSCRIPT), both.blockedBy)
        val state = ContentPolicySnapshot(base, mapOf(site to SiteContentPolicy(
            contentOverrides = mapOf(ControlledContent.SCRIPT to ContentPermission.ALLOW))))
        val result = ContentPolicyEvaluator.evaluate(state, request) { AdBlockRuleDecision(true, "rule", "source") }
        assertEquals(setOf(BlockingEngine.ADBLOCK), result.blockedBy)
        val rule = result.adBlockRule!!
        assertEquals("rule", rule.ruleId)
        assertEquals("source", rule.sourceId)
    }

    @Test fun adBlockExceptionDoesNotGrantScriptTrust() {
        val state = ContentPolicySnapshot(GlobalContentPolicy(true, true),
            mapOf(site to SiteContentPolicy(adBlockExceptions = setOf(host))))
        val result = ContentPolicyEvaluator.evaluate(state, request) { error("User exception must skip filter evaluation") }
        assertEquals(setOf(BlockingEngine.NOSCRIPT), result.blockedBy)
        assertTrue(result.adBlockMode.enabled)
        assertNull(result.adBlockRule)
    }

    @Test fun unmatchedAdRuleDoesNotDisableNoScript() {
        val result = ContentPolicyEvaluator.evaluate(ContentPolicySnapshot(GlobalContentPolicy(true, true)), request) { AdBlockRuleDecision(false) }
        assertEquals(setOf(BlockingEngine.NOSCRIPT), result.blockedBy)
    }
}
