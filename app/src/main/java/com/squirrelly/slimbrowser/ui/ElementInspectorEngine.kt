package com.squirrelly.slimbrowser.ui

import android.graphics.RectF
import android.webkit.WebView
import com.squirrelly.slimbrowser.privacy.SiteKey
import com.squirrelly.slimbrowser.privacy.SavedHideRule
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID

/** Sanitized page-reported structure, never page text, form values or raw HTML. */
data class ElementInspectorReport(val message: String, val diagnostic: JSONObject, val bounds: RectF?,
                                  val hasSelection: Boolean, val protected: Boolean, val edits: Int,
                                  val hideCandidate: SavedHideRule? = null, val canParent: Boolean = false,
                                  val canPrevious: Boolean = false, val savedRevealed: Boolean = false, val hasSavedActions: Boolean = false) {
    fun copyText() = "Temporary element inspector (page-reported structure)\n" + diagnostic.toString(2)
    fun selectionSummary(): String? = diagnostic.optJSONObject("selected")?.let { selected ->
        val tag = selected.optString("tag").takeIf { it.isNotEmpty() } ?: return@let null
        buildString {
            append('<').append(tag)
            selected.optString("id").takeIf { it.isNotEmpty() }?.let { append(" id=\"").append(it).append('"') }
            val classes = selected.optJSONArray("classes")
            val names = (0 until minOf(3, classes?.length() ?: 0)).mapNotNull { classes?.optString(it)?.takeIf(String::isNotEmpty) }
            if (names.isNotEmpty()) append(" class=\"").append(names.joinToString(" ")).append('"')
            append('>')
        }
    }
    companion object {
        fun parse(raw: String?, origin: String): ElementInspectorReport? { return try {
            require(raw != null && raw.length <= 32_768)
            val value = JSONTokener(raw).nextValue() as? String ?: return null
            val source = JSONObject(value)
            if (!source.optBoolean("ok")) return null
            fun clean(value: String, max: Int = 64) = value.replace(Regex("[^a-zA-Z0-9_-]"), "").take(max)
            fun structure(input: JSONObject): JSONObject {
                val out = JSONObject().put("tag", clean(input.optString("tag"))).put("id", clean(input.optString("id")))
                val classes = input.optJSONArray("classes") ?: JSONArray()
                out.put("classes", JSONArray((0 until minOf(12, classes.length())).map { clean(classes.optString(it)) }))
                val style = JSONObject()
                for (key in listOf("display", "visibility", "position", "zIndex", "pointerEvents", "overflowX", "overflowY", "touchAction")) {
                    input.optJSONObject("style")?.let { style.put(key, it.optString(key).replace(Regex("[^a-zA-Z0-9_. -]"), "").take(64)) }
                }
                if (style.length() > 0) out.put("style", style)
                input.optJSONObject("rect")?.let { rect ->
                    val safe = JSONObject()
                    for (key in listOf("x", "y", "width", "height")) safe.put(key, rect.optDouble(key, 0.0).takeIf { it.isFinite() }?.coerceIn(-1e7, 1e7) ?: 0.0)
                    out.put("rect", safe)
                }
                for (key in listOf("inert", "iframe", "nativeDialog", "openShadow")) out.put(key, input.optBoolean(key))
                return out
            }
            fun structures(key: String, limit: Int): JSONArray {
                val array = source.optJSONArray(key) ?: JSONArray()
                return JSONArray((0 until minOf(limit, array.length())).mapNotNull { array.optJSONObject(it)?.let(::structure) })
            }
            val selection = source.optJSONObject("selected")
            val diagnostic = JSONObject().put("origin", origin).put("selected", selection?.let(::structure) ?: JSONObject.NULL)
                .put("ancestors", structures("ancestors", 6)).put("roots", structures("roots", 2))
            val message = source.optString("message").replace(Regex("[\\p{Cntrl}]"), " ").take(400)
            val bounds = source.optJSONObject("bounds")?.let {
                val values = listOf("left", "top", "right", "bottom").map { key -> it.optDouble(key, Double.NaN) }
                if (values.all { n -> n.isFinite() } && values[2] > values[0] && values[3] > values[1])
                    RectF(values[0].toFloat().coerceIn(-2f, 3f), values[1].toFloat().coerceIn(-2f, 3f),
                        values[2].toFloat().coerceIn(-2f, 3f), values[3].toFloat().coerceIn(-2f, 3f)) else null
            }
            ElementInspectorReport(message, diagnostic, bounds, selection != null, source.optBoolean("protected", true),
                source.optInt("edits").coerceIn(0, 32), SavedHideRule.from(source.optJSONArray("hideCandidate")),
                source.optBoolean("canParent"),source.optBoolean("canPrevious"),source.optBoolean("savedRevealed"),source.optBoolean("hasSavedActions"))
        } catch (_: Exception) { null } }
    }
}

/** One top-document session. No JavaScript interface, persistent rules or navigation interception. */
class ElementInspectorEngine(private val view: WebView) : AutoCloseable {
    enum class Action(val command: String) { STATUS("status"), PICK("pick"), PARENT("parent"), PREVIOUS("previous"), REVEAL("reveal"), HIDE("hide"), REPAIR("repair"), UNDO("undo") }
    private val token = UUID.randomUUID().toString()
    private val url = view.url
    private val origin = url?.let(SiteKey::fromUrl)?.origin
    private var closed = false
    private var epoch = 0
    fun start(result: (ElementInspectorReport?) -> Unit) {
        if (origin == null || !view.settings.javaScriptEnabled) { result(null); return }
        val source = view.context.assets.open("element_inspector.js").bufferedReader().use { it.readText() }
        execute("window.__slimElementInspector=($source)(${JSONObject.quote(token)});" + command(Action.STATUS), result)
    }
    fun perform(action: Action, x: Float = 0f, y: Float = 0f, result: (ElementInspectorReport?) -> Unit) {
        execute(command(action, x, y), result)
    }
    private fun command(action: Action, x: Float = 0f, y: Float = 0f): String {
        val args = JSONObject().put("x", x.toDouble().coerceIn(0.0, 1.0)).put("y", y.toDouble().coerceIn(0.0, 1.0))
        return "return JSON.stringify(window.__slimElementInspector?.run(${JSONObject.quote(token)},${JSONObject.quote(action.command)},$args));"
    }
    private fun execute(body: String, result: (ElementInspectorReport?) -> Unit) {
        if (closed || view.url != url) { result(null); return }
        val run = ++epoch
        try {
            view.evaluateJavascript("(function(){try{$body}catch(e){return null;}})()") { raw ->
                if (!closed && run == epoch) result(if (view.url == url) ElementInspectorReport.parse(raw, origin.orEmpty()) else null)
            }
        } catch (_: RuntimeException) { if (!closed && run == epoch) result(null) }
    }
    override fun close() {
        if (closed) return
        closed = true; epoch++
        try {
            view.evaluateJavascript("window.__slimElementInspector?.run(${JSONObject.quote(token)},'close',{});", null)
        } catch (_: RuntimeException) { /* Renderer/window may already be gone. Nothing is persisted. */ }
    }
}
