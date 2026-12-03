package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.webkit.WebView
import androidx.appcompat.widget.AppCompatEditText
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView

/** IME extract mode edits arrive through InputConnection, outside our window's touch path. */
internal fun InputConnection.withIdleActivity(view: View): InputConnection = object : InputConnectionWrapper(this, false) {
    private fun activity() = ModuleIdleDisplay.inputActivity(view)
    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        activity(); return super.commitText(text, newCursorPosition)
    }
    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        activity(); return super.setComposingText(text, newCursorPosition)
    }
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        activity(); return super.deleteSurroundingText(beforeLength, afterLength)
    }
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        activity(); return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
    }
    override fun setSelection(start: Int, end: Int): Boolean {
        activity(); return super.setSelection(start, end)
    }
    override fun setComposingRegion(start: Int, end: Int): Boolean {
        activity(); return super.setComposingRegion(start, end)
    }
    override fun finishComposingText(): Boolean {
        activity(); return super.finishComposingText()
    }
    override fun performContextMenuAction(id: Int): Boolean {
        activity(); return super.performContextMenuAction(id)
    }
    @androidx.annotation.RequiresApi(33)
    override fun commitText(text: CharSequence, newCursorPosition: Int,
                            textAttribute: android.view.inputmethod.TextAttribute?): Boolean {
        activity(); return super.commitText(text, newCursorPosition, textAttribute)
    }
    @androidx.annotation.RequiresApi(33)
    override fun setComposingText(text: CharSequence, newCursorPosition: Int,
                                 textAttribute: android.view.inputmethod.TextAttribute?): Boolean {
        activity(); return super.setComposingText(text, newCursorPosition, textAttribute)
    }
    override fun performEditorAction(editorAction: Int): Boolean {
        activity(); return super.performEditorAction(editorAction)
    }
    override fun sendKeyEvent(event: KeyEvent): Boolean {
        activity(); return super.sendKeyEvent(event)
    }
}

open class IdleAwareEditText @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.editTextStyle
) : AppCompatEditText(context, attrs, defStyleAttr) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
        super.onCreateInputConnection(outAttrs)?.withIdleActivity(this)
}

open class IdleAwareWebView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : WebView(context, attrs) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
        super.onCreateInputConnection(outAttrs)?.withIdleActivity(this)
}

/** Shared by Compose fields; includes deletion/composition/selection updates from the IME. */
@Composable
internal fun <T> idleAwareTextChange(change: (T) -> Unit): (T) -> Unit {
    val view = LocalView.current
    return { value -> ModuleIdleDisplay.inputActivity(view); change(value) }
}
