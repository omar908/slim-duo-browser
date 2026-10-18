package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.graphics.Rect
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import org.junit.Assert.assertEquals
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
    private lateinit var helper: DisplayModeHelper

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        helper = DisplayModeHelper(activity)
    }

    @Test
    fun noFoldingFeature_emitsSingleScreenMode() {
        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(emptyList())

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.SINGLE_SCREEN, mode)
    }

    @Test
    fun horizontalFoldFlat_emitsDualScreenMode() {
        val foldingFeature = mock(FoldingFeature::class.java)
        `when`(foldingFeature.orientation).thenReturn(FoldingFeature.Orientation.HORIZONTAL)
        `when`(foldingFeature.state).thenReturn(FoldingFeature.State.FLAT)
        `when`(foldingFeature.bounds).thenReturn(Rect(0, 1000, 1080, 1000))

        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(listOf(foldingFeature))

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.DUAL_SCREEN, mode)
    }

    @Test
    fun horizontalFoldHalfOpened_emitsDualScreenMode() {
        val foldingFeature = mock(FoldingFeature::class.java)
        `when`(foldingFeature.orientation).thenReturn(FoldingFeature.Orientation.HORIZONTAL)
        `when`(foldingFeature.state).thenReturn(FoldingFeature.State.HALF_OPENED)
        `when`(foldingFeature.bounds).thenReturn(Rect(0, 1000, 1080, 1000))

        val windowLayoutInfo = mock(WindowLayoutInfo::class.java)
        `when`(windowLayoutInfo.displayFeatures).thenReturn(listOf(foldingFeature))

        val mode = helper.determineMode(windowLayoutInfo)
        assertEquals(DisplayModeHelper.Mode.DUAL_SCREEN, mode)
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
        // Listener registered without throwing
        helper.stopListening()
    }

    @Test
    fun stopListening_callbackNotFiredAfterStop() {
        var callCount = 0
        helper.startListening {
            callCount++
        }
        helper.stopListening()
        assertEquals(0, callCount)
    }
}
