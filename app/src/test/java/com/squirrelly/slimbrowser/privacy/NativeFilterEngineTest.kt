package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class NativeFilterEngineTest {
    private fun input(id: String, vararg lines: String) = FilterRuleInput(id, FilterListFormat.ABP, lines.toList())
    private fun request(path: String = "/ads/banner.js", type: FilterResourceType = FilterResourceType.SCRIPT,
                        page: String = "https://publisher.example/watch", method: String? = "GET") =
        FilterRequest("https://cdn.example$path", page, type, method)

    @Test fun directRawSourceTransferKeepsUnicodeExceptionsAndOriginalLineNumbers() {
        val raw = "! unicode café 😀\r\n||cdn.example/ads/*\$script\r\n@@||cdn.example/ads/player.js\$script\r\n"
        NativeFilterEngine.compile(listOf(FilterRuleInput("raw", FilterListFormat.ABP, rawText = raw))).use {
            assertTrue(it.evaluate(request()).blocked)
            assertEquals("raw:2", it.evaluate(request()).ruleId)
            assertFalse(it.evaluate(request("/ads/player.js")).blocked)
        }
    }
    @Test fun compactHostsIndexPreservesExactMatchingAliasesAndFirstSourceLocation() {
        val hosts = listOf(FilterRuleInput("first", FilterListFormat.HOSTS, rawText = "# comment\n0.0.0.0 CDN.example alias.example\nlocalhost\n"),
            FilterRuleInput("second", FilterListFormat.HOSTS, rawText = "cdn.example\nother.example"))
        ExactHostsRules.compile(hosts).use {
            assertEquals(4, it.acceptedRules)
            assertEquals(1, it.skippedRules)
            assertTrue(it.evaluate(request()).blocked)
            assertEquals("first:2", it.evaluate(request()).ruleId)
            assertTrue(it.evaluate(request().copy(url = "https://cdn.example./a")).blocked)
            assertFalse(it.evaluate(request().copy(url = "https://sub.cdn.example/a")).blocked)
        }
    }

    @Test fun wildcardsUrlAnchorsRegexAndExceptionsPreservePaths() {
        MaintainedFilterRules.compile(listOf(input("list", "||cdn.example/ads/*\$script",
            "@@||cdn.example/ads/player.js\$script"))).use {
            assertTrue(it.canActivate)
            assertTrue(it.evaluate(request()).blocked)
            assertFalse(it.evaluate(request("/player.js")).blocked)
            assertFalse(it.evaluate(request("/ads/player.js")).blocked)
            assertFalse(it.evaluate(request(type = FilterResourceType.MEDIA)).blocked)
        }
        MaintainedFilterRules.compile(listOf(input("regex", "/cdn\\.example\\/sponsor[0-9]+\\.js/\$script"))).use {
            assertTrue(it.evaluate(request("/sponsor123.js")).blocked)
            assertFalse(it.evaluate(request("/player.js")).blocked)
        }
    }
    @Test fun exceptionsCrossSourceBoundariesAndOverrideExactHostsRules() {
        val hosts = FilterRuleInput("hosts", FilterListFormat.HOSTS, listOf("0.0.0.0 cdn.example"))
        MaintainedFilterRules.compile(listOf(hosts, input("allow", "@@||cdn.example/player.js\$script"))).use {
            assertFalse(it.evaluate(request("/player.js")).blocked)
            assertEquals("allow", it.evaluate(request("/player.js")).sourceId)
            assertTrue(it.evaluate(request()).blocked)
        }
        MaintainedFilterRules.compile(listOf(input("block", "||cdn.example^"),
            input("unbreak", "@@||cdn.example/player.js\$script"))).use {
            assertFalse(it.evaluate(request("/player.js")).blocked)
            assertTrue(it.evaluate(request()).blocked)
        }
    }
    @Test fun badfilterDisablesRuleAcrossListsAndImportantBeatsOrdinaryAllow() {
        MaintainedFilterRules.compile(listOf(input("block", "||cdn.example^"),
            input("unbreak", "||cdn.example^\$badfilter"))).use { assertFalse(it.evaluate(request()).blocked) }
        MaintainedFilterRules.compile(listOf(input("list", "||cdn.example^\$important", "@@||cdn.example^"))).use {
            assertTrue(it.evaluate(request()).blocked)
        }
    }
    @Test fun documentAllowancesArePageScopedAndDoNotLeakAcrossSites() {
        MaintainedFilterRules.compile(listOf(input("list", "||cdn.example^", "@@||publisher.example/watch\$document"))).use {
            assertFalse(it.evaluate(request()).blocked)
            assertTrue(it.evaluate(request(page = "https://publisher.example/other")).blocked)
            assertTrue(it.evaluate(request(page = "https://other.example/watch")).blocked)
        }
    }
    @Test fun unknownTypeNeverBroadensTypedBlocksOrDropsPotentialTypedAllows() {
        MaintainedFilterRules.compile(listOf(input("typed", "||cdn.example^\$~image"))).use {
            assertFalse(it.evaluate(request(type = FilterResourceType.UNKNOWN)).blocked)
            assertTrue(it.evaluate(request()).blocked)
        }
        MaintainedFilterRules.compile(listOf(input("list", "||cdn.example^", "@@||cdn.example^\$script"))).use {
            assertFalse(it.evaluate(request(type = FilterResourceType.UNKNOWN)).blocked)
            assertTrue(it.evaluate(request(type = FilterResourceType.IMAGE)).blocked)
        }
    }
    @Test fun sourceScopePartyAndUnknownPageContextStayConservative() {
        MaintainedFilterRules.compile(listOf(input("list", "||cdn.example^\$script,3p,domain=publisher.example"))).use {
            assertTrue(it.evaluate(request()).blocked)
            assertFalse(it.evaluate(request(page = "https://other.example")).blocked)
            assertFalse(it.evaluate(request().copy(topLevelUrl = null)).blocked)
        }
    }
    @Test fun unsupportedResourceExceptionsRejectCandidateButInactiveChannelsAreSkippedTogether() {
        MaintainedFilterRules.compile(listOf(input("bad", "||cdn.example^", "@@||cdn.example^\$vbrowser-unknown"))).use {
            assertFalse(it.canActivate)
        }
        MaintainedFilterRules.compile(listOf(input("list", "||cdn.example/ads/*\$script",
            "||cdn.example^\$popup", "@@||cdn.example^\$popup", "@@||cdn.example^\$csp",
            "||cdn.example^\$redirect=noopjs"))).use {
            assertTrue(it.canActivate)
            assertTrue(it.evaluate(request()).blocked)
            assertFalse(it.evaluate(request("/player.js")).blocked)
            assertEquals(1, it.acceptedRules)
            assertEquals(4, it.skippedRules)
        }
    }
    @Test fun conditionalsDoNotSilentlyActivateInapplicableBranch() {
        MaintainedFilterRules.compile(listOf(input("conditional", "!#if ext_ublock", "||cdn.example^", "!#endif"))).use {
            assertTrue(it.canActivate)
            assertFalse(it.evaluate(request()).blocked)
        }
        MaintainedFilterRules.compile(listOf(input("unknown", "!#if unknown_capability", "||cdn.example^", "!#endif"))).use {
            assertFalse(it.canActivate)
        }
    }
    @Test fun scopedFirstPartyEvaluationNeverUsesBroadHostsRules() {
        val hosts = FilterRuleInput("hosts", FilterListFormat.HOSTS, listOf("cdn.example"))
        MaintainedFilterRules.compile(listOf(hosts, input("list", "||cdn.example/ads/*\$script"))).use {
            assertFalse(it.evaluateFirstParty(request("/player.js")).blocked)
            assertTrue(it.evaluateFirstParty(request()).blocked)
        }
    }
    @Test fun nativeHandleCloseIsIdempotentAndCannotBeUsedAfterRetirement() {
        val engine = NativeFilterEngine.compile(listOf(input("list", "||cdn.example^")))
        engine.close(); engine.close()
        try { engine.evaluate(request()); fail("Closed handle must fail predictably") } catch (_: IllegalStateException) { }
    }
    @Test fun runtimeFailureCannotDropAnAllowExceptionAndReenableHostsBlocking() {
        val hosts = FilterRuleInput("hosts", FilterListFormat.HOSTS, listOf("cdn.example"))
        MaintainedFilterRules.compile(listOf(hosts, input("allow", "@@||cdn.example/player.js\$script"))).use { rules ->
            val native = MaintainedFilterRules::class.java.getDeclaredField("native").apply { isAccessible = true }.get(rules)
            val handle = NativeFilterEngine::class.java.getDeclaredField("handle").apply { isAccessible = true }
            val original = handle.getLong(native)
            try {
                handle.setLong(native, Long.MAX_VALUE) // A missing registry ID is a safe simulated JNI failure.
                assertFalse(rules.evaluate(request("/player.js")).blocked)
                assertNotNull(rules.healthError)
            } finally { handle.setLong(native, original) }
        }
    }
}
