package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleThemeContext
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleDialogContext
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder
import com.google.android.material.button.MaterialButton
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OledThemeTest {
    private val base = ApplicationProvider.getApplicationContext<Context>()
    private fun attribute(context: Context, id: Int): Int = TypedValue().let { context.theme.resolveAttribute(id, it, true); it.data }

    @Test fun everyAccentSharesNativeColorsAndKeepsBlackSurfacesInBothSystemModes() {
        val original = OledTheme.selected(base)
        try {
            for (accent in OledTheme.Accent.entries) {
                OledTheme.select(base, accent)
                assertEquals(accent, OledTheme.selected(base))
                assertTrue(ColorUtils.calculateContrast(accent.ink, Color.BLACK) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(Color.WHITE, accent.container) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(accent.ink, accent.container) >= 4.5)
                for (mode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                    val configured = base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                    })
                    for (context in listOf(SettingsUi.context(configured), moduleThemeContext(configured), moduleDialogContext(configured))) {
                        assertEquals(accent.ink, attribute(context, com.google.android.material.R.attr.colorPrimary))
                        assertEquals(accent.container, attribute(context, com.google.android.material.R.attr.colorPrimaryContainer))
                        assertEquals(Color.BLACK, attribute(context, com.google.android.material.R.attr.colorSurface))
                    }
                    assertEquals(accent.ink, attribute(moduleAlertBuilder(configured).context, com.google.android.material.R.attr.colorPrimary))
                }
            }
        } finally { OledTheme.select(base, original) }
    }

    @Test fun refreshingNativeActionsPreservesDestructiveAndDisabledStates() {
        val context = SettingsUi.context(base)
        val error = ContextCompat.getColor(context, R.color.settings_error)
        val button = MaterialButton(context).apply { setTextColor(error); isEnabled = false }
        OledTheme.refresh(button)
        assertEquals(error, button.currentTextColor)
        assertFalse(button.isEnabled)
    }

    @Test fun unknownSavedAccentFallsBackWithoutChangingLegacyPreferences() {
        val preferences = OledTheme.preferences(base)
        val original = preferences.getString("accent", null)
        val legacy = base.getSharedPreferences("app_prefs", 0)
        val old = legacy.all.toMap()
        try {
            preferences.edit().putString("accent", "unknown").commit()
            assertEquals(OledTheme.Accent.BLUE, OledTheme.selected(base))
            OledTheme.select(base, OledTheme.Accent.PURPLE)
            assertEquals(old, legacy.all)
        } finally { if (original == null) preferences.edit().remove("accent").commit() else preferences.edit().putString("accent", original).commit() }
    }
}
