package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.squirrelly.slimbrowser.ui.bottomscreen.IdleAwareEditText

/** Draft-only HSV editor; Apply is the only operation that persists a color. */
internal class CustomAccentEditor(context: Context, initial: Int) : LinearLayout(context) {
    private val hsv = FloatArray(3).apply { Color.colorToHSV(initial, this) }
    private var updating = false
    val hex = IdleAwareEditText(context).apply {
        hint = "#RRGGBB"; contentDescription = "Accent hex color"
        setSingleLine(); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    val hue = SeekBar(context).apply { max = 360; contentDescription = "Hue" }
    private val preview = MaterialButton(context).apply { text = "Selected control preview"; isClickable = false; tag = "accent-preview" }
    private val message = TextView(context)
    private val square = ColorSquare(context) { saturation, value ->
        hsv[1] = saturation; hsv[2] = value; render(true)
    }
    init {
        orientation = VERTICAL
        val gap = (12 * resources.displayMetrics.density).toInt(); setPadding(gap, gap, gap, gap)
        addView(square, LayoutParams(LayoutParams.MATCH_PARENT, (144 * resources.displayMetrics.density).toInt()))
        addView(TextView(context).apply { text = "Hue" })
        addView(hue, LayoutParams(LayoutParams.MATCH_PARENT, (48 * resources.displayMetrics.density).toInt()))
        addView(hex); addView(preview); addView(message)
        hue.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) { if (!updating && fromUser) { hsv[0] = value.toFloat(); render(true) } }
            override fun onStartTrackingTouch(bar: SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: SeekBar?) = Unit
        })
        hex.doAfterTextChanged { value ->
            if (!updating) {
                val parsed = OledTheme.parseHex(value.toString())
                hex.error = if (parsed == null) "Use #RRGGBB (or #RGB)" else null
                if (parsed != null) { Color.colorToHSV(parsed, hsv); render(false) }
            }
        }
        render(true)
    }
    fun value(): Int? = OledTheme.parseHex(hex.text.toString())
    private fun render(syncHex: Boolean) {
        updating = true
        val color = Color.HSVToColor(hsv)
        if (syncHex) { hex.setText(OledTheme.hex(color)); hex.setSelection(hex.text?.length ?: 0) }
        hex.error = null
        hue.progress = hsv[0].toInt()
        square.hue = hsv[0]; square.saturation = hsv[1]; square.value = hsv[2]; square.invalidate()
        val palette = OledTheme.readablePalette(color)
        preview.backgroundTintList = android.content.res.ColorStateList.valueOf(palette.container)
        preview.setTextColor(palette.ink)
        message.text = "Background stays black. " + if (palette.ink != color) "Applied accent adjusted for readable contrast: "+OledTheme.hex(palette.ink) else "Accent contrast is ready."
        updating = false
    }
    private class ColorSquare(context: Context, val changed: (Float, Float) -> Unit) : View(context) {
        var hue = 0f; var saturation = 0f; var value = 1f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init { contentDescription = "Saturation and brightness picker. Hex field supports exact color entry." }
        override fun onDraw(canvas: Canvas) {
            val base = Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
            paint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, Color.WHITE, base, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeWidth = 3 * resources.displayMetrics.density; paint.color = Color.BLACK
            val x = saturation * width; val y = (1 - value) * height
            canvas.drawCircle(x, y, 8 * resources.displayMetrics.density, paint)
            paint.strokeWidth = resources.displayMetrics.density; paint.color = Color.WHITE
            canvas.drawCircle(x, y, 8 * resources.displayMetrics.density, paint)
            paint.style = Paint.Style.FILL
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)) {
                parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP)
                changed((event.x / width.coerceAtLeast(1)).coerceIn(0f, 1f), (1 - event.y / height.coerceAtLeast(1)).coerceIn(0f, 1f))
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) { parent?.requestDisallowInterceptTouchEvent(false); return true }
            return false
        }
        override fun performClick(): Boolean { super.performClick(); return true }
    }
}
