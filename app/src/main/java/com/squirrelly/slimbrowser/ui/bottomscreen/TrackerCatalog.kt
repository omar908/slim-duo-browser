package com.squirrelly.slimbrowser.ui.bottomscreen

import okhttp3.HttpUrl.Companion.toHttpUrl

internal enum class CatalogKind { TITLE, GENRE, STUDIO, CHARACTER, VOICE_ACTOR }
internal enum class CatalogAiring(val value: String) {
    AIRING("airing"), FINISHED("complete"), UPCOMING("upcoming")
}

internal enum class CatalogScope { SEARCH, BROWSE }
internal data class CatalogGenre(val id: Int, val name: String)
internal data class CatalogState(
    val query: CatalogQuery? = null,
    val entries: List<TrackedAnime>? = null,
    val nextPage: Int? = null,
    val failure: String? = null,
    val nameLookup: Pair<CatalogKind, String>? = null,
    val names: List<CatalogQuery> = emptyList(),
    val revision: Int = 0,
    val pageIds: List<Int> = emptyList()
)

internal data class CatalogQuery(
    val kind: CatalogKind, val label: String, val id: Int = 0, val airing: CatalogAiring? = null
) {
    fun malUrl(): String = when (kind) {
        CatalogKind.TITLE -> "https://myanimelist.net/anime.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", label).build().toString()
        CatalogKind.GENRE -> "https://myanimelist.net/anime/genre/$id"
        CatalogKind.STUDIO -> "https://myanimelist.net/anime/producer/$id"
        CatalogKind.CHARACTER -> "https://myanimelist.net/character/$id"
        CatalogKind.VOICE_ACTOR -> "https://myanimelist.net/people/$id"
    }
}
internal data class CastMember(
    val id: Int, val name: String, val language: String = "", val portrait: String? = null
)
internal data class AnimeCast(val character: CastMember, val actors: List<CastMember>)

/** Public discovery and cast data keyed by MyAnimeList ID. */
internal interface TrackerCatalog {
    data class Page(val entries: List<TrackedAnime>, val next: Int?)
    class Failure(message: String) : Exception(message)

    fun search(query: CatalogQuery, page: Int): Page
    fun find(kind: CatalogKind, name: String): List<CatalogQuery>
    fun genres(): List<CatalogGenre>
    fun cast(animeId: Int): List<AnimeCast>
}

internal fun catalogNameMalUrl(kind: CatalogKind, name: String): String =
    if (kind == CatalogKind.VOICE_ACTOR) {
        "https://myanimelist.net/people.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", name).build().toString()
    } else {
        "https://myanimelist.net/anime/producer"
    }
