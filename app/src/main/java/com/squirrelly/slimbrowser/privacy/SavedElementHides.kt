package com.squirrelly.slimbrowser.privacy

import android.content.SharedPreferences
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import org.json.JSONArray
import org.json.JSONObject

data class SavedHideRule(val path: List<String>) {
    val label get() = path.joinToString(" › ")
    companion object {
        private val segment = Regex("[a-z][a-z0-9-]{0,31}(?:#[a-zA-Z_][a-zA-Z0-9_-]{0,63}|(?:\\.[a-zA-Z_][a-zA-Z0-9_-]{0,63}){1,4})?")
        fun from(path: List<String>): SavedHideRule? {
            if (path.isEmpty() || path.size > 4 || path.sumOf { it.length } > 512) return null
            if (path.any { text ->
                text.length > 256 || !segment.matches(text) ||
                    text.substringBefore('#').substringBefore('.') in setOf("html", "body", "head", "script", "style", "meta", "link", "main") ||
                    ('#' !in text && '.' !in text && '-' !in text)
            }) return null
            return SavedHideRule(path.toList())
        }
        fun from(array: JSONArray?): SavedHideRule? = array?.let {
            if (it.length() !in 1..4) null else from((0 until it.length()).map { i -> it.opt(i) as? String ?: return null })
        }
    }
}
data class SavedHideSite(val enabled: Boolean = true, val rules: List<SavedHideRule> = emptyList(), val restoreInteraction: Boolean = false)

