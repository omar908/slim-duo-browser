package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DocumentStartCspTest {
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    private val plan = StrictScriptPlan("script-src https://trusted.example; worker-src 'none'", emptySet(), null)

    @Test fun scriptUsesExactOriginsAndSafeDataEncodingWithoutLateObserversOrNativeBridges() {
        val encoded = DocumentStartCsp.script(mapOf(site to plan))
        val policies = org.json.JSONObject(encoded.substringAfter("const policies = ").substringBefore(";\n"))
        assertEquals(plan.csp, policies.getString(site.origin))
        assertTrue(encoded.contains("const owner=location.origin;"))
        assertTrue(encoded.contains("hasOwnProperty.call(policies, owner)"))
        assertTrue(encoded.contains("meta.httpEquiv='Content-Security-Policy'"))
        assertFalse(encoded.contains("MutationObserver"))
        assertFalse(encoded.contains("addJavascriptInterface"))
        assertFalse(encoded.contains("setTimeout"))
        assertFalse(encoded.contains("window.top")) // Every explicitly scoped child document needs its own policy.
    }
    @Test fun unavailableEmptyAndOverBudgetPlansAreRejectedWithoutTruncation() {
        assertThrows(IllegalArgumentException::class.java) { DocumentStartCsp.script(emptyMap()) }
        assertThrows(IllegalArgumentException::class.java) { DocumentStartCsp.script(mapOf(site to plan.copy(unavailable = "not supported"))) }
        assertThrows(IllegalArgumentException::class.java) { DocumentStartCsp.script(mapOf(site to plan.copy(csp = null))) }
        assertThrows(IllegalArgumentException::class.java) { DocumentStartCsp.script(mapOf(site to plan.copy(csp = "x".repeat(32769)))) }
        val tooMany = (1..65).associate { SiteKey.fromUrl("https://host$it.example")!! to plan }
        assertThrows(IllegalArgumentException::class.java) { DocumentStartCsp.script(tooMany) }
    }
    @Test fun quotedPayloadsStayInsideJsonAndTemporaryDomNodesAreRemoved() {
        val payload = "script-src 'none'; report-uri https://example.test/\"\\\n"
        val encoded = DocumentStartCsp.script(mapOf(site to plan.copy(csp = payload)))
        assertFalse(encoded.contains(payload))
        assertTrue(encoded.contains("meta.parentNode.removeChild(meta)"))
        assertTrue(encoded.contains("madeHead"))
        assertTrue(encoded.contains("madeRoot"))
        assertTrue(encoded.contains("result.error=e.name"))
    }
    @Test fun experimentNeverChangesTheLiveDeliveryGateOrPageJavascriptPolicy() {
        assertFalse(CspDelivery.check(CspDeliveryPath.NATIVE_WEBVIEW, "GET", 200,
            site.origin, site.origin, true).available)
        val snapshot = ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true))
        DocumentStartCsp.script(mapOf(site to StrictScriptPolicy.propose(snapshot, BrowserPageContext("probe", site.origin))))
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, BrowserPageContext("probe", site.origin)))
    }
}
