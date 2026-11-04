package com.squirrelly.slimbrowser.privacy

import java.util.concurrent.atomic.AtomicLongArray

/** Passive counters for this profile's process session. No URLs, headers or disk storage. */
class AdBlockDiagnostics {
    private val counts = AtomicLongArray(AdBlockRequestReason.values().size)

    fun record(reason: AdBlockRequestReason) { counts.incrementAndGet(reason.ordinal) }

    fun snapshot(): Map<AdBlockRequestReason, Long> = AdBlockRequestReason.values().associateWith {
        counts.get(it.ordinal)
    }
}
