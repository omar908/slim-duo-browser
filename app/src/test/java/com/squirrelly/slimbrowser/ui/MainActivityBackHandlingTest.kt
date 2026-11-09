package com.squirrelly.slimbrowser.ui

import android.view.View
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.squirrelly.slimbrowser.R

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivityBackHandlingTest {

    @Test
    fun backPress_whenNavigatorVisible_collapsesNavigator() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { activity ->
            val panel = activity.findViewById<View>(R.id.linkNavigatorPanel)
            val coordinator = activity.findViewById<View>(R.id.navigatorCoordinator)
            val btnLinks = activity.findViewById<View>(R.id.btnPanelLinks)

            // Open navigator
            btnLinks.performClick()
            val field = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
            val sheet = field.get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            assertTrue("Single-screen tools should open in the shared module sheet", sheet.isShowing)

            // Press system back
            activity.onBackPressedDispatcher.onBackPressed()

            // Verify coordinator & panel collapsed/hidden
            val isStillVisible = panel.visibility == View.VISIBLE && coordinator.visibility == View.VISIBLE
            assertFalse("Navigator should be collapsed after pressing back", isStillVisible)
            assertFalse("Back must dismiss the module sheet", sheet.isShowing)
        }
        scenario.close()
    }
}
