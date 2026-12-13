package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** Keeps the return chip in the navigation strip without starving the address field. */
internal class BrowseNavigationBar(
    context: Context,
    private val chip: View, private val back: View, private val forward: View,
    private val address: View, private val go: View, private val actions: View, private val close: View
) : ViewGroup(context) {
    private val unit = (48 * resources.displayMetrics.density + 0.5f).toInt()
    private val addressMinimum = (96 * resources.displayMetrics.density + 0.5f).toInt()
    private val chipMaximum = (112 * resources.displayMetrics.density + 0.5f).toInt()
    private var stacked = false
    init { listOf(chip, back, forward, address, go, actions, close).forEach(::addView) }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val available = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val exactHeight = MeasureSpec.makeMeasureSpec(unit, MeasureSpec.EXACTLY)
        for (button in listOf(back, forward, go, actions, close)) {
            button.measure(MeasureSpec.makeMeasureSpec(unit, MeasureSpec.EXACTLY), exactHeight)
        }
        if (chip.visibility != GONE) chip.measure(MeasureSpec.makeMeasureSpec(
            minOf(chipMaximum, (available - 4 * unit).coerceAtLeast(0)), MeasureSpec.AT_MOST), exactHeight)
        val chipWidth = if (chip.visibility == GONE) 0 else chip.measuredWidth
        stacked = available < chipWidth + 5 * unit + addressMinimum
        val addressWidth = (available - if (stacked) unit else chipWidth + 5 * unit).coerceAtLeast(0)
        address.measure(MeasureSpec.makeMeasureSpec(addressWidth, MeasureSpec.EXACTLY), exactHeight)
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(
            paddingTop + paddingBottom + unit * if (stacked) 2 else 1, heightMeasureSpec))
    }
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val edge = width - paddingRight
        var x = paddingLeft
        fun place(view: View, y: Int) {
            if (view.visibility != GONE) { view.layout(x, y, x + view.measuredWidth, y + unit); x += view.measuredWidth }
        }
        place(chip, paddingTop)
        place(back, paddingTop)
        place(forward, paddingTop)
        if (stacked) {
            x = edge - 2 * unit
            place(actions, paddingTop); place(close, paddingTop)
            x = paddingLeft
            place(address, paddingTop + unit); place(go, paddingTop + unit)
        } else {
            place(address, paddingTop); place(go, paddingTop); place(actions, paddingTop); place(close, paddingTop)
        }
    }
}
