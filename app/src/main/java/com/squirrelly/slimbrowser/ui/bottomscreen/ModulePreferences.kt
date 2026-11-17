package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import org.json.JSONArray

internal class ModulePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("bottom_screen_modules", Context.MODE_PRIVATE)

    var defaultModule: String
        get() = prefs.getString("default_module", LinkNavigatorModule.ID) ?: LinkNavigatorModule.ID
        set(value) { prefs.edit().putString("default_module", value).apply() }

    fun orderedIds(registered: List<String>): List<String> {
        val saved = runCatching {
            val json = JSONArray(prefs.getString("module_order", "[]"))
            List(json.length()) { json.optString(it) }
        }.getOrDefault(emptyList())
        return (saved.filter { it in registered } + registered).distinct()
    }

    fun saveOrder(ids: List<String>) {
        prefs.edit().putString("module_order", JSONArray(ids).toString()).apply()
    }

    var pinnedModules: Set<String>
        get() = prefs.getStringSet("pinned_modules", emptySet()).orEmpty().toSet()
        set(value) { prefs.edit().putStringSet("pinned_modules", value.toSet()).apply() }
}
