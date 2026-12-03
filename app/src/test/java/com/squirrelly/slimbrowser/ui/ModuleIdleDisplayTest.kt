package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleDisplayPreferences
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleIdleDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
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
    @Test fun playbackDefersIdleAndWakeInvalidatesAnOutstandingIdleCheck() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val preferences = ModuleDisplayPreferences(activity)
        preferences.primaryIdleOverride = 5
        var reply: ((Boolean) -> Unit)? = null
        val display = ModuleIdleDisplay(activity, View(activity), primary = true, checkIdle = { reply = it })
        activity.setContentView(display)
        controller.visible()
        val main = shadowOf(Looper.getMainLooper())
        try {
            main.idleFor(Duration.ofSeconds(5))
            reply!!(false) // Confirmed playing: keep the screen visible and recheck later.
            assertEquals(View.GONE, display.getChildAt(1).visibility)
            main.idleFor(Duration.ofSeconds(5))
            val oldReply = reply!!
            display.wake() // New playback/input activity while an asynchronous check is pending.
            oldReply(true)
            assertEquals(View.GONE, display.getChildAt(1).visibility)
            main.idleFor(Duration.ofSeconds(5))
            reply!!(true) // Paused playback can idle again after a fresh timeout.
            assertEquals(View.VISIBLE, display.getChildAt(1).visibility)
        } finally {
            preferences.idle.edit().clear().commit()
            controller.pause().stop().destroy()
        }
    }

    @Test fun primaryScreenUsesPlaybackStateForInlineAndFullscreenVideo() {
        assertFalse(allowsPrimaryIdleDuringVideo(paused = false, fullscreen = false))
        assertFalse(allowsPrimaryIdleDuringVideo(paused = false, fullscreen = true))
        assertTrue(allowsPrimaryIdleDuringVideo(paused = true, fullscreen = true))
        assertTrue(allowsPrimaryIdleDuringVideo(paused = null, fullscreen = false))
        assertFalse(allowsPrimaryIdleDuringVideo(paused = null, fullscreen = true))
    }

    @Test fun mainAndBottomUseIndependentActivityAndTimeouts() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val preferences = ModuleDisplayPreferences(activity)
        preferences.idleSeconds = 5
        assertFalse(preferences.idleDuringPlayback)
        preferences.idleDuringPlayback = true
        assertTrue(ModuleDisplayPreferences(activity).idleDuringPlayback)
        assertEquals(5, preferences.primaryIdleSeconds)
        preferences.primaryIdleOverride = 10
        assertEquals(10, preferences.primaryIdleSeconds)
        val bottom = ModuleIdleDisplay(activity, View(activity))
        val primary = ModuleIdleDisplay(activity, View(activity), primary = true)
        activity.setContentView(android.widget.FrameLayout(activity).apply {
            addView(primary)
            addView(bottom)
        })
        controller.visible()
        val main = shadowOf(Looper.getMainLooper())
        try {
            main.idleFor(Duration.ofSeconds(4))
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(0, 0, action, 12f, 12f, 0)
                try { primary.trackTouch(event) } finally { event.recycle() }
            }
            main.idleFor(Duration.ofSeconds(1))
            assertEquals(View.VISIBLE, bottom.getChildAt(1).visibility)
            assertEquals(View.GONE, primary.getChildAt(1).visibility)
            main.idleFor(Duration.ofSeconds(4))
            bottom.wake()
            main.idleFor(Duration.ofSeconds(5))
            assertEquals(View.VISIBLE, primary.getChildAt(1).visibility)
            preferences.primaryIdleOverride = ModuleDisplayPreferences.FOLLOW_BOTTOM
            assertEquals(5, preferences.primaryIdleSeconds)
        } finally {
            preferences.idle.edit().clear().commit()
            controller.pause().stop().destroy()
        }
    }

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
