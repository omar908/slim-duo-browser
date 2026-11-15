package com.squirrelly.slimbrowser.ui

import android.os.Handler
import android.webkit.WebView

/** Read the link destination from WebView, including when the link wraps an image. */
internal fun WebView.onLinkLongPress(onPress: (requestLink: ((url: String, text: String?) -> Unit) -> Unit) -> Unit) {
    setOnLongClickListener {
        val type = hitTestResult?.type
        if (type != WebView.HitTestResult.SRC_ANCHOR_TYPE && type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
            return@setOnLongClickListener false
        }
        onPress { onHref ->
            val reply = Handler(android.os.Looper.getMainLooper()) { message ->
                val data = message.data
                data.getString("url")?.let { url -> onHref(url, data.getString("title")) }
                true
            }
            requestFocusNodeHref(reply.obtainMessage())
        }
        true
    }
}