/** Local exact-origin preferences; incognito inherits once but never writes its edits. */
class SavedElementHides(private val prefs: SharedPreferences, private val privateSession: Boolean) {
    private val sites = mutableMapOf<SiteKey, SavedHideSite>()
    private val listeners = mutableSetOf<() -> Unit>()
    /** Notify consumers after publication, including private-session edits that never touch disk. */
    fun observeChanges(listener: () -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }
    init {
        prefs.all.entries.take(MAX_ORIGINS).forEach { (origin, raw) ->
            val site = SiteKey.fromUrl(origin) ?: return@forEach
            try {
                require(raw is String && raw.length <= 262_144)
                val value = JSONObject(raw)
                require(value.getInt("version") == 1)
                val enabled = requireNotNull(value.get("enabled") as? Boolean)
                val array = value.getJSONArray("rules")
                val restore = if (value.has("restoreInteraction")) requireNotNull(value.get("restoreInteraction") as? Boolean) else false
                require(array.length() in 0..MAX_HIDES_PER_ORIGIN && (array.length() > 0 || restore))
                val rules = (0 until array.length()).map { requireNotNull(SavedHideRule.from(array.getJSONArray(it))) }
                sites[site] = SavedHideSite(enabled, rules.distinct(), restore)
            } catch (_: Exception) { /* A malformed entry never becomes a broad hide. Other origins survive. */ }
        }
    }
    private fun copy(state: SavedHideSite) = state.copy(rules = state.rules.map { SavedHideRule(it.path.toList()) })
    fun snapshot(): Map<SiteKey, SavedHideSite> = sites.mapValues { copy(it.value) }
    fun site(site: SiteKey?) = copy(sites[site] ?: SavedHideSite())
    fun add(site: SiteKey, rule: SavedHideRule) {
        saveActions(site, rule, site(site).restoreInteraction)
    }
    fun saveActions(site: SiteKey, rule: SavedHideRule?, restoreInteraction: Boolean) {
        mergeActions(site, listOfNotNull(rule), restoreInteraction)
    }
    /** Merge a complete preset in one validated write, retaining existing manual rules. */
    fun mergeActions(site: SiteKey, incoming: List<SavedHideRule>, restoreInteraction: Boolean) {
        val safe = incoming.map { requireNotNull(SavedHideRule.from(it.path)) }
        val current = site(site)
        val rules = (current.rules + safe).distinct()
        require(rules.size <= MAX_HIDES_PER_ORIGIN) { "Maximum $MAX_HIDES_PER_ORIGIN saved hides per origin" }
        save(site, SavedHideSite(true, rules, restoreInteraction))
    }
    fun setEnabled(site: SiteKey, enabled: Boolean) { if (site(site).rules.isNotEmpty() || site(site).restoreInteraction) save(site, site(site).copy(enabled = enabled)) }
    fun setRestoreInteraction(site: SiteKey, restore: Boolean) = save(site, site(site).copy(
        enabled = if (restore) true else site(site).enabled, restoreInteraction = restore))
    fun remove(site: SiteKey, rule: SavedHideRule) = save(site, site(site).copy(rules = site(site).rules - rule))
    fun reset(site: SiteKey) = save(site, SavedHideSite())
    private fun save(site: SiteKey, state: SavedHideSite) {
        val empty = state.rules.isEmpty() && !state.restoreInteraction
        val next = sites.toMutableMap().apply { if (empty) remove(site) else put(site, state) }
        require(next.size <= MAX_ORIGINS) { "Maximum $MAX_ORIGINS saved origins" }
        require(encodeActive(next.mapValues { it.value.copy(enabled = true) }).toString().length <= MAX_RULE_DATA) { "Saved hiding rules exceed the document budget" }
        if (!privateSession) {
            val edit = prefs.edit()
            if (empty) edit.remove(site.origin) else edit.putString(site.origin,
                JSONObject().put("version", 1).put("enabled", state.enabled).put("restoreInteraction", state.restoreInteraction)
                    .put("rules", JSONArray(state.rules.map { JSONArray(it.path) })).toString())
            check(edit.commit()) { "Saved hides could not be written" }
        }
        sites.clear(); sites.putAll(next)
        listeners.toList().forEach { listener -> runCatching { listener() } }
    }
    companion object {
        const val MAX_HIDES_PER_ORIGIN = 256
        const val MAX_ORIGINS = 512
        const val MAX_RULE_DATA = 524_288
        fun encodeActive(sites: Map<SiteKey, SavedHideSite>): JSONObject = JSONObject().apply {
            require(sites.size <= MAX_ORIGINS)
            sites.forEach { (site, state) ->
                require(state.rules.size <= MAX_HIDES_PER_ORIGIN && state.rules.all { SavedHideRule.from(it.path) == it })
                if (state.enabled && (state.rules.isNotEmpty() || state.restoreInteraction)) put(site.origin,
                    JSONObject().put("rules", JSONArray(state.rules.map { JSONArray(it.path) })).put("restoreInteraction", state.restoreInteraction))
            }
        }
    }
}

/** One instance per browser WebView. No observer is installed on origins without enabled rules. */
class SavedElementHider(private val view: WebView) : AutoCloseable {
    private var handler: ScriptHandler? = null
    private var applied: Map<SiteKey, SavedHideSite>? = null
    fun synchronize(sites: Map<SiteKey, SavedHideSite>): Boolean {
        if (sites == applied) return true
        val active = try { SavedElementHides.encodeActive(sites) } catch (_: RuntimeException) { return false }
        if (active.length() > 0 && !DocumentStartCsp.available()) return false
        val source = try {
            if (active.length() == 0) "" else script(view.context.assets.open("saved_element_hides.js").bufferedReader().use { it.readText() }, active)
        } catch (_: Exception) { return false }
        val replacement = try { if (active.length() == 0) null else WebViewCompat.addDocumentStartJavaScript(view, source, active.keys().asSequence().toSet()) }
            catch (_: RuntimeException) { return false }
        handler?.remove(); handler = replacement; applied = sites.toMap()
        return true
    }
    override fun close() { handler?.remove(); handler = null; applied = null }
    companion object {
        fun script(runtime: String, active: JSONObject): String = "($runtime)($active);".also { require(it.length <= 1_048_576) }
    }
}
