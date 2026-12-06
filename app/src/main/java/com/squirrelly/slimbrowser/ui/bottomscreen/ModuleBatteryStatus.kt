package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.WindowManager
import android.view.View
import android.widget.PopupWindow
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
        const val COMPARE = 102
        const val POSITIVE_CURRENT = 103
        const val METHOD_MENU = 104
        const val START_TRIAL = 105
        const val FINISH_TRIAL = 106
        const val SHOW_TRIAL = 107
        const val TRIAL_LIMIT_MS = 20 * 60_000L
        const val METHOD_BASE = 200
        const val ESTIMATE_POPUP_MS = 2_000
    }

    private data class CurrentSample(val elapsedMs: Long, val now: Long?, val average: Long?)

    private val battery = context.getSystemService(BatteryManager::class.java)
    private val estimator = BatteryDischargeEstimate()
    private val preferences = ModuleDisplayPreferences(context)
    private val refreshOptions = ModuleDisplayPreferences.refreshOptions
    private val refreshSeconds get() = preferences.refreshSeconds
    private val method get() = preferences.method
    private val acceptPositive get() = preferences.positiveCurrent
    private val preferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "positive_current") estimator.reset()
        refreshStatus()
    }
    private var selectedEstimate: BatteryEstimate? = null
    private var currentNow: Long? = null
    private var averageCurrent: Long? = null
    private var remainingCharge: Long? = null
    private var batteryReading: Intent? = null
    private var listening = false
    private var refreshMenu: PopupMenu? = null
    private var sampleDialog: AlertDialog? = null
    private val currentSamples = mutableListOf<CurrentSample>()
    private var samplingSince: Long? = null
    private var trial: BatteryPlaybackTrial? = null
    private var trialRunning = false
    private var trialStartedMs = 0L
    private var percent = ""
    private var estimateLabel: String? = null
    private var pluggedIn = false
    private var estimatePopup: PopupWindow? = null
    private var compact = false
    var widthBudget = Int.MAX_VALUE
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable { refreshStatus() }
    private val sampleTask = Runnable { sampleCurrent() }
    private val trialTask = Runnable { recordTrial() }
    private val hideEstimate = Runnable { dismissEstimate() }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!listening) return
            val previousPower = batteryReading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
            val power = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)
            batteryReading = intent
            if (power != 0) finishTrial()
            if (power != previousPower || power != 0) refreshStatus()
        }
    }

    init {
        setSingleLine()
        fontFeatureSettings = "'tnum'"
        ellipsize = TextUtils.TruncateAt.END
        setOnClickListener {
            if (compact) estimateLabel?.let(::showEstimate)
        }
        setOnLongClickListener {
            showRefreshMenu()
            true
        }
    }

    fun percentageWidth(): Int = kotlin.math.ceil(paint.measureText("100%")).toInt() +
        compoundPaddingStart + compoundPaddingEnd

    private fun combinedLabel(): String? = estimateLabel?.let {
        context.getString(R.string.bottom_screen_battery_combined, percent, it)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) widthBudget
            else minOf(widthBudget, MeasureSpec.getSize(widthMeasureSpec))
        val estimate = estimateLabel
        val combined = combinedLabel()
        compact = combined != null && paint.measureText(combined) + compoundPaddingStart + compoundPaddingEnd > available
        if (!compact) dismissEstimate()
        isClickable = compact
        isFocusable = true
        val label = if (compact) percent else combined ?: percent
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

    private fun showEstimate(estimate: String) {
        if (!isAttachedToWindow) return
        dismissEstimate()
        val density = resources.displayMetrics.density
        val padding = (10 * density).toInt()
        val visible = android.graphics.Rect()
        getWindowVisibleDisplayFrame(visible)
        if (visible.width() <= 0) visible.right = visible.left + resources.displayMetrics.widthPixels
        val bubble = AppCompatTextView(context).apply {
            text = estimate
            setTextColor(android.graphics.Color.WHITE)
            setPadding(padding, padding, padding, padding)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.BLACK)
                setStroke(density.toInt().coerceAtLeast(1), android.graphics.Color.GRAY)
                cornerRadius = padding.toFloat()
            }
        }
        bubble.measure(MeasureSpec.makeMeasureSpec(visible.width(), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val popupWidth = bubble.measuredWidth
        val anchor = IntArray(2).also(::getLocationOnScreen)
        val popupLeft = centeredBatteryPopupLeft(anchor[0], width, popupWidth, visible.left, visible.right)
        estimatePopup = PopupWindow(bubble, popupWidth,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
            isTouchable = false
            elevation = 4 * density
            showAsDropDown(this@ModuleBatteryStatus, popupLeft - anchor[0], (4 * density).toInt(),
                android.view.Gravity.LEFT)
        }
        announceForAccessibility(estimate)
        val accessibility = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        val timeout = if (android.os.Build.VERSION.SDK_INT >= 29) {
            accessibility?.getRecommendedTimeoutMillis(ESTIMATE_POPUP_MS,
                android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT) ?: ESTIMATE_POPUP_MS
        } else ESTIMATE_POPUP_MS
        handler.postDelayed(hideEstimate, timeout.toLong())
    }

    private fun dismissEstimate() {
        handler.removeCallbacks(hideEstimate)
        estimatePopup?.dismiss()
        estimatePopup = null
    }

    fun start() {
        if (listening) return
        listening = true
        preferences.battery.registerOnSharedPreferenceChangeListener(preferenceListener)
        // A Presentation can outlive its Activity's receiver cleanup during display removal.
        // Keep registration and explicit host teardown on the same application owner.
        batteryReading = ContextCompat.registerReceiver(context.applicationContext, batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshStatus()
    }

    fun stop() {
        dismissEstimate()
        handler.removeCallbacks(refresh)
        if (listening) {
            listening = false
            preferences.battery.unregisterOnSharedPreferenceChangeListener(preferenceListener)
            context.applicationContext.unregisterReceiver(batteryReceiver)
        }
        batteryReading = null
        refreshMenu?.dismiss()
        sampleDialog?.dismiss()
        sampleDialog = null
        handler.removeCallbacks(sampleTask)
        if (samplingSince != null) currentSamples.clear()
        samplingSince = null
        finishTrial(notify = false)
        estimator.reset()
    }

    internal fun showDiagnostics(anchor: View) = showRefreshMenu(anchor)

    private fun showRefreshMenu(anchor: View = this) {
        refreshMenu?.dismiss()
        refreshMenu = PopupMenu(context, anchor).apply {
            refreshOptions.forEach { seconds ->
                menu.add(0, seconds, 0, context.batteryRefreshLabel(seconds)).isCheckable = true
            }
            menu.setGroupCheckable(0, true, true)
            menu.findItem(refreshSeconds).isChecked = true
            val methods = menu.addSubMenu(1, METHOD_MENU, 0, R.string.bottom_screen_battery_method)
            BatteryEstimateMethod.entries.forEach {
                methods.add(2, METHOD_BASE + it.ordinal, 0, it.labelRes()).isChecked = it == method
            }
            methods.setGroupCheckable(2, true, true)
            menu.add(1, POSITIVE_CURRENT, 0, R.string.bottom_screen_battery_accept_positive).apply {
                isCheckable = true
                isChecked = acceptPositive
            }
            menu.add(1, COMPARE, 0, R.string.bottom_screen_battery_compare)
            if (trialRunning) {
                menu.add(1, FINISH_TRIAL, 0, R.string.bottom_screen_battery_trial_finish)
            } else {
                menu.add(1, START_TRIAL, 0, R.string.bottom_screen_battery_trial_start)
                    .isEnabled = isUnplugged()
                if (trial != null) menu.add(1, SHOW_TRIAL, 0, R.string.bottom_screen_battery_trial_results)
            }
            menu.add(1, START_SAMPLE, 0, R.string.bottom_screen_battery_sample)
                .isEnabled = samplingSince == null
            if (currentSamples.isNotEmpty() && samplingSince == null) {
                menu.add(1, SHOW_SAMPLE, 0, R.string.bottom_screen_battery_sample_results)
            }
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    METHOD_MENU -> return@setOnMenuItemClickListener false
                    START_SAMPLE -> startCurrentSample()
                    SHOW_SAMPLE -> showCurrentSample()
                    COMPARE -> showEstimateComparison()
                    START_TRIAL -> startTrial()
                    FINISH_TRIAL -> {
                        recordTrial()
                        finishTrial(notify = false)
                        showTrial()
                    }
                    SHOW_TRIAL -> showTrial()
                    POSITIVE_CURRENT -> {
                        preferences.positiveCurrent = !acceptPositive
                    }
                    else -> {
                        val selectedMethod = BatteryEstimateMethod.entries.getOrNull(item.itemId - METHOD_BASE)
                        if (selectedMethod != null) {
                            preferences.method = selectedMethod
                        } else if (item.itemId in refreshOptions) {
                            preferences.refreshSeconds = item.itemId
                        } else return@setOnMenuItemClickListener false
                    }
                }
                true
            }
            setOnDismissListener { refreshMenu = null }
            show()
        }
    }

    private fun isUnplugged() = batteryReading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0

    private fun startTrial() {
        if (!listening || !isUnplugged() || trialRunning) return
        trial = BatteryPlaybackTrial()
        trialRunning = true
        trialStartedMs = SystemClock.elapsedRealtime()
        recordTrial()
        Toast.makeText(context, R.string.bottom_screen_battery_trial_started, Toast.LENGTH_LONG).show()
    }

    private fun recordTrial() {
        handler.removeCallbacks(trialTask)
        val activeTrial = trial ?: return
        if (!trialRunning || !isUnplugged()) return
        val reading = batteryReading ?: return
        val level = reading.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = reading.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
        if (scale > 0 && level in 0..scale) {
            activeTrial.record(SystemClock.elapsedRealtime(), level.toDouble() / scale,
                batteryProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0,
                batteryProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0,
                reading.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN) ==
                    BatteryManager.BATTERY_STATUS_DISCHARGING)
        }
        if (SystemClock.elapsedRealtime() - trialStartedMs >= TRIAL_LIMIT_MS) finishTrial()
        else handler.postDelayed(trialTask, 5_000L)
    }

    private fun finishTrial(notify: Boolean = true) {
        if (!trialRunning) return
        trialRunning = false
        handler.removeCallbacks(trialTask)
        if (notify) Toast.makeText(context, R.string.bottom_screen_battery_trial_ready, Toast.LENGTH_SHORT).show()
    }

    private fun showTrial() {
        val result = trial ?: return
        fun formatCharge(charge: Long?): String = if (charge == null) {
            context.getString(R.string.bottom_screen_battery_sample_unavailable)
        } else context.getString(R.string.bottom_screen_battery_trial_charge_value, charge)
        val report = buildString {
            appendLine(context.getString(R.string.bottom_screen_battery_trial_summary,
                result.elapsedMs / 60_000.0, result.measuredPoints))
            appendLine(context.getString(R.string.bottom_screen_battery_trial_measured_charge,
                formatCharge(result.measuredChargeDrop)))
            for ((label, estimate) in listOf(R.string.bottom_screen_battery_trial_off to result.strict,
                R.string.bottom_screen_battery_trial_on to result.positive)) {
                appendLine()
                appendLine(context.getString(label))
                if (estimate.coveredMs == 0L) appendLine(context.getString(R.string.bottom_screen_battery_sample_unavailable))
                else {
                    appendLine(context.getString(R.string.bottom_screen_battery_trial_comparison,
                        estimate.predictedPoints, estimate.measuredPoints,
                        (100.0 * estimate.coveredMs / result.elapsedMs).roundToLong()))
                    appendLine(context.getString(R.string.bottom_screen_battery_trial_charge_comparison,
                        formatCharge(estimate.predictedChargeDrop.roundToLong()), formatCharge(estimate.measuredChargeDrop)))
                }
            }
            appendLine()
            val forecast = result.forecast
            if (forecast == null) appendLine(context.getString(R.string.bottom_screen_battery_trial_forecast_unavailable))
            else appendLine(context.getString(R.string.bottom_screen_battery_trial_forecast,
                forecast.elapsedMs / 60_000.0, formatCharge(forecast.measuredCharge),
                formatCharge(forecast.chargeTrendPrediction), formatCharge(forecast.strictLivePrediction),
                formatCharge(forecast.positiveLivePrediction)))
        }.trimEnd()
        showBatteryDialog(R.string.bottom_screen_battery_trial_results, report)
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
        showBatteryDialog(R.string.bottom_screen_battery_sample_results, report)
    }

    private fun showEstimateComparison() {
        val unavailable = context.getString(R.string.bottom_screen_battery_sample_unavailable)
        val report = buildString {
            appendLine(context.getString(R.string.bottom_screen_battery_compare_settings,
                context.getString(method.labelRes()), refreshSeconds))
            appendLine(context.getString(R.string.bottom_screen_battery_compare_inputs,
                remainingCharge?.toString() ?: unavailable, currentNow?.toString() ?: unavailable,
                averageCurrent?.toString() ?: unavailable))
            appendLine()
            for (candidate in BatteryEstimateMethod.entries.filter { it != BatteryEstimateMethod.AUTO }) {
                val estimate = estimator.estimate(candidate)
                val value = estimate?.let {
                    val time = context.getString(R.string.bottom_screen_battery_compare_minutes, it.minutes)
                    it.drawMicroamps?.let { draw ->
                        context.getString(R.string.bottom_screen_battery_compare_effective, time, draw)
                    } ?: time
                } ?: unavailable
                appendLine(context.getString(R.string.bottom_screen_battery_compare_row,
                    context.getString(candidate.labelRes()), value,
                    if (estimate != null && estimate == selectedEstimate) " ✓" else ""))
            }
        }.trimEnd()
        showBatteryDialog(R.string.bottom_screen_battery_compare, report)
    }

    private fun showBatteryDialog(title: Int, report: String) {
        if (!isAttachedToWindow) return
        sampleDialog?.dismiss()
        sampleDialog = moduleAlertBuilder(context)
            .setTitle(title)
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
            dismissEstimate()
            return
        }
        visibility = VISIBLE
        val locale = resources.configuration.locales[0]
        percent = NumberFormat.getPercentInstance(locale).format(level.toDouble() / scale)
        val unplugged = reading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0
        val powered = (reading?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1) > 0
        if (pluggedIn != powered) {
            pluggedIn = powered
            compoundDrawablePadding = (4 * resources.displayMetrics.density).toInt()
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (powered) R.drawable.ic_battery_charging else 0, 0)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this,
                android.content.res.ColorStateList.valueOf(currentTextColor))
        }
        remainingCharge = batteryProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        averageCurrent = batteryProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        currentNow = batteryProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val estimate = if (unplugged) {
            val allowPositive = acceptPositive &&
                reading?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN) ==
                BatteryManager.BATTERY_STATUS_DISCHARGING
            estimator.update(
                level.toDouble() / scale, SystemClock.elapsedRealtime(),
                remainingCharge ?: 0, averageCurrent ?: 0, currentNow ?: 0, method, allowPositive
            )
        } else {
            estimator.reset()
            null
        }
        selectedEstimate = estimate
        if (estimate == null) {
            estimateLabel = null
            dismissEstimate()
            contentDescription = context.getString(if (powered) R.string.bottom_screen_battery_plugged
                else R.string.bottom_screen_battery_charge, percent)
        } else {
            val minutes = estimate.minutes
            val duration = context.getString(R.string.bottom_screen_battery_duration, minutes / 60, minutes % 60)
            val source = context.getString(when (estimate.source) {
                BatteryEstimateSource.AVERAGE -> R.string.bottom_screen_battery_source_average
                BatteryEstimateSource.LIVE -> R.string.bottom_screen_battery_source_live
                BatteryEstimateSource.CHARGE -> R.string.bottom_screen_battery_source_charge
                BatteryEstimateSource.OBSERVED -> R.string.bottom_screen_battery_source_observed
            })
            estimateLabel = context.getString(R.string.bottom_screen_battery_estimate, duration, source)
            contentDescription = context.getString(R.string.bottom_screen_battery_remaining, percent, duration, source)
        }
        if (previousPercent != percent || previousEstimate != estimateLabel) requestLayout()
    }

    private fun batteryProperty(id: Int): Long? =
        battery?.getIntProperty(id)?.takeUnless { it == Int.MIN_VALUE }?.toLong()
}

