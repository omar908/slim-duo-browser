package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.BatteryDischargeEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryDischargeEstimateTest {
    @Test fun usesInstantaneousDrawWhenAverageIsUnavailableAndSmoothsFollowingReadings() {
        val estimate = BatteryDischargeEstimate()
        assertEquals(120L, estimate.update(0.5, 0, 2_000_000, 0, -1_000_000))
        assertEquals(95L, estimate.update(0.5, 60_000, 2_000_000, 0, -2_000_000))
        assertEquals(60L, estimate.update(0.5, 120_000, 2_000_000, -2_000_000, -1_000_000))
    }

    @Test fun fallsBackToObservedDrainWhenGaugeDataIsUnavailable() {
        val estimate = BatteryDischargeEstimate()
        assertNull(estimate.update(0.80, 0, 0, 0, 0))
        assertNull(estimate.update(0.79, 5 * 60_000L, 0, 0, 0))
        assertEquals(390L, estimate.update(0.78, 10 * 60_000L, 0, 0, 0))
        estimate.reset()
        assertNull(estimate.update(0.77, 15 * 60_000L, 0, 0, 0))
    }
}
