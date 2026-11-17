package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context

internal data class MyAnimeListProgress(val status: String?, val watched: Int)

/** A missing cache entry means unknown. A record with a null status means MAL confirmed absence. */
internal class MyAnimeListProgressCache(context: Context) {
    private val preferences = context.getSharedPreferences("myanimelist_progress", Context.MODE_PRIVATE)

    fun open(accountId: Long): Map<Int, MyAnimeListProgress> {
        if (preferences.getLong(ACCOUNT, 0L) != accountId) {
            preferences.edit().clear().putLong(ACCOUNT, accountId).apply()
            return emptyMap()
        }
        return buildMap {
            preferences.all.forEach { (key, value) ->
                val id = key.toIntOrNull()?.takeIf { it > 0 } ?: return@forEach
                val record = value as? String ?: return@forEach
                val watched = record.substringAfter(':', "").toIntOrNull()?.takeIf { it >= 0 } ?: return@forEach
                val status = record.substringBefore(':').takeIf(String::isNotEmpty)
                put(id, MyAnimeListProgress(status, watched))
            }
        }
    }

    fun update(entries: Map<Int, MyAnimeListProgress>) {
        if (entries.isEmpty()) return
        val edit = preferences.edit()
        entries.forEach { (id, progress) ->
            edit.putString(id.toString(), "${progress.status.orEmpty()}:${progress.watched}")
        }
        edit.apply()
    }

    fun clear() {
        preferences.edit().clear().apply()
    }

    private companion object {
        const val ACCOUNT = "account"
    }
}
