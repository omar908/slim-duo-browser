package com.squirrelly.slimbrowser.ui

import android.graphics.Color
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleDialogContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ModuleDialogThemeTest {
    @Test @Config(qualifiers = "notnight") fun lightModeDialogsHaveReadableCustomContent() = checkTheme()
    @Test @Config(qualifiers = "night") fun darkModeDialogsHaveReadableCustomContent() = checkTheme()
    private fun checkTheme() {
        val host = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val context = moduleDialogContext(host.get())
            val text = TextView(context).apply { text = "Saved page action" }
            assertEquals(Color.WHITE, text.currentTextColor)
            val color = android.util.TypedValue()
            assertTrue(context.theme.resolveAttribute(com.google.android.material.R.attr.colorSurface, color, true))
            assertEquals(Color.BLACK, color.data)
            val dialog = moduleAlertBuilder(context).setTitle("Actions").setView(text)
                .setPositiveButton("Save", null).setNegativeButton("Cancel", null).show()
            assertNotEquals(Color.BLACK, dialog.getButton(-1).currentTextColor)
            assertNotEquals(Color.BLACK, dialog.getButton(-2).currentTextColor)
            dialog.dismiss()
        } finally { host.pause().stop().destroy() }
    }
}
