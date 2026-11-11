package com.squirrelly.slimbrowser.ui

import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.PlaybackPercentWheel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlaybackPercentWheelTest {
    @Test fun centersBothEndpointsOnFirstMeasureAndAfterResize() {
        val wheel = PlaybackPercentWheel(ApplicationProvider.getApplicationContext(), R.string.playback_brightness) {
            error("Layout and programmatic updates must not change brightness")
        }
        val reel = (wheel.getChildAt(1) as ViewGroup).getChildAt(0) as HorizontalScrollView
        val strip = reel.getChildAt(0) as ViewGroup

        fun layout(width: Int) {
            wheel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            wheel.layout(0, 0, width, wheel.measuredHeight)
        }

        fun assertCentered(step: Int) {
            val item = strip.getChildAt(step + 1)
            val center = item.left + item.width / 2 - reel.scrollX
            assertEquals(reel.width / 2f, center.toFloat(), 1f)
        }

        wheel.value = 20
        layout(431)
        assertCentered(20)
        wheel.value = 0
        assertCentered(0)
        wheel.value = 20
        layout(575)
        assertCentered(20)
    }
}
