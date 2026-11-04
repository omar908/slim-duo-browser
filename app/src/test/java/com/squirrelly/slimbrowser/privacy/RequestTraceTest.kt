package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class RequestTraceTest {
    private fun record(trace: RequestTrace) = trace.record(TraceAction.RESOURCE,
        "https://user:secret@publisher.example/account?token=private#fragment",
        "https://cdn.example/personal/path?auth=private", FilterResourceType.SCRIPT,
        AdBlockRequestReason.FILTER_RULE,
        AdBlockRuleDecision(true, "https://lists.example/secret?key=private:42", "https://lists.example/secret?key=private"))

    @Test fun disabledByDefaultAndSanitizesBeforeRetainingAnyEntry() {
        val trace = RequestTrace()
        record(trace)
        assertTrue(trace.snapshot().entries.isEmpty())
        trace.start(); record(trace)
        val entry = trace.snapshot().entries.single()
        assertEquals("publisher.example", entry.pageHost)
        assertEquals("cdn.example", entry.resourceHost)
        assertEquals(42, entry.line)
        assertTrue(entry.source!!.startsWith("lists.example#"))
        for (secret in listOf("secret", "private", "personal", "auth=", "https://", "token="))
            assertFalse(entry.toString().contains(secret))
    }
    @Test fun ringBufferDropsOldestAndSnapshotsDoNotChange() {
        val trace = RequestTrace()
        trace.start(); record(trace)
        val before = trace.snapshot()
        repeat(250) { record(trace) }
        val after = trace.snapshot()
        assertEquals(200, after.entries.size)
        assertEquals(51L, after.dropped)
        assertEquals(52L, after.entries.first().sequence)
        assertEquals(1, before.entries.size)
    }
    @Test fun stopRetainsUntilExpiryAndClearAndRestartEraseOldEntries() {
        var now = 100L
        val trace = RequestTrace { now }
        trace.start(); record(trace); trace.stop(); record(trace)
        assertEquals(1, trace.snapshot().entries.size)
        now += RequestTrace.RETENTION_MS
        assertTrue(trace.snapshot().entries.isEmpty())
        assertFalse(trace.isRecording())
        trace.start(); record(trace); trace.start()
        assertTrue(trace.snapshot().entries.isEmpty())
        record(trace); trace.clear()
        assertFalse(trace.isRecording())
        assertTrue(trace.snapshot().entries.isEmpty())
    }
    @Test fun profilesAndConcurrentThreadsRemainBoundedAndIndependent() {
        val trace = RequestTrace()
        val other = RequestTrace()
        trace.start()
        val workers = List(4) { Thread { repeat(100) { record(trace) } } }
        workers.forEach { it.start() }; workers.forEach { it.join() }
        assertEquals(200, trace.snapshot().entries.size)
        assertEquals(200L, trace.snapshot().dropped)
        assertEquals(200, trace.snapshot().entries.map { it.sequence }.distinct().size)
        assertTrue(other.snapshot().entries.isEmpty())
    }
    @Test fun sourceLabelsDistinguishListsWithoutExposingTheirPathsOrTokens() {
        assertNotEquals(RequestTrace.sourceLabel("https://lists.example/a?key=x"),
            RequestTrace.sourceLabel("https://lists.example/b?key=x"))
        assertFalse(RequestTrace.sourceLabel("asset://hosts.txt").contains("hosts.txt"))
    }
}
