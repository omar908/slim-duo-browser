package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.BroadcastReceiver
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
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.core.content.ContextCompat
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.PopupMenu
import com.squirrelly.slimbrowser.R
import java.text.NumberFormat
import kotlin.math.roundToLong

internal class ModuleBatteryStatus(context: Context) : AppCompatTextView(context) {
    private companion object {
        const val START_SAMPLE = 100
        const val SHOW_SAMPLE = 101
        const val SAMPLE_SECONDS = 30
    }

    private data class CurrentSample(val elapsedMs: Long, val now: Long?, val average: Long?)

    private val battery = context.getSystemService(BatteryManager::class.java)
    private val estimator = BatteryDischargeEstimate()
    private val prefs = context.getSharedPreferences("module_battery", Context.MODE_PRIVATE)
    private val refreshOptions = listOf(1, 5, 10, 30, 60)
    private var refreshSeconds = prefs.getInt("refresh_seconds", 5).takeIf { it in refreshOptions } ?: 5
    private var batteryReading: Intent? = null
    private var listening = false
    private var refreshMenu: PopupMenu? = null
    private var sampleDialog: AlertDialog? = null
    private val currentSamples = mutableListOf<CurrentSample>()
    private var samplingSince: Long? = null
    private var percent = ""
    private var estimateLabel: String? = null
    private var showEstimateOnly = false
    private var compact = false
    var widthBudget = Int.MAX_VALUE
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable { refreshStatus() }
    private val sampleTask = Runnable { sampleCurrent() }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!listening) return
            val previousPower = batteryReading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
            val power = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
            batteryReading = intent
            if (power != previousPower || power != 0) refreshStatus()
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
        setOnLongClickListener {
            showRefreshMenu()
            true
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
        isFocusable = true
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
        if (listening) return
        listening = true
        batteryReading = ContextCompat.registerReceiver(context, batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshStatus()
    }

    fun stop() {
        handler.removeCallbacks(refresh)
        if (listening) {
            listening = false
            context.unregisterReceiver(batteryReceiver)
        }
        batteryReading = null
        refreshMenu?.dismiss()
        sampleDialog?.dismiss()
        sampleDialog = null
        handler.removeCallbacks(sampleTask)
        if (samplingSince != null) currentSamples.clear()
        samplingSince = null
        estimator.reset()
    }

    private fun showRefreshMenu() {
        refreshMenu?.dismiss()
        refreshMenu = PopupMenu(context, this).apply {
            refreshOptions.forEach { seconds ->
                val label = if (seconds == 1) context.getString(R.string.bottom_screen_battery_live)
                    else context.getString(R.string.bottom_screen_battery_refresh_interval, seconds)
                menu.add(0, seconds, 0, label)
                    .isCheckable = true
            }
            menu.setGroupCheckable(0, true, true)
            menu.findItem(refreshSeconds).isChecked = true
            menu.add(1, START_SAMPLE, 0, R.string.bottom_screen_battery_sample)
                .isEnabled = samplingSince == null
            if (currentSamples.isNotEmpty() && samplingSince == null) {
                menu.add(1, SHOW_SAMPLE, 0, R.string.bottom_screen_battery_sample_results)
            }
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    START_SAMPLE -> startCurrentSample()
                    SHOW_SAMPLE -> showCurrentSample()
                    else -> {
                        refreshSeconds = item.itemId
                        prefs.edit().putInt("refresh_seconds", refreshSeconds).apply()
                        refreshStatus()
                    }
                }
                true
            }
            setOnDismissListener { refreshMenu = null }
            show()
        }
    }

    private fun startCurrentSample() {
        if (!listening || samplingSince != null) return
        currentSamples.clear()
        samplingSince = SystemClock.elapsedRealtime()
        Toast.makeText(context, R.string.bottom_screen_battery_sampling, Toast.LENGTH_SHORT).show()
        handler.postDelayed(sampleTask, 1_000L)
    }

    private fun sampleCurrent() {
        val started = samplingSince ?: return
        currentSamples.add(CurrentSample(
            SystemClock.elapsedRealtime() - started,
            batteryProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
            batteryProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        ))
        if (currentSamples.size < SAMPLE_SECONDS) {
            handler.postDelayed(sampleTask, 1_000L)
        } else {
            samplingSince = null
            Toast.makeText(context, R.string.bottom_screen_battery_sample_ready, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showCurrentSample() {
        if (!isAttachedToWindow || currentSamples.isEmpty()) return
        val unavailable = context.getString(R.string.bottom_screen_battery_sample_unavailable)
        val report = buildString {
            appendLine(context.getString(R.string.bottom_screen_battery_sample_columns))
            currentSamples.forEach { sample ->
                appendLine(context.getString(R.string.bottom_screen_battery_sample_row,
                    sample.elapsedMs / 1_000.0, sample.now?.toString() ?: unavailable,
                    sample.average?.toString() ?: unavailable))
            }
        }.trimEnd()
        sampleDialog?.dismiss()
        sampleDialog = AlertDialog.Builder(context)
            .setTitle(R.string.bottom_screen_battery_sample_results)
            .setMessage(report)
            .setPositiveButton(android.R.string.ok, null)
            .create().also { dialog ->
                dialog.window?.apply {
                    setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
                    attributes = attributes.apply { token = applicationWindowToken }
                }
                dialog.show()
            }
    }

    private fun refreshStatus() {
        handler.removeCallbacks(refresh)
        updateStatus()
        if (listening && batteryReading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0) {
            handler.postDelayed(refresh, refreshSeconds * 1_000L)
        }
    }

    private fun updateStatus() {
        val previousPercent = percent
        val previousEstimate = estimateLabel
        val reading = batteryReading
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
        if (previousPercent != percent || previousEstimate != estimateLabel) requestLayout()
    }

    private fun property(id: Int): Long = batteryProperty(id) ?: 0L

    private fun batteryProperty(id: Int): Long? =
        battery?.getIntProperty(id)?.takeUnless { it == Int.MIN_VALUE }?.toLong()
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
