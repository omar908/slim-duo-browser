package com.squirrelly.slimbrowser.ui

import android.content.Intent
import android.os.Bundle

internal fun putExternalMediaHeaders(intent: Intent, headers: Map<String, String>) {
    val bundle = Bundle()
    val mxHeaders = ArrayList<String>(headers.size * 2)
    for ((name, value) in headers) {
        bundle.putString(name, value)
        mxHeaders.add(name)
        mxHeaders.add(value)
    }
    intent.putExtra("android.media.intent.extra.HTTP_HEADERS", bundle)
    // MX Player reads alternating header names and values from a String[].
    intent.putExtra("headers", mxHeaders.toTypedArray())
    headers["Cookie"]?.let { intent.putExtra("cookies", it) }
    headers["User-Agent"]?.let { intent.putExtra("user-agent", it) }
}

internal fun mediaRequestContext(requestHeaders: Map<String, String>): Map<String, String> =
    buildMap {
        for (name in listOf("Referer", "Origin")) {
            requestHeaders.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
                ?.let { put(name, it.value) }
        }
    }

internal fun canOpenMediaInBrowser(url: String, detected: Boolean): Boolean {
    if (detected) return false
    val extension = android.net.Uri.parse(url).lastPathSegment?.substringAfterLast('.', "")?.lowercase()
    return extension in setOf("mp4", "m4v", "webm", "3gp")
}
