package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleDisplayPreferences
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleIdleDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ModuleIdleDisplayTest {
    @Test fun idleKeepsHostAttachedAndConsumesWakeTap() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val preferences = ModuleDisplayPreferences(activity)
        preferences.idleSeconds = 5
        preferences.idleClock = false
        preferences.idleBattery = false
        var clicks = 0
        val host = View(activity).apply { setOnClickListener { clicks++ } }
        val display = ModuleIdleDisplay(activity, host)
        activity.setContentView(display)
        controller.visible()
        try {
            display.onWindowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
            assertEquals(View.VISIBLE, display.getChildAt(1).visibility)
            assertTrue(host.isAttachedToWindow)
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(0, 0, action, 12f, 12f, 0)
                try { assertTrue(display.dispatchTouchEvent(event)) } finally { event.recycle() }
            }
            assertEquals(0, clicks)
            assertEquals(View.GONE, display.getChildAt(1).visibility)
            assertEquals(View.VISIBLE, host.visibility)
            preferences.idleSeconds = 0
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
            assertEquals(View.GONE, display.getChildAt(1).visibility)
        } finally {
            preferences.idle.edit().clear().commit()
            controller.pause().stop().destroy()
        }
    }
}
