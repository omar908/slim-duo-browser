package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.google.android.material.switchmaterial.SwitchMaterial
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.BrowserPrivacy
import com.squirrelly.slimbrowser.network.StartupUpdateChecks
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StartupUpdateUiTest {
    private fun reset() = StartupUpdateChecks.preferences(ApplicationProvider.getApplicationContext<Context>()).edit().clear().commit()
    private fun findButton(view: View, label: String): Button? {
        if (view is Button && view.text.toString() == label) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) findButton(view.getChildAt(index), label)?.let { return it }
        return null
    }

    @Test fun toggleIsInAboutPersistsWithoutRequestingPageReloadAndManualCheckStillWorks() {
        reset()
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<View>(R.id.settings_group_troubleshooting).performClick()
            val profile = BrowserPrivacy.profile(activity, false)
            val revision = profile.revision
            val toggle = activity.findViewById<SwitchMaterial>(R.id.update_startup_toggle)
            assertTrue(toggle.isShown); assertTrue(toggle.isChecked); assertTrue(toggle.isEnabled)
            toggle.performClick()
            assertFalse(StartupUpdateChecks.preferences(activity).getBoolean(StartupUpdateChecks.ENABLED, true))
            assertEquals(revision, profile.revision)
            val manual = findButton(activity.window.decorView, activity.getString(R.string.update_check))!!
            assertTrue(manual.isEnabled)
            manual.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue((ShadowDialog.getLatestDialog() as AlertDialog).isShowing)
        } finally { controller.pause().stop().destroy() }
        val reopened = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try { assertFalse(reopened.get().findViewById<SwitchMaterial>(R.id.update_startup_toggle).isChecked) }
        finally { reopened.pause().stop().destroy() }
    }

    @Test fun privateSettingsShowTheAppPreferenceReadOnlyAndKeepManualCheckAvailable() {
        reset()
        val controller = Robolectric.buildActivity(IncognitoSettingsActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<View>(R.id.settings_group_troubleshooting).performClick()
            val toggle = activity.findViewById<SwitchMaterial>(R.id.update_startup_toggle)
            assertTrue(toggle.isChecked); assertFalse(toggle.isEnabled)
            toggle.isChecked = false
            assertFalse(StartupUpdateChecks.preferences(activity).contains(StartupUpdateChecks.ENABLED))
            assertTrue(findButton(activity.window.decorView, activity.getString(R.string.update_check))!!.isEnabled)
        } finally { controller.pause().stop().destroy() }
    }
}