internal fun centeredBatteryPopupLeft(anchorLeft: Int, anchorWidth: Int, popupWidth: Int,
                                      visibleLeft: Int, visibleRight: Int): Int =
    (anchorLeft + (anchorWidth - popupWidth) / 2)
        .coerceIn(visibleLeft, (visibleRight - popupWidth).coerceAtLeast(visibleLeft))

internal enum class BatteryEstimateMethod { AUTO, AVERAGE, LIVE, OBSERVED, CHARGE }
internal enum class BatteryEstimateSource { AVERAGE, LIVE, OBSERVED, CHARGE }
internal data class BatteryEstimate(val minutes: Long, val source: BatteryEstimateSource, val drawMicroamps: Long? = null)

internal class BatteryDischargeEstimate {
    private data class Sample(val fraction: Double, val timeMs: Long, val charge: Long)
    private val samples = ArrayDeque<Sample>()
    private var smoothedDraw: Double? = null
    private var average: BatteryEstimate? = null
    private var live: BatteryEstimate? = null
    private var observed: BatteryEstimate? = null
    private var chargeTrend: BatteryEstimate? = null

    fun estimate(method: BatteryEstimateMethod): BatteryEstimate? = when (method) {
        BatteryEstimateMethod.AUTO -> chargeTrend ?: live ?: average ?: observed
        BatteryEstimateMethod.AVERAGE -> average
        BatteryEstimateMethod.LIVE -> live
        BatteryEstimateMethod.OBSERVED -> observed
        BatteryEstimateMethod.CHARGE -> chargeTrend
    }

