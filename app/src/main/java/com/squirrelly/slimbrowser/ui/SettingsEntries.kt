package com.squirrelly.slimbrowser.ui

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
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
    fun dividers(parent: LinearLayout) {
        val density = parent.resources.displayMetrics.density
        val line = GradientDrawable().apply {
            setColor(ContextCompat.getColor(parent.context, R.color.settings_outline))
            setSize(1, density.toInt().coerceAtLeast(1))
        }
        parent.dividerDrawable = InsetDrawable(line, (8 * density).toInt(), 0, (8 * density).toInt(), 0)
        parent.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }

    fun add(parent: LinearLayout, control: View) {
        dividers(parent)
        parent.addView(entry(parent).apply { addView(control) })
    }

    private fun entry(parent: LinearLayout) = LinearLayout(parent.context).apply {
        orientation = LinearLayout.VERTICAL
        val gap = (8 * resources.displayMetrics.density).toInt()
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
                    row = entry(parent).also(parent::addView)
                    row!!.addView(child)
                }
                else -> row!!.addView(child)
            }
        }
    }
}
