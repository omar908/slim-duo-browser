package com.squirrelly.slimbrowser.ui.bottomscreen

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.squirrelly.slimbrowser.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Explicit, memory-only recovery for the main browser; never used by Browse. */
internal class PlaybackResumeRecovery(private val currentView: () -> WebView?) {
    data class Review(val view: WebView, val url: String, val generation: Long,
                      val documents: List<JSONObject>, val identity: String)
    private data class Scan(val view: WebView, val url: String, val generation: Long, val nonce: String,
                            val reports: MutableList<JSONObject>, val complete: (Review?) -> Unit)
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(null)
        private set
    private val handler = Handler(Looper.getMainLooper())
    private var scan: Scan? = null
    private var generation = 0L
    private var resetScript: ScriptHandler? = null
    private var pending: JSONObject? = null
    private var resetView: WebView? = null
    private var resetUrl: String? = null
    private val remaining = mutableSetOf<String>()
    private val finishScan = Runnable { finishScan() }
    private val expire = Runnable { cancel(R.string.playback_fix_timeout) }

    fun install(view: WebView) {
        if (!supported()) return
        val source = source(view)
        WebViewCompat.addWebMessageListener(view, "slimResumeRecovery", setOf("*")) { web, payload, origin, main, _ ->
            if (web !== currentView() || !web.settings.javaScriptEnabled || origin.scheme !in listOf("https", "http"))
                return@addWebMessageListener
            val raw = payload.data ?: return@addWebMessageListener
            if (raw.length > 32768) return@addWebMessageListener
            val data = runCatching { JSONObject(raw) }.getOrNull() ?: return@addWebMessageListener
            val active = scan
            if (data.optString("op") == "inspection" && active != null && active.view === web &&
                data.optString("nonce") == active.nonce && active.reports.size < 32) {
                val report = data.optJSONObject("report") ?: return@addWebMessageListener
                if (report.optString("origin") != origin.toString() || !sameOrigin(report.optString("href"), origin.toString()))
                    return@addWebMessageListener
                report.put("main", main)
                active.reports += report
            }
            val plan = pending
            if (plan != null && resetView === web && data.optString("nonce") == plan.optString("nonce")) {
                val href = data.optString("href")
                if (!sameOrigin(href, origin.toString()) || href !in remaining) return@addWebMessageListener
                if (data.optString("op") == "failed") cancel(R.string.playback_fix_failed)
                else if (data.optString("op") == "applied") {
                    remaining.remove(href)
                    if (remaining.isEmpty()) cancel(R.string.playback_fix_done)
                    else {
                        // Retire each acknowledged document immediately, including the top page.
                        val docs = plan.getJSONArray("documents")
                        plan.put("documents", JSONArray((0 until docs.length()).map { docs.getJSONObject(it) }
                            .filter { it.getString("href") in remaining }))
                        replaceResetScript(web, plan)
                    }
                }
            }
        }
        WebViewCompat.addDocumentStartJavaScript(view, "($source)(null,true);", setOf("*"))
    }

    fun onPageStarted(view: WebView, url: String?) {
        generation++
        scan?.let {
            scan = null; handler.removeCallbacks(finishScan); busy = false
            message = R.string.playback_fix_changed; it.complete(null)
        }
        if (pending != null && (view !== resetView || url != resetUrl)) cancel(R.string.playback_fix_changed)
    }

    fun inspect(complete: (Review?) -> Unit) {
        if (busy) return
        val view = currentView()
        if (!supported() || view == null || !view.settings.javaScriptEnabled || Uri.parse(view.url.orEmpty()).scheme !in listOf("http", "https")) {
            message = R.string.playback_fix_unavailable; complete(null); return
        }
        busy = true
        message = R.string.playback_fix_inspecting
        val active = Scan(view, view.url.orEmpty(), generation, UUID.randomUUID().toString(), mutableListOf(), complete)
        scan = active
        view.evaluateJavascript("(${source(view)})(null).request('${active.nonce}');", null)
        handler.postDelayed(finishScan, 1000)
    }

