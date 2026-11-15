package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import com.squirrelly.slimbrowser.privacy.SiteKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class PageShortcut(val id: String, val title: String, val url: String, val pinned: Boolean = false)

internal class ShortcutStore(context: Context) {
    private val prefs = context.getSharedPreferences("page_shortcuts", Context.MODE_PRIVATE)
    private val entries = MutableStateFlow(readEntries())
    val shortcuts = entries.asStateFlow()
    private val icons = LruCache<SiteKey, Bitmap>(48)
    private val iconChanges = MutableStateFlow(0)
    val iconRevision = iconChanges.asStateFlow()

    fun save(id: String?, title: String, url: String): Boolean {
        val cleanUrl = url.trim()
        val parsed = cleanUrl.toHttpUrlOrNull() ?: return false
        val cleanTitle = title.trim().ifBlank { parsed.host }
        val existing = id?.let { key -> entries.value.firstOrNull { it.id == key } }
        if (id != null && existing == null) return false
        val updated = existing?.copy(title = cleanTitle, url = cleanUrl)
            ?: PageShortcut(UUID.randomUUID().toString(), cleanTitle, cleanUrl)
        write(if (existing == null) entries.value + updated else entries.value.map {
            if (it.id == id) updated else it
        })
        return true
    }

    fun togglePinned(id: String) = write(entries.value.map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
    fun delete(id: String) = write(entries.value.filterNot { it.id == id })

    fun cacheIcon(url: String, bitmap: Bitmap) {
        val origin = SiteKey.fromUrl(url) ?: return
        if (bitmap.isRecycled) return
        val scale = (96f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val cached = if (scale == 1f) bitmap else Bitmap.createScaledBitmap(bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        if (icons.put(origin, cached) !== cached) iconChanges.value++
    }

    fun icon(url: String): Bitmap? = SiteKey.fromUrl(url)?.let(icons::get)

    private fun readEntries(): List<PageShortcut> = runCatching {
        val json = JSONArray(prefs.getString("entries", "[]"))
        List(json.length()) { index ->
            json.getJSONObject(index).let {
                PageShortcut(it.getString("id"), it.getString("title"), it.getString("url"), it.optBoolean("pinned"))
            }
        }.filter { it.url.toHttpUrlOrNull() != null }
    }.getOrDefault(emptyList())

    private fun write(updated: List<PageShortcut>) {
        val json = JSONArray()
        updated.forEach {
            json.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("url", it.url).put("pinned", it.pinned))
        }
        prefs.edit().putString("entries", json.toString()).apply()
        entries.value = updated
    }
}
