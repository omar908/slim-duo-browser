package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context

internal class ModulePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("bottom_screen_modules", Context.MODE_PRIVATE)

    var defaultModule: String
        get() = prefs.getString("default_module", LinkNavigatorModule.ID) ?: LinkNavigatorModule.ID
        set(value) { prefs.edit().putString("default_module", value).apply() }
}
