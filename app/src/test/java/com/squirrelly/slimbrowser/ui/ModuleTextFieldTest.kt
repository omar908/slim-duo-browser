package com.squirrelly.slimbrowser.ui

import android.view.inputmethod.EditorInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ModuleTextFieldTest {
    @Test fun sharedNativeEditorAppliesClearsAndDoesNotResetLiveSelectionOnRebind() {
        val editor=ModuleInlineEditText(moduleThemeContext(RuntimeEnvironment.getApplication()))
        editor.applyValue(TextFieldValue("Existing text",TextRange(13)))
        editor.setSelection(3)
        editor.applyValue(TextFieldValue("Existing text",TextRange(13)))
        assertEquals(3,editor.selectionStart)
        editor.text!!.clear()
        assertEquals("",editor.text.toString())
        editor.applyValue(TextFieldValue())
        assertEquals("",editor.text.toString())
        val info=EditorInfo();val connection=editor.onCreateInputConnection(info)
        assertNotNull(connection)
        assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_FULLSCREEN!=0)
        assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0)
        connection!!.commitText("new text",1)
        assertEquals("new text",editor.text.toString())
    }
    @Test fun queryInsertionUsesSelectionAndRejectsDuplicateTokens() {
        val prefix="https://example.test/?q="
        val replaced=insertShortcutQuery(TextFieldValue(prefix+"title&x=1",TextRange(prefix.length,prefix.length+5)))!!
        assertEquals("https://example.test/?q={query}&x=1",replaced.text)
        assertEquals(prefix.length+7,replaced.selection.start)
        assertNull(insertShortcutQuery(TextFieldValue("?q={query}",TextRange(0))))
        assertEquals("{query}",insertShortcutQuery(TextFieldValue("title",TextRange(5,0)))!!.text)
    }
    @Test fun insertionInTheNativeEditorNotifiesUserEditWatchersAndKeepsCaret() {
        val editor=ModuleInlineEditText(moduleThemeContext(RuntimeEnvironment.getApplication()))
        val prefix="https://example.test/?q="
        editor.applyValue(TextFieldValue(prefix,TextRange(prefix.length)))
        assertTrue(editor.insertQuery())
        assertEquals("https://example.test/?q={query}",editor.text.toString())
        assertEquals(editor.length(),editor.selectionStart)
        assertFalse(editor.insertQuery())
    }
}
