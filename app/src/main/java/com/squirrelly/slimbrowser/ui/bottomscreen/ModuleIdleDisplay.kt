package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.os.BatteryManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import java.text.NumberFormat

/** Dedicated display only. Keep the host attached so playback and battery trials continue. */
internal class ModuleIdleDisplay(
    context: Context,
    private val host: View
) : FrameLayout(context) {
    private val preferences = ModuleDisplayPreferences(context)
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> wake() }
    private val clock = TextClock(context).apply {
        textSize = 26f
        setTextColor(Color.LTGRAY)
    }
    private val battery = TextView(context).apply {
        textSize = 18f
        setTextColor(Color.LTGRAY)
    }
    private val readouts = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(clock)
        addView(battery)
    }
    private val overlay = FrameLayout(context).apply {
        setBackgroundColor(Color.BLACK)
        visibility = GONE
        addView(readouts, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }
    private var touchInProgress = false
    private var wakeGesture = false
    private var wakeKey: Int? = null
    private var windowFocused = false
    private var position = 0
    private val idle = Runnable { showIdle() }
    private val move = Runnable { moveReadouts() }

    init {
        addView(host, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        windowFocused = hasWindowFocus()
        preferences.idle.registerOnSharedPreferenceChangeListener(preferenceListener)
        scheduleIdle()
    }

    override fun onDetachedFromWindow() {
        preferences.idle.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        removeCallbacks(idle)
        removeCallbacks(move)
        overlay.animate().cancel()
        readouts.animate().cancel()
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        windowFocused = hasWindowFocus
        if (hasWindowFocus) scheduleIdle() else removeCallbacks(idle)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchInProgress = true
            removeCallbacks(idle)
            wakeGesture = overlay.visibility == VISIBLE
            if (wakeGesture) wake()
        }
        val handled = wakeGesture || super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL ||
            (event.actionMasked == MotionEvent.ACTION_DOWN && !handled)) {
            wakeGesture = false
            touchInProgress = false
            scheduleIdle()
        }
        return handled
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && overlay.visibility == VISIBLE) {
            wakeKey = event.keyCode
            wake()
        }
        if (wakeKey == event.keyCode) {
            if (event.action == KeyEvent.ACTION_UP) wakeKey = null
            return true
        }
        scheduleIdle()
        return super.dispatchKeyEvent(event)
    }

    fun wake() {
        removeCallbacks(move)
        overlay.animate().cancel()
        readouts.animate().cancel()
        overlay.visibility = GONE
        host.visibility = VISIBLE
        scheduleIdle()
    }

    private fun scheduleIdle() {
        removeCallbacks(idle)
        val timeout = preferences.idleSeconds
        if (timeout > 0 && isAttachedToWindow && windowFocused &&
            !touchInProgress && overlay.visibility != VISIBLE) {
            postDelayed(idle, timeout * 1_000L)
        }
    }

    private fun showIdle() {
        if (!windowFocused || touchInProgress) return
        clock.visibility = if (preferences.idleClock) VISIBLE else GONE
        clock.showSeconds(preferences.idleClockSeconds)
        updateBattery()
        readouts.translationX = 0f
        readouts.translationY = 0f
        overlay.alpha = 0f
        overlay.visibility = VISIBLE
        overlay.animate().alpha(1f).setDuration(350).withEndAction {
            if (overlay.visibility == VISIBLE) host.visibility = INVISIBLE
        }.start()
        if (preferences.idleClock || preferences.idleBattery) postDelayed(move, 30_000L)
    }

    private fun updateBattery() {
        val reading = if (preferences.idleBattery)
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) else null
        val level = reading?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = reading?.getIntExtra(BatteryManager.EXTRA_SCALE, 0) ?: 0
        battery.visibility = if (scale > 0 && level in 0..scale) VISIBLE else GONE
        if (battery.visibility == VISIBLE) {
            battery.text = NumberFormat.getPercentInstance(resources.configuration.locales[0])
                .format(level.toDouble() / scale)
        }
    }

    private fun moveReadouts() {
        if (overlay.visibility != VISIBLE) return
        updateBattery()
        val positions = listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1)
        val (x, y) = positions[position++ % positions.size]
        readouts.animate()
            .translationX(x * (width - readouts.width).coerceAtLeast(0) * 0.27f)
            .translationY(y * (height - readouts.height).coerceAtLeast(0) * 0.27f)
            .setDuration(2_200L).start()
        postDelayed(move, 30_000L)
    }
}
