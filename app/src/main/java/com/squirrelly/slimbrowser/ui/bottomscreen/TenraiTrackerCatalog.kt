package com.squirrelly.slimbrowser.ui.bottomscreen

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Tenrai's public catalog uses MyAnimeList identifiers. */
internal class TenraiTrackerCatalog(private val http: OkHttpClient) : TrackerCatalog {
    private val transport = TrackerApiTransport(http)
    override fun search(query: CatalogQuery, page: Int): TrackerCatalog.Page {
        val url = "$BASE_URL/anime".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "25")
            .addQueryParameter("sfw", "true")
            .addQueryParameter("order_by", "members")
            .addQueryParameter("sort", "desc")
        query.airing?.let { url.addQueryParameter("status", it.value) }
        when (query.kind) {
            CatalogKind.TITLE -> query.label.takeIf(String::isNotBlank)?.let { url.addQueryParameter("q", it) }
            CatalogKind.GENRE -> url.addQueryParameter("genres", query.id.toString())
            CatalogKind.STUDIO -> url.addQueryParameter("producers", query.id.toString())
            CatalogKind.CHARACTER -> url.addQueryParameter("characters", query.id.toString())
            CatalogKind.VOICE_ACTOR -> url.addQueryParameter("voice_actors", query.id.toString())
        }
        val response = read(url.build())
        val entries = response.results().objects().mapNotNull { anime ->
            val id = anime.optInt("mal_id")
            val title = anime.optString("title")
            if (id <= 0 || title.isBlank()) return@mapNotNull null
            val pictures = anime.optJSONObject("images")?.optJSONObject("jpg")
            val titles = anime.optJSONArray("titles").objects().mapNotNull { it.opt("title") as? String }
            TrackedAnime(id, title, anime.optInt("episodes"), 0, null, anime.optInt("year"),
                poster = pictures?.opt("image_url") as? String, largePoster = pictures?.opt("large_image_url") as? String,
                alternatives = titles)
        }.distinctBy { it.id }
        val next = if (response.optJSONObject("pagination")?.optBoolean("has_next_page") == true) page + 1 else null
        return TrackerCatalog.Page(entries, next)
    }

    override fun find(kind: CatalogKind, name: String): List<CatalogQuery> {
        val path = when (kind) {
            CatalogKind.STUDIO -> "producers"
            CatalogKind.VOICE_ACTOR -> "people"
            else -> error("Unsupported catalog name lookup: $kind")
        }
        val url = "$BASE_URL/$path".toHttpUrl().newBuilder()
            .addQueryParameter("q", name).addQueryParameter("limit", "25")
        if (kind == CatalogKind.VOICE_ACTOR) {
            url.addQueryParameter("credit", "voice").addQueryParameter("sfw", "true")
        }
        return read(url.build()).results().objects().mapNotNull { item ->
            val id = item.optInt("mal_id")
            val label = if (kind == CatalogKind.STUDIO) {
                val titles = item.optJSONArray("titles").objects()
                (titles.firstOrNull { it.optString("type") == "Default" } ?: titles.firstOrNull())
                    ?.opt("title") as? String
            } else {
                item.opt("name") as? String
            }
            if (id > 0 && !label.isNullOrBlank()) CatalogQuery(kind, label, id) else null
        }.distinctBy { it.id }
    }

    override fun genres(): List<CatalogGenre> =
        read("$BASE_URL/genres/anime".toHttpUrl()).results().objects().mapNotNull { item ->
            val id = item.optInt("mal_id")
            val name = item.optString("name")
            if (id > 0 && name.isNotBlank()) CatalogGenre(id, name) else null
        }.distinctBy { it.id }.sortedBy { it.name }

    override fun cast(animeId: Int): List<AnimeCast> =
        read("$BASE_URL/anime/$animeId/characters".toHttpUrl()).results().objects()
            .mapNotNull { item ->
                val character = member(item.optJSONObject("character")) ?: return@mapNotNull null
                val actors = item.optJSONArray("voice_actors").objects().mapNotNull {
                    member(it.optJSONObject("person"), it.optString("language"))
                }
                AnimeCast(character, actors)
            }

    private fun member(data: JSONObject?, language: String = ""): CastMember? {
        val id = data?.optInt("mal_id") ?: 0
        val name = data?.optString("name").orEmpty()
        if (id <= 0 || name.isBlank()) return null
        val images = data?.optJSONObject("images")?.optJSONObject("jpg")
        val portrait = images?.opt("small_image_url") as? String ?: images?.opt("image_url") as? String
        return CastMember(id, name, language, portrait)
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

    private fun JSONObject.results(): JSONArray = optJSONArray("data")
        ?: throw TrackerCatalog.Failure("Catalog returned an incomplete response.")

    private fun read(url: okhttp3.HttpUrl): JSONObject {
        try {
            return transport.execute(Request.Builder().url(url).get().build()) { response ->
                if (!response.isSuccessful) throw TrackerCatalog.Failure("Catalog unavailable (HTTP ${response.code}).")
                val source = response.body?.source() ?: throw TrackerCatalog.Failure("Catalog returned an empty response.")
                if (source.request(2 * 1024 * 1024L + 1)) throw TrackerCatalog.Failure("Catalog response is too large.")
                JSONObject(source.readUtf8())
            }
        } catch (_: IOException) {
            throw TrackerCatalog.Failure("Could not reach the catalog.")
        } catch (_: JSONException) {
            throw TrackerCatalog.Failure("Catalog returned an invalid response.")
        }
    }

    private companion object {
        const val BASE_URL = "https://api.tenrai.org/v1"
    }
}
