package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class CspScriptHostFeedbackTest {
    private val page = BrowserPageContext("tab", "https://page.example/", 3)
    private val host = ResourceHost.from("cdn.example")!!
    private val blocked = BrowserAdBlockDecision(true, AdBlockRequestReason.FILTER_RULE)
    private val denied = ContentPolicyDecision(ContentPermission.BLOCK, PolicySource.SITE, ContentDecisionReason.CONTENT_PERMISSION)
    @Test fun summarizesOnlyRecordedScriptRequestsAndKeepsDenialsSeparate() {
        val observations = ObservedResources()
        observations.begin(page)
        for (url in listOf("https://cdn.example/a.js", "https://cdn.example/a.js", "https://cdn.example/a.png", "https://other.example/a.js"))
            observations.record(page, url, FilterRequestClassifier.describe(url, false, emptyMap()), blocked, denied, null)
        assertEquals(CspScriptHostFeedback(2, 2, 2), CspScriptHostFeedback.from(page, observations.snapshot(), host))
        assertEquals(CspScriptHostFeedback(0, 0, 0), CspScriptHostFeedback.from(page, observations.snapshot(), ResourceHost.from("unseen.example")!!))
    }
    @Test fun staleNavigationTabOriginAndMissingObservationAreUnavailableNotZeroRequests() {
        val observations = ObservedResources()
        observations.begin(page)
        for (other in listOf(page.copy(navigationId = 4), page.copy(tabId = "another"), page.copy(url = "https://other.example")))
            assertNull(CspScriptHostFeedback.from(other, observations.snapshot(), host))
        observations.clear()
        assertNull(CspScriptHostFeedback.from(page, observations.snapshot(), host))
    }
}
