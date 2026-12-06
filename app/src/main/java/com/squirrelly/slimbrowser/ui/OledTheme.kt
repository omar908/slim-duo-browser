package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.squirrelly.slimbrowser.R

/** One persisted UI accent for native controls and Compose; browser documents are untouched. */
internal object OledTheme {
    enum class Accent(val label: String, val ink: Int, val container: Int, val style: Int) {
        BLUE("Blue", 0xFFACC7FF.toInt(), 0xFF234578.toInt(), R.style.OledAccent_Blue),
        GREEN("Green", 0xFF78DBAD.toInt(), 0xFF164F39.toInt(), R.style.OledAccent_Green),
        PURPLE("Purple", 0xFFD5BBFF.toInt(), 0xFF503575.toInt(), R.style.OledAccent_Purple),
        AMBER("Amber", 0xFFFFD180.toInt(), 0xFF604414.toInt(), R.style.OledAccent_Amber)
    }
    data class Palette(val label: String, val ink: Int, val container: Int)
    fun parseHex(text: String): Int? {
        val raw = text.trim().removePrefix("#")
        val expanded = if (raw.length == 3) raw.map { "$it$it" }.joinToString("") else raw
        return if (expanded.matches(Regex("[0-9a-fA-F]{6}"))) (0xFF000000L or expanded.toLong(16)).toInt() else null
    }
    fun hex(color: Int): String = "#%06X".format(java.util.Locale.ROOT, color and 0xFFFFFF)
    fun readablePalette(color: Int): Palette {
        val opaque = color or 0xFF000000.toInt()
        var ink = opaque
        if (androidx.core.graphics.ColorUtils.calculateContrast(ink, Color.BLACK) < 7.0) {
            var low = 0f; var high = 1f
            repeat(24) {
                val middle = (low + high) / 2
                val candidate = androidx.core.graphics.ColorUtils.blendARGB(opaque, Color.WHITE, middle)
                if (androidx.core.graphics.ColorUtils.calculateContrast(candidate, Color.BLACK) >= 7.0) high = middle else low = middle
            }
            ink = androidx.core.graphics.ColorUtils.blendARGB(opaque, Color.WHITE, high)
        }
        return Palette("Custom", ink, androidx.core.graphics.ColorUtils.blendARGB(Color.BLACK, ink, 0.16f))
    }
    fun isCustom(context: Context): Boolean = preferences(context).getString("accent", null) == "CUSTOM" &&
        parseHex(preferences(context).getString("custom_hex", "").orEmpty()) != null
    fun customColor(context: Context): Int = parseHex(preferences(context).getString("custom_hex", "").orEmpty()) ?: selected(context).ink
    fun palette(context: Context): Palette = if (isCustom(context)) readablePalette(customColor(context)) else
        selected(context).let { Palette(it.label, it.ink, it.container) }
    fun selectCustom(context: Context, color: Int) {
        preferences(context).edit().putString("custom_hex", hex(color)).putString("accent", "CUSTOM").apply()
    }
    fun bind(view: View) {
        if (view.isAttachedToWindow) { refresh(view); return }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { refresh(v); v.removeOnAttachStateChangeListener(this) }
            override fun onViewDetachedFromWindow(v: View) = Unit
        })
    }
    fun preferences(context: Context): SharedPreferences = context.applicationContext.getSharedPreferences("oled_appearance", Context.MODE_PRIVATE)
    fun selected(context: Context): Accent = Accent.entries.firstOrNull { it.name == preferences(context).getString("accent", null) } ?: Accent.BLUE
    fun select(context: Context, accent: Accent) { preferences(context).edit().putString("accent", accent.name).apply() }
    fun context(base: Context, style: Int): Context {
        val configuration = Configuration(base.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        }
        return ContextThemeWrapper(base, R.style.Theme_SlimBrowser).apply {
            applyOverrideConfiguration(configuration)
            theme.applyStyle(style, true)
            theme.applyStyle(selected(base).style, true)
        }
    }
    fun colors(active: Int, normal: Int, disabled: Int): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_pressed),
            intArrayOf(android.R.attr.state_checked), intArrayOf(android.R.attr.state_selected), intArrayOf()),
        intArrayOf(disabled, active, active, active, normal))

    /** Rebind the visible Settings controls without recreating the Activity or its video. */
    fun refresh(view: View) {
        if (view is android.webkit.WebView || view.tag == "accent-preview") return
        val accent = palette(view.context)
        view.context.theme.applyStyle(selected(view.context).style, true)
        val foreground = ContextCompat.getColor(view.context, R.color.settings_on_surface)
        val disabled = ContextCompat.getColor(view.context, R.color.settings_disabled)
        if (view is android.widget.TextView && view.currentTextColor == selected(view.context).ink) view.setTextColor(accent.ink)
        if (view is com.google.android.material.card.MaterialCardView && view.strokeColor != ContextCompat.getColor(view.context, R.color.settings_outline)) view.strokeColor = accent.ink
        if (view is android.widget.EditText) view.backgroundTintList = ColorStateList.valueOf(accent.ink)
        if (view is android.widget.ProgressBar) { view.progressTintList = ColorStateList.valueOf(accent.ink) }
        if (view is android.widget.SeekBar) view.thumbTintList = ColorStateList.valueOf(accent.ink)
        if (view is MaterialButton) {
            val error = ContextCompat.getColor(view.context, R.color.settings_error)
            if (view.textColors.defaultColor != error) view.setTextColor(colors(accent.ink, foreground, disabled))
            view.backgroundTintList = colors(accent.container, Color.TRANSPARENT, Color.TRANSPARENT)
            view.rippleColor = ColorStateList.valueOf(accent.ink and 0x00ffffff or 0x33000000)
        }
        if (view is com.google.android.material.switchmaterial.SwitchMaterial) {
            view.thumbTintList = ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(disabled, accent.ink, disabled))
            view.trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent.container, 0xFF444444.toInt()))
        } else if (view is CompoundButton) {
            view.buttonTintList = ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(disabled, accent.ink, disabled))
        }
        if (view is ViewGroup) for (index in 0 until view.childCount) refresh(view.getChildAt(index))
    }
}
