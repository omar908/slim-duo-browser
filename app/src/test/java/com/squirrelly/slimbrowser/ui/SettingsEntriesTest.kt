package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.squirrelly.slimbrowser.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsEntriesTest {
    @Test fun sharedHeaderPreferencesLiveInModulesRatherThanScreenSettings() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            fun descendants(view: View): List<View> = listOf(view) + if (view is ViewGroup)
                (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
            fun shown(text: String) = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .any { it.isShown && it.text.toString() == text }
            assertTrue(shown("Appearance & screens"))
            activity.findViewById<View>(R.id.settings_group_screens).performClick()
            assertFalse(shown("Clock")); assertFalse(shown("Battery"))
            activity.findViewById<View>(R.id.settings_category_back).performClick()
            activity.findViewById<View>(R.id.settings_group_modules).performClick()
            assertTrue(shown("Shared header"))
            assertTrue(shown("Clock")); assertTrue(shown("Battery"))
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun redirectHelpBelongsToRedirectEntryAndThemeRemainsReachable() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.findViewById<View>(R.id.settings_group_blocking).performClick()
            val queue = activity.findViewById<View>(R.id.switchQueueNavigation)
            val images = activity.findViewById<View>(R.id.switchBlockImages)
            val entry = queue.parent as ViewGroup
            assertTrue(entry.getChildAt(1) is TextView)
            assertEquals(activity.getString(R.string.privacy_navigation_help), (entry.getChildAt(1) as TextView).text.toString())
            assertNotSame(entry, images.parent)
            val list = entry.parent as LinearLayout
            assertEquals(LinearLayout.SHOW_DIVIDER_NONE, list.showDividers)
            assertTrue(SettingsEntries.hasSeparator(images.parent as View))
            assertTrue(list.indexOfChild(entry) < list.indexOfChild(images.parent as View))
            activity.findViewById<View>(R.id.settings_category_back).performClick()
            activity.findViewById<View>(R.id.settings_group_screens).performClick()
            activity.findViewById<View>(R.id.settings_appearance_header).performClick()
            assertTrue(activity.findViewById<View>(R.id.btnTheme).isShown)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun spinnerLabelAndCollapsedSectionsRetainTheirGroupingAndVisibility() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val list = LinearLayout(context)
        val label = TextView(context).apply { text = "Refresh" }
        val spinner = Spinner(context)
        val collapsed = LinearLayout(context).apply { visibility = View.GONE }
        list.addView(label); list.addView(spinner); list.addView(collapsed)
        SettingsEntries.organize(list)
        assertSame(label.parent, spinner.parent)
        assertSame(list, collapsed.parent)
        assertEquals(View.GONE, collapsed.visibility)
        collapsed.visibility = View.VISIBLE
        assertEquals(View.VISIBLE, collapsed.visibility)
    }

    @Test fun linesSeparatePreferencesButNotOutlinedActionsOrHeadings() {
        val context = SettingsUi.context(ApplicationProvider.getApplicationContext<Context>())
        val list = LinearLayout(context)
        val first = com.google.android.material.switchmaterial.SwitchMaterial(context)
        val help = TextView(context).apply { text = "Help" }
        val second = com.google.android.material.switchmaterial.SwitchMaterial(context)
        val action = com.google.android.material.button.MaterialButton(context)
        val heading = TextView(context).apply { androidx.core.view.ViewCompat.setAccessibilityHeading(this, true) }
        val third = com.google.android.material.switchmaterial.SwitchMaterial(context)
        listOf(first, help, second, action, heading, third).forEach(list::addView)
        SettingsEntries.organize(list)
        assertSame(first.parent, help.parent)
        assertFalse(SettingsEntries.hasSeparator(first.parent as View))
        assertTrue(SettingsEntries.hasSeparator(second.parent as View))
        assertFalse(SettingsEntries.hasSeparator(action.parent as View))
        assertFalse(SettingsEntries.hasSeparator(heading.parent as View))
        assertFalse(SettingsEntries.hasSeparator(third.parent as View))
    }
}
