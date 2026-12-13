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
    val sourceCollectionId: String? = null, val sourceEntryId: String? = null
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
    private val entries = MutableStateFlow(readEntries())
    val shortcuts = entries.asStateFlow()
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
        val updated = existing?.copy(title = cleanTitle, url = cleanUrl, kind = kind)
            ?: SavedShortcut(UUID.randomUUID().toString(), cleanTitle, cleanUrl, kind = kind)
        write(if (existing == null) entries.value + updated else entries.value.map {
            if (it.id == id) updated else it
        })
        return true
    }

    @Synchronized fun togglePinned(id: String) { write(entries.value.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }) }
    @Synchronized fun delete(id: String) { write(entries.value.filterNot { it.id == id }) }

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
                    it.optString("sourceCollectionId").takeIf(String::isNotBlank), it.optString("sourceEntryId").takeIf(String::isNotBlank))
            }
        }.filter {
            if (it.kind == ShortcutKind.SEARCH) shortcutSearchUrl(it.url, "preview") != null
            else it.url.toHttpUrlOrNull() != null
        }
    }.getOrDefault(emptyList())

    private fun write(updated: List<SavedShortcut>, durable: Boolean = false): Boolean {
        val json = JSONArray()
        updated.forEach {
            json.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("url", it.url).put("pinned", it.pinned).put("kind", it.kind.name)
                .put("sourceCollectionId", it.sourceCollectionId).put("sourceEntryId", it.sourceEntryId))
        }
        val edit = prefs.edit().putString("entries", json.toString())
        if (durable) { if (!edit.commit()) return false } else edit.apply()
        entries.value = updated
        return true
    }

    private companion object {
        const val ICON_LIMIT = 48
        const val ICON_TTL_MS = 72 * 60 * 60 * 1_000L
        val iconDiskLock = Any()
    }
}
