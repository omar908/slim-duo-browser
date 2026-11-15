package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.BatteryPlaybackTrial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryPlaybackTrialTest {
    @Test fun rejectedPositiveCurrentDoesNotCountAsZeroDrain() {
        val trial = BatteryPlaybackTrial()
        trial.record(0, 0.50, 2_000_000, 1_000_000, true)
        trial.record(5_000, 0.49, 1_960_000, -1_000_000, true)
        trial.record(10_000, 0.48, 1_920_000, -1_000_000, true)
        assertEquals(5_000L, trial.strict.coveredMs)
        assertEquals(10_000L, trial.positive.coveredMs)
        assertEquals(1.0, trial.strict.measuredPoints, 0.001)
        assertEquals(2.0, trial.positive.measuredPoints, 0.001)
        assertEquals(2.0, trial.measuredPoints, 0.001)
        assertEquals(trial.positive.predictedPoints / 2, trial.strict.predictedPoints, 0.001)
        assertEquals(80_000L, trial.measuredChargeDrop)
        assertEquals(40_000L, trial.strict.measuredChargeDrop)
        assertEquals(80_000L, trial.positive.measuredChargeDrop)
        assertEquals(1_388.889, trial.strict.predictedChargeDrop, 0.001)
        assertEquals(2_777.778, trial.positive.predictedChargeDrop, 0.001)
    }

    @Test fun missingChargeDoesNotBecomeAMeasuredDrop() {
        val trial = BatteryPlaybackTrial()
        trial.record(0, 0.50, 2_000_000, -1_000_000, true)
        trial.record(5_000, 0.49, 0, -1_000_000, true)
        assertNull(trial.measuredChargeDrop)
        assertNull(trial.strict.measuredChargeDrop)
        assertEquals(1_388.889, trial.strict.predictedChargeDrop, 0.001)
    }
}
