package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.squirrelly.slimbrowser.R
import java.text.NumberFormat
import kotlin.math.roundToInt

internal class PlaybackPercentWheel(
    context: Context,
    label: Int,
    private val update: (Int) -> Unit
) : LinearLayout(context) {
    private val itemWidth = (72 * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
    private val strip = LinearLayout(context)
    private val startSpacer = View(context)
    private val endSpacer = View(context)
    private val items = mutableListOf<TextView>()
    private var dragging = false
    private var selected = 0

    private val reel = object : HorizontalScrollView(context) {
        private var recenter = false

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val extra = (MeasureSpec.getSize(widthMeasureSpec) - itemWidth).coerceAtLeast(0)
            val start = extra / 2
            val end = extra - start
            if (startSpacer.layoutParams.width != start || endSpacer.layoutParams.width != end) {
                startSpacer.layoutParams.width = start
                endSpacer.layoutParams.width = end
                strip.forceLayout()
                recenter = true
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (recenter || changed) {
                recenter = false
                scrollTo(selected * itemWidth, 0)
            }
        }

        override fun fling(velocityX: Int) = Unit

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!this@PlaybackPercentWheel.isEnabled) return false
            if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
                dragging = true
            }
            val handled = super.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                dragging = false
                snapTo(nearestStep())
            }
            return handled
        }

        override fun onScrollChanged(x: Int, y: Int, oldX: Int, oldY: Int) {
            super.onScrollChanged(x, y, oldX, oldY)
            if (dragging) select(nearestStep())
        }

        private fun nearestStep() = (scrollX.toFloat() / itemWidth).roundToInt()
    }

    var value: Int
        get() = selected
        set(value) {
            dragging = false
            selected = value.coerceIn(0, 20)
            render()
            reel.scrollTo(selected * itemWidth, 0)
        }

    init {
        orientation = VERTICAL
        val colors = ContextCompat.getColorStateList(context, R.color.settings_text)
        addView(TextView(context).apply {
            setText(label)
            setTextColor(colors)
            gravity = Gravity.CENTER
        })
        // Keep ascending percentages physically left to right.
        reel.layoutDirection = LAYOUT_DIRECTION_LTR
        reel.isHorizontalScrollBarEnabled = false
        reel.overScrollMode = OVER_SCROLL_NEVER
        reel.addView(strip)
        val height = (72 * resources.displayMetrics.density).roundToInt()
        val track = android.widget.FrameLayout(context)
        track.addView(reel, android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, height))
        track.addView(View(context).apply {
            setBackgroundColor(colors?.defaultColor ?: android.graphics.Color.WHITE)
            alpha = 0.5f
        }, android.widget.FrameLayout.LayoutParams(itemWidth, resources.displayMetrics.density.roundToInt().coerceAtLeast(1),
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        addView(track, LayoutParams(LayoutParams.MATCH_PARENT, height))
        strip.addView(startSpacer, LayoutParams(0, height))
        val percent = NumberFormat.getPercentInstance()
        for (step in 0..20) {
            val item = TextView(context).apply {
                text = percent.format(step / 20.0)
                gravity = Gravity.CENTER
                textSize = 22f
                setTextColor(colors)
                setOnClickListener { snapTo(step) }
            }
            items.add(item)
            strip.addView(item, LayoutParams(itemWidth, height))
        }
        strip.addView(endSpacer, LayoutParams(0, height))
        render()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        reel.isEnabled = enabled
        render()
    }

    private fun snapTo(step: Int) {
        select(step)
        reel.smoothScrollTo(selected * itemWidth, 0)
    }

    private fun select(step: Int) {
        val next = step.coerceIn(0, 20)
        if (!isEnabled || next == selected) return
        selected = next
        render()
        update(next * 5)
    }

    private fun render() {
        items.forEachIndexed { index, item ->
            item.isEnabled = isEnabled
            item.isSelected = index == selected
            item.alpha = if (!isEnabled) 0.35f else if (item.isSelected) 1f else 0.55f
        }
    }
}
