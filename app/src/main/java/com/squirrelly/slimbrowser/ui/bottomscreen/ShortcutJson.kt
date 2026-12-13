package com.squirrelly.slimbrowser.ui.bottomscreen

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.UUID
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class SharedShortcut(val id: String, val title: String, val url: String, val kind: ShortcutKind, val pinned: Boolean)
internal data class ShortcutCollection(val id: String, val name: String, val entries: List<SharedShortcut>, val invalid: Int = 0)
internal data class ShortcutImportPlan(val additions: List<SharedShortcut>, val duplicates: Int, val conflicts: Int, val invalid: Int)

/** Portable definitions are separate from device preferences; collection/entry IDs are sync keys. */
internal object ShortcutJson {
    const val MAX_BYTES = 2 * 1024 * 1024
    const val MAX_ENTRIES = 10_000
    fun read(input: InputStream): String {
        val buffer = java.io.ByteArrayOutputStream()
        val bytes = ByteArray(8192)
        while (true) {
            val count = input.read(bytes)
            if (count < 0) break
            require(buffer.size() + count <= MAX_BYTES) { "Shortcut file exceeds 2 MB." }
            buffer.write(bytes, 0, count)
        }
        return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(buffer.toByteArray())).toString()
    }
    fun encode(collectionId: String, entries: List<SavedShortcut>): String {
        require(entries.size <= MAX_ENTRIES) { "Too many shortcuts to export." }
        val definitions = JSONArray()
        val preferences = JSONArray()
        entries.forEachIndexed { index, item ->
            definitions.put(JSONObject().put("id", item.id).put("kind", item.kind.name.lowercase())
                .put("title", item.title).put("url", item.url))
            preferences.put(JSONObject().put("entryId", item.id).put("pinned", item.pinned).put("order", index))
        }
        val result = JSONObject().put("format", "slim-duo-shortcuts").put("version", 1)
            .put("collection", JSONObject().put("id", collectionId).put("name", "My shortcuts").put("entries", definitions))
            .put("preferences", preferences).toString(2)
        require(result.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Shortcut file exceeds 2 MB." }
        return result
    }
    fun decode(text: String, applyPreferences: Boolean = true): ShortcutCollection {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Shortcut file exceeds 2 MB." }
        // Reject excessive nesting before JSONObject's recursive parser is entered.
        val clean = text.removePrefix("\uFEFF")
        var depth = 0; var quoted = false; var escaped = false
        clean.forEach { c ->
            if (quoted) { if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false }
            else if (c == '"') quoted = true else if (c == '{' || c == '[') { depth++; require(depth <= 32) { "Shortcut JSON is too deeply nested." } }
            else if (c == '}' || c == ']') depth--
        }
        val reader = org.json.JSONTokener(clean)
        val root = reader.nextValue() as? JSONObject ?: throw IllegalArgumentException("Expected a shortcut collection.")
        require(reader.nextClean() == '\u0000') { "Unexpected text after shortcut JSON." }
        require(root.optString("format") == "slim-duo-shortcuts" && root.opt("version") == 1) { "Unsupported shortcut file format or version." }
        val source = root.getJSONObject("collection")
        val id = source.getString("id").also { require(it.isNotBlank() && it.length <= 128) { "Invalid collection ID." } }
        val name = source.optString("name", "Imported shortcuts").take(512)
        val array = source.getJSONArray("entries")
        require(array.length() <= MAX_ENTRIES) { "Too many shortcuts in this file." }
        val prefs = if (applyPreferences) root.optJSONArray("preferences") ?: JSONArray() else JSONArray()
        require(prefs.length() <= MAX_ENTRIES) { "Too many shortcut preferences." }
        val preferences = (0 until prefs.length()).mapNotNull { prefs.optJSONObject(it) }.associateBy { it.optString("entryId") }
        val seen = mutableSetOf<String>()
        var invalid = 0
        val parsed = (0 until array.length()).mapNotNull { index ->
            try {
                val item = array.getJSONObject(index)
                val entryId = item.getString("id")
                require(entryId.isNotBlank() && entryId.length <= 128 && seen.add(entryId))
                val kind = when (item.getString("kind")) { "page" -> ShortcutKind.PAGE; "search" -> ShortcutKind.SEARCH; else -> error("Unknown kind") }
                val title = item.getString("title").trim().also { require(it.isNotEmpty() && it.length <= 512) }
                val url = item.getString("url").trim().also { require(it.length <= 8192) }
                require(validUrl(url, kind))
                SharedShortcut(entryId, title, url, kind, preferences[entryId]?.optBoolean("pinned") ?: false) to
                    (preferences[entryId]?.optInt("order", index) ?: index)
            } catch (_: Exception) { invalid++; null }
        }.sortedBy { it.second }.map { it.first }
        return ShortcutCollection(id, name, parsed, invalid)
    }
    private fun validUrl(url: String, kind: ShortcutKind): Boolean =
        if (kind == ShortcutKind.SEARCH) shortcutSearchUrl(url, "preview") != null
        else url.toHttpUrlOrNull() != null

    fun plan(current: List<SavedShortcut>, collection: ShortcutCollection, localCollectionId: String? = null): ShortcutImportPlan {
        val additions = mutableListOf<SharedShortcut>()
        val urls = current.map { it.kind to it.url }.toMutableSet()
        val origins = current.filter { it.sourceCollectionId != null && it.sourceEntryId != null }
            .associateBy { it.sourceCollectionId to it.sourceEntryId }
        val local = if (localCollectionId == collection.id) current.associateBy { it.id } else emptyMap()
        var duplicates = 0; var conflicts = 0
        collection.entries.forEach { item ->
            val own = local[item.id] ?: origins[collection.id to item.id]
            if (own != null) {
                if (own.kind == item.kind && own.url == item.url && own.title == item.title) duplicates++ else conflicts++
            } else if (!urls.add(item.kind to item.url)) duplicates++ else additions.add(item)
        }
        return ShortcutImportPlan(additions, duplicates, conflicts, collection.invalid)
    }
    fun imported(item: SharedShortcut, collectionId: String) = SavedShortcut(UUID.randomUUID().toString(), item.title, item.url,
        item.pinned, item.kind, collectionId, item.id)
}
