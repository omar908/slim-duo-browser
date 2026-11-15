package com.squirrelly.slimbrowser.ui.bottomscreen

/** Compares the same live readings with and without accepting positive discharge current. */
internal class BatteryPlaybackTrial {
    private data class Reading(val timeMs: Long, val fraction: Double, val charge: Long, val predicted: List<BatteryEstimate?>)

    data class Result(
        val coveredMs: Long = 0,
        val predictedPoints: Double = 0.0,
        val measuredPoints: Double = 0.0,
        val predictedChargeDrop: Double = 0.0,
        val measuredChargeDrop: Long? = 0L
    )

    private val estimators = List(2) { BatteryDischargeEstimate() }
    private var first: Reading? = null
    private var previous: Reading? = null
    private val results = MutableList(2) { Result() }
    val strict: Result get() = results[0]
    val positive: Result get() = results[1]
    val elapsedMs: Long get() = (previous?.timeMs ?: 0) - (first?.timeMs ?: 0)
    val measuredPoints: Double get() = ((first?.fraction ?: 0.0) - (previous?.fraction ?: 0.0)) * 100
    val measuredChargeDrop: Long?
        get() = chargeDrop(first?.charge, previous?.charge)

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
                val predictedCharge = draw.toDouble() * intervalMs / 3_600_000.0
                val predictedPoints = last.fraction * 100 * predictedCharge / last.charge
                val measuredCharge = chargeDrop(last.charge, charge)
                results[index] = Result(
                    coveredMs = result.coveredMs + intervalMs,
                    predictedPoints = result.predictedPoints + predictedPoints,
                    measuredPoints = result.measuredPoints + (last.fraction - fraction) * 100,
                    predictedChargeDrop = result.predictedChargeDrop + predictedCharge,
                    measuredChargeDrop = result.measuredChargeDrop?.let { sum -> measuredCharge?.let { sum + it } }
                )
            }
        }
        if (first == null) first = reading
        previous = reading
    }

    private fun chargeDrop(start: Long?, end: Long?): Long? =
        if (start != null && start > 0 && end != null && end > 0) start - end else null
}
