package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import com.squirrelly.slimbrowser.privacy.SiteKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.io.File
import java.security.MessageDigest

internal enum class ShortcutKind { PAGE, SEARCH }

internal data class SavedShortcut(
    val id: String, val title: String, val url: String, val pinned: Boolean = false,
    val kind: ShortcutKind = ShortcutKind.PAGE,
    val sourceCollectionId: String? = null, val sourceEntryId: String? = null,
    val remoteSubscriptionId: String? = null
)

internal fun shortcutSearchUrl(template: String, input: String): String? {
    val query = input.trim().takeIf { it.isNotEmpty() } ?: return null
    val placeholder = "{query}"
    val location = template.indexOf(placeholder)
    if (location < 0 || location != template.lastIndexOf(placeholder)) return null
    val queryStart = template.indexOf('?')
    val fragment = template.indexOf('#').let { if (it < 0) template.length else it }
    if (queryStart < 0 || location <= queryStart || location >= fragment) return null
    val parameter = template.substring(queryStart + 1, location).substringAfterLast('&')
    if ('=' !in parameter) return null
    return template.replace(placeholder, android.net.Uri.encode(query)).takeIf { it.toHttpUrlOrNull() != null }
}

internal class ShortcutStore(context: Context, private val scope: CoroutineScope? = null) {
    private val prefs = context.getSharedPreferences("page_shortcuts", Context.MODE_PRIVATE)
    private val sources = MutableStateFlow(RemoteShortcutSourceJson.decode(prefs.getString("remote_sources", "[]") ?: "[]"))
    val remoteSources = sources.asStateFlow()
    private val entries = MutableStateFlow(readEntries())
    private val visible = MutableStateFlow(visibleEntries(entries.value, sources.value))
    val shortcuts = visible.asStateFlow()
    private fun visibleEntries(items: List<SavedShortcut>, subscriptions: List<RemoteShortcutSource>): List<SavedShortcut> {
        val enabled = subscriptions.filter { it.enabled }.map { it.id }.toSet()
        return items.filter { it.remoteSubscriptionId == null || it.remoteSubscriptionId in enabled }
    }
    val collectionId: String get() = prefs.getString("collection_id", null) ?: UUID.randomUUID().toString().also {
        check(prefs.edit().putString("collection_id", it).commit()) { "Could not save collection ID." }
    }
    fun previewImport(collection: ShortcutCollection) = ShortcutJson.plan(entries.value, collection, collectionId)
    @Synchronized fun importCollection(collection: ShortcutCollection): ShortcutImportPlan {
        val plan = previewImport(collection)
        val additions = plan.additions.map { ShortcutJson.imported(it, collection.id) }
        check(write(entries.value + additions, durable = true)) { "Could not save imported shortcuts." }
        return plan
    }
    private val icons = LruCache<SiteKey, Bitmap>(ICON_LIMIT)
    private val iconDirectory = File(context.cacheDir, "shortcut-icons")
    private val iconChanges = MutableStateFlow(0)
    val iconRevision = iconChanges.asStateFlow()

    @Synchronized fun save(id: String?, title: String, url: String, kind: ShortcutKind = ShortcutKind.PAGE): Boolean {
        val cleanUrl = url.trim()
        val candidate = if (kind == ShortcutKind.SEARCH) shortcutSearchUrl(cleanUrl, "preview") ?: return false else cleanUrl
        val parsed = candidate.toHttpUrlOrNull() ?: return false
        val cleanTitle = title.trim().ifBlank { parsed.host }
        val existing = id?.let { key -> entries.value.firstOrNull { it.id == key } }
        if (id != null && existing == null) return false
        if (existing?.remoteSubscriptionId != null) return false
        val updated = existing?.copy(title = cleanTitle, url = cleanUrl, kind = kind)
            ?: SavedShortcut(UUID.randomUUID().toString(), cleanTitle, cleanUrl, kind = kind)
        write(if (existing == null) entries.value + updated else entries.value.map {
            if (it.id == id) updated else it
        })
        return true
    }

