package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.card.MaterialCardView
import com.squirrelly.slimbrowser.R

/** Compact, whole-row selection for settings choices; selection never depends on color alone. */
internal class SettingsChoiceRow(context: Context, title: String, description: String, selected: Boolean, choose: () -> Unit) : MaterialCardView(context) {
    init {
        val density = resources.displayMetrics.density
        radius = 12 * density; cardElevation = 0f
        setCardBackgroundColor(android.graphics.Color.BLACK)
        strokeWidth = ((if (selected) 2 else 1) * density).toInt().coerceAtLeast(1)
        strokeColor = if (selected) OledTheme.palette(context).ink else ContextCompat.getColor(context, R.color.settings_outline)
        val row = LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = (64 * density).toInt(); setPadding((8 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
        }
        val radio = RadioButton(context).apply { isChecked = selected; contentDescription = title; setOnClickListener { choose() } }
        row.addView(radio)
        val labels = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(context).apply { text = title; textSize = 16f; setTextColor(android.graphics.Color.WHITE) })
        labels.addView(TextView(context).apply { text = description; textSize = 13f; setTextColor(ContextCompat.getColor(context, R.color.settings_secondary)) })
        row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(row)
        isClickable = true; isFocusable = true
        setOnClickListener { choose() }
        OledTheme.refresh(this)
    }
}
