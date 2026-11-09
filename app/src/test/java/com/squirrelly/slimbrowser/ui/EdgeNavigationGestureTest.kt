package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.EdgeNavigationGesture.Action
import org.junit.Assert.*
import org.junit.Test

class EdgeNavigationGestureTest {
    private val gesture = EdgeNavigationGesture()
    private fun x(right: Boolean, inward: Float) = if (right) 395f - inward else 5f + inward
    private fun begin(right: Boolean, y: Float = 250f) =
        assertTrue(gesture.begin(x(right, 0f), y, 400f, 30f, 470f))

    @Test fun naturalArcsInBothDirectionsStayBackFromBothEdges() {
        for (right in listOf(false, true)) for (sign in listOf(-1, 1)) {
            begin(right)
            for (distance in 24..144 step 8) {
                val bend = distance * distance / 160f
                val preview = gesture.move(x(right, distance.toFloat()), 250f + sign * bend)!!
                assertEquals(Action.BACK, preview.action)
            }
            assertEquals(Action.BACK, gesture.finish())
        }
    }

    @Test fun continuousRegionsAllowForwardCancelBackWithoutLifting() {
        for (right in listOf(false, true)) for (sign in listOf(-1, 1)) {
            begin(right)
            val start = gesture.move(x(right, 24f), 250f + sign * 10f)!!
            val regions = start.regions
            assertEquals(Action.BACK, start.action)
            assertFalse(start.ready)
            assertFalse(start.cancelArmed)
            assertTrue((regions.forwardEnd - regions.forwardStart) * sign < 0)
            val forwardX = regions.xFromEdge(40f)
            val forwardY = regions.forwardStart + (regions.forwardEnd - regions.forwardStart) * 0.8f
            val selected = gesture.move(forwardX, forwardY)!!
            assertEquals(regions, selected.regions)
            assertEquals(Action.FORWARD, selected.action)
            assertTrue(selected.ready)
            // Cancel is reachable 45 dp inboard, even immediately after Forward.
            assertEquals(Action.CANCEL, gesture.move(regions.xFromEdge(45f), regions.cancelY)!!.action)
            assertEquals(Action.BACK, gesture.move(regions.xFromEdge(75f), regions.cancelY)!!.action)
            assertEquals(Action.FORWARD, gesture.move(forwardX, forwardY)!!.action)
            assertEquals(Action.CANCEL, gesture.move(regions.xFromEdge(45f), regions.cancelY)!!.action)
            assertNull(gesture.finish())
        }
    }

    @Test fun viewportEndsKeepForwardReachableAndCancellationInsidePage() {
        for (right in listOf(false, true)) for (y in listOf(31f, 469f)) {
            begin(right, y)
            val region = gesture.move(x(right, 24f), y)!!.regions
            assertTrue(region.cancelY in 90f..410f)
            assertEquals(if (right) 400f else 0f, region.edgeX)
            val forwardY = region.forwardStart + (region.forwardEnd - region.forwardStart) * 0.8f
            assertEquals(Action.FORWARD, gesture.move(region.xFromEdge(70f), forwardY)!!.action)
            assertEquals(Action.FORWARD, gesture.finish())
        }
    }

    @Test fun interiorVerticalShortAndSystemCancelledTouchesDoNotNavigate() {
        assertFalse(gesture.begin(200f, 250f, 400f, 30f, 470f))
        begin(false)
        assertNull(gesture.move(9f, 282f))
        assertNull(gesture.move(80f, 284f))
        assertNull(gesture.finish())
        begin(false)
        assertFalse(gesture.move(30f, 250f)!!.ready)
        assertNull(gesture.finish())
        begin(true)
        assertTrue(gesture.move(320f, 250f)!!.ready)
        gesture.cancel()
        assertNull(gesture.finish())
    }
}
