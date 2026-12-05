package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import com.google.android.material.switchmaterial.SwitchMaterial
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Contracts independent of category names or nesting. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsShortcutContractTest {
    private fun all(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    @Test fun batteryLongPressAndCentralDisplayEditorShareSavedPreferences() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        val activity = controller.get()
        val preferences = ModuleDisplayPreferences(activity)
        val originalInterval = preferences.refreshSeconds
        val originalPositive = preferences.positiveCurrent
        val originalSeconds = preferences.clockSeconds
        val originalMethod = preferences.method
        val status = ModuleBatteryStatus(activity)
        try {
            status.performLongClick()
            val field = ModuleBatteryStatus::class.java.getDeclaredField("refreshMenu").apply { isAccessible = true }
            val menu = (field.get(status) as PopupMenu).menu
            assertTrue(menu.performIdentifierAction(10, 0))
            assertEquals(10, ModuleDisplayPreferences(activity).refreshSeconds)
            activity.findViewById<View>(R.id.btnModuleDisplay).performClick()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val views = all(dialog.window!!.decorView)
            val refresh = views.filterIsInstance<Spinner>().first { it.contentDescription == activity.getString(R.string.settings_module_battery_refresh) }
            assertEquals(activity.getString(R.string.bottom_screen_battery_refresh_interval, 10), refresh.selectedItem.toString())
            refresh.setSelection(ModuleDisplayPreferences.refreshOptions.indexOf(5))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(5, preferences.refreshSeconds)
            views.filterIsInstance<android.widget.Button>().first { it.text.toString().startsWith("Advanced") }.performClick()
            views.filterIsInstance<Spinner>().first { it.contentDescription == activity.getString(R.string.bottom_screen_battery_method) }
                .setSelection(BatteryEstimateMethod.entries.indexOf(BatteryEstimateMethod.LIVE))
            views.filterIsInstance<SwitchMaterial>().first { it.text == activity.getString(R.string.bottom_screen_battery_accept_positive) }
                .isChecked = !originalPositive
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(BatteryEstimateMethod.LIVE, preferences.method)
            assertEquals(!originalPositive, preferences.positiveCurrent)
            views.filterIsInstance<SwitchMaterial>().first { it.text == activity.getString(R.string.bottom_screen_clock_seconds) }.isChecked = !originalSeconds
            assertEquals(!originalSeconds, preferences.clockSeconds)
            dialog.dismiss()
            status.performLongClick()
            val updated = (field.get(status) as PopupMenu).menu
            assertTrue(updated.findItem(5).isChecked)
            val methods = (0 until updated.size()).map { updated.getItem(it) }.first { it.hasSubMenu() }.subMenu!!
            assertTrue((0 until methods.size()).map { methods.getItem(it) }
                .first { it.title == activity.getString(BatteryEstimateMethod.LIVE.labelRes()) }.isChecked)
        } finally {
            status.stop()
            preferences.refreshSeconds = originalInterval
            preferences.positiveCurrent = originalPositive
            preferences.clockSeconds = originalSeconds
            preferences.method = originalMethod
            controller.pause().stop().destroy()
        }
    }

    @Test fun browsingCategoriesDoNotChangeStoredSettingsOrResetDisplayPreferences() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        val activity = controller.get()
        val preferences = ModuleDisplayPreferences(activity)
        val before = listOf(preferences.clockSeconds, preferences.refreshSeconds, preferences.method,
            preferences.positiveCurrent, preferences.idleSeconds, preferences.primaryIdleOverride, preferences.idleDuringPlayback)
        try {
            SettingsNavigation.groupIds.forEach { id ->
                activity.findViewById<View>(id).performClick()
                assertTrue(activity.findViewById<View>(R.id.settings_category_back).isShown)
                activity.findViewById<View>(R.id.settings_category_back).performClick()
            }
            assertEquals(before, listOf(preferences.clockSeconds, preferences.refreshSeconds, preferences.method,
                preferences.positiveCurrent, preferences.idleSeconds, preferences.primaryIdleOverride, preferences.idleDuringPlayback))
        } finally { controller.pause().stop().destroy() }
    }
}
