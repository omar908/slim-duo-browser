package com.squirrelly.slimbrowser.ui

import android.view.inputmethod.EditorInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerInlineEditText
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleThemeContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerInlineEditTextTest {
    @Test fun trackerEditorsKeepTheKeyboardInlineAndApplyClearedValues() {
        val context = moduleThemeContext(RuntimeEnvironment.getApplication())
        val editor = TrackerInlineEditText(context)
        val info = EditorInfo()
        assertNotNull(editor.onCreateInputConnection(info))
        assertEquals(EditorInfo.IME_ACTION_SEARCH, info.imeOptions and EditorInfo.IME_MASK_ACTION)
        assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_FULLSCREEN != 0)

        val text = "Naruto"
        editor.applyValue(TextFieldValue(text, TextRange(text.length)))
        assertEquals(text, editor.text.toString())
        editor.text?.clear()
        editor.applyValue(TextFieldValue())
        assertEquals("", editor.text.toString())
    }
}
