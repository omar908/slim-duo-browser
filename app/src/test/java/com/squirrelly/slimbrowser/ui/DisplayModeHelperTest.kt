package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DisplayModeHelperTest {

    private lateinit var activity: Activity
    private lateinit var displayManager: DisplayManager
    private lateinit var helper: DisplayModeHelper

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        displayManager = mock(DisplayManager::class.java)
        `when`(displayManager.displays).thenReturn(emptyArray())
        helper = DisplayModeHelper(activity, displayManager = displayManager)
    }

    @Test
    fun noFoldingFeature_noSecondaryDisplay_emitsSingleScreenMode() {
        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(emptyList())

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.SINGLE_SCREEN, mode)
    }

    @Test
    fun secondaryDisplayPresent_emitsSecondaryDisplayMode() {
        val defaultDisplay = mock(Display::class.java)
        `when`(defaultDisplay.displayId).thenReturn(Display.DEFAULT_DISPLAY)

        val secondaryDisplay = mock(Display::class.java)
        `when`(secondaryDisplay.displayId).thenReturn(1) // AYN Thor secondary display ID

        `when`(displayManager.displays).thenReturn(arrayOf(defaultDisplay, secondaryDisplay))

        val retrievedSecondary = helper.getSecondaryDisplay()
        assertNotNull(retrievedSecondary)
        assertEquals(1, retrievedSecondary?.displayId)

        val mode = helper.determineMode(null)
        assertEquals(DisplayModeHelper.Mode.SECONDARY_DISPLAY, mode)
    }

    @Test
    fun secondaryDisplayPresent_takesPrecedenceOverFoldable() {
        val secondaryDisplay = mock(Display::class.java)
        `when`(secondaryDisplay.displayId).thenReturn(2)
        `when`(displayManager.displays).thenReturn(arrayOf(secondaryDisplay))

        val foldingFeature = mock(FoldingFeature::class.java)
        `when`(foldingFeature.orientation).thenReturn(FoldingFeature.Orientation.HORIZONTAL)
        `when`(foldingFeature.state).thenReturn(FoldingFeature.State.FLAT)

        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(listOf(foldingFeature))

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.SECONDARY_DISPLAY, mode)
    }

    @Test
    fun noSecondaryDisplay_returnsNullSecondaryDisplay() {
        val defaultDisplay = mock(Display::class.java)
        `when`(defaultDisplay.displayId).thenReturn(Display.DEFAULT_DISPLAY)
        `when`(displayManager.displays).thenReturn(arrayOf(defaultDisplay))

        assertNull(helper.getSecondaryDisplay())
    }

    @Test
    fun horizontalFoldFlat_emitsFoldableDualScreenMode() {
        val foldingFeature = mock(FoldingFeature::class.java)
        `when`(foldingFeature.orientation).thenReturn(FoldingFeature.Orientation.HORIZONTAL)
        `when`(foldingFeature.state).thenReturn(FoldingFeature.State.FLAT)
        `when`(foldingFeature.bounds).thenReturn(Rect(0, 1000, 1080, 1000))

        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(listOf(foldingFeature))

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.FOLDABLE_DUAL_SCREEN, mode)
    }

    @Test
    fun horizontalFoldHalfOpened_emitsFoldableDualScreenMode() {
        val foldingFeature = mock(FoldingFeature::class.java)
        `when`(foldingFeature.orientation).thenReturn(FoldingFeature.Orientation.HORIZONTAL)
        `when`(foldingFeature.state).thenReturn(FoldingFeature.State.HALF_OPENED)
        `when`(foldingFeature.bounds).thenReturn(Rect(0, 1000, 1080, 1000))

        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(listOf(foldingFeature))

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.FOLDABLE_DUAL_SCREEN, mode)
    }

    @Test
    fun verticalFold_emitsSingleScreenMode() {
        val foldingFeature = mock(FoldingFeature::class.java)
        `when`(foldingFeature.orientation).thenReturn(FoldingFeature.Orientation.VERTICAL)
        `when`(foldingFeature.state).thenReturn(FoldingFeature.State.FLAT)

        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(listOf(foldingFeature))

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.SINGLE_SCREEN, mode)
    }

    @Test
    fun modeChangeCallback_firedOnLayoutInfoChange() {
        var observedMode: DisplayModeHelper.Mode? = null
        helper.startListening { mode ->
            observedMode = mode
        }
        assertEquals(DisplayModeHelper.Mode.SINGLE_SCREEN, observedMode)
        helper.stopListening()
    }

    @Test
    fun queuedDisplayEventsCannotReviveStoppedOrReplacedListener() {
        var oldCalls = 0
        helper.startListening { oldCalls++ }
        val field = DisplayModeHelper::class.java.getDeclaredField("displayListener").apply { isAccessible = true }
        val oldListener = field.get(helper) as DisplayManager.DisplayListener
        helper.stopListening()
        oldListener.onDisplayRemoved(1)
        assertEquals(1, oldCalls)

        var newCalls = 0
        helper.startListening { newCalls++ }
        val secondary = mock(Display::class.java)
        `when`(secondary.displayId).thenReturn(1)
        `when`(displayManager.displays).thenReturn(arrayOf(secondary))
        oldListener.onDisplayAdded(1)
        oldListener.onDisplayChanged(1)
        assertEquals(1, oldCalls)
        assertEquals(1, newCalls)
        (field.get(helper) as DisplayManager.DisplayListener).onDisplayAdded(1)
        assertEquals(2, newCalls)
        helper.stopListening()
    }

    @Test
    fun stopListening_cancelsJobAndUnregistersListener() {
        var callCount = 0
        helper.startListening {
            callCount++
        }
        assertEquals(1, callCount) // Delivered initial mode
        helper.stopListening()

        // Calling stopListening again is safe and idempotent
        helper.stopListening()
        assertEquals(1, callCount)
    }
}
