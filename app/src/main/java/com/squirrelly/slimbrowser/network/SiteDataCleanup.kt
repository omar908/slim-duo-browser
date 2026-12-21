package com.squirrelly.slimbrowser.network

import android.content.Context
import android.webkit.WebStorage
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.coroutines.resume

internal object SiteDataCleanup {
    fun supportedSite(host: String): String? =
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) siteForHost(host) else null

    fun siteForHost(host: String): String? {
        val url = "https://$host/".toHttpUrlOrNull() ?: return null
        if (!url.host.equals(host.removeSurrounding("[", "]"), ignoreCase = true)) return null
        return url.topPrivateDomain()
    }

    suspend fun clear(context: Context, site: String) {
        require(supportedSite(site) == site)
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { continuation ->
                WebStorageCompat.deleteBrowsingDataForSite(WebStorage.getInstance(), site) {
                    continuation.resume(Unit)
                }
            }
        }
        withContext(Dispatchers.IO) {
            NetworkManager.provideOkHttpClient(context).cache?.let { clearProxyCache(it, site) }
        }
    }

    internal fun clearProxyCache(cache: Cache, site: String) {
        val entries = cache.urls()
        while (entries.hasNext()) {
            if (entries.next().toHttpUrlOrNull()?.site() == site) entries.remove()
        }
    }

    private fun HttpUrl.site(): String = topPrivateDomain() ?: host
}
