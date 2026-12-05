package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.widget.AppCompatEditText
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged

@Composable
internal fun TrackerTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showHint: Boolean = false,
    onSubmit: (String) -> Unit
) {
    val change = rememberUpdatedState(onValueChange)
    val submit = rememberUpdatedState(onSubmit)
    val colors = MaterialTheme.colorScheme
    val action = EditorInfo.IME_ACTION_SEARCH
    AndroidView(
        modifier = modifier.height(56.dp),
        factory = { context ->
            TrackerInlineEditText(context).apply {
                doAfterTextChanged { updated ->
                    if (!applyingValue) change.value(TextFieldValue(updated.toString(),
                        TextRange(selectionStart.coerceAtLeast(0), selectionEnd.coerceAtLeast(0))))
                }
                setOnEditorActionListener { _, id, _ ->
                    if (id != action) return@setOnEditorActionListener false
                    context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                    clearFocus()
                    submit.value(text.toString())
                    true
                }
            }
        },
        update = { input ->
            input.contentDescription = label
            input.hint = if (showHint) label else null
            input.setHintTextColor(colors.onSurfaceVariant.toArgb())
            input.isEnabled = enabled
            input.setTextColor((if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)).toArgb())
            input.setOutline(colors.outline.toArgb())
            input.applyValue(value)
        }
    )
}

internal class TrackerInlineEditText(context: Context) : IdleAwareEditText(context) {
    private val outline = GradientDrawable().apply {
        setColor(Color.TRANSPARENT)
        cornerRadius = 4 * resources.displayMetrics.density
    }
    private var outlineColor: Int? = null
    var applyingValue = false
        private set

    init {
        val padding = (12 * resources.displayMetrics.density).toInt()
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        textSize = 16f
        backgroundTintList = null
        background = outline
        setPadding(padding, 0, padding, 0)
    }

    fun setOutline(color: Int) {
        if (outlineColor == color) return
        outlineColor = color
        outline.setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), ColorStateList.valueOf(color))
    }

    fun applyValue(value: TextFieldValue) {
        if (text.toString() == value.text) return
        applyingValue = true
        try {
            setText(value.text)
            setSelection(value.selection.start.coerceIn(0, length()), value.selection.end.coerceIn(0, length()))
        } finally {
            applyingValue = false
        }
    }
}
