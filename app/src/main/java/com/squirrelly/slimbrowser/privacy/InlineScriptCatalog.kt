package com.squirrelly.slimbrowser.privacy

import android.webkit.WebView
import org.json.JSONObject
import org.json.JSONTokener
import java.security.MessageDigest
import android.util.Base64

typealias InlineScriptScanner = ((InlineScriptCatalog?) -> Unit) -> Unit

object InlineScriptHash {
    fun of(source: String): String = "sha256-" + Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    fun valid(value: String): Boolean = try {
        value.startsWith("sha256-") && value.length == 51 &&
            Base64.decode(value.substring(7), Base64.DEFAULT).let { it.size == 32 && Base64.encodeToString(it, Base64.NO_WRAP) == value.substring(7) }
    } catch (_: IllegalArgumentException) { false }
}

enum class InlineScriptHint { REQUESTS, STORAGE, DOM_ACCESS, EVENT_HOOKS, DYNAMIC_CODE, ANALYTICS_MARKERS, FRAMEWORK_MARKERS }

/** Local keyword indicators, not a JavaScript parser, behavioral proof or blocking recommendation. */
object InlineScriptHints {
    private val patterns = linkedMapOf(
        InlineScriptHint.REQUESTS to Regex("\\b(?:fetch|XMLHttpRequest|WebSocket|EventSource|sendBeacon)\\s*\\("),
        InlineScriptHint.STORAGE to Regex("\\b(?:localStorage|sessionStorage|indexedDB)\\b|\\bdocument\\s*\\.\\s*cookie\\b"),
        InlineScriptHint.DOM_ACCESS to Regex("\\b(?:document\\s*\\.\\s*(?:querySelector(?:All)?|getElementById|createElement)|innerHTML|outerHTML|appendChild|removeChild)\\b"),
        InlineScriptHint.EVENT_HOOKS to Regex("\\b(?:addEventListener|removeEventListener)\\s*\\(|\\.\\s*on(?:load|click|touchmove|message)\\s*="),
        InlineScriptHint.DYNAMIC_CODE to Regex("\\beval\\s*\\(|\\bnew\\s+Function\\s*\\("),
        InlineScriptHint.ANALYTICS_MARKERS to Regex("\\b(?:gtag|fbq|_paq)\\b|\\bdataLayer\\s*\\.\\s*push\\b"),
        InlineScriptHint.FRAMEWORK_MARKERS to Regex("\\b(?:__NEXT_DATA__|__NUXT__|webpackChunk[a-zA-Z0-9_]*|webpackJsonp)\\b")
    )
    fun inspect(source: String): Set<InlineScriptHint> = patterns.filterValues { it.containsMatchIn(source) }.keys.toSet()
}

data class InlineScriptEntry(val hash: String, val characters: Int, val preview: String, val copies: Int,
                             val hints: Set<InlineScriptHint> = emptySet())
data class InlineScriptCatalog(val entries: List<InlineScriptEntry>, val omitted: Int) {
    companion object {
        /** Raw source is bounded and discarded after hashing; only a bounded in-memory preview remains. */
        fun parse(raw: String?): InlineScriptCatalog? = try {
            require(raw != null && raw.length <= 1_800_000)
            val encoded = requireNotNull(JSONTokener(raw).nextValue() as? String)
            val source = JSONObject(encoded)
            val scripts = source.getJSONArray("scripts")
            require(scripts.length() <= 64)
            val grouped = linkedMapOf<String, InlineScriptEntry>()
            var total = 0
            repeat(scripts.length()) { index ->
                val text = scripts.getString(index)
                require(text.length <= 65_536)
                total += text.length; require(total <= 262_144)
                val hash = InlineScriptHash.of(text)
                val old = grouped[hash]
                grouped[hash] = old?.copy(copies = old.copies + 1) ?: InlineScriptEntry(hash, text.length,
                    text.take(2_048).replace(Regex("[\\p{Cntrl}&&[^\\n\\t]]"), " "), 1, InlineScriptHints.inspect(text))
            }
            InlineScriptCatalog(grouped.values.toList(), source.optInt("omitted").coerceIn(0, 100_000))
        } catch (_: Exception) { null }

        fun scan(view: WebView, complete: (InlineScriptCatalog?) -> Unit) {
            val url = view.url
            if (SiteKey.fromUrl(url.orEmpty()) == null || !view.settings.javaScriptEnabled) { complete(null); return }
            try {
                view.evaluateJavascript("""(function(){
                    if(window!==window.top)return null;
                    const scripts=[];let total=0,omitted=0;
                    for(const s of document.scripts){
                      if(s.hasAttribute('src'))continue;
                      const type=(s.getAttribute('type')||'').trim().toLowerCase();
                      if(!['','module','text/javascript','application/javascript','text/ecmascript','application/ecmascript'].includes(type))continue;
                      const text=s.textContent||'';if(!text.trim())continue;
                      if(scripts.length>=64||text.length>65536||total+text.length>262144){omitted++;continue;}
                      scripts.push(text);total+=text.length;
                    }
                    return JSON.stringify({scripts,omitted});
                })()""".trimIndent()) { raw -> complete(if (view.url == url) parse(raw) else null) }
            } catch (_: RuntimeException) { complete(null) }
        }
    }
}
