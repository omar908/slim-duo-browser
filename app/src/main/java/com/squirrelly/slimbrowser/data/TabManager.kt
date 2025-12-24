package com.squirrelly.slimbrowser.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

data class Tab(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "New Tab",
    var url: String = "about:blank"
)

object TabManager {
    private const val PREFS_NAME = "slimbrowser_tabs"
    private const val KEY_TABS = "open_tabs"
    private const val KEY_CURRENT_INDEX = "current_tab_index"

    private val tabs = mutableListOf<Tab>()
    var currentTabIndex = 0
        private set

    fun getTabs(): List<Tab> = tabs.toList()

    fun getCurrentTab(): Tab? {
        if (tabs.isEmpty()) return null
        if (currentTabIndex in tabs.indices) {
            return tabs[currentTabIndex]
        }
        return null
    }

    fun addTab(url: String, title: String = "New Tab") {
        val newTab = Tab(url = url, title = title)
        tabs.add(newTab)
        currentTabIndex = tabs.lastIndex
    }

    fun insertTab(index: Int, tab: Tab) {
        if (index >= 0 && index <= tabs.size) {
            tabs.add(index, tab)
            if (index <= currentTabIndex) currentTabIndex++
        } else {
            tabs.add(tab)
        }
    }

    fun switchTo(index: Int): Tab? {
        if (index in tabs.indices) {
            currentTabIndex = index
            return tabs[index]
        }
        return null
    }

    fun closeTab(index: Int) {
        if (index !in tabs.indices) return

        tabs.removeAt(index)
        
        // Adjust index
        if (currentTabIndex >= index) {
            currentTabIndex = (currentTabIndex - 1).coerceAtLeast(0)
        }
        
        // If all closed, ensure at least one new tab (optional, or handle empty state in UI)
        if (tabs.isEmpty()) {
            addTab("https://www.google.com", "New Tab") // Default
        }
    }

    fun updateCurrentTab(url: String, title: String?) {
        val tab = getCurrentTab() ?: return
        tab.url = url
        
        if (title.isNullOrBlank()) return
        
        // Smart Title Update:
        // Avoid overwriting a good title (e.g. "Google") with a raw URL (e.g. "https://google.com...")
        // which often happens during redirects or video loading.
        
        // Check if the new title looks like a generic URL
        val isUrlLike = title.startsWith("http") || title.startsWith("file:") || title == "about:blank"
        
        // Check if we currently have a "placeholder" title that needs replacing
        val isCurrentPlaceholder = tab.title == "New Tab" || tab.title == "about:blank" || tab.title.isEmpty()
        
        // Update if the new title is "Real" OR if we only have a placeholder
        if (!isUrlLike || isCurrentPlaceholder) {
            tab.title = title
        }
    }

    fun saveState(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = Gson().toJson(tabs)
        prefs.edit()
            .putString(KEY_TABS, json)
            .putInt(KEY_CURRENT_INDEX, currentTabIndex)
            .apply()
    }

    fun restoreState(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_TABS, null)
        val index = prefs.getInt(KEY_CURRENT_INDEX, 0)

        tabs.clear()
        if (json != null) {
            try {
                val type = object : TypeToken<List<Tab>>() {}.type
                val savedTabs: List<Tab> = Gson().fromJson(json, type)
                tabs.addAll(savedTabs)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // Default if restore failed or was empty
        if (tabs.isEmpty()) {
            addTab("https://www.google.com", "New Tab")
        } else {
            currentTabIndex = index.coerceIn(tabs.indices)
        }
    }

    fun clearTabs() {
        tabs.clear()
        currentTabIndex = 0
        addTab("https://www.google.com", "New Tab")
    }
}
