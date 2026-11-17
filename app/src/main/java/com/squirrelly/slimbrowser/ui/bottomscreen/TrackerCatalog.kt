package com.squirrelly.slimbrowser.ui.bottomscreen

import okhttp3.HttpUrl.Companion.toHttpUrl

internal enum class CatalogKind { TITLE, GENRE, STUDIO, CHARACTER, VOICE_ACTOR }
internal data class CatalogQuery(val kind: CatalogKind, val label: String, val id: Int = 0) {
    fun malUrl(): String = when (kind) {
        CatalogKind.TITLE -> "https://myanimelist.net/anime.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", label).build().toString()
        CatalogKind.GENRE -> "https://myanimelist.net/anime/genre/$id"
        CatalogKind.STUDIO -> "https://myanimelist.net/anime/producer/$id"
        CatalogKind.CHARACTER -> "https://myanimelist.net/character/$id"
        CatalogKind.VOICE_ACTOR -> "https://myanimelist.net/people/$id"
    }
}
internal data class CastMember(val id: Int, val name: String, val language: String = "")
internal data class AnimeCast(val character: CastMember, val actors: List<CastMember>)

/** Public discovery and cast data keyed by MyAnimeList ID. */
internal interface TrackerCatalog {
    data class Page(val entries: List<TrackedAnime>, val next: Int?)
    class Failure(message: String) : Exception(message)

    fun search(query: CatalogQuery, page: Int): Page
    fun cast(animeId: Int): List<AnimeCast>
}
