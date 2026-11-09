package com.squirrelly.slimbrowser.ui

import android.app.Activity
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.FoldingFeature as TestFoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.squirrelly.slimbrowser.R
import org.hamcrest.Matchers.not
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DualScreenNavigatorTest {

    @get:Rule(order = 1)
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    // Install the tracker override before Activity creation caches WindowInfoTracker.
    @get:Rule(order = 0)
    val windowInfoRule = WindowLayoutInfoPublisherRule()

    private fun simulateHorizontalFold(activity: Activity) {
        val hinge = TestFoldingFeature(
            activity = activity,
            // Window testing 1.2 computes bounds from the actual Activity dimensions.
            state = FoldingFeature.State.FLAT,
            orientation = FoldingFeature.Orientation.HORIZONTAL
        )
        windowInfoRule.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(hinge)))
    }

    private fun simulateSingleScreen(activity: Activity) {
        windowInfoRule.overrideWindowLayoutInfo(TestWindowLayoutInfo(emptyList()))
    }

    @Test
    fun dualScreen_tapLink_navigatorRemainsVisible() {
        activityRule.scenario.onActivity { activity ->
            simulateHorizontalFold(activity)
        }

        // Open status controls then open links
        activityRule.scenario.onActivity { it.findViewById<android.view.View>(R.id.btnPanelLinks).performClick() }

        onView(withId(R.id.linkNavigatorPanel)).check(matches(isDisplayed()))
    }

    @Test
    fun dualScreen_dragHandlePill_isHidden() {
        activityRule.scenario.onActivity { activity ->
            simulateHorizontalFold(activity)
        }

        activityRule.scenario.onActivity { it.findViewById<android.view.View>(R.id.btnPanelLinks).performClick() }

        onView(withId(R.id.sheetDragHandle)).check(matches(not(isDisplayed())))
    }

    @Test
    fun foldToSingleScreen_navigatorBecomesBottomSheet() {
        activityRule.scenario.onActivity { activity ->
            simulateHorizontalFold(activity)
        }

        activityRule.scenario.onActivity { it.findViewById<android.view.View>(R.id.btnPanelLinks).performClick() }

        // Fold back to single screen
        activityRule.scenario.onActivity { activity ->
            simulateSingleScreen(activity)
        }

        // Panel still responds to close or back
        onView(withId(R.id.btnCloseNavigator)).perform(click())
        onView(withId(R.id.linkNavigatorPanel)).check(matches(not(isDisplayed())))
    }

    @Test
    fun foldToSingleScreen_dragHandlePill_reappears() {
        activityRule.scenario.onActivity { activity ->
            simulateHorizontalFold(activity)
        }

        activityRule.scenario.onActivity { it.findViewById<android.view.View>(R.id.btnPanelLinks).performClick() }

        activityRule.scenario.onActivity { activity ->
            simulateSingleScreen(activity)
        }

        onView(withId(R.id.sheetDragHandle)).check(matches(isDisplayed()))
    }
}