    @Synchronized fun togglePinned(id: String) { write(entries.value.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }) }
    @Synchronized fun delete(id: String) { write(entries.value.filterNot { it.id == id && it.remoteSubscriptionId == null }) }

    @Synchronized fun addRemoteSource(url: String): RemoteShortcutSource {
        val canonical = remoteShortcutUrl(url) ?: error("Use an HTTPS collection URL without credentials or a fragment.")
        check(sources.value.none { it.url == canonical }) { "This collection URL is already subscribed." }
        check(sources.value.size < 64) { "The collection subscription limit has been reached." }
        val source = RemoteShortcutSource(UUID.randomUUID().toString(), canonical, canonical.toHttpUrlOrNull()!!.host)
        check(write(entries.value, true, sources.value + source)) { "Could not save subscription." }
        return source
    }
    @Synchronized fun enableRemoteSource(id: String, enabled: Boolean) {
        check(write(entries.value, true, sources.value.map { if (it.id == id) it.copy(enabled = enabled, revision = it.revision + 1) else it })) { "Could not save subscription." }
    }
    @Synchronized fun removeRemoteSource(id: String, keepCopies: Boolean) {
        val retained = if (keepCopies) entries.value.map { if (it.remoteSubscriptionId == id)
            it.copy(remoteSubscriptionId = null, sourceCollectionId = null, sourceEntryId = null) else it }
            else entries.value.filterNot { it.remoteSubscriptionId == id }
        check(write(retained, true, sources.value.filterNot { it.id == id })) { "Could not remove subscription." }
    }
    @Synchronized fun remotePreview(source: RemoteShortcutSource, collection: ShortcutCollection, etag: String?, modified: String?): RemoteShortcutPreview {
        check(sources.value.any { it.id == source.id && it.revision == source.revision }) { "Collection changed. Refresh again." }
        check(collection.invalid == 0) { "Collection contains invalid entries. Previous version retained." }
        check(source.collectionId == null || source.collectionId == collection.id) { "Collection identity changed. Previous version retained." }
        val old = entries.value.filter { it.remoteSubscriptionId == source.id }.associateBy { it.sourceEntryId }
        val incoming = collection.entries.associateBy { it.id }
        return RemoteShortcutPreview(source.id, source.revision, collection, etag, modified,
            collection.entries.filter { it.id !in old }, collection.entries.filter { item -> old[item.id]?.let { it.title != item.title || it.url != item.url || it.kind != item.kind } == true },
            old.values.filter { it.sourceEntryId !in incoming })
    }
    @Synchronized fun applyRemote(preview: RemoteShortcutPreview, now: Long = System.currentTimeMillis()) {
        val source = sources.value.firstOrNull { it.id == preview.sourceId && it.revision == preview.revision && it.enabled }
            ?: error("Collection changed. Refresh again.")
        remotePreview(source, preview.collection, preview.etag, preview.modified)
        val incoming = preview.collection.entries.associateBy { it.id }
        val seen = mutableSetOf<String>()
        val updated = entries.value.mapNotNull { old ->
            if (old.remoteSubscriptionId != source.id) old else incoming[old.sourceEntryId]?.let { item ->
                seen.add(item.id)
                old.copy(title = item.title, url = item.url, kind = item.kind)
            }
        } + preview.collection.entries.filterNot { it.id in seen }.map { item ->
            SavedShortcut(UUID.randomUUID().toString(), item.title, item.url, false, item.kind, preview.collection.id, item.id, source.id)
        }
        val managed = updated.filter { it.remoteSubscriptionId != null }
        check(managed.size <= 10_000 && JSONArray().apply { managed.forEach { put(encodeEntry(it)) } }.toString().toByteArray().size <= 4 * 1024 * 1024) {
            "Remote shortcut cache limit reached. Remove a collection before applying this update."
        }
        val next = source.copy(name = preview.collection.name.ifBlank { source.name }, collectionId = preview.collection.id, revision = source.revision + 1,
            lastSuccess = now, lastChecked = now, etag = preview.etag, modified = preview.modified, error = null)
        check(write(updated, true, sources.value.map { if (it.id == source.id) next else it })) { "Could not save collection update." }
    }
    @Synchronized fun recordRemoteCheck(source: RemoteShortcutSource, error: String?, unchanged: Boolean = false) {
        val current = sources.value.firstOrNull { it.id == source.id && it.revision == source.revision } ?: return
        val now = System.currentTimeMillis()
        val next = current.copy(lastChecked = now, lastSuccess = if (unchanged) now else current.lastSuccess, error = error)
        check(write(entries.value, true, sources.value.map { if (it.id == current.id) next else it })) { "Could not save collection status." }
    }

    @Synchronized fun move(origin: String, target: String) {
        val current = entries.value
        val source = current.firstOrNull { it.id == origin } ?: return
        val byId = current.associateBy { it.id }
        val original = current.map { it.id }
        val moved = moveTileInGroup(original, origin, target) { id ->
            val shortcut = byId.getValue(id)
            shortcut.kind == source.kind && shortcut.pinned == source.pinned
        }
        if (moved == original) return
        write(moved.map(byId::getValue))
    }

    fun cacheIcon(url: String, bitmap: Bitmap) {
        val origin = SiteKey.fromUrl(url) ?: return
        if (bitmap.isRecycled) return
        val scale = (96f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val cached = if (scale == 1f) bitmap else Bitmap.createScaledBitmap(bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        if (icons.put(origin, cached) !== cached) iconChanges.value++
        scope?.launch(Dispatchers.IO) { persistIcon(origin, cached) }
    }

    fun memoryIcon(url: String): Bitmap? = SiteKey.fromUrl(url)?.let(icons::get)

    suspend fun loadIcon(url: String): Bitmap? {
        val origin = SiteKey.fromUrl(url) ?: return null
        icons.get(origin)?.let { return it }
        val stored = withContext(Dispatchers.IO) {
            synchronized(iconDiskLock) {
                runCatching { AtomicFile(iconFile(origin)).openRead().use { BitmapFactory.decodeStream(it) } }.getOrNull()
            }
        }
        return icons.get(origin) ?: stored?.also { icons.put(origin, it) }
    }

    private fun persistIcon(origin: SiteKey, bitmap: Bitmap) {
        synchronized(iconDiskLock) {
            val file = iconFile(origin)
            val age = System.currentTimeMillis() - file.lastModified()
            if (file.exists() && age in 0 until ICON_TTL_MS) return
            if (!iconDirectory.isDirectory && !iconDirectory.mkdirs()) return
            val atomic = AtomicFile(file)
            val output = runCatching { atomic.startWrite() }.getOrNull() ?: return
            try {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    atomic.failWrite(output)
                    return
                }
                atomic.finishWrite(output)
                iconDirectory.listFiles { entry -> entry.extension == "png" }
                    ?.sortedByDescending { it.lastModified() }
                    ?.drop(ICON_LIMIT)
                    ?.forEach { AtomicFile(it).delete() }
            } catch (_: Exception) {
                atomic.failWrite(output)
            }
        }
    }

    private fun iconFile(origin: SiteKey): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(origin.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(iconDirectory, "$hash.png")
    }

    private fun readEntries(): List<SavedShortcut> = runCatching {
        val json = JSONArray(prefs.getString("entries", "[]"))
        List(json.length()) { index ->
            json.getJSONObject(index).let {
                val kind = ShortcutKind.entries.firstOrNull { kind -> kind.name == it.optString("kind") }
                    ?: ShortcutKind.PAGE
                SavedShortcut(it.getString("id"), it.getString("title"), it.getString("url"), it.optBoolean("pinned"), kind,
                    it.optString("sourceCollectionId").takeIf(String::isNotBlank), it.optString("sourceEntryId").takeIf(String::isNotBlank),
                    it.optString("remoteSubscriptionId").takeIf(String::isNotBlank))
            }
        }.filter {
            if (it.kind == ShortcutKind.SEARCH) shortcutSearchUrl(it.url, "preview") != null
            else it.url.toHttpUrlOrNull() != null
        }
    }.getOrDefault(emptyList())

    private fun write(updated: List<SavedShortcut>, durable: Boolean = false, subscriptions: List<RemoteShortcutSource> = sources.value): Boolean {
        val json = JSONArray()
        updated.forEach {
            json.put(encodeEntry(it))
        }
        val edit = prefs.edit().putString("entries", json.toString()).putString("remote_sources", RemoteShortcutSourceJson.encode(subscriptions))
        if (durable) { if (!edit.commit()) return false } else edit.apply()
        entries.value = updated
        sources.value = subscriptions
        visible.value = visibleEntries(updated, subscriptions)
        return true
    }
    private fun encodeEntry(item: SavedShortcut) = JSONObject().put("id", item.id).put("title", item.title)
        .put("url", item.url).put("pinned", item.pinned).put("kind", item.kind.name)
        .put("sourceCollectionId", item.sourceCollectionId).put("sourceEntryId", item.sourceEntryId).put("remoteSubscriptionId", item.remoteSubscriptionId)

    private companion object {
        const val ICON_LIMIT = 48
        const val ICON_TTL_MS = 72 * 60 * 60 * 1_000L
        val iconDiskLock = Any()
    }
}