    fun update(fraction: Double, timeMs: Long, charge: Long, averageCurrent: Long, currentNow: Long,
               method: BatteryEstimateMethod = BatteryEstimateMethod.AUTO, allowPositive: Boolean = false): BatteryEstimate? {
        if (samples.lastOrNull()?.let { fraction > it.fraction } == true) reset()
        samples.addLast(Sample(fraction, timeMs, charge))
        while (timeMs - samples.first().timeMs > 60 * 60_000L) samples.removeFirst()
        smoothedDraw = dischargeMagnitude(currentNow, allowPositive)?.let { draw ->
            smoothedDraw?.let { 0.75 * it + 0.25 * draw } ?: draw
        }
        fun fromDraw(draw: Double?, source: BatteryEstimateSource): BatteryEstimate? {
            if (charge <= 0 || draw == null) return null
            return roundedMinutes(charge * 60.0 / draw)?.let {
                BatteryEstimate(it, source, draw.roundToLong())
            }
        }
        average = fromDraw(dischargeMagnitude(averageCurrent, allowPositive), BatteryEstimateSource.AVERAGE)
        live = fromDraw(smoothedDraw, BatteryEstimateSource.LIVE)
        val baseline = samples.first()
        val elapsedMinutes = (timeMs - baseline.timeMs) / 60_000.0
        chargeTrend = if (charge > 0) {
            // The sampling interval need not land exactly on the five-minute boundary.
            val drop = chargeAt(timeMs - CHARGE_WINDOW_MS)?.minus(charge)?.takeIf { it > 0 }
            fromDraw(drop?.let { it * 3_600_000.0 / CHARGE_WINDOW_MS }, BatteryEstimateSource.CHARGE)
        } else null
        val drop = baseline.fraction - fraction
        // Wait for a useful sample so percentage rounding does not dominate the estimate.
        observed = if (elapsedMinutes >= 10 && drop >= 0.019999) {
            roundedMinutes(fraction * elapsedMinutes / drop)?.let { BatteryEstimate(it, BatteryEstimateSource.OBSERVED) }
        } else null
        return estimate(method)
    }

