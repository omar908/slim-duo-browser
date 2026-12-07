package com.squirrelly.slimbrowser.ui

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** Per-document fullscreen compatibility, including cross-origin player frames. */
internal class FullscreenVideoInputRepair(private val view: WebView) : AutoCloseable {
    private val source = view.context.assets.open("fullscreen_video_input.js").bufferedReader().use { it.readText() }
    private var registration: ScriptHandler? = null
    private var closed = false

    init {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            registration = WebViewCompat.addDocumentStartJavaScript(view, source, setOf("*"))
        }
    }

    /** Also covers existing documents and older providers without document-start support. */
    fun synchronize() {
        if (!closed && view.settings.javaScriptEnabled) view.evaluateJavascript(source, null)
    }

    override fun close() {
        if (closed) return
        closed = true
        registration?.remove()
        registration = null
        if (view.settings.javaScriptEnabled) view.evaluateJavascript("window.__slimFullscreenVideoInput?.close();", null)
    }
}
