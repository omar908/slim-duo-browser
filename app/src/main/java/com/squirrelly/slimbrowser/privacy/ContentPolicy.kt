package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Collections

enum class BlockingEngine { ADBLOCK, NOSCRIPT }
enum class SiteMode { INHERIT, ENABLE, DISABLE }
enum class ContentPermission { ALLOW, BLOCK }
enum class ControlledContent { SCRIPT, FRAME, FONT, MEDIA }
enum class PolicySource { GLOBAL, SITE, TEMPORARY }

/** Exact canonical HTTP(S) origin. Credentials, paths, queries and fragments are not keys. */
class SiteKey private constructor(val origin: String) {
    override fun equals(other: Any?) = other is SiteKey && origin == other.origin
    override fun hashCode() = origin.hashCode()
    override fun toString() = origin
    companion object {
        fun fromUrl(url: String): SiteKey? {
            val parsed = url.toHttpUrlOrNull() ?: return null
            val host = ResourceHost.from(parsed.host) ?: return null
            val authority = if (':' in host.value) "[${host.value}]" else host.value
            val port = if (parsed.port == if (parsed.scheme == "https") 443 else 80) "" else ":${parsed.port}"
            return SiteKey("${parsed.scheme}://$authority$port")
        }
    }
}

/** A hostname, never a URL, wildcard, port, or substring rule. */
class ResourceHost private constructor(val value: String) {
    override fun equals(other: Any?) = other is ResourceHost && value == other.value
    override fun hashCode() = value.hashCode()
    override fun toString() = value
    companion object {
        fun from(raw: String): ResourceHost? {
            val input = raw.trim().trimEnd('.')
            if (input.isEmpty() || input.any { it.isWhitespace() || it in "/?#@\\*" }) return null
            if (input.startsWith('[') && !input.endsWith(']')) return null
            val authority = if (':' in input && !input.startsWith('[')) "[$input]" else input
            val parsed = "https://$authority/".toHttpUrlOrNull() ?: return null
            if (parsed.port != 443 || parsed.encodedPath != "/") return null
            val host = parsed.host.trimEnd('.')
            if (host.isEmpty() || ".." in host) return null
            // A colon is accepted only as part of an IPv6 literal, not a host:port pair.
            if (':' in input && ':' !in host) return null
            return ResourceHost(host)
        }
    }
}

data class ResourcePermissionKey(val host: ResourceHost, val content: ControlledContent)

data class GlobalContentPolicy(
    val adBlockEnabledByDefault: Boolean = true,
    val noScriptEnabledByDefault: Boolean = false,
    val contentDefaults: Map<ControlledContent, ContentPermission> = emptyMap(),
    val allowPlaybackWithoutGesture: Boolean = true
) {
    fun permission(content: ControlledContent): ContentPermission = contentDefaults[content]
        ?: if (content == ControlledContent.SCRIPT) ContentPermission.BLOCK else ContentPermission.ALLOW
}

data class SiteContentPolicy(
    val adBlockMode: SiteMode = SiteMode.INHERIT,
    val noScriptMode: SiteMode = SiteMode.INHERIT,
    val contentOverrides: Map<ControlledContent, ContentPermission> = emptyMap(),
    val resourceOverrides: Map<ResourcePermissionKey, ContentPermission> = emptyMap(),
    val adBlockExceptions: Set<ResourceHost> = emptySet(),
    val playbackWithoutGestureMode: SiteMode = SiteMode.INHERIT
) {
    fun mode(engine: BlockingEngine) = if (engine == BlockingEngine.ADBLOCK) adBlockMode else noScriptMode
    fun withMode(engine: BlockingEngine, mode: SiteMode) = if (engine == BlockingEngine.ADBLOCK)
        copy(adBlockMode = mode) else copy(noScriptMode = mode)

    fun reset(engine: BlockingEngine) = if (engine == BlockingEngine.ADBLOCK)
        copy(adBlockMode = SiteMode.INHERIT, adBlockExceptions = emptySet())
    else copy(noScriptMode = SiteMode.INHERIT, contentOverrides = emptyMap(), resourceOverrides = emptyMap())

    internal fun frozen() = copy(
        contentOverrides = immutableMap(contentOverrides),
        resourceOverrides = immutableMap(resourceOverrides),
        adBlockExceptions = Collections.unmodifiableSet(HashSet(adBlockExceptions))
    )
}

data class TemporaryPolicyKey(val tabId: String, val site: SiteKey) {
    init { require(tabId.isNotBlank()) { "Temporary policy requires a stable tab ID" } }
}

