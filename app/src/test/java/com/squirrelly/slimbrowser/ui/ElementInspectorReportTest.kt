package com.squirrelly.slimbrowser.ui

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ElementInspectorReportTest {
    private fun parse(source: JSONObject) = ElementInspectorReport.parse(JSONObject.quote(source.toString()), "https://example.test")
    @Test fun clipboardReportKeepsOnlyBoundedStructureAndNativeOrigin() {
        val element = JSONObject().put("tag", "DIV").put("id", "modal").put("classes", JSONArray(listOf("overlay")))
            .put("textContent", "private text").put("value", "private value").put("outerHTML", "private markup")
            .put("style", JSONObject().put("display", "block").put("backgroundImage", "private URL"))
        val source = JSONObject().put("ok", true).put("selected", element).put("origin", "https://fake.test/private-path")
            .put("roots", JSONArray(listOf(element))).put("ancestors", JSONArray()).put("edits", 999)
        val report = parse(source)!!
        assertEquals(32, report.edits)
        val text = report.copyText()
        assertEquals("<DIV id=\"modal\" class=\"overlay\">", report.selectionSummary())
        assertEquals("https://example.test", report.diagnostic.getString("origin")); assertTrue(text.contains("overlay"))
        for (secret in listOf("private", "textContent", "outerHTML", "backgroundImage", "fake.test")) assertFalse(text, text.contains(secret))
    }
    @Test fun invalidAndOversizeResultsAreRejectedWithoutCrashing() {
        for (value in listOf(null, "null", "bad-json", "x".repeat(32769), JSONObject.quote("{}")))
            assertNull(ElementInspectorReport.parse(value, "https://example.test"))
    }
    @Test fun detachedSelectionAndInvalidBoundsDoNotProduceAHighlight() {
        val value = JSONObject().put("ok", true).put("selected", JSONObject.NULL).put("bounds",
            JSONObject().put("left", 2).put("top", 0).put("right", 1).put("bottom", 1))
        val report = parse(value)!!
        assertFalse(report.hasSelection); assertTrue(report.protected); assertNull(report.bounds)
        assertNull(report.selectionSummary())
    }
    @Test fun classAndAncestorCountsAndIdentifiersAreBounded() {
        val element = JSONObject().put("tag", "div<script>").put("id", "a".repeat(1000))
            .put("classes", JSONArray((1..40).map { "item$it" }))
        val value = JSONObject().put("ok", true).put("selected", element).put("ancestors", JSONArray((1..20).map { element }))
        val report = parse(value)!!
        assertEquals(6, report.diagnostic.getJSONArray("ancestors").length())
        val selected = report.diagnostic.getJSONObject("selected")
        assertEquals(12, selected.getJSONArray("classes").length()); assertEquals(64, selected.getString("id").length)
        assertFalse(selected.getString("tag").contains('<'))
    }
}
