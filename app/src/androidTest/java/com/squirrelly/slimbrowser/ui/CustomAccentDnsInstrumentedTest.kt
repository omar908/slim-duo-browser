package com.squirrelly.slimbrowser.ui

import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.action.ViewActions.*
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.NetworkManager
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CustomAccentDnsInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun openSettings() { instrumentation.runOnMainSync { rule.activity.findViewById<View>(R.id.btnPanelSettings).performClick() } }
    private fun find(label: String): AccessibilityNodeInfo? {
        fun scan(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && (node.text?.toString()?.equals(label, true) == true || node.contentDescription?.toString() == label)) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { scan(it)?.let { found -> return found } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::scan)
    }
    private fun node(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) { find(label)?.let { return it }; Thread.sleep(50) }
        throw AssertionError("Missing visible control: $label")
    }
    private fun tap(label: String) {
        val bounds = android.graphics.Rect().also(node(label)::getBoundsInScreen)
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                .apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        instrumentation.waitForIdleSync()
    }
    @Test fun customHexAppliesOnlyOnApplyAndDoesNotRecreateBrowser() {
        val activity = rule.activity
        val preferences = OledTheme.preferences(activity)
        val before = preferences.all.toMap()
        try {
            openSettings()
            onView(withId(R.id.settings_group_screens)).perform(scrollTo(), click())
            onView(withId(R.id.settings_appearance_header)).perform(scrollTo(), click())
            onView(withId(R.id.btnTheme)).perform(scrollTo(), click()); tap("Custom color…")
            val hex = node("Accent hex color")
            assertTrue(hex.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "#123456")
            }))
            instrumentation.waitForIdleSync()
            assertEquals(before, preferences.all)
            tap("Cancel")
            assertEquals(before, preferences.all)
            node("Accent color · "+OledTheme.palette(activity).label+" ▾")
            instrumentation.runOnMainSync {
                val sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }.get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
                sheet.findViewById<View>(R.id.btnTheme)!!.performClick()
            }
            tap("Custom color…")
            assertTrue(node("Accent hex color").performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "#123456")
            }))
            instrumentation.waitForIdleSync(); tap("Apply")
            assertTrue(OledTheme.isCustom(activity)); assertEquals(0xFF123456.toInt(), OledTheme.customColor(activity))
            assertFalse(activity.isDestroyed); assertFalse(activity.isFinishing)
        } finally { instrumentation.runOnMainSync {
            preferences.edit().clear().apply()
            preferences.edit().apply { before.forEach { (key, value) -> if (value is String) putString(key, value) } }.commit()
        } }
    }
    @Test fun dnsSelectionIsInPageAndLaterKeepsTheSavedChoiceWithoutRestart() {
        val activity = rule.activity
        val before = NetworkManager.getSelectedDns(activity)
        val target = if (before.name == "Cloudflare") "Google" else "Cloudflare"
        try {
            openSettings()
            onView(withId(R.id.settings_group_network)).perform(scrollTo(), click())
            onView(withId(R.id.settings_dns_header)).perform(scrollTo(), click())
            tap(target)
            node("DNS settings saved"); tap("Later")
            assertEquals(target, NetworkManager.getSelectedDns(activity).name)
            assertFalse(activity.isFinishing); assertFalse(activity.isDestroyed)
        } finally { instrumentation.runOnMainSync {
            NetworkManager.setSelectedDns(activity, before.name, if (before.name == "Custom") before.url else null)
        } }
    }
}
