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
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import androidx.core.graphics.ColorUtils
import androidx.appcompat.widget.AppCompatTextView
import com.squirrelly.slimbrowser.R
import java.text.NumberFormat
import kotlin.math.roundToLong

internal class ModuleBatteryStatus(context: Context) : AppCompatTextView(context) {
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val estimator = BatteryDischargeEstimate()
    private var percent = ""
    private var estimateLabel: String? = null
    private var showEstimateOnly = false
    private var compact = false
    var widthBudget = Int.MAX_VALUE
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            updateStatus()
            handler.postDelayed(this, 60_000)
        }
    }

    init {
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
        setOnClickListener {
            if (compact && estimateLabel != null) {
                showEstimateOnly = !showEstimateOnly
                requestLayout()
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) widthBudget
            else minOf(widthBudget, MeasureSpec.getSize(widthMeasureSpec))
        val estimate = estimateLabel
        val combined = estimate?.let { context.getString(R.string.bottom_screen_battery_combined, percent, it) }
        compact = combined != null && paint.measureText(combined) + paddingStart + paddingEnd > available
        if (!compact) showEstimateOnly = false
        isClickable = compact
        isFocusable = compact
        val label = when {
            combined == null -> percent
            !compact -> combined
            showEstimateOnly -> estimate
            else -> percent
        }
        if (!TextUtils.equals(text, label)) {
            text = if (!compact && combined != null && estimate != null) {
                SpannableString(combined).apply {
                    val start = combined.lastIndexOf(estimate)
                    setSpan(ForegroundColorSpan(ColorUtils.setAlphaComponent(currentTextColor, 184)),
                        start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else label
        }
        val batteryWidth = if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY &&
            available != Int.MAX_VALUE) MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST)
            else widthMeasureSpec
        super.onMeasure(batteryWidth, heightMeasureSpec)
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
        percent = NumberFormat.getPercentInstance(locale).format(level.toDouble() / scale)
        val unplugged = reading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0
        val estimate = if (unplugged) {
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
        if (estimate == null) {
            estimateLabel = null
            showEstimateOnly = false
            contentDescription = context.getString(R.string.bottom_screen_battery_charge, percent)
        } else {
            val minutes = estimate.minutes
            val formatter = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NARROW)
            val duration = if (minutes >= 60) {
                formatter.formatMeasures(Measure(minutes / 60, MeasureUnit.HOUR), Measure(minutes % 60, MeasureUnit.MINUTE))
            } else formatter.formatMeasures(Measure(minutes, MeasureUnit.MINUTE))
            val source = context.getString(if (estimate.source == BatteryEstimateSource.DRAW)
                R.string.bottom_screen_battery_source_draw else R.string.bottom_screen_battery_source_observed)
            estimateLabel = context.getString(R.string.bottom_screen_battery_estimate, duration, source)
            contentDescription = context.getString(R.string.bottom_screen_battery_remaining, percent, duration, source)
        }
        requestLayout()
    }

    private fun property(id: Int): Long =
        battery?.getIntProperty(id)?.takeUnless { it == Int.MIN_VALUE }?.toLong() ?: 0L
}

internal enum class BatteryEstimateSource { DRAW, OBSERVED }
internal data class BatteryEstimate(val minutes: Long, val source: BatteryEstimateSource)

internal class BatteryDischargeEstimate {
    private data class Sample(val fraction: Double, val timeMs: Long)
    private val samples = ArrayDeque<Sample>()
    private var smoothedDraw: Double? = null

    fun update(fraction: Double, timeMs: Long, charge: Long, averageCurrent: Long, currentNow: Long): BatteryEstimate? {
        if (samples.lastOrNull()?.let { fraction > it.fraction } == true) reset()
        samples.addLast(Sample(fraction, timeMs))
        while (timeMs - samples.first().timeMs > 60 * 60_000L) samples.removeFirst()
        smoothedDraw = if (currentNow < 0 && currentNow != Long.MIN_VALUE) {
            val draw = -currentNow.toDouble()
            smoothedDraw?.let { 0.75 * it + 0.25 * draw } ?: draw
        } else null
        if (charge > 0) {
            if (averageCurrent < 0 && averageCurrent != Long.MIN_VALUE) {
                roundedMinutes(charge * 60.0 / -averageCurrent)?.let { return BatteryEstimate(it, BatteryEstimateSource.DRAW) }
            }
            smoothedDraw?.let { draw ->
                roundedMinutes(charge * 60.0 / draw)?.let { return BatteryEstimate(it, BatteryEstimateSource.DRAW) }
            }
        }
        val baseline = samples.first()
        val elapsedMinutes = (timeMs - baseline.timeMs) / 60_000.0
        val drop = baseline.fraction - fraction
        // Wait for a useful sample so percentage rounding does not dominate the estimate.
        return if (elapsedMinutes >= 10 && drop >= 0.019999) {
            roundedMinutes(fraction * elapsedMinutes / drop)?.let { BatteryEstimate(it, BatteryEstimateSource.OBSERVED) }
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
