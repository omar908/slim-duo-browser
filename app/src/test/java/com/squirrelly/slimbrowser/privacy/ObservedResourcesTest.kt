package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class ObservedResourcesTest {
    private val page = BrowserPageContext("tab", "https://page.example/path?secret=yes", 1)
    private val classification = FilterRequestClassifier.describe("https://cdn.example/file.js", false, emptyMap())
    private val adBlock = BrowserAdBlockDecision(true, AdBlockRequestReason.FILTER_RULE)
    private val denied = ContentPolicyDecision(ContentPermission.BLOCK, PolicySource.SITE, ContentDecisionReason.CONTENT_PERMISSION)

    @Test fun aggregatesBothEnginesWithoutRetainingSensitiveUrlsOrRules() {
        val observations = ObservedResources()
        observations.begin(page)
        repeat(3) { observations.record(page, "https://user:password@cdn.example/script.js?token=secret#fragment", classification,
            adBlock, denied, AdBlockRuleDecision(true, "private-rule:12", "https://lists.example/private?token=secret")) }
        val snapshot = observations.snapshot()
        val row = snapshot.rows.single()
        assertEquals(3L, row.observed)
        assertEquals(3L, row.adBlockBlocked)
        assertEquals(3L, row.noScriptBlocked)
        assertEquals(3L, row.bothBlocked)
        assertEquals(12, row.line)
        assertEquals("cdn.example", row.key.host.value)
        for (secret in listOf("password", "token", "secret", "fragment", "private-rule", "/path", "script.js"))
            assertFalse(snapshot.toString(), snapshot.toString().contains(secret))
    }

    @Test fun repeatedNavigationTabAndOriginChangesRejectStaleEvents() {
        val observations = ObservedResources()
        observations.begin(page)
        observations.record(page, "https://cdn.example/a.js", classification, adBlock, denied, null)
        val next = page.copy(navigationId = 2)
        assertTrue(observations.begin(next))
        assertFalse(observations.begin(next))
        assertFalse(observations.record(page, "https://cdn.example/a.js", classification, adBlock, denied, null))
        assertTrue(observations.snapshot().rows.isEmpty())
        for (stale in listOf(next.copy(tabId = "other"), next.copy(url = "https://other.example")))
            assertFalse(observations.record(stale, "https://cdn.example/a.js", classification, adBlock, denied, null))
        observations.clear()
        assertNull(observations.snapshot().page)
    }

    @Test fun boundsAggregateRowsAndCountsOmittedObservations() {
        val observations = ObservedResources(2)
        observations.begin(page)
        repeat(10) { observations.record(page, "https://host$it.example/a.js", classification, adBlock, denied, null) }
        assertEquals(2, observations.snapshot().rows.size)
        assertEquals(8L, observations.snapshot().omitted)
        observations.record(page, "https://host0.example/another.js", classification, adBlock, denied, null)
        assertEquals(2L, observations.snapshot().rows.first().observed)
    }

    @Test fun classificationReportsEvidenceAndDoesNotGuessFramesFromHtmlAccept() {
        assertEquals(FilterRequestClassifier.Evidence.URL_EXTENSION, classification.evidence)
        assertEquals(FilterRequestClassifier.Evidence.FETCH_DESTINATION,
            FilterRequestClassifier.describe("https://cdn.example/noextension", false, mapOf("sec-fetch-dest" to "iframe")).evidence)
        val unknown = FilterRequestClassifier.describe("https://cdn.example/content", false, mapOf("Accept" to "text/html"))
        assertEquals(FilterResourceType.UNKNOWN, unknown.type)
        assertEquals(FilterRequestClassifier.Evidence.UNKNOWN, unknown.evidence)
    }

    @Test fun concurrentCallbacksDoNotLoseAggregatedDecisions() {
        val observations = ObservedResources()
        observations.begin(page)
        val workers = (1..4).map { Thread {
            repeat(250) { observations.record(page, "https://cdn.example/a.js", classification, adBlock, denied, null) }
        } }
        workers.forEach { it.start() }; workers.forEach { it.join() }
        assertEquals(1000L, observations.snapshot().rows.single().bothBlocked)
    }
}
