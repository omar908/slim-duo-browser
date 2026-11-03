package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** WebView does not expose a reliable resource type. Leave ambiguous requests unknown. */
object FilterRequestClassifier {
    fun classify(url: String, mainFrame: Boolean, headers: Map<String, String>): FilterResourceType {
        if (mainFrame) return FilterResourceType.DOCUMENT
        val destination = headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Dest", true) }?.value
        val explicit = when (destination?.lowercase()) {
            "script", "worker", "sharedworker", "serviceworker" -> FilterResourceType.SCRIPT
            "iframe", "frame" -> FilterResourceType.FRAME
            "font" -> FilterResourceType.FONT
            "audio", "video", "track" -> FilterResourceType.MEDIA
            "image" -> FilterResourceType.IMAGE
            "style" -> FilterResourceType.STYLESHEET
            else -> null
        }
        if (explicit != null) return explicit
        if (destination == "" && headers.entries.any { it.key.equals("Sec-Fetch-Mode", true) && it.value in setOf("cors", "same-origin") })
            return FilterResourceType.XMLHTTPREQUEST
        if (headers.entries.any { it.key.equals("X-Requested-With", true) && it.value.equals("XMLHttpRequest", true) })
            return FilterResourceType.XMLHTTPREQUEST
        val path = url.toHttpUrlOrNull()?.encodedPath ?: return FilterResourceType.UNKNOWN
        return when (path.substringAfterLast('.').lowercase()) {
            "js", "mjs" -> FilterResourceType.SCRIPT
            "css" -> FilterResourceType.STYLESHEET
            "woff", "woff2", "ttf", "otf" -> FilterResourceType.FONT
            "mp4", "webm", "mp3", "m4a", "m3u8", "mpd", "ts", "vtt" -> FilterResourceType.MEDIA
            "png", "jpg", "jpeg", "gif", "webp", "svg", "avif", "ico" -> FilterResourceType.IMAGE
            else -> FilterResourceType.UNKNOWN
        }
    }
}
