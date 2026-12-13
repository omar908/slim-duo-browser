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

internal open class ModuleInlineEditText(context: Context) : IdleAwareEditText(context) {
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
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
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

/** Native input shared by modules: avoids stale extracted text and preserves in-flight IME edits. */
@Composable
internal fun ModuleTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showHint: Boolean = true,
    inputType: Int = InputType.TYPE_CLASS_TEXT,
    imeAction: Int = EditorInfo.IME_ACTION_DONE,
    gravity: Int = Gravity.CENTER_VERTICAL or Gravity.START,
    maxLength: Int? = null,
    isError: Boolean = false,
    factory: (Context) -> ModuleInlineEditText = ::ModuleInlineEditText,
    editorReady: (ModuleInlineEditText) -> Unit = {},
    onSubmit: (String) -> Unit = {}
) {
    val change = rememberUpdatedState(onValueChange)
    val submit = rememberUpdatedState(onSubmit)
    val ready = rememberUpdatedState(editorReady)
    val requestedAction = rememberUpdatedState(imeAction)
    val colors = MaterialTheme.colorScheme
    AndroidView(modifier = modifier.height(56.dp), factory = { context ->
        factory(context).apply {
            doAfterTextChanged { updated ->
                if (!applyingValue) change.value(TextFieldValue(updated.toString(),
                    TextRange(selectionStart.coerceAtLeast(0), selectionEnd.coerceAtLeast(0))))
            }
            setOnEditorActionListener { _, action, _ ->
                if (action != requestedAction.value) false else {
                    context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                    clearFocus()
                    submit.value(text.toString())
                    true
                }
            }
        }
    }, update = { input ->
        input.contentDescription = label
        input.hint = if (showHint) label else null
        input.setHintTextColor(colors.onSurfaceVariant.toArgb())
        input.isEnabled = enabled
        if (input.inputType != inputType) input.inputType = inputType
        if (input.gravity != gravity) input.gravity = gravity
        val lengthFilter = input.filters.singleOrNull() as? android.text.InputFilter.LengthFilter
        if (maxLength != null && lengthFilter?.max != maxLength) input.filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
        else if (maxLength == null && input.filters.isNotEmpty()) input.filters = emptyArray()
        input.imeOptions = imeAction or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        input.setTextColor((if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)).toArgb())
        input.setOutline((if (isError) colors.error else colors.outline).toArgb())
        input.applyValue(value)
        ready.value(input)
    })
}

internal fun insertShortcutQuery(value: TextFieldValue): TextFieldValue? {
    val start = value.selection.min.coerceIn(0, value.text.length)
    val end = value.selection.max.coerceIn(start, value.text.length)
    val updated = value.text.replaceRange(start, end, "{query}")
    if (updated.indexOf("{query}") != updated.lastIndexOf("{query}")) return null
    return TextFieldValue(updated, TextRange(start + 7))
}

internal fun ModuleInlineEditText.insertQuery(): Boolean {
    val value = insertShortcutQuery(TextFieldValue(text.toString(), TextRange(selectionStart.coerceAtLeast(0), selectionEnd.coerceAtLeast(0)))) ?: return false
    // User edit, not a model rebind: notify the existing watcher, then position the caret.
    text?.replace(0, length(), value.text)
    setSelection(value.selection.start)
    requestFocus()
    context.getSystemService(InputMethodManager::class.java)?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    return true
}
