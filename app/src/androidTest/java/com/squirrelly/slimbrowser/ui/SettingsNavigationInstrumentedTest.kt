package com.squirrelly.slimbrowser.ui

import android.view.View
import android.widget.TextClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.matcher.ViewMatchers.*
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleDisplayPreferences
import org.hamcrest.Matchers.allOf
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsNavigationInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java)
    @Test fun categoryBackAndClockShortcutShareTheCentralValue() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = rule.activity
        val preferences = ModuleDisplayPreferences(activity)
        val original = preferences.clockSeconds
        lateinit var sheet: BottomSheetDialog
        try {
            instrumentation.runOnMainSync {
                activity.findViewById<View>(R.id.btnPanelSettings).performClick()
                sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }.get(activity) as BottomSheetDialog
            }
            onView(withId(R.id.settings_group_blocking)).perform(waitForViewLayout(fullyVisible = true), click())
            onView(withId(R.id.settings_adblock_header)).perform(waitForViewLayout(), scrollTo(), click())
            androidx.test.espresso.Espresso.pressBack()
            onView(withId(R.id.settings_category_back)).perform(waitForViewLayout(), scrollTo(), click())
            onView(withId(R.id.settings_group_modules)).perform(waitForViewLayout(), scrollTo(), click())
            onView(allOf(withText("Clock"), isDisplayed())).perform(waitForViewLayout(), scrollTo(), click())
            clickWindowText(activity.getString(R.string.bottom_screen_clock_seconds))
            assertEquals(!original, preferences.clockSeconds)
            clickWindowText(activity.getString(android.R.string.ok))
            instrumentation.runOnMainSync {
                fun clock(view: View): TextClock? {
                    if (view is TextClock) return view
                    if (view is android.view.ViewGroup) for (index in 0 until view.childCount) {
                        clock(view.getChildAt(index))?.let { return it }
                    }
                    return null
                }
                assertTrue(clock(sheet.window!!.decorView)!!.performLongClick())
            }
            clickWindowText(activity.getString(R.string.bottom_screen_clock_seconds))
            assertEquals(original, preferences.clockSeconds)
            instrumentation.runOnMainSync {
                sheet.findViewById<View>(R.id.settings_site_tab)!!.performClick()
                assertTrue(sheet.findViewById<View>(R.id.settings_site_content)!!.isShown)
                sheet.findViewById<View>(R.id.settings_global_tab)!!.performClick()
                assertTrue(sheet.findViewById<View>(R.id.settings_global_content)!!.isShown)
            }
        } finally { preferences.clockSeconds = original }
    }

    // Attached secondary-display dialogs aren't always selected by Espresso's default root picker.
    private fun clickWindowText(text: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun find(node: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
            if (node.isVisibleToUser && node.text?.toString()?.equals(text, ignoreCase = true) == true) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { find(it)?.let { found -> return found } }
            return null
        }
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            var target = automation.rootInActiveWindow?.let(::find)
            while (target != null && !target.isClickable) target = target.parent
            if (target?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) == true) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                return
            }
            Thread.sleep(50)
        }
        fail("No clickable text in the focused window: $text")
    }
}
