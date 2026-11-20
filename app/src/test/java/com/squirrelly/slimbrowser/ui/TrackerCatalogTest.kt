package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogState
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogScope
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogGenre
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogAiring
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListTracker
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogKind
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogQuery
import com.squirrelly.slimbrowser.ui.bottomscreen.TenraiTrackerCatalog
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerCatalog
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerCatalogTest {
    @Test fun browsingAndEachLookupKeepIndependentResultsFiltersAndPagination() {
        val browse = CatalogState(
            query = CatalogQuery(CatalogKind.GENRE, "Action", 1, CatalogAiring.AIRING),
            entries = emptyList(), nextPage = 3)
        val studio = CatalogState(query = CatalogQuery(CatalogKind.STUDIO, "Sunrise", 14), nextPage = 2)
        val actor = CatalogState(nameLookup = CatalogKind.VOICE_ACTOR to "Megumi")
        val state = MyAnimeListTracker.State()
            .withCatalog(CatalogScope.BROWSE, CatalogKind.TITLE, browse)
            .withCatalog(CatalogScope.SEARCH, CatalogKind.STUDIO, studio)
            .withCatalog(CatalogScope.SEARCH, CatalogKind.VOICE_ACTOR, actor)
        assertSame(browse, state.catalog(CatalogScope.BROWSE, CatalogKind.VOICE_ACTOR))
        assertSame(studio, state.catalog(CatalogScope.SEARCH, CatalogKind.STUDIO))
        assertSame(actor, state.catalog(CatalogScope.SEARCH, CatalogKind.VOICE_ACTOR))
        val failed = state.withCatalog(CatalogScope.SEARCH, CatalogKind.STUDIO,
            studio.copy(failure = "Unavailable"))
        assertEquals(3, failed.catalogBrowse.nextPage)
        assertEquals(CatalogAiring.AIRING, failed.catalogBrowse.query?.airing)
        assertSame(actor, failed.lookups[CatalogKind.VOICE_ACTOR])
    }

    @Test fun genreOptionsUsePublicMalIdsAndRejectIncompleteRecords() {
        var request: Request? = null
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            request = chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"data":[
                    {"mal_id":8,"name":"Drama"},{"mal_id":1,"name":"Action"},
                    {"mal_id":8,"name":"Drama"},{"mal_id":0,"name":"Invalid"}]}""".toResponseBody()).build()
        }.build()
        assertEquals(listOf(CatalogGenre(1, "Action"), CatalogGenre(8, "Drama")),
            TenraiTrackerCatalog(client).genres())
        assertEquals("/v1/genres/anime", request!!.url.encodedPath)
        assertNull(request!!.header("Authorization"))
        assertNull(request!!.header("Cookie"))
    }

    @Test fun fallbacksOpenTheCorrespondingMalPageAndEncodeSearchText() {
        val search = CatalogQuery(CatalogKind.TITLE, "A & B #日本").malUrl().toHttpUrl()
        assertEquals("myanimelist.net", search.host)
        assertEquals("/anime.php", search.encodedPath)
        assertEquals("A & B #日本", search.queryParameter("q"))
        assertEquals("/anime/genre/8", CatalogQuery(CatalogKind.GENRE, "Drama", 8).malUrl().toHttpUrl().encodedPath)
        assertEquals("/anime/producer/2", CatalogQuery(CatalogKind.STUDIO, "Studio", 2).malUrl().toHttpUrl().encodedPath)
        assertEquals("/character/8", CatalogQuery(CatalogKind.CHARACTER, "Character", 8).malUrl().toHttpUrl().encodedPath)
        assertEquals("/people/9", CatalogQuery(CatalogKind.VOICE_ACTOR, "Actor", 9).malUrl().toHttpUrl().encodedPath)
    }

    @Test fun missingCatalogDataIsAFailureInsteadOfAnEmptyList() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"message":"unexpected response"}""".toResponseBody()).build()
        }.build()
        val catalog = TenraiTrackerCatalog(client)
        val failure = assertThrows(TrackerCatalog.Failure::class.java) {
            catalog.search(CatalogQuery(CatalogKind.TITLE, "Example"), 1)
        }
        assertEquals("Catalog returned an incomplete response.", failure.message)
    }
    @Test fun nameResultsResolveToMalIdsAndAiringFilterAppliesToTheirAnime() {
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val data = when (request.url.encodedPath) {
                "/v1/producers" -> """{"data":[{"mal_id":14,"titles":[{"type":"Default","title":"Sunrise"}]}]}"""
                "/v1/people" -> """{"data":[{"mal_id":14,"name":"Hayashibara, Megumi"}]}"""
                else -> """{"data":[{"mal_id":1,"title":"Cowboy Bebop"}]}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(data.toResponseBody()).build()
        }.build()
        val catalog = TenraiTrackerCatalog(client)
        val studio = catalog.find(CatalogKind.STUDIO, "Sunrise").single()
        assertEquals(CatalogQuery(CatalogKind.STUDIO, "Sunrise", 14), studio)
        val actor = catalog.find(CatalogKind.VOICE_ACTOR, "Megumi Hayashibara").single()
        assertEquals(CatalogQuery(CatalogKind.VOICE_ACTOR, "Hayashibara, Megumi", 14), actor)
        assertEquals("Megumi Hayashibara", requests[1].url.queryParameter("q"))
        assertEquals("voice", requests[1].url.queryParameter("credit"))
        assertEquals("true", requests[1].url.queryParameter("sfw"))
        val airing = com.squirrelly.slimbrowser.ui.bottomscreen.CatalogAiring.FINISHED
        assertEquals(1, catalog.search(actor.copy(airing = airing), 2).entries.single().id)
        assertEquals("14", requests[2].url.queryParameter("voice_actors"))
        assertEquals("complete", requests[2].url.queryParameter("status"))
        assertEquals("2", requests[2].url.queryParameter("page"))
    }

    @Test fun catalogAndCastUsePublicLookupsAndPreserveMalIds() {
        val requests = mutableListOf<Request>()
        val anime = """{"mal_id":42,"title":"A Show"}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val data = when (request.url.encodedPath) {
                "/v1/anime/42/characters" -> """{"data":[{"character":{"mal_id":8,"name":"Character","images":{"jpg":{"image_url":"https://cdn.myanimelist.net/character.jpg"}}},
                    "voice_actors":[{"person":{"mal_id":9,"name":"Actor","images":{"jpg":{"small_image_url":"https://cdn.myanimelist.net/actor.jpg"}}},"language":"Japanese"}]}]}"""
                else -> """{"data":[$anime],"pagination":{"has_next_page":true}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(data.toResponseBody()).build()
        }.build()
        val catalog = TenraiTrackerCatalog(client)
        assertEquals(3, catalog.search(CatalogQuery(CatalogKind.GENRE, "Drama", 8), 2).next)
        assertEquals("8", requests[0].url.queryParameter("genres"))
        assertEquals("2", requests[0].url.queryParameter("page"))
        assertEquals(42, catalog.search(CatalogQuery(CatalogKind.STUDIO, "Studio", 2), 1).entries.single().id)
        assertEquals("2", requests[1].url.queryParameter("producers"))
        assertEquals(42, catalog.search(CatalogQuery(CatalogKind.TITLE, "A & B"), 1).entries.single().id)
        assertEquals("A & B", requests[2].url.queryParameter("q"))
        val member = catalog.cast(42).single()
        assertEquals(8, member.character.id)
        assertEquals("https://cdn.myanimelist.net/character.jpg", member.character.portrait)
        assertEquals("https://cdn.myanimelist.net/actor.jpg", member.actors.single().portrait)
        assertEquals("Japanese", member.actors.single().language)
        assertEquals(42, catalog.search(CatalogQuery(CatalogKind.CHARACTER, member.character.name, 8), 1).entries.single().id)
        assertEquals(42, catalog.search(CatalogQuery(CatalogKind.VOICE_ACTOR, member.actors.single().name, 9), 1).entries.single().id)
        assertEquals("8", requests[4].url.queryParameter("characters"))
        assertEquals("9", requests[5].url.queryParameter("voice_actors"))
        assertTrue(requests.all { it.method == "GET" && it.url.host == "api.tenrai.org" &&
            it.header("Authorization") == null && it.header("Cookie") == null && it.header("X-API-Key") == null })
    }
}
