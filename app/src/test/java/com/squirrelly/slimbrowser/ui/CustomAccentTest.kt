package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CustomAccentTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    @Test fun hexParsingAndFormattingAreStrictOpaqueAndCaseIndependent() {
        assertEquals(Color.rgb(0xAA,0xBB,0xCC), OledTheme.parseHex(" #aBc "))
        assertEquals(Color.rgb(0x12,0x34,0x56), OledTheme.parseHex("123456"))
        assertEquals("#123456", OledTheme.hex(Color.rgb(0x12,0x34,0x56)))
        listOf("", "#12", "#1234", "#12345678", "red", "#GGGGGG").forEach { assertNull(OledTheme.parseHex(it)) }
    }
    @Test fun customPalettePreservesInputAndProvidesReadableStatesAcrossTheColorSpace() {
        val preferences = OledTheme.preferences(context)
        val original = preferences.all.toMap()
        try {
            for (hue in 0..330 step 30) for (value in listOf(0f, 0.05f, 0.3f, 0.7f, 1f)) {
                val raw = Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.9f, value))
                OledTheme.selectCustom(context, raw)
                assertTrue(OledTheme.isCustom(context))
                assertEquals(raw, OledTheme.customColor(context))
                val palette = OledTheme.palette(context)
                assertTrue(ColorUtils.calculateContrast(palette.ink, Color.BLACK) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(palette.ink, palette.container) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(Color.WHITE, palette.container) >= 4.5)
            }
            OledTheme.select(context, OledTheme.Accent.GREEN)
            assertFalse(OledTheme.isCustom(context))
            assertEquals(OledTheme.Accent.GREEN.ink, OledTheme.palette(context).ink)
        } finally {
            preferences.edit().clear().apply()
            preferences.edit().apply { original.forEach { (key, value) -> if (value is String) putString(key, value) } }.commit()
        }
    }
    @Test fun draftHexAndHueStaySyncedWithoutSavingOrLosingAnInvalidPartialEdit() {
        val before = OledTheme.preferences(context).all.toMap()
        val editor = CustomAccentEditor(SettingsUi.context(context), Color.RED)
        editor.hex.setText("#00FF00")
        assertEquals(Color.GREEN, editor.value())
        assertEquals(120, editor.hue.progress)
        editor.hex.setText("")
        assertNull(editor.value()); assertEquals("", editor.hex.text.toString())
        editor.hex.setText("#0000FF")
        assertEquals(Color.BLUE, editor.value()); assertEquals(240, editor.hue.progress)
        val square = editor.getChildAt(0)
        square.measure(android.view.View.MeasureSpec.makeMeasureSpec(200, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(100, android.view.View.MeasureSpec.EXACTLY))
        square.layout(0, 0, 200, 100)
        val event = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 150f, 25f, 0)
        assertTrue(square.dispatchTouchEvent(event)); event.recycle()
        assertEquals(OledTheme.hex(Color.HSVToColor(floatArrayOf(240f, 0.75f, 0.75f))), editor.hex.text.toString())
        assertEquals(before, OledTheme.preferences(context).all)
    }
}
