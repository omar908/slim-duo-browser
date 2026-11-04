package com.squirrelly.slimbrowser.network

import org.junit.Assert.*
import org.junit.Test

class WebResponseHeadersTest {
    @Test fun separatePublisherCspPoliciesRemainAnIntersectionRegardlessOfHeaderCasing() {
        val result = WebResponseHeaders.combine(listOf("Content-Security-Policy" to "script-src 'none'",
            "content-security-policy" to "script-src https://cdn.example", "Content-Security-Policy-Report-Only" to "img-src 'none'"))
        assertEquals("script-src 'none', script-src https://cdn.example", result["Content-Security-Policy"])
        assertEquals("img-src 'none'", result["Content-Security-Policy-Report-Only"])
        assertEquals(2, result.size)
    }
    @Test fun appPolicyAppendsWithoutReplacingPublisherPolicyOrPromotingReportOnly() {
        val result = WebResponseHeaders.withEnforcedPolicy(listOf("Content-Security-Policy" to "script-src 'none'",
            "Content-Security-Policy-Report-Only" to "default-src 'none'"), "script-src https://trusted.example")
        assertEquals("script-src 'none', script-src https://trusted.example", result["Content-Security-Policy"])
        assertEquals("default-src 'none'", result["Content-Security-Policy-Report-Only"])
    }
    @Test fun otherHeaderBehaviorIsPreservedAndAppHeaderInjectionIsRejected() {
        val result = WebResponseHeaders.combine(listOf("Set-Cookie" to "a=1", "Set-Cookie" to "b=2", "X-Test" to "value"))
        assertEquals("a=1; b=2", result["Set-Cookie"])
        assertEquals("value", result["X-Test"])
        try { WebResponseHeaders.withEnforcedPolicy(emptyList(), "script-src 'none'\r\nX-Injected: yes"); fail("Header injection") }
        catch (_: IllegalArgumentException) { }
    }
}
