package com.squirrelly.slimbrowser.ui

import android.os.Handler
import android.webkit.WebView

/** Read the link destination from WebView, including when the link wraps an image. */
internal fun WebView.onLinkLongPress(onPress: (requestHref: ((String) -> Unit) -> Unit) -> Unit) {
    setOnLongClickListener {
        val type = hitTestResult?.type
        if (type != WebView.HitTestResult.SRC_ANCHOR_TYPE && type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
            return@setOnLongClickListener false
        }
        onPress { onHref ->
            val reply = Handler(android.os.Looper.getMainLooper()) { message ->
                message.data.getString("url")?.let(onHref)
                true
            }
            requestFocusNodeHref(reply.obtainMessage())
        }
        true
    }
}
