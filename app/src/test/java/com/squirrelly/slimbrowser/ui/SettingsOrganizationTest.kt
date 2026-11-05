package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.BrowserPrivacy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsOrganizationTest {
    @Test fun categoriesExposeExistingControlsWithoutChangingPolicy() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val profile = BrowserPrivacy.profile(activity, false)
            val before = profile.store.snapshot
            val sections = listOf(
                Triple(R.id.settings_browsing_header, R.id.settings_browsing_body, R.id.switchQueueNavigation),
                Triple(R.id.settings_adblock_header, R.id.settings_adblock_body, R.id.switchEnableAdBlock),
                Triple(R.id.settings_scripts_header, R.id.settings_scripts_body, R.id.btnNoScriptDefaults),
                Triple(R.id.settings_sites_header, R.id.settings_sites_body, R.id.btnSavedSitePolicies),
                Triple(R.id.settings_appearance_header, R.id.settings_appearance_body, R.id.radioGroupTheme),
                Triple(R.id.settings_dns_header, R.id.settings_dns_body, R.id.btnChangeDns),
                Triple(R.id.settings_storage_header, R.id.settings_storage_body, R.id.btnClearHistory),
                Triple(R.id.settings_diagnostics_header, R.id.settings_diagnostics_body, R.id.tvRequestDiagnostics)
            )
            sections.forEach { (header, body, control) ->
                val content = activity.findViewById<View>(body)
                assertEquals(View.GONE, content.visibility)
                activity.findViewById<View>(header).performClick()
                assertEquals(View.VISIBLE, content.visibility)
                assertNotNull(content.findViewById<View>(control))
                activity.findViewById<View>(header).performClick()
                assertEquals(View.GONE, content.visibility)
            }
            assertEquals(before, profile.store.snapshot)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun lightAndDarkSettingsTextHasReadableContrast() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        for (mode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val configuration = Configuration(base.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
            }
            val themed = SettingsUi.context(base.createConfigurationContext(configuration))
            val surface = ContextCompat.getColor(themed, R.color.settings_surface)
            for (text in listOf(R.color.settings_on_surface, R.color.settings_secondary, R.color.settings_disabled)) {
                assertTrue("Text color $text must remain readable in mode $mode",
                    ColorUtils.calculateContrast(ContextCompat.getColor(themed, text), surface) >= 4.5)
            }
            assertTrue(ColorUtils.calculateContrast(ContextCompat.getColor(themed, R.color.settings_on_accent),
                ContextCompat.getColor(themed, R.color.settings_accent)) >= 4.5)
        }
    }
}
