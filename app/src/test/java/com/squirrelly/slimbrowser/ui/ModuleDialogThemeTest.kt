package com.squirrelly.slimbrowser.ui

import android.graphics.Color
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleDialogContext
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleSheetDialog
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleContentSheetDialog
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
    @Test @Config(qualifiers = "notnight") fun lightContentSheetsRetainOriginalTheme() = checkContentTheme()
    @Test @Config(qualifiers = "night") fun darkContentSheetsRetainOriginalTheme() = checkContentTheme()
    private fun checkContentTheme() {
        val host = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val context = android.view.ContextThemeWrapper(host.get(), com.squirrelly.slimbrowser.R.style.Theme_SlimBrowser)
            val original = com.google.android.material.bottomsheet.BottomSheetDialog(context)
            val content = moduleContentSheetDialog(context)
            for (attr in listOf(android.R.attr.windowIsFloating, android.R.attr.colorBackground,
                android.R.attr.textColorPrimary, com.google.android.material.R.attr.colorSurface)) {
                val expected = android.util.TypedValue(); val actual = android.util.TypedValue()
                assertTrue(original.context.theme.resolveAttribute(attr, expected, true))
                assertTrue(content.context.theme.resolveAttribute(attr, actual, true))
                assertEquals("Content sheet must retain attribute $attr", expected.data, actual.data)
                assertEquals(expected.resourceId, actual.resourceId)
            }
            original.dismiss(); content.dismiss()
        } finally { host.pause().stop().destroy() }
    }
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
            val sheet = moduleSheetDialog(host.get())
            val content = android.view.LayoutInflater.from(sheet.context)
                .inflate(com.squirrelly.slimbrowser.R.layout.dialog_adblock_sources, null)
            assertEquals(Color.WHITE, content.findViewById<TextView>(com.squirrelly.slimbrowser.R.id.tvAdBlockHeader).currentTextColor)
            assertEquals(0xFFACC7FF.toInt(), content.findViewById<TextView>(com.squirrelly.slimbrowser.R.id.btnAddAdBlockSource).currentTextColor)
            val tertiary = android.util.TypedValue()
            assertTrue(sheet.context.theme.resolveAttribute(android.R.attr.textColorTertiary, tertiary, true))
            val tertiaryColor = if (tertiary.resourceId != 0) sheet.context.getColor(tertiary.resourceId) else tertiary.data
            assertNotEquals(Color.BLACK, tertiaryColor)
            val editor = android.widget.EditText(sheet.context)
            assertEquals(Color.WHITE, editor.currentTextColor)
            assertNotEquals(Color.BLACK, editor.currentHintTextColor)
            sheet.setContentView(content)
            sheet.show()
            val background = android.util.TypedValue()
            assertTrue(sheet.context.theme.resolveAttribute(android.R.attr.colorBackground, background, true))
            assertEquals(Color.BLACK, background.data)
            sheet.dismiss()
        } finally { host.pause().stop().destroy() }
    }
}
