package com.squirrelly.slimbrowser.ui

import android.view.View
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.squirrelly.slimbrowser.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivityHeaderLayoutTest {
    @Test
    fun browserStartsBelowMeasuredHeader_withHiddenOrVisibleSystemBars() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<View>(R.id.container)
            val bar = activity.findViewById<View>(R.id.activeStatusBar)
            val header = activity.findViewById<View>(R.id.statusBarHeader)
            val browser = activity.findViewById<View>(R.id.swipeRefreshLayout)
            fun layout() {
                // A second pass applies the margin updated after the header is measured.
                repeat(2) {
                    // Manual layout has no ViewRoot traversal to replay requests made
                    // inside onLayout. Force the next pass to remeasure the browser.
                    root.forceLayout()
                    browser.forceLayout()
                    root.measure(View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, 1200, 800)
                }
            }
            for (topInset in listOf(0, 120, 0)) {
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, topInset, 0, 0))
                    .setVisible(WindowInsetsCompat.Type.systemBars(), topInset > 0)
                    .build()
                ViewCompat.dispatchApplyWindowInsets(bar, insets)
                layout()
                assertTrue("Header must reserve space even with zero system inset", header.height > 0)
                assertTrue("Header height ${header.height} must accommodate inset $topInset", header.height >= topInset)
                assertEquals("Browser must start immediately below app header", bar.top + header.bottom, browser.top)
                assertEquals("Browser must still fit within the screen", root.height, browser.bottom)
            }
            val collapsedTop = browser.top
            activity.findViewById<View>(R.id.expandedControls).visibility = View.VISIBLE
            layout()
            assertEquals("Expanded controls should remain an overlay", collapsedTop, browser.top)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
