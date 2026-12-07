package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckedTextView
import com.squirrelly.slimbrowser.ui.OledTheme

/** Explicit OLED selection styling; ListView retains native checked/accessibility state. */
internal fun moduleSingleChoiceAdapter(context: Context, labels: List<String>): ArrayAdapter<String> =
    object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_single_choice, labels) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            (super.getView(position, convertView, parent) as CheckedTextView).apply {
                val accent = OledTheme.palette(context)
                setTextColor(Color.WHITE)
                checkMarkTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(accent.ink, Color.LTGRAY))
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_checked), ColorDrawable(accent.container))
                    addState(intArrayOf(), ColorDrawable(Color.BLACK))
                }
            }
    }
