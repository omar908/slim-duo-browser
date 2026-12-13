package com.squirrelly.slimbrowser.ui.bottomscreen

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.google.android.material.button.MaterialButton
import com.squirrelly.slimbrowser.R
import androidx.core.widget.doAfterTextChanged

internal fun showShortcutTemplateEditor(anchor: View, value: TextFieldValue, apply: (TextFieldValue) -> Unit) {
    val context = moduleThemeContext(anchor.context)
    val editor = ModuleInlineEditText(context).apply {
        setSingleLine(false)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_VARIATION_URI
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        minLines = 3; maxLines = 6
        contentDescription = context.getString(R.string.shortcut_template)
        setTextColor(android.graphics.Color.WHITE)
        setOutline(android.graphics.Color.LTGRAY)
        applyValue(value)
    }
    val insert = MaterialButton(context).apply {
        setText(R.string.shortcut_insert_query)
        isEnabled = !editor.text.toString().contains("{query}")
        setOnClickListener { editor.insertQuery() }
    }
    editor.doAfterTextChanged { insert.isEnabled = !it.toString().contains("{query}") }
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        addView(editor, LinearLayout.LayoutParams(-1, -2))
        addView(insert, LinearLayout.LayoutParams(-1, -2))
    }
    showTrackerDialog(anchor, moduleAlertBuilder(context).setTitle(R.string.shortcut_expand_template).setView(content)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.shortcut_apply_template) { _, _ ->
            apply(TextFieldValue(editor.text.toString(), TextRange(editor.selectionStart.coerceAtLeast(0), editor.selectionEnd.coerceAtLeast(0))))
        })
}
