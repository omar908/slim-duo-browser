package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.squirrelly.slimbrowser.R

/** Shared Settings entry layout: help stays with its control, separators sit between entries. */
internal object SettingsEntries {
    private class Entry(context: android.content.Context, val preference: Boolean) : LinearLayout(context) {
        private val paint = android.graphics.Paint().apply { color = ContextCompat.getColor(context, R.color.settings_outline) }
        init { setWillNotDraw(false) }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            if (hasSeparator(this)) {
                val inset = 8 * resources.displayMetrics.density
                canvas.drawRect(inset, 0f, width - inset, resources.displayMetrics.density, paint)
            }
        }
    }

    internal fun hasSeparator(view: View): Boolean {
        if (view !is Entry || !view.preference) return false
        val parent = view.parent as? LinearLayout ?: return false
        val previous = (0 until parent.indexOfChild(view)).map(parent::getChildAt).lastOrNull { it.visibility != View.GONE }
        return previous is Entry && previous.preference
    }
    fun dividers(parent: LinearLayout) {
        parent.dividerDrawable = null
        parent.showDividers = LinearLayout.SHOW_DIVIDER_NONE
    }

    fun add(parent: LinearLayout, control: View) {
        dividers(parent)
        parent.addView(entry(parent).apply { addView(control) })
    }

    private fun entry(parent: LinearLayout, preference: Boolean = false) = Entry(parent.context, preference).apply {
        orientation = LinearLayout.VERTICAL
        val gap = ((if (preference) 8 else 4) * resources.displayMetrics.density).toInt()
        setPadding(0, gap, 0, gap)
    }

    fun organize(parent: LinearLayout, skipHeading: Boolean = false) {
        val children = (0 until parent.childCount).map(parent::getChildAt)
        parent.removeAllViews()
        dividers(parent)
        var row: LinearLayout? = null
        children.forEachIndexed { index, child ->
            val labelForSpinner = child is TextView && child !is Button && children.getOrNull(index + 1) is Spinner
            val spinnerAfterLabel = child is Spinner && index > 0 && children[index - 1] is TextView && children[index - 1] !is Button
            when {
                (skipHeading && index == 0) || child is ViewGroup && child !is Spinner || child.visibility == View.GONE -> {
                    parent.addView(child); row = null
                }
                child is Button || labelForSpinner || ViewCompat.isAccessibilityHeading(child) || row == null || child is Spinner && !spinnerAfterLabel -> {
                    row = entry(parent, child is android.widget.CompoundButton || child is Spinner || labelForSpinner).also(parent::addView)
                    row!!.addView(child)
                }
                else -> row!!.addView(child)
            }
        }
    }
}
