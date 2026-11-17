package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleBatteryStatus
import com.squirrelly.slimbrowser.ui.bottomscreen.centeredBatteryPopupLeft
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ModuleBatteryHeaderTest {
    @Test fun estimatePopupCentersUntilItWouldCrossEitherEdge() {
        assertEquals(130, centeredBatteryPopupLeft(180, 40, 140, 40, 400))
        assertEquals(40, centeredBatteryPopupLeft(47, 40, 140, 40, 400))
        assertEquals(260, centeredBatteryPopupLeft(342, 40, 140, 40, 400))
    }

    @Test fun compactEstimateOpensBelowThePercentageAndTimesOut() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val status = ModuleBatteryStatus(activity)
        activity.setContentView(status)
        controller.visible()
        try {
            val estimate = "~08h 23m left (observed)".repeat(6)
            field("estimateLabel").set(status, estimate)
            field("percent").set(status, "72%")
            status.widthBudget = status.percentageWidth()
            status.requestLayout()
            status.measure(View.MeasureSpec.makeMeasureSpec(status.widthBudget, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
            assertEquals("72%", status.text.toString())
            assertTrue(status.performClick())
            val popup = field("estimatePopup").get(status) as PopupWindow
            assertTrue(popup.isShowing)
            assertEquals(estimate, (popup.contentView as TextView).text.toString())
            assertEquals("72%", status.text.toString())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertNull(field("estimatePopup").get(status))
        } finally {
            status.stop()
            controller.pause().stop().destroy()
        }
    }

    @Test fun pluggedBatteryReplacesEstimateWithChargingIcon() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val status = ModuleBatteryStatus(activity)
        val update = ModuleBatteryStatus::class.java.getDeclaredMethod("updateStatus").apply { isAccessible = true }
        fun power(value: Int) = Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL, 72)
            .putExtra(BatteryManager.EXTRA_SCALE, 100)
            .putExtra(BatteryManager.EXTRA_PLUGGED, value)
        try {
            field("batteryReading").set(status, power(BatteryManager.BATTERY_PLUGGED_USB))
            update.invoke(status)
            assertNotNull(status.compoundDrawablesRelative[2])
            assertNull(field("estimateLabel").get(status))
            assertEquals(activity.getString(R.string.bottom_screen_battery_plugged, "72%"), status.contentDescription)
            field("batteryReading").set(status, power(0))
            update.invoke(status)
            assertNull(status.compoundDrawablesRelative[2])
        } finally {
            status.stop()
            controller.pause().stop().destroy()
        }
    }

    private fun field(name: String) =
        ModuleBatteryStatus::class.java.getDeclaredField(name).apply { isAccessible = true }
}
