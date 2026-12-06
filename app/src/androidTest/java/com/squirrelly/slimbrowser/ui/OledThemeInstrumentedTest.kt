package com.squirrelly.slimbrowser.ui

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OledThemeInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java)
    @Test fun accentPickerUpdatesInPlaceWithoutRecreatingTheBrowser() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = rule.activity
        val original = OledTheme.selected(activity)
        val before = OledTheme.preferences(activity).all.toMap()
        val target = if (original == OledTheme.Accent.GREEN) OledTheme.Accent.PURPLE else OledTheme.Accent.GREEN
        try {
            instrumentation.runOnMainSync {
                activity.findViewById<View>(R.id.btnPanelSettings).performClick()
            }
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.settings_group_screens))
                .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.settings_appearance_header))
                .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.btnTheme))
                .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
            val automation = instrumentation.uiAutomation
            fun find(node: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
                if (node.isVisibleToUser && node.text?.toString() == target.label) return node
                for (index in 0 until node.childCount) node.getChild(index)?.let { find(it)?.let { found -> return found } }
                return null
            }
            val deadline = android.os.SystemClock.uptimeMillis() + 10_000
            var clicked = false
            while (!clicked && android.os.SystemClock.uptimeMillis() < deadline) {
                if (!OledTheme.isCustom(activity) && OledTheme.selected(activity) == target) { clicked = true; break }
                val node = automation.rootInActiveWindow?.let(::find)
                if (node != null) {
                    // Popup ListView rows don't advertise ACTION_CLICK on this Android image.
                    val bounds = android.graphics.Rect().also(node::getBoundsInScreen)
                    val downTime = android.os.SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), action,
                            bounds.exactCenterX(), bounds.exactCenterY(), 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
                        automation.injectInputEvent(event, true)
                        event.recycle()
                    }
                    instrumentation.waitForIdleSync()
                    clicked = !OledTheme.isCustom(activity) && OledTheme.selected(activity) == target
                }
                if (!clicked) Thread.sleep(50)
            }
            if (!clicked) {
                val dump = StringBuilder()
                fun describe(node: android.view.accessibility.AccessibilityNodeInfo) {
                    dump.appendLine("${node.className}: ${node.text} / ${node.contentDescription}; clickable=${node.isClickable}; visible=${node.isVisibleToUser}")
                    for (index in 0 until node.childCount) node.getChild(index)?.let(::describe)
                }
                automation.rootInActiveWindow?.let(::describe)
                java.io.File(activity.cacheDir, "oled-picker-failure.txt").writeText(dump.toString())
                automation.takeScreenshot()?.let { bitmap -> java.io.File(activity.cacheDir, "oled-picker-failure.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
            }
            assertTrue("Accent should be selectable", clicked)
            instrumentation.waitForIdleSync()
            assertEquals(target, OledTheme.selected(activity))
            assertFalse(activity.isDestroyed)
            assertFalse(activity.isFinishing)
            assertSame(activity, rule.activity)
        } finally { instrumentation.runOnMainSync {
            val prefs = OledTheme.preferences(activity)
            prefs.edit().clear().apply()
            prefs.edit().apply { before.forEach { (key, value) -> if (value is String) putString(key, value) } }.commit()
        } }
    }
}
