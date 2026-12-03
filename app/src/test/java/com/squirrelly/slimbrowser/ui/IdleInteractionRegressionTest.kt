package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.app.Presentation
import android.hardware.display.DisplayManager
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class IdleInteractionRegressionTest {
    @Test fun moduleToggleWakesCoveredMainScreenOnlyWhenPlaybackIdleIsDisabled() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val preferences = ModuleDisplayPreferences(activity)
        val idle = MainActivity::class.java.getDeclaredField("primaryIdleDisplay").apply { isAccessible = true }
            .get(activity) as ModuleIdleDisplay
        val playback = MainActivity::class.java.getDeclaredField("browserPlayback").apply { isAccessible = true }
            .get(activity) as BrowserPlayback
        val cover = ModuleIdleDisplay::class.java.getDeclaredMethod("displayCover").apply { isAccessible = true }
        try {
            for (allowIdle in listOf(false, true)) {
                preferences.idleDuringPlayback = allowIdle
                cover.invoke(idle)
                assertEquals(View.VISIBLE, idle.getChildAt(1).visibility)
                playback.update(BrowserPlayback.Action.TOGGLE) {}
                assertEquals(if (allowIdle) View.VISIBLE else View.GONE, idle.getChildAt(1).visibility)
            }
        } finally {
            preferences.idle.edit().clear().commit()
            controller.pause().stop().destroy()
        }
    }

    @Test fun extractedKeyboardEditsResetOnlyTheirDisplayAndDoNotKeepItAwakeForever() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_SlimBrowser)
        val preferences = ModuleDisplayPreferences(activity)
        preferences.idleSeconds = 5
        preferences.primaryIdleOverride = 5
        val top = ModuleIdleDisplay(activity, View(activity), primary = true)
        activity.setContentView(top)
        controller.visible()
        val displayId = ShadowDisplayManager.addDisplay("w800dp-h600dp")
        val display = activity.getSystemService(DisplayManager::class.java).getDisplay(displayId)
        val presentation = Presentation(activity, display, R.style.Theme_SlimBrowser)
        val editor = IdleAwareEditText(presentation.context)
        val bottom = ModuleIdleDisplay(presentation.context, editor)
        presentation.setContentView(bottom)
        presentation.show()
        val main = shadowOf(Looper.getMainLooper())
        try {
            editor.requestFocus()
            val connection = editor.onCreateInputConnection(EditorInfo())!!
            main.idleFor(Duration.ofSeconds(4))
            connection.setComposingText("hello", 1)
            main.idleFor(Duration.ofSeconds(2))
            assertEquals("Typing below must not reset the upper timer", View.VISIBLE, top.getChildAt(1).visibility)
            assertEquals(View.GONE, bottom.getChildAt(1).visibility)
            connection.commitText("hello", 1)
            assertEquals("hello", editor.text.toString())
            main.idleFor(Duration.ofSeconds(4))
            connection.deleteSurroundingText(5, 0)
            assertEquals("", editor.text.toString())
            main.idleFor(Duration.ofSeconds(4))
            assertEquals(View.GONE, bottom.getChildAt(1).visibility)
            connection.performEditorAction(EditorInfo.IME_ACTION_DONE)
            main.idleFor(Duration.ofSeconds(4))
            assertEquals(View.GONE, bottom.getChildAt(1).visibility)
            main.idleFor(Duration.ofSeconds(1))
            assertEquals("An open keyboard alone must not prevent idle", View.VISIBLE, bottom.getChildAt(1).visibility)
            connection.commitText("again", 1)
            assertEquals("Editing must also wake an existing cover", View.GONE, bottom.getChildAt(1).visibility)
            assertEquals(View.VISIBLE, top.getChildAt(1).visibility)
            presentation.dismiss()
            // A late reply from a detached editor must not wake any display.
            connection.commitText("late", 1)
            assertEquals(View.VISIBLE, top.getChildAt(1).visibility)
        } finally {
            presentation.dismiss()
            ShadowDisplayManager.removeDisplay(displayId)
            preferences.idle.edit().clear().commit()
            controller.pause().stop().destroy()
        }
    }
}
