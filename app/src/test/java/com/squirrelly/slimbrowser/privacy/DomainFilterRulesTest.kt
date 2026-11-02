package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class DomainFilterRulesTest {
    private fun abp(vararg lines: String) = DomainFilterRules.compile(listOf(FilterRuleInput("test-list", FilterListFormat.ABP, lines.toList())))
    private fun request(path: String = "/player.js", site: String? = "https://publisher.example/watch",
                        type: FilterResourceType = FilterResourceType.SCRIPT, host: String = "cdn.example.com") =
        FilterRequest("https://$host$path", site, type)

    @Test fun scopedAdScriptDoesNotBlockTheWholePlayerCdnOrOtherSites() {
        val engine = abp("||cdn.example.com/ads.js\$script,domain=publisher.example")
        assertTrue(engine.evaluate(request("/ads.js")).blocked)
        assertFalse(engine.evaluate(request("/player.js")).blocked)
        assertFalse(engine.evaluate(request("/stream.m3u8", type = FilterResourceType.MEDIA)).blocked)
        assertFalse(engine.evaluate(request("/ads.js", site = "https://other.example")).blocked)
        assertFalse(engine.evaluate(request("/ads.js", type = FilterResourceType.IMAGE)).blocked)
        assertFalse(engine.evaluate(request("/ads.js", type = FilterResourceType.UNKNOWN)).blocked)
        assertEquals(1, engine.acceptedRules)
        assertTrue(engine.skipped.isEmpty())
    }

    @Test fun scopedExceptionsOverrideBlocksRegardlessOfOrder_withoutLeaking() {
        val block = "||cdn.example.com^"
        val exception = "@@||cdn.example.com/player.js\$script,domain=publisher.example"
        for (lines in listOf(arrayOf(block, exception), arrayOf(exception, block))) {
            val engine = abp(*lines)
            val allowed = engine.evaluate(request())
            assertFalse(allowed.blocked)
            assertEquals("test-list", allowed.sourceId)
            assertTrue(engine.evaluate(request("/ads.js")).blocked)
            assertTrue(engine.evaluate(request(site = "https://other.example")).blocked)
        }
    }

    @Test fun domainAnchorsRespectHostBoundaries_andAreIndependentOfListSize() {
        for (padding in listOf(0, 110)) {
            val engine = abp(*(listOf("||cdn.example.com^") + (0 until padding).map { "||filler$it.example^" }).toTypedArray())
            assertTrue(engine.evaluate(request(host = "cdn.example.com")).blocked)
            assertTrue(engine.evaluate(request(host = "sub.cdn.example.com")).blocked)
            assertFalse(engine.evaluate(request(host = "notcdn.example.com")).blocked)
            assertFalse(engine.evaluate(request(host = "cdn.example.com.attacker.example")).blocked)
        }
    }

    @Test fun hostsFormatRemainsExact_andSupportsAliasesAndComments() {
        val engine = DomainFilterRules.compile(listOf(FilterRuleInput("hosts", FilterListFormat.HOSTS, listOf(
            "# comment", "0.0.0.0 ads.example alias.example # inline", "127.0.0.1 tracker.example", "raw.example", "127.0.0.1 localhost"
        ))))
        assertEquals(4, engine.acceptedRules)
        for (host in listOf("ads.example", "alias.example", "tracker.example", "raw.example"))
            assertTrue(engine.evaluate(request(host = host)).blocked)
        assertFalse(engine.evaluate(request(host = "sub.ads.example")).blocked)
        assertEquals(1, engine.skipped.size)
    }

    @Test fun thirdPartyOptionsUseRegistrableDomainsNotStringSubstrings() {
        val engine = abp("||cdn.example.com^\$third-party")
        assertFalse(engine.evaluate(request(site = "https://www.example.com")).blocked)
        assertFalse(engine.evaluate(request(site = "https://www.example.com.")).blocked)
        assertTrue(engine.evaluate(request(site = "https://notexample.com")).blocked)
        assertFalse(engine.evaluate(request(site = null)).blocked)
        val firstParty = abp("||cdn.example.com^\$~third-party")
        assertTrue(firstParty.evaluate(request(site = "https://www.example.com")).blocked)
        assertFalse(firstParty.evaluate(request(site = "https://other.example")).blocked)
    }

    @Test fun pageDomainInclusionsExclusionsAndSubdomainsArePreserved() {
        val engine = abp("||cdn.example.com^\$domain=publisher.example|~private.publisher.example")
        assertTrue(engine.evaluate(request(site = "https://news.publisher.example")).blocked)
        assertFalse(engine.evaluate(request(site = "https://private.publisher.example")).blocked)
        assertFalse(engine.evaluate(request(site = "https://notpublisher.example")).blocked)
        assertFalse(engine.evaluate(request(site = null)).blocked)
    }

    @Test fun unsupportedOptionsPatternsAndDocumentExceptionsAreReportedAndNotBroadened() {
        val lines = arrayOf(
            "||cdn.example.com^\$redirect=noopjs", "||cdn.example.com^\$unknown-option",
            "||cdn.example.com/*.js", "||cdn.example.com^\$script,~script",
            "publisher.example##.ad", "##.ad", "#@#.ad", "/ads/", "||cdn.example.com^\$third-party,~third-party"
        )
        val engine = abp(*lines)
        assertEquals(0, engine.acceptedRules)
        assertEquals(lines.size, engine.skipped.size)
        assertFalse(engine.evaluate(request()).blocked)
        assertTrue(engine.skipped.all { it.sourceId == "test-list" && it.line > 0 })
    }

    @Test fun unsupportedExceptionsPreventActivatingTheCandidateRatherThanCausingOverblocking() {
        val candidate = abp("||cdn.example.com^", "@@||cdn.example.com^\$document")
        assertFalse(candidate.canActivate)
        assertTrue(candidate.skipped.single().exceptionRule)
        try { candidate.evaluate(request()); fail("A snapshot missing compatibility exceptions must not activate") }
        catch (_: IllegalStateException) { }
    }

    @Test fun literalPathsPreserveEndAndSeparatorSemantics() {
        val exact = abp("||cdn.example.com/player.js|")
        assertTrue(exact.evaluate(request()).blocked)
        assertFalse(exact.evaluate(request("/player.js?v=1")).blocked)
        val separator = abp("||cdn.example.com/player.js^")
        assertTrue(separator.evaluate(request("/player.js?v=1")).blocked)
        assertFalse(separator.evaluate(request("/player.json")).blocked)
        assertFalse(separator.evaluate(request("/player.js.map")).blocked)
    }

    @Test fun typeExclusionsRequireKnownTypes_andNonHttpUrlsHaveNoMatch() {
        val engine = abp("||cdn.example.com^\$~media")
        assertTrue(engine.evaluate(request()).blocked)
        assertFalse(engine.evaluate(request(type = FilterResourceType.MEDIA)).blocked)
        assertFalse(engine.evaluate(request(type = FilterResourceType.UNKNOWN)).blocked)
        assertFalse(engine.evaluate(FilterRequest("blob:https://cdn.example.com/id", null, FilterResourceType.SCRIPT)).blocked)
    }

    @Test fun crossSourceExceptionAndInputMutationCannotChangeTheCompiledSnapshot() {
        val lines = mutableListOf("||cdn.example.com^")
        val engine = DomainFilterRules.compile(listOf(
            FilterRuleInput("blocks", FilterListFormat.ABP, lines),
            FilterRuleInput("exceptions", FilterListFormat.ABP, listOf("@@||cdn.example.com/player.js|"))
        ))
        lines.clear()
        assertEquals("exceptions", engine.evaluate(request()).sourceId)
        assertTrue(engine.evaluate(request("/ads.js")).blocked)
    }
}
