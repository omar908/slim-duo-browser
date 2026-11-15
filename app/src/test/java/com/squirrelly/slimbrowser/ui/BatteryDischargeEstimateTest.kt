package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.BatteryDischargeEstimate
import com.squirrelly.slimbrowser.ui.bottomscreen.BatteryEstimate
import com.squirrelly.slimbrowser.ui.bottomscreen.BatteryEstimateSource
import com.squirrelly.slimbrowser.ui.bottomscreen.BatteryEstimateMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryDischargeEstimateTest {
    @Test fun usesInstantaneousDrawWhenAverageIsUnavailableAndSmoothsFollowingReadings() {
        val estimate = BatteryDischargeEstimate()
        assertEquals(BatteryEstimate(120, BatteryEstimateSource.LIVE, 1_000_000),
            estimate.update(0.5, 0, 2_000_000, 0, -1_000_000))
        assertEquals(BatteryEstimate(95, BatteryEstimateSource.LIVE, 1_250_000),
            estimate.update(0.5, 60_000, 2_000_000, 0, -2_000_000))
        estimate.update(0.5, 120_000, 2_000_000, -2_000_000, -1_000_000)
        assertEquals(BatteryEstimate(60, BatteryEstimateSource.AVERAGE, 2_000_000),
            estimate.estimate(BatteryEstimateMethod.AVERAGE))
    }

    @Test fun autoStartsLiveThenUsesChargeTrendAndFallsBackWhenTrendIsUnavailable() {
        val estimate = BatteryDischargeEstimate()
        val first = estimate.update(0.80, 0, 4_000_000, -300_000, -600_000)
        assertEquals(BatteryEstimateSource.LIVE, first?.source)
        val beforeCalibration = estimate.update(0.79, 9 * 60_000L, 3_955_000, -300_000, -600_000)
        assertEquals(BatteryEstimateSource.LIVE, beforeCalibration?.source)
        val calibrated = estimate.update(0.79, 10 * 60_000L, 3_950_000, -300_000, -600_000)
        assertEquals(BatteryEstimate(790, BatteryEstimateSource.CHARGE, 300_000), calibrated)
        val counterUnavailable = estimate.update(0.79, 11 * 60_000L, 0, -300_000, -600_000)
        assertNull(counterUnavailable) // A current-based estimate also needs remaining charge.
        val counterWithoutTrend = estimate.update(0.79, 12 * 60_000L, 4_000_000, -300_000, -600_000)
        assertEquals(BatteryEstimateSource.LIVE, counterWithoutTrend?.source)
        estimate.reset()
        val reopened = estimate.update(0.78, 13 * 60_000L, 3_900_000, -300_000, -600_000)
        assertEquals(BatteryEstimateSource.LIVE, reopened?.source)
    }

    @Test fun positiveLiveCurrentRequiresOptInAndExplicitMethodDoesNotFallBack() {
        val estimate = BatteryDischargeEstimate()
        assertNull(estimate.update(0.5, 0, 2_000_000, 0, 1_000_000))
        assertEquals(BatteryEstimate(120, BatteryEstimateSource.LIVE, 1_000_000),
            estimate.update(0.5, 1_000, 2_000_000, 0, 1_000_000, allowPositive = true))
        assertNull(estimate.estimate(BatteryEstimateMethod.AVERAGE))
    }

    @Test fun fallsBackToObservedDrainWhenGaugeDataIsUnavailable() {
        val estimate = BatteryDischargeEstimate()
        assertNull(estimate.update(0.80, 0, 0, 0, 0))
        assertNull(estimate.update(0.79, 5 * 60_000L, 0, 0, 0))
        assertEquals(BatteryEstimate(390, BatteryEstimateSource.OBSERVED), estimate.update(0.78, 10 * 60_000L, 0, 0, 0))
        estimate.reset()
        assertNull(estimate.update(0.77, 15 * 60_000L, 0, 0, 0))
    }
}
