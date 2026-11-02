package com.squirrelly.slimbrowser.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.squirrelly.slimbrowser.data.BrowserContentCache
import com.squirrelly.slimbrowser.data.ExtractedLink

sealed class NavigatorItem {
    data class Header(val title: String) : NavigatorItem()
    data class LinkRow(val link: ExtractedLink) : NavigatorItem()
}

class LinkNavigatorViewModel : ViewModel() {

    private val _displayItems = MutableLiveData<List<NavigatorItem>>(emptyList())
    val displayItems: LiveData<List<NavigatorItem>> = _displayItems

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _navigateTo = MutableLiveData<String?>()
    val navigateTo: LiveData<String?> = _navigateTo

    private var allLinks: List<ExtractedLink> = emptyList()
    private var currentQuery: String = ""
    val query: String get() = currentQuery

    fun loadFromCache() {
        loadLinks(BrowserContentCache.snapshot())
    }

    fun loadLinks(raw: List<ExtractedLink>) {
        // Deduplicate by href (first occurrence wins).
        allLinks = raw.distinctBy { it.href }
        applyFilter()
    }

    fun setQuery(query: String) {
        currentQuery = query.trim()
        applyFilter()
    }

    fun onLinkTapped(link: ExtractedLink) {
        _navigateTo.value = link.href
    }

    fun onNavigationHandled() {
        _navigateTo.value = null
    }

    fun setLoading(loading: Boolean) {
        _isLoading.value = loading
    }

    private fun applyFilter() {
        if (allLinks.isEmpty()) {
            _displayItems.value = emptyList()
            return
        }

        if (currentQuery.isEmpty()) {
            // Grouped by section
            val grouped = allLinks.groupBy { it.section ?: "General" }
            val items = mutableListOf<NavigatorItem>()
            for ((section, links) in grouped) {
                items.add(NavigatorItem.Header(section))
                for (link in links) {
                    items.add(NavigatorItem.LinkRow(link))
                }
            }
            _displayItems.value = items
        } else {
            // Flat filtered list matching text or href (case-insensitive)
            val filtered = allLinks.filter {
                it.text.contains(currentQuery, ignoreCase = true) ||
                it.href.contains(currentQuery, ignoreCase = true)
            }
            _displayItems.value = filtered.map { NavigatorItem.LinkRow(it) }
        }
    }
}
