package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Navigation queuing is distinct from ad filtering and never intercepts embedded-frame loads. */
object BrowserNavigationPolicy {
    private val searchHosts = setOf("google.com", "bing.com", "yahoo.com", "duckduckgo.com")
    fun shouldQueue(url: String, currentUrl: String?, isMainFrame: Boolean, hasGesture: Boolean, enabled: Boolean): Boolean {
        if (!enabled || !isMainFrame || hasGesture) return false
        val host = url.toHttpUrlOrNull()?.host?.let { ResourceHost.from(it)?.value } ?: return false
        val current = currentUrl?.toHttpUrlOrNull()?.host?.let { ResourceHost.from(it)?.value }
        fun search(value: String?) = value != null && searchHosts.any { value == it || value.endsWith(".$it") }
        return host != current && !search(host) && !search(current)
    }
}
