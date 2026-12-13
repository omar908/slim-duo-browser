package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShortcutEditorInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=instrument.runOnMainSync(action)
    private fun settle() { instrument.waitForIdleSync();android.os.SystemClock.sleep(200);instrument.waitForIdleSync() }
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{descendants(view.getChildAt(it))}else emptyList()

    @Test fun nativeTemplateClearsImmediatelyAndExpandedEditorInsertsAtTheCaret() {
        val prefix="https://example.test/?q="
        val state=mutableStateOf(TextFieldValue(prefix+"old",TextRange(prefix.length+3)))
        var submitted:String?=null
        var applied:TextFieldValue?=null
        lateinit var field:ModuleInlineEditText
        lateinit var host:androidx.compose.ui.platform.ComposeView
        main {
            host=moduleComposeView(rule.activity,"shortcut-editor-regression",rule.activity,rule.activity) {
                ModuleTextField(state.value,{state.value=it},"Template fixture",Modifier.fillMaxWidth(),
                    editorReady={field=it},onSubmit={submitted=it})
            }
            rule.activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,80))
        }
        try {
            settle()
            main {
                field.requestFocus()
                val info=EditorInfo();val input=field.onCreateInputConnection(info)!!
                assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_FULLSCREEN!=0)
                assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0)
                input.beginBatchEdit();input.setSelection(0,field.length());input.commitText("",1);input.endBatchEdit()
                assertEquals("",field.text.toString())
                assertEquals("",state.value.text)
                input.commitText(prefix,1)
                field.setSelection(field.length())
                assertTrue(field.insertQuery())
                assertEquals(prefix+"{query}",field.text.toString())
                input.performEditorAction(EditorInfo.IME_ACTION_DONE)
                assertEquals(prefix+"{query}",submitted)
            }
            settle()
            main { showShortcutTemplateEditor(host,state.value){applied=it} }
            settle()
            lateinit var root:View
            lateinit var expanded:ModuleInlineEditText
            main {
                root=android.view.inspector.WindowInspector.getGlobalWindowViews().last{window->
                    descendants(window).filterIsInstance<ModuleInlineEditText>().any{it.contentDescription==rule.activity.getString(R.string.shortcut_template)}}
                expanded=descendants(root).filterIsInstance<ModuleInlineEditText>().single()
                expanded.text!!.clear()
                assertEquals("",expanded.text.toString())
                expanded.setText(prefix+"replace&other=1")
                expanded.setSelection(prefix.length,prefix.length+7)
                descendants(root).filterIsInstance<TextView>().single{it.text.toString()==rule.activity.getString(R.string.shortcut_insert_query)}.performClick()
                assertEquals(prefix+"{query}&other=1",expanded.text.toString())
                assertEquals(prefix.length+7,expanded.selectionStart)
            }
            settle()
            lateinit var apply:TextView
            val location=IntArray(2)
            var x=0f;var y=0f
            main {
                apply=descendants(root).filterIsInstance<TextView>().single{it.text.toString().equals(rule.activity.getString(R.string.shortcut_apply_template),true)}
                apply.getLocationOnScreen(location);x=location[0]+apply.width/2f;y=location[1]+apply.height/2f
            }
            val down=android.os.SystemClock.uptimeMillis()
            for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)) {
                val event=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),action,x,y,0)
                event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                instrument.uiAutomation.injectInputEvent(event,true);event.recycle()
            }
            settle()
            main { assertEquals(prefix+"{query}&other=1",applied?.text) }
        } finally { main {(host.parent as? ViewGroup)?.removeView(host)} }
    }
}
