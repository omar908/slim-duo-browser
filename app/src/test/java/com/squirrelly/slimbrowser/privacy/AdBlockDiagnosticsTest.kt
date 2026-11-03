package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class AdBlockDiagnosticsTest {
    @Test fun recordsDistinctReasonsAndKeepsSnapshotsAndProfilesIndependent() {
        val regular = AdBlockDiagnostics()
        val privateSession = AdBlockDiagnostics()
        val before = regular.snapshot()
        regular.record(AdBlockRequestReason.FILTER_RULE)
        regular.record(AdBlockRequestReason.NO_MATCH)
        regular.record(AdBlockRequestReason.DISABLED)
        assertEquals(0L, before.values.sum())
        assertEquals(3L, regular.snapshot().values.sum())
        assertEquals(1L, regular.snapshot().getValue(AdBlockRequestReason.FILTER_RULE))
        assertEquals(0L, privateSession.snapshot().values.sum())
    }

    @Test fun concurrentRequestThreadsDoNotLoseCounts() {
        val diagnostics = AdBlockDiagnostics()
        val workers = List(4) { Thread { repeat(1000) { diagnostics.record(AdBlockRequestReason.NO_MATCH) } } }
        workers.forEach { it.start() }
        workers.forEach { it.join() }
        assertEquals(4000L, diagnostics.snapshot().getValue(AdBlockRequestReason.NO_MATCH))
    }
}
