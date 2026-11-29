package com.squirrelly.slimbrowser.ui

import android.app.Presentation
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.view.Surface
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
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
class TrackerCompletionInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java)
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrument.runOnMainSync(action)

    @Test fun completionConfirmationStaysOnItsDisplayAndOnlyAcceptWritesStatus() {
        lateinit var anchor: FrameLayout
        lateinit var cleanup: () -> Unit
        lateinit var dialog: AlertDialog
        var completions = 0
        var current = true
        val saved = TrackedAnime(42, "Fixture Show", 12, 12, "watching", 2026)
        main {
            val activity = rule.activity
            val texture = SurfaceTexture(0).apply { setDefaultBufferSize(800, 600) }
            val surface = Surface(texture)
            val manager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val display = manager.createVirtualDisplay("Tracker completion", 800, 600, 160, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
            val presentation = Presentation(activity, display.display, R.style.Theme_SlimBrowser)
            anchor = FrameLayout(presentation.context)
            presentation.setContentView(anchor)
            presentation.show()
            cleanup = { presentation.dismiss(); display.release(); surface.release(); texture.release() }
        }
        try {
            instrument.waitForIdleSync()
            main {
                dialog = showTrackerCompletion(anchor, saved, { current }) { completions++ }!!
                assertEquals(anchor.applicationWindowToken, dialog.window!!.attributes.token)
                assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG, dialog.window!!.attributes.type)
                assertEquals(anchor.display.displayId, dialog.window!!.windowManager.defaultDisplay.displayId)
                assertTrue(dialog.findViewById<TextView>(android.R.id.message)!!.text.contains("12/12"))
                assertEquals(0, completions)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            }
            instrument.waitForIdleSync()
            main {
                assertEquals(0, completions)
                dialog = showTrackerCompletion(anchor, saved, { current }) { completions++ }!!
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrument.waitForIdleSync()
            main {
                assertEquals(1, completions)
                dialog = showTrackerCompletion(anchor, saved, { current }) { completions++ }!!
                current = false
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            instrument.waitForIdleSync()
            main { assertEquals(1, completions) }
        } finally { main { cleanup() } }
    }
}
