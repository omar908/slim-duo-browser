package com.squirrelly.slimbrowser.data

import android.content.Context
import com.google.gson.Gson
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
    private var prefsSuffix = ""
    var currentTabIndex = 0
        private set

    fun setStorageSuffix(suffix: String) {
        prefsSuffix = suffix
    }

    fun getTabs(): List<Tab> = tabs.toList()

    fun getCurrentTab(): Tab? {
        if (tabs.isEmpty()) return null
        if (currentTabIndex in tabs.indices) {
            return tabs[currentTabIndex]
        }
        return null
    }

    fun addTab(url: String, title: String = "New Tab", select: Boolean = true) {
        val newTab = Tab(url = url, title = title)
        tabs.add(newTab)
        if (select || tabs.size == 1) currentTabIndex = tabs.lastIndex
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
        
        // If all closed, ensure at least one new tab
        if (tabs.isEmpty()) {
            addTab("https://www.google.com", "New Tab")
        }
    }

    fun updateCurrentTab(url: String, title: String?) {
        val tab = getCurrentTab() ?: return
        tab.url = url
        
        if (title.isNullOrBlank()) return
        
        val isUrlLike = title.startsWith("http") || title.startsWith("file:") || title == "about:blank"
        val isCurrentPlaceholder = tab.title == "New Tab" || tab.title == "about:blank" || tab.title.isEmpty()
        
        if (!isUrlLike || isCurrentPlaceholder) {
            tab.title = title
        }
    }

    fun saveState(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME + prefsSuffix, Context.MODE_PRIVATE)
        val json = Gson().toJson(tabs)
        prefs.edit()
            .putString(KEY_TABS, json)
            .putInt(KEY_CURRENT_INDEX, currentTabIndex)
            .apply()
    }

    fun restoreState(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME + prefsSuffix, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_TABS, null)
        val index = prefs.getInt(KEY_CURRENT_INDEX, 0)

        tabs.clear()
        if (json != null) {
            try {
                // A concrete array class survives R8 without anonymous generic signatures.
                // Its JSON representation is identical to the previously stored List<Tab>.
                val savedTabs = Gson().fromJson(json, Array<Tab>::class.java)
                tabs.addAll(savedTabs)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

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