/** Every collection is defensively copied; request threads can retain a consistent snapshot. */
class ContentPolicySnapshot(
    global: GlobalContentPolicy = GlobalContentPolicy(),
    sites: Map<SiteKey, SiteContentPolicy> = emptyMap(),
    temporary: Map<TemporaryPolicyKey, SiteContentPolicy> = emptyMap()
) {
    val global = global.copy(contentDefaults = immutableMap(global.contentDefaults))
    val sites = immutableMap(sites.mapValues { it.value.frozen() })
    val temporary = immutableMap(temporary.mapValues { it.value.frozen() })
}

data class EnginePolicyDecision(val enabled: Boolean, val source: PolicySource)
enum class ContentDecisionReason { ENGINE_DISABLED, CONTENT_PERMISSION, UNCONTROLLED_TYPE }
data class ContentPolicyDecision(
    val permission: ContentPermission,
    val source: PolicySource,
    val reason: ContentDecisionReason
)

/** Pure policy resolution. This class does not claim to enforce JavaScript in WebView. */
object ContentPolicyResolver {
    fun allowsPlaybackWithoutGesture(snapshot: ContentPolicySnapshot, site: SiteKey?): Boolean =
        when (snapshot.sites[site]?.playbackWithoutGestureMode ?: SiteMode.INHERIT) {
            SiteMode.ENABLE -> true
            SiteMode.DISABLE -> false
            SiteMode.INHERIT -> snapshot.global.allowPlaybackWithoutGesture
        }

    fun mode(snapshot: ContentPolicySnapshot, site: SiteKey?, tabId: String?, engine: BlockingEngine): EnginePolicyDecision {
        val temporary = temporary(snapshot, site, tabId)?.mode(engine) ?: SiteMode.INHERIT
        val saved = snapshot.sites[site]?.mode(engine) ?: SiteMode.INHERIT
        val (mode, source) = when {
            temporary != SiteMode.INHERIT -> temporary to PolicySource.TEMPORARY
            saved != SiteMode.INHERIT -> saved to PolicySource.SITE
            else -> SiteMode.INHERIT to PolicySource.GLOBAL
        }
        val enabled = when (mode) {
            SiteMode.ENABLE -> true
            SiteMode.DISABLE -> false
            SiteMode.INHERIT -> if (engine == BlockingEngine.ADBLOCK)
                snapshot.global.adBlockEnabledByDefault else snapshot.global.noScriptEnabledByDefault
        }
        return EnginePolicyDecision(enabled, source)
    }

    /** Null represents unknown or uncontrolled content, not a guessed script/frame. */
    fun content(snapshot: ContentPolicySnapshot, site: SiteKey?, tabId: String?, host: ResourceHost?,
                type: ControlledContent?): ContentPolicyDecision {
        val mode = mode(snapshot, site, tabId, BlockingEngine.NOSCRIPT)
        if (!mode.enabled) return ContentPolicyDecision(ContentPermission.ALLOW, mode.source, ContentDecisionReason.ENGINE_DISABLED)
        if (type == null) return ContentPolicyDecision(ContentPermission.ALLOW, mode.source, ContentDecisionReason.UNCONTROLLED_TYPE)
        val temporary = temporary(snapshot, site, tabId)
        val saved = snapshot.sites[site]
        val key = host?.let { ResourcePermissionKey(it, type) }
        val candidates = listOf(
            key?.let { temporary?.resourceOverrides?.get(it) } to PolicySource.TEMPORARY,
            temporary?.contentOverrides?.get(type) to PolicySource.TEMPORARY,
            key?.let { saved?.resourceOverrides?.get(it) } to PolicySource.SITE,
            saved?.contentOverrides?.get(type) to PolicySource.SITE
        )
        val explicit = candidates.firstOrNull { it.first != null }
        return ContentPolicyDecision(explicit?.first ?: snapshot.global.permission(type),
            explicit?.second ?: PolicySource.GLOBAL, ContentDecisionReason.CONTENT_PERMISSION)
    }

    /** Whether a filter engine should run, not whether that engine would match a rule. */
    fun shouldEvaluateAdBlock(snapshot: ContentPolicySnapshot, site: SiteKey?, tabId: String?, host: ResourceHost?): Boolean {
        if (!mode(snapshot, site, tabId, BlockingEngine.ADBLOCK).enabled) return false
        return host == null || (host !in (temporary(snapshot, site, tabId)?.adBlockExceptions ?: emptySet()) &&
            host !in (snapshot.sites[site]?.adBlockExceptions ?: emptySet()))
    }

    private fun temporary(snapshot: ContentPolicySnapshot, site: SiteKey?, tabId: String?) =
        if (site == null || tabId.isNullOrBlank()) null else snapshot.temporary[TemporaryPolicyKey(tabId, site)]
}

internal fun <K, V> immutableMap(values: Map<K, V>): Map<K, V> = Collections.unmodifiableMap(LinkedHashMap(values))