    private fun finishScan() {
        val active = scan ?: return
        scan = null
        busy = false
        if (active.view !== currentView() || active.url != active.view.url || active.generation != generation) {
            message = R.string.playback_fix_changed; active.complete(null); return
        }
        val reports = active.reports
        val videos = reports.filter { it.optJSONObject("video") != null }
        val playing = videos.filter { it.getJSONObject("video").optBoolean("playing") }
        val selected = if (playing.size == 1) playing.single() else if (playing.isEmpty() && videos.size == 1) videos.single() else null
        if (selected == null || reports.any { it.optBoolean("main") && it.optBoolean("invalid") } ||
            reports.count { it.optString("href") == selected.optString("href") } != 1) {
            message = R.string.playback_fix_ambiguous; active.complete(null); return
        }
        if (!selected.optBoolean("supported")) {
            message = R.string.playback_fix_unsupported; active.complete(null); return
        }
        val documents = mutableListOf<JSONObject>()
        if ((selected.optJSONArray("ops")?.length() ?: 0) > 0) documents += selected
        reports.filter { it.optBoolean("main") && it.optString("link") == selected.optString("href") &&
            (it.optJSONArray("ops")?.length() ?: 0) > 0 }.forEach { documents += it }
        if (documents.isEmpty()) {
            message = R.string.playback_fix_no_resume; active.complete(null); return
        }
        // Include the selected media identity even when only its companion has saved data.
        val identity = selected.optString("href") + "|" + selected.getJSONObject("video").optString("identity") +
            documents.joinToString { it.optString("href") + it.optJSONArray("ops")?.toString().orEmpty() }
        message = null
        active.complete(Review(active.view, active.url, active.generation, documents, identity))
    }

    fun reset(review: Review) {
        if (review.view !== currentView() || review.url != review.view.url || generation != review.generation) {
            message = R.string.playback_fix_changed; return
        }
        // Reinspect after confirmation: positions may advance, but video/record identities must agree.
        inspect { fresh ->
            if (fresh == null) return@inspect
            if (fresh.identity != review.identity || fresh.generation != review.generation) {
                message = R.string.playback_fix_changed; return@inspect
            }
            val plan = JSONObject().put("nonce", UUID.randomUUID().toString())
                .put("documents", JSONArray(fresh.documents))
            runCatching { replaceResetScript(fresh.view, plan) }.onFailure {
                cancel(R.string.playback_fix_failed); return@inspect
            }
            pending = plan
            resetView = fresh.view
            resetUrl = fresh.url
            remaining.clear()
            fresh.documents.forEach { remaining += it.getString("href") }
            busy = true
            message = R.string.playback_fix_waiting
            handler.postDelayed(expire, 120_000)
            fresh.view.reload()
        }
    }

    fun cancel(status: Int? = null) {
        val active = scan
        scan = null
        handler.removeCallbacks(finishScan)
        handler.removeCallbacks(expire)
        resetScript?.remove(); resetScript = null
        pending = null; resetView = null; resetUrl = null; remaining.clear()
        busy = false; message = status
        active?.complete?.invoke(null)
    }

    private fun replaceResetScript(view: WebView, plan: JSONObject) {
        val next = WebViewCompat.addDocumentStartJavaScript(view, "(${source(view)})($plan);",
            (0 until plan.getJSONArray("documents").length()).map {
                plan.getJSONArray("documents").getJSONObject(it).getString("origin")
            }.toSet())
        resetScript?.remove(); resetScript = next
    }

    private fun source(view: WebView) = view.context.assets.open("playback_resume.js").bufferedReader().use { it.readText() }
    private fun supported() = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
        WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    private fun sameOrigin(href: String, origin: String): Boolean = runCatching {
        val url = Uri.parse(href); val other = Uri.parse(origin)
        url.scheme in listOf("http", "https") && url.scheme == other.scheme && url.host == other.host && url.port == other.port
    }.getOrDefault(false)
}
