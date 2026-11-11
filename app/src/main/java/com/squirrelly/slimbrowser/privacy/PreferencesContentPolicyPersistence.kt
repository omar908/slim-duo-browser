package com.squirrelly.slimbrowser.privacy

import android.content.SharedPreferences
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

enum class PolicyLoadStatus { LOADED, LEGACY_DEFAULTS, CORRUPT, UNSUPPORTED_VERSION }

/** Explicit versioned JSON codec; no reflection or enum ordinals to break under R8. */
class PreferencesContentPolicyPersistence(
    private val prefs: SharedPreferences,
    private val legacyPrefs: SharedPreferences = prefs
) : ContentPolicyPersistence {
    var loadStatus = PolicyLoadStatus.LEGACY_DEFAULTS
        private set

    override fun load(): ContentPolicySnapshot {
        val fallback = ContentPolicySnapshot(GlobalContentPolicy(
            adBlockEnabledByDefault = legacyPrefs.getBoolean("enable_ad_block", true)))
        val raw = prefs.getString(KEY, null)
            ?: if (legacyPrefs !== prefs) legacyPrefs.getString(KEY, null) else null
        if (raw == null) { loadStatus = PolicyLoadStatus.LEGACY_DEFAULTS; return fallback }
        return try {
            require(raw.length <= 1_000_000) { "Policy document is too large" }
            val root = JsonParser.parseString(raw).asJsonObject
            val versionValue = root.getAsJsonPrimitive("version")
            require(versionValue.isNumber && versionValue.asString.matches(Regex("[0-9]+"))) { "Invalid schema version" }
            val version = versionValue.asString
            if (version != "1") {
                loadStatus = PolicyLoadStatus.UNSUPPORTED_VERSION
                return fallback
            }
            val global = root.getAsJsonObject("global")
            val saved = mutableMapOf<SiteKey, SiteContentPolicy>()
            for (element in root.getAsJsonArray("sites")) {
                val site = element.asJsonObject
                val key = requireNotNull(SiteKey.fromUrl(site.get("origin").asString))
                require(!saved.containsKey(key)) { "Duplicate canonical site key" }
                val resource = mutableMapOf<ResourcePermissionKey, ContentPermission>()
                for (entry in site.getAsJsonArray("resources")) {
                    val value = entry.asJsonObject
                    val host = requireNotNull(ResourceHost.from(value.get("host").asString))
                    val resourceKey = ResourcePermissionKey(host, ControlledContent.valueOf(value.get("type").asString))
                    require(!resource.containsKey(resourceKey))
                    resource[resourceKey] = ContentPermission.valueOf(value.get("permission").asString)
                }
                val exceptions = site.getAsJsonArray("adBlockExceptions").map {
                    requireNotNull(ResourceHost.from(it.asString))
                }.toSet()
                saved[key] = SiteContentPolicy(
                    SiteMode.valueOf(site.get("adBlockMode").asString),
                    SiteMode.valueOf(site.get("noScriptMode").asString),
                    readPermissions(site.getAsJsonObject("content")), resource, exceptions,
                    site.get("playbackWithoutGestureMode")?.asString?.let(SiteMode::valueOf) ?: SiteMode.INHERIT
                )
            }
            ContentPolicySnapshot(GlobalContentPolicy(
                readBoolean(global, "adBlockEnabledByDefault"),
                readBoolean(global, "noScriptEnabledByDefault"),
                readPermissions(global.getAsJsonObject("content")),
                if (global.has("allowPlaybackWithoutGesture")) readBoolean(global, "allowPlaybackWithoutGesture") else true
            ), saved).also { loadStatus = PolicyLoadStatus.LOADED }
        } catch (_: RuntimeException) {
            loadStatus = PolicyLoadStatus.CORRUPT
            fallback
        }
    }

    override fun save(snapshot: ContentPolicySnapshot) {
        check(loadStatus != PolicyLoadStatus.UNSUPPORTED_VERSION) { "Refusing to overwrite a newer policy schema" }
        val root = JsonObject().apply { addProperty("version", 1) }
        root.add("global", JsonObject().apply {
            addProperty("adBlockEnabledByDefault", snapshot.global.adBlockEnabledByDefault)
            addProperty("noScriptEnabledByDefault", snapshot.global.noScriptEnabledByDefault)
            addProperty("allowPlaybackWithoutGesture", snapshot.global.allowPlaybackWithoutGesture)
            add("content", writePermissions(snapshot.global.contentDefaults))
        })
        root.add("sites", JsonArray().apply {
            snapshot.sites.forEach { (key, policy) -> add(JsonObject().apply {
                addProperty("origin", key.origin)
                addProperty("adBlockMode", policy.adBlockMode.name)
                addProperty("noScriptMode", policy.noScriptMode.name)
                addProperty("playbackWithoutGestureMode", policy.playbackWithoutGestureMode.name)
                add("content", writePermissions(policy.contentOverrides))
                add("resources", JsonArray().apply {
                    policy.resourceOverrides.forEach { (resource, permission) -> add(JsonObject().apply {
                        addProperty("host", resource.host.value)
                        addProperty("type", resource.content.name)
                        addProperty("permission", permission.name)
                    }) }
                })
                add("adBlockExceptions", JsonArray().apply { policy.adBlockExceptions.forEach { add(it.value) } })
            }) }
        })
        val raw = root.toString()
        require(raw.length <= 1_000_000) { "Policy document is too large" }
        // A user-confirmed saved policy must reach disk before publication/reload.
        // This small, bounded write is never performed from request-interception threads.
        check(prefs.edit().putString(KEY, raw).commit()) { "Could not durably save content policy" }
    }

    private fun readBoolean(value: JsonObject, name: String): Boolean {
        val primitive = value.getAsJsonPrimitive(name)
        require(primitive.isBoolean) { "Expected Boolean: $name" }
        return primitive.asBoolean
    }

    private fun readPermissions(values: JsonObject): Map<ControlledContent, ContentPermission> =
        values.entrySet().associate { (key, value) -> ControlledContent.valueOf(key) to ContentPermission.valueOf(value.asString) }

    private fun writePermissions(values: Map<ControlledContent, ContentPermission>) = JsonObject().apply {
        values.forEach { (key, value) -> addProperty(key.name, value.name) }
    }

    companion object { const val KEY = "content_policy_v1" }
}
