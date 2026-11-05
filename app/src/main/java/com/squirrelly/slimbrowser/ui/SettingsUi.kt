package com.squirrelly.slimbrowser.ui

import android.content.Context
import androidx.appcompat.view.ContextThemeWrapper
import com.squirrelly.slimbrowser.R

/** Local DayNight palette; does not change the browser page or Links styling. */
internal object SettingsUi {
    fun context(base: Context): Context = ContextThemeWrapper(base, R.style.ThemeOverlay_SlimBrowser_Settings)
}
