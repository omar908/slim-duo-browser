package com.squirrelly.slimbrowser.ui

import android.app.Presentation
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Surface
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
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
class IdleInputInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    @Test fun extractedEditsWakeOnlyTheEditorsDisplayAndPreserveItsContent() {
        lateinit var cleanup: () -> Unit
        lateinit var lower: ModuleIdleDisplay
        lateinit var upper: ModuleIdleDisplay
        lateinit var editor: IdleAwareEditText
        lateinit var connection: InputConnection
        val cover = ModuleIdleDisplay::class.java.getDeclaredMethod("displayCover").apply { isAccessible = true }
        main {
            val activity = rule.activity
            upper = MainActivity::class.java.getDeclaredField("primaryIdleDisplay").apply { isAccessible = true }
                .get(activity) as ModuleIdleDisplay
            val manager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val texture = SurfaceTexture(0).apply { setDefaultBufferSize(800, 600) }
            val surface = Surface(texture)
            val display = manager.createVirtualDisplay("Idle IME regression", 800, 600, 160, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            val presentation = Presentation(activity, display.display, R.style.Theme_SlimBrowser)
            editor = IdleAwareEditText(presentation.context).apply { setSingleLine() }
            lower = ModuleIdleDisplay(presentation.context, editor)
            presentation.setContentView(lower)
            presentation.show()
            cleanup = { presentation.dismiss(); upper.wake(); display.release(); surface.release(); texture.release() }
        }
        try {
            instrumentation.waitForIdleSync()
            main {
                editor.requestFocus()
                connection = editor.onCreateInputConnection(EditorInfo())!!
                cover.invoke(upper)
                cover.invoke(lower)
            }
            // Let the cover's fade finish before editing through the IME connection.
            SystemClock.sleep(500)
            main {
                assertEquals(View.VISIBLE, upper.getChildAt(1).visibility)
                assertEquals(View.VISIBLE, lower.getChildAt(1).visibility)
                connection.setComposingText("hello", 1)
                connection.commitText("hello", 1)
                assertEquals("hello", editor.text.toString())
                assertEquals(View.GONE, lower.getChildAt(1).visibility)
                assertEquals(View.VISIBLE, upper.getChildAt(1).visibility)
                cover.invoke(lower)
                connection.deleteSurroundingText(5, 0)
                assertEquals("", editor.text.toString())
                assertEquals(View.GONE, lower.getChildAt(1).visibility)
                cover.invoke(lower)
                connection.performEditorAction(EditorInfo.IME_ACTION_DONE)
                assertEquals(View.GONE, lower.getChildAt(1).visibility)
                assertEquals(View.VISIBLE, upper.getChildAt(1).visibility)
            }
        } finally { main { cleanup() } }
    }
}
