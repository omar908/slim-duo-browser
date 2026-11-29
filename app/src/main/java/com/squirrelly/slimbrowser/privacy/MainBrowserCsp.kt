package com.squirrelly.slimbrowser.privacy

import android.content.SharedPreferences
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import org.json.JSONObject
import org.json.JSONArray

enum class MainCspLevel(val label: String) {
    OFF("Off (default)"),
    NO_EVAL("Block eval and workers"),
    CUSTOM("Custom — script permissions"),
    SAME_ORIGIN("Same-origin external + inline scripts"),
    EXTERNAL_ONLY("Same-origin external scripts only")
}

data class CustomScriptPermissions(val inline: Boolean = true, val ownOrigin: Boolean = true,
                                   val inlineHashes: Set<String> = emptySet())

/** Independent opt-in research settings. Private changes never write regular settings. */
class MainCspSettings(private val prefs: SharedPreferences, private val privateSession: Boolean) {
    private val levels = mutableMapOf<SiteKey, MainCspLevel>()
    private val hosts = mutableMapOf<SiteKey, Set<ResourceHost>>()
    private val custom = mutableMapOf<SiteKey, CustomScriptPermissions>()
    init {
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(PREFIX)) {
                val site = SiteKey.fromUrl(key.removePrefix(PREFIX))
                val level = MainCspLevel.entries.find { it.name == value }
                if (site != null && level != null && level != MainCspLevel.OFF && levels.size < 64) levels[site] = level
            }
        }
        levels.keys.forEach { site ->
            try {
                val raw = prefs.getString(CUSTOM_PREFIX + site.origin, null)
                if (raw != null) {
                    require(raw.length <= 8_192)
                    val value = JSONObject(raw)
                    val hashes = value.optJSONArray("inlineHashes") ?: JSONArray()
                    require(hashes.length() <= 64)
                    val saved = (0 until hashes.length()).map { hashes.getString(it) }.toSet()
                    require(saved.all(InlineScriptHash::valid))
                    custom[site] = CustomScriptPermissions(requireNotNull(value.get("inline") as? Boolean),
                        requireNotNull(value.get("ownOrigin") as? Boolean), saved)
                }
            } catch (_: Exception) { custom[site] = CustomScriptPermissions(false, false) }
            try {
                val raw = prefs.getString(HOST_PREFIX + site.origin, null) ?: return@forEach
                require(raw.length <= 20_000)
                val array = JSONArray(raw)
                require(array.length() <= 64)
                hosts[site] = (0 until array.length()).map { requireNotNull(scriptHost(requireNotNull(array.get(it) as? String))) }
                    .filterNot { isOwnHost(site, it) }.toSet()
            } catch (_: Exception) { /* Malformed allowances grant no additional execution trust. */ }
        }
    }
    fun snapshot(): Map<SiteKey, MainCspLevel> = levels.toMap()
    fun level(site: SiteKey?) = levels[site] ?: MainCspLevel.OFF
    fun scriptHosts(site: SiteKey?) = hosts[site].orEmpty().toSet()
    fun hostSnapshot(): Map<SiteKey, Set<ResourceHost>> = hosts.mapValues { it.value.toSet() }
    fun permissions(site: SiteKey?) = (custom[site] ?: CustomScriptPermissions()).let { it.copy(inlineHashes = it.inlineHashes.toSet()) }
    fun customSnapshot(): Map<SiteKey, CustomScriptPermissions> = custom.keys.associateWith { permissions(it) }
    fun set(site: SiteKey, level: MainCspLevel, selected: Set<ResourceHost> = scriptHosts(site),
            permissions: CustomScriptPermissions = permissions(site)) {
        require(level == MainCspLevel.OFF || site in levels || levels.size < 64) { "Maximum 64 experimental sites" }
        require(selected.size <= 64 && selected.all { scriptHost(it.value) == it }) { "Select at most 64 exact DNS script hosts" }
        require(permissions.inlineHashes.size <= 64 && permissions.inlineHashes.all(InlineScriptHash::valid))
        val savedHosts = if (level == MainCspLevel.OFF) emptySet() else selected.filterNot { isOwnHost(site, it) }.toSet()
        val nextLevels = levels.toMutableMap().apply { if (level == MainCspLevel.OFF) remove(site) else put(site, level) }
        val nextHosts = hosts.toMutableMap().apply { if (savedHosts.isEmpty()) remove(site) else put(site, savedHosts) }
        val nextCustom = custom.toMutableMap().apply {
            if (level == MainCspLevel.OFF || permissions == CustomScriptPermissions()) remove(site)
            else put(site, permissions.copy(inlineHashes = permissions.inlineHashes.toSet()))
        }
        MainBrowserCsp.script(nextLevels, nextHosts, nextCustom) // Validate before persisting or publishing.
        if (!privateSession) {
            val edit = prefs.edit()
            if (level == MainCspLevel.OFF) edit.remove(PREFIX + site.origin) else edit.putString(PREFIX + site.origin, level.name)
            if (savedHosts.isEmpty()) edit.remove(HOST_PREFIX + site.origin)
            else edit.putString(HOST_PREFIX + site.origin, JSONArray(savedHosts.map { it.value }.sorted()).toString())
            if (site !in nextCustom) edit.remove(CUSTOM_PREFIX + site.origin)
            else edit.putString(CUSTOM_PREFIX + site.origin, JSONObject().put("inline", permissions.inline)
                .put("ownOrigin", permissions.ownOrigin).put("inlineHashes", JSONArray(permissions.inlineHashes.sorted())).toString())
            check(edit.commit()) { "Experimental site policy could not be saved" }
        }
        if (level == MainCspLevel.OFF) levels.remove(site) else levels[site] = level
        if (savedHosts.isEmpty()) hosts.remove(site) else hosts[site] = savedHosts
        custom.clear(); custom.putAll(nextCustom)
    }
    companion object {
        private const val PREFIX = "main_csp_experiment:"
        private const val HOST_PREFIX = "main_csp_hosts:"
        private const val CUSTOM_PREFIX = "main_csp_custom:"
        fun isOwnHost(site: SiteKey, host: ResourceHost) = android.net.Uri.parse(site.origin).host == host.value
        private val dns = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*")
        fun scriptHost(raw: String): ResourceHost? = ResourceHost.from(raw)?.takeIf {
            it.value.length <= 253 && dns.matches(it.value) && !it.value.all { c -> c.isDigit() || c == '.' }
        }
    }
}