    fun reset() {
        samples.clear()
        smoothedDraw = null
        average = null
        live = null
        observed = null
        chargeTrend = null
    }

    private fun chargeAt(timeMs: Long): Double? {
        var newer: Sample? = null
        for (index in samples.lastIndex downTo 0) {
            val sample = samples[index]
            if (sample.charge <= 0) continue
            if (sample.timeMs == timeMs) return sample.charge.toDouble()
            if (sample.timeMs < timeMs) {
                val next = newer ?: return null
                val span = next.timeMs - sample.timeMs
                if (span > CHARGE_WINDOW_MS) return null
                val part = (timeMs - sample.timeMs).toDouble() / span
                return sample.charge + (next.charge - sample.charge) * part
            }
            newer = sample
        }
        return null
    }

    private companion object {
        const val CHARGE_WINDOW_MS = 5 * 60_000L
    }

    private fun dischargeMagnitude(current: Long, allowPositive: Boolean): Double? = when {
        current < 0 && current != Long.MIN_VALUE -> -current.toDouble()
        current > 0 && allowPositive -> current.toDouble()
        else -> null
    }

    private fun roundedMinutes(minutes: Double): Long? =
        minutes.takeIf { it in 0.0..(72 * 60.0) }?.let {
            if (it < 10) it.roundToLong().coerceAtLeast(1) else (it / 5).roundToLong() * 5
        }
}
