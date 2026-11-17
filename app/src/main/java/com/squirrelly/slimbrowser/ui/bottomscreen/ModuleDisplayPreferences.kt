package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.text.format.DateFormat
import android.widget.TextClock
import com.squirrelly.slimbrowser.R

internal class ModuleDisplayPreferences(context: Context) {
    val clock = context.getSharedPreferences("module_clock", Context.MODE_PRIVATE)
    val battery = context.getSharedPreferences("module_battery", Context.MODE_PRIVATE)
    val idle = context.getSharedPreferences("module_idle", Context.MODE_PRIVATE)

    var clockSeconds: Boolean
        get() = clock.getBoolean("show_seconds", false)
        set(value) { clock.edit().putBoolean("show_seconds", value).apply() }
    var refreshSeconds: Int
        get() = battery.getInt("refresh_seconds", 5).takeIf { it in refreshOptions } ?: 5
        set(value) { battery.edit().putInt("refresh_seconds", value).apply() }
    var method: BatteryEstimateMethod
        get() = BatteryEstimateMethod.entries.firstOrNull { it.name == battery.getString("method", null) }
            ?: BatteryEstimateMethod.AUTO
        set(value) { battery.edit().putString("method", value.name).apply() }
    var positiveCurrent: Boolean
        get() = battery.getBoolean("positive_current", false)
        set(value) { battery.edit().putBoolean("positive_current", value).apply() }
    var idleSeconds: Int
        get() = idle.getInt(BOTTOM_TIMEOUT, 0).takeIf { it in idleOptions } ?: 0
        set(value) { idle.edit().putInt(BOTTOM_TIMEOUT, value).apply() }
    var primaryIdleOverride: Int
        get() = idle.getInt(PRIMARY_TIMEOUT, FOLLOW_BOTTOM).takeIf { it in idleOptions } ?: FOLLOW_BOTTOM
        set(value) {
            val change = idle.edit()
            if (value == FOLLOW_BOTTOM) change.remove(PRIMARY_TIMEOUT) else change.putInt(PRIMARY_TIMEOUT, value)
            change.apply()
        }
    val primaryIdleSeconds: Int get() = primaryIdleOverride.takeUnless { it == FOLLOW_BOTTOM } ?: idleSeconds
    var idleDuringPlayback: Boolean
        get() = idle.getBoolean(PRIMARY_PLAYBACK, false)
        set(value) { idle.edit().putBoolean(PRIMARY_PLAYBACK, value).apply() }
    var idleClock: Boolean
        get() = idle.getBoolean("clock", true)
        set(value) { idle.edit().putBoolean("clock", value).apply() }
    var idleClockSeconds: Boolean
        get() = idle.getBoolean("seconds", false)
        set(value) { idle.edit().putBoolean("seconds", value).apply() }
    var idleBattery: Boolean
        get() = idle.getBoolean("battery", true)
        set(value) { idle.edit().putBoolean("battery", value).apply() }

    companion object {
        const val BOTTOM_TIMEOUT = "timeout"
        const val PRIMARY_TIMEOUT = "primary_timeout"
        const val PRIMARY_PLAYBACK = "primary_playback"
        const val FOLLOW_BOTTOM = -1
        val refreshOptions = listOf(1, 5, 10, 30, 60)
        val idleOptions = listOf(0, 5, 10, 30, 60, 120, 300, 600)
    }
}

internal fun BatteryEstimateMethod.labelRes(): Int = when (this) {
    BatteryEstimateMethod.AUTO -> R.string.bottom_screen_battery_method_auto
    BatteryEstimateMethod.AVERAGE -> R.string.bottom_screen_battery_method_average
    BatteryEstimateMethod.LIVE -> R.string.bottom_screen_battery_method_live
    BatteryEstimateMethod.OBSERVED -> R.string.bottom_screen_battery_method_observed
    BatteryEstimateMethod.CHARGE -> R.string.bottom_screen_battery_method_charge
}

internal fun Context.batteryRefreshLabel(seconds: Int): String =
    if (seconds == 1) getString(R.string.bottom_screen_battery_live)
    else getString(R.string.bottom_screen_battery_refresh_interval, seconds)

internal fun TextClock.showSeconds(enabled: Boolean) {
    val locale = resources.configuration.locales[0]
    format12Hour = DateFormat.getBestDateTimePattern(locale, if (enabled) "hms" else "hm")
    format24Hour = DateFormat.getBestDateTimePattern(locale, if (enabled) "Hms" else "Hm")
}