/** Registered once per settings revision, before navigation. Never attached to Browse. */
class MainBrowserCsp(private val view: WebView) : AutoCloseable {
    private var handler: ScriptHandler? = null
    private var applied: Map<SiteKey, MainCspLevel>? = null
    private var appliedHosts: Map<SiteKey, Set<ResourceHost>>? = null
    private var appliedCustom: Map<SiteKey, CustomScriptPermissions>? = null
    fun synchronize(settings: Map<SiteKey, MainCspLevel>, hosts: Map<SiteKey, Set<ResourceHost>> = emptyMap(),
                    custom: Map<SiteKey, CustomScriptPermissions> = emptyMap()): Boolean {
        if (settings == applied && hosts == appliedHosts && custom == appliedCustom) return settings.isEmpty() || handler != null
        val source = try { script(settings, hosts, custom) } catch (_: IllegalArgumentException) { return false }
        if (settings.isNotEmpty() && !DocumentStartCsp.available()) return false
        // Install replacement before removing old registration; both are synchronous UI-thread calls.
        val replacement = try {
            if (settings.isEmpty()) null else WebViewCompat.addDocumentStartJavaScript(view, source, setOf("*"))
        } catch (_: RuntimeException) { return false }
        handler?.remove()
        handler = replacement
        applied = settings.toMap()
        appliedHosts = hosts.mapValues { it.value.toSet() }
        appliedCustom = custom.mapValues { it.value.copy(inlineHashes = it.value.inlineHashes.toSet()) }
        return true
    }
    override fun close() { handler?.remove(); handler = null; applied = null; appliedHosts = null; appliedCustom = null }
    companion object {
        fun policy(site: SiteKey, level: MainCspLevel, hosts: Set<ResourceHost> = emptySet(),
                   custom: CustomScriptPermissions = CustomScriptPermissions()): String? {
            require(hosts.size <= 64 && hosts.all { MainCspSettings.scriptHost(it.value) == it })
            require(custom.inlineHashes.size <= 64 && custom.inlineHashes.all(InlineScriptHash::valid))
            return when (level) {
            MainCspLevel.OFF -> null
            MainCspLevel.NO_EVAL -> "script-src * 'unsafe-inline' data: blob:; worker-src 'none'"
            MainCspLevel.CUSTOM -> {
                val sources = mutableListOf<String>()
                if (custom.ownOrigin) sources += site.origin
                sources += hosts.filterNot { MainCspSettings.isOwnHost(site, it) }.sortedBy { it.value }
                    .flatMap { listOf("http://${it.value}:*", "https://${it.value}:*") }
                if (custom.inline) sources += "'unsafe-inline'"
                else sources += custom.inlineHashes.sorted().map { "'$it'" }
                "script-src ${sources.joinToString(" ").ifEmpty { "'none'" }}; " +
                    (if (custom.inline) "" else "script-src-attr 'none'; ") + "worker-src 'none'; object-src 'none'"
            }
            MainCspLevel.SAME_ORIGIN -> "script-src ${site.origin} 'unsafe-inline'; worker-src 'none'; object-src 'none'"
            MainCspLevel.EXTERNAL_ONLY -> "script-src ${site.origin}; script-src-attr 'none'; worker-src 'none'; object-src 'none'"
        }
        }
        fun script(settings: Map<SiteKey, MainCspLevel>, hosts: Map<SiteKey, Set<ResourceHost>> = emptyMap(),
                   custom: Map<SiteKey, CustomScriptPermissions> = emptyMap()): String {
            require(settings.size <= 64)
            val policies = JSONObject()
            settings.forEach { (site, level) ->
                val permissions = custom[site] ?: CustomScriptPermissions()
                policy(site, level, hosts[site].orEmpty(), permissions)?.let { policies.put(site.origin, it) }
                // HTTP(S) child documents receive a hash-free policy; opaque inheritance is unverified.
                if (level == MainCspLevel.CUSTOM && !permissions.inline && permissions.inlineHashes.isNotEmpty()) {
                    policy(site, level, hosts[site].orEmpty(), permissions.copy(inlineHashes = emptySet()))
                        ?.let { policies.put(site.origin + "#frames", it) }
                }
            }
            // Chromium ancestorOrigins is ordered parent first, top last. Never access cross-origin top DOM.
            // Unsupported/opaque ancestry deliberately gets no speculative fallback policy.
            val owner = """if(window===window.top)window.addEventListener('pageshow',function(e){if(e.persisted)location.reload();});
                let owner=location.origin;
                if(window!==window.top){
                  const ancestors=location.ancestorOrigins;
                  if(!ancestors||!ancestors.length)return;
                  owner=ancestors[ancestors.length-1];
                }
                if(!/^https?:\/\//.test(owner)||!/^https?:\/\//.test(location.origin))return;
                if(window!==window.top&&Object.prototype.hasOwnProperty.call(policies,owner+'#frames'))owner+='#frames';
            """.trimIndent()
            // Reuse the verified synchronous meta insertion and cleanup algorithm.
            return DocumentStartCsp.deliveryScript(policies, owner)
        }
    }
}
