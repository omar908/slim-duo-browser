package com.squirrelly.slimbrowser.ui.bottomscreen

/** Compares the same live readings with and without accepting positive discharge current. */
internal class BatteryPlaybackTrial {
    private data class Reading(val timeMs: Long, val fraction: Double, val charge: Long, val predicted: List<BatteryEstimate?>)

    data class Result(
        val coveredMs: Long = 0,
        val predictedPoints: Double = 0.0,
        val measuredPoints: Double = 0.0
    )

    private val estimators = List(2) { BatteryDischargeEstimate() }
    private var first: Reading? = null
    private var previous: Reading? = null
    private val results = MutableList(2) { Result() }
    val strict: Result get() = results[0]
    val positive: Result get() = results[1]
    val elapsedMs: Long get() = (previous?.timeMs ?: 0) - (first?.timeMs ?: 0)
    val measuredPoints: Double get() = ((first?.fraction ?: 0.0) - (previous?.fraction ?: 0.0)) * 100

    fun record(timeMs: Long, fraction: Double, charge: Long, current: Long, discharging: Boolean) {
        val estimates = estimators.mapIndexed { index, estimator ->
            estimator.update(fraction, timeMs, charge, 0, current,
                BatteryEstimateMethod.LIVE, allowPositive = index == 1 && discharging)
        }
        val reading = Reading(timeMs, fraction, charge, estimates)
        previous?.let { last ->
            val intervalMs = timeMs - last.timeMs
            if (intervalMs in 1..10_000) last.predicted.forEachIndexed { index, estimate ->
                val draw = estimate?.drawMicroamps ?: return@forEachIndexed
                val result = results[index]
                // Convert the previous sample's draw into percentage points over this interval.
                val predicted = last.fraction * 100 * draw * intervalMs / (last.charge * 3_600_000.0)
                results[index] = Result(result.coveredMs + intervalMs, result.predictedPoints + predicted,
                    result.measuredPoints + (last.fraction - fraction) * 100)
            }
        }
        if (first == null) first = reading
        previous = reading
    }

}
