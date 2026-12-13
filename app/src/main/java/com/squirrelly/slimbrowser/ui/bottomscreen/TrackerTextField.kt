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
) = ModuleTextField(value, onValueChange, label, modifier, enabled, showHint,
    imeAction = EditorInfo.IME_ACTION_SEARCH, factory = ::TrackerInlineEditText, onSubmit = onSubmit)

internal class TrackerInlineEditText(context: Context) : ModuleInlineEditText(context)