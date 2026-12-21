package com.squirrelly.slimbrowser.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Older WebView interception APIs do not expose the request's cookie context. */
internal object ProxyCookiePolicy {
    fun allowsCookies(
        requestUrl: HttpUrl,
        pageUrl: String?,
        isMainFrame: Boolean,
        headers: Map<String, String>
    ): Boolean {
        if (isMainFrame) return true
        val page = pageUrl?.toHttpUrlOrNull() ?: return false
        if (!sameSite(page, requestUrl)) return false

        val fetchSite = headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Site", true) }?.value
        if (fetchSite != null && !fetchSite.equals("same-site", true) &&
            !fetchSite.equals("same-origin", true)) return false

        val referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value
        if (referer != null && referer.toHttpUrlOrNull()?.let { sameSite(it, requestUrl) } != true) return false
        return true
    }

    private fun sameSite(first: HttpUrl, second: HttpUrl): Boolean =
        first.scheme == second.scheme &&
            (first.topPrivateDomain() ?: first.host) == (second.topPrivateDomain() ?: second.host)
}
