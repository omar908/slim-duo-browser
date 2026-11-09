package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.PlaybackScrubGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackScrubGestureTest {
    @Test fun changingPrecisionKeepsTheSelectedTimeAndSlowsHorizontalMovement() {
        val gesture = PlaybackScrubGesture(0.2f, 10f, 32f)
        gesture.move(0.4f, 10f)
        assertEquals(0.4f, gesture.position, 0.0001f)
        gesture.move(0.45f, 45f)
        assertTrue(gesture.fine)
        assertEquals(0.4f, gesture.position, 0.0001f)
        gesture.move(0.65f, 40f)
        assertTrue(gesture.fine)
        assertEquals(0.42f, gesture.position, 0.0001f)
        gesture.move(0.67f, 20f)
        assertFalse(gesture.fine)
        assertEquals(0.42f, gesture.position, 0.0001f)
        gesture.move(0.77f, 20f)
        assertEquals(0.52f, gesture.position, 0.0001f)
    }

    @Test fun scrubStaysInsideTheTimeline() {
        val gesture = PlaybackScrubGesture(0.9f, 0f, 32f)
        gesture.move(1.2f, 0f)
        assertEquals(1f, gesture.position, 0f)
        gesture.move(-0.2f, 0f)
        assertEquals(0f, gesture.position, 0f)
    }
}
