package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.squirrelly.slimbrowser.R
import java.text.NumberFormat

internal class PlaybackPercentWheel(
    context: Context,
    label: Int,
    private val update: (Int) -> Unit
) : LinearLayout(context) {
    private val percent = NumberFormat.getPercentInstance()
    private val decrease = Button(context)
    private val increase = Button(context)
    private val current = TextView(context)
    private val stepWidth = 32 * resources.displayMetrics.density
    private var anchorX = 0f

    var value: Int = 0
        set(value) {
            field = value.coerceIn(0, 20)
            render()
        }

    init {
        orientation = VERTICAL
        val colors = ContextCompat.getColorStateList(context, R.color.settings_text)
        addView(TextView(context).apply {
            setText(label)
            setTextColor(colors)
            gravity = Gravity.CENTER
        })
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        addView(row)
        row.addView(decrease)
        row.addView(current, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        row.addView(increase)
        current.gravity = Gravity.CENTER
        current.textSize = 24f
        current.setTextColor(colors)
        decrease.setOnClickListener { select(value - 1) }
        increase.setOnClickListener { select(value + 1) }
        current.setOnTouchListener { view, event ->
            if (!isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> anchorX = event.x
                MotionEvent.ACTION_MOVE -> {
                    val steps = ((anchorX - event.x) / stepWidth).toInt()
                    if (steps != 0) {
                        view.parent.requestDisallowInterceptTouchEvent(true)
                        anchorX -= steps * stepWidth
                        select(value + steps)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.parent.requestDisallowInterceptTouchEvent(false)
            }
            true
        }
        render()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        render()
    }

    private fun render() {
        current.text = percent.format(value / 20.0)
        decrease.text = percent.format((value - 1).coerceAtLeast(0) / 20.0)
        increase.text = percent.format((value + 1).coerceAtMost(20) / 20.0)
        decrease.isEnabled = isEnabled && value > 0
        increase.isEnabled = isEnabled && value < 20
    }

    private fun select(step: Int) {
        val previous = value
        value = step
        if (value != previous) update(value * 5)
    }
}
