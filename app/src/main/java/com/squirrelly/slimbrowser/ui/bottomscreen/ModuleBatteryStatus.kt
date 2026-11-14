package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.appcompat.widget.AppCompatTextView
import com.squirrelly.slimbrowser.R
import java.text.NumberFormat
import kotlin.math.roundToLong

internal class ModuleBatteryStatus(context: Context) : AppCompatTextView(context) {
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val estimator = BatteryDischargeEstimate()
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, 60_000)
        }
    }

    fun start() {
        stop()
        refresh.run()
    }

    fun stop() {
        handler.removeCallbacks(refresh)
        estimator.reset()
    }

    private fun updateStatus() {
        val reading = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = reading?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = reading?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (scale <= 0 || level !in 0..scale) {
            visibility = GONE
            estimator.reset()
            return
        }
        visibility = VISIBLE
        val locale = resources.configuration.locales[0]
        val percent = NumberFormat.getPercentInstance(locale).format(level.toDouble() / scale)
        val unplugged = reading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0
        val minutes = if (unplugged) {
            estimator.update(
                level.toDouble() / scale, SystemClock.elapsedRealtime(),
                property(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER),
                property(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE),
                property(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            )
        } else {
            estimator.reset()
            null
        }
        if (minutes == null) {
            text = percent
            contentDescription = context.getString(R.string.bottom_screen_battery_charge, percent)
        } else {
            val formatter = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NARROW)
            val duration = if (minutes >= 60) {
                formatter.formatMeasures(Measure(minutes / 60, MeasureUnit.HOUR), Measure(minutes % 60, MeasureUnit.MINUTE))
            } else formatter.formatMeasures(Measure(minutes, MeasureUnit.MINUTE))
            text = "$percent\n${context.getString(R.string.bottom_screen_battery_estimate, duration)}"
            contentDescription = context.getString(R.string.bottom_screen_battery_remaining, percent, duration)
        }
    }

    private fun property(id: Int): Long =
        battery?.getIntProperty(id)?.takeUnless { it == Int.MIN_VALUE }?.toLong() ?: 0L
}

internal class BatteryDischargeEstimate {
    private data class Sample(val fraction: Double, val timeMs: Long)
    private val samples = ArrayDeque<Sample>()
    private var smoothedDraw: Double? = null

    fun update(fraction: Double, timeMs: Long, charge: Long, averageCurrent: Long, currentNow: Long): Long? {
        if (samples.lastOrNull()?.let { fraction > it.fraction } == true) reset()
        samples.addLast(Sample(fraction, timeMs))
        while (timeMs - samples.first().timeMs > 60 * 60_000L) samples.removeFirst()
        smoothedDraw = if (currentNow < 0 && currentNow != Long.MIN_VALUE) {
            val draw = -currentNow.toDouble()
            smoothedDraw?.let { 0.75 * it + 0.25 * draw } ?: draw
        } else null
        if (charge > 0) {
            if (averageCurrent < 0 && averageCurrent != Long.MIN_VALUE) {
                roundedMinutes(charge * 60.0 / -averageCurrent)?.let { return it }
            }
            smoothedDraw?.let { draw -> roundedMinutes(charge * 60.0 / draw)?.let { return it } }
        }
        val baseline = samples.first()
        val elapsedMinutes = (timeMs - baseline.timeMs) / 60_000.0
        val drop = baseline.fraction - fraction
        // Wait for a useful sample so percentage rounding does not dominate the estimate.
        return if (elapsedMinutes >= 10 && drop >= 0.019999) {
            roundedMinutes(fraction * elapsedMinutes / drop)
        } else null
    }

    fun reset() {
        samples.clear()
        smoothedDraw = null
    }

    private fun roundedMinutes(minutes: Double): Long? =
        minutes.takeIf { it in 0.0..(72 * 60.0) }?.let {
            if (it < 10) it.roundToLong().coerceAtLeast(1) else (it / 5).roundToLong() * 5
        }
}
