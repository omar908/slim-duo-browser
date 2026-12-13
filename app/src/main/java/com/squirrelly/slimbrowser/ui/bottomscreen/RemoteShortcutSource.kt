package com.squirrelly.slimbrowser.ui.bottomscreen

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

internal data class RemoteShortcutSource(
    val id: String, val url: String, val name: String, val enabled: Boolean = true,
    val collectionId: String? = null, val revision: Long = 0,
    val lastSuccess: Long? = null, val lastChecked: Long? = null,
    val etag: String? = null, val modified: String? = null, val error: String? = null
)
internal data class RemoteShortcutPreview(val sourceId: String, val revision: Long,
    val collection: ShortcutCollection, val etag: String?, val modified: String?,
    val addedEntries: List<SharedShortcut>, val changedEntries: List<SharedShortcut>, val removedEntries: List<SavedShortcut>) {
    val added get() = addedEntries.size
    val changed get() = changedEntries.size
    val removed get() = removedEntries.size
}
internal data class RemoteCollectionUi(val busy: Boolean = false, val preview: RemoteShortcutPreview? = null,
    val error: String? = null, val notice: Int? = null)

internal fun remoteShortcutUrl(value: String): String? = value.trim().takeIf { it.length <= 8192 }?.toHttpUrlOrNull()?.takeIf {
    it.scheme == "https" && it.username.isEmpty() && it.password.isEmpty() && it.fragment == null
}?.toString()

internal object RemoteShortcutSourceJson {
    fun encode(sources: List<RemoteShortcutSource>): String = JSONArray().apply {
        sources.forEach { s -> put(JSONObject().put("id",s.id).put("url",s.url).put("name",s.name).put("enabled",s.enabled)
            .put("collectionId",s.collectionId).put("revision",s.revision).put("lastSuccess",s.lastSuccess)
            .put("lastChecked",s.lastChecked).put("etag",s.etag).put("modified",s.modified).put("error",s.error)) }
    }.toString()
    fun decode(text: String): List<RemoteShortcutSource> = runCatching {
        val array=JSONArray(text)
        (0 until array.length()).map { index ->
            val item=array.getJSONObject(index)
            fun optional(key:String)=item.optString(key).takeIf{it.isNotBlank() && it!="null"}
            RemoteShortcutSource(item.getString("id"),remoteShortcutUrl(item.getString("url")) ?: error("Invalid source URL"),
                item.getString("name"),item.optBoolean("enabled",true),optional("collectionId"),item.optLong("revision"),
                item.optLong("lastSuccess").takeIf{it>0},item.optLong("lastChecked").takeIf{it>0},optional("etag"),optional("modified"),optional("error"))
        }.distinctBy{it.id}
    }.getOrDefault(emptyList())
}
