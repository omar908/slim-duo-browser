package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListApi
import com.squirrelly.slimbrowser.ui.bottomscreen.AnimeSeason
import com.squirrelly.slimbrowser.ui.bottomscreen.Season
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyAnimeListProbeTest {
    @Test fun titleSearchHonorsNextOffsetAndKeepsMembershipOnEachPage() {
        val requests=mutableListOf<Request>()
        val api=MyAnimeListApi(OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request())
            val next=if(requests.size==1) "\"paging\":{\"next\":\"https://api.myanimelist.net/v2/anime?offset=25\"}," else ""
            val body="""{$next"data":[{"node":{"id":${requests.size},"title":"Show","my_list_status":{"status":"watching","num_episodes_watched":3}}}]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        }.build())
        val first=api.search("token","Title")
        val second=api.search("token","Title",first.nextOffset!!)
        assertEquals(listOf("0","25"),requests.map{it.url.queryParameter("offset")})
        assertTrue(requests.all{it.url.queryParameter("q")=="Title"})
        assertEquals(25,first.nextOffset);assertEquals(null,second.nextOffset)
        assertEquals("watching",second.entries.single().status)
        assertEquals(3,second.entries.single().watched)
    }

    @Test fun openingARelationshipLoadsItsOwnMembershipAndOnlyExplicitAddWrites() {
        val requests = mutableListOf<Request>()
        val responses = listOf(
            """{"id":42,"title":"First","my_list_status":{"status":"completed","num_episodes_watched":12},
                "related_anime":[{"node":{"id":43,"title":"Next"},"relation_type":"sequel"}]}""",
            """{"id":43,"title":"Next","num_episodes":12}""",
            """{"status":"plan_to_watch","num_episodes_watched":0}"""
        )
        val api = MyAnimeListApi(OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body(responses[requests.lastIndex].toResponseBody()).build()
        }.build())
        val source = api.details("access", 42)
        val sequel = api.details("access", source.related.single().anime.id)
        assertEquals(null, sequel.status)
        assertEquals(0, sequel.watched)
        assertEquals(listOf("GET", "GET"), requests.map { it.method })
        val added = api.update("access", sequel, null, "plan_to_watch")
        assertEquals("plan_to_watch", added.status)
        assertEquals("/v2/anime/43/my_list_status", requests.last().url.encodedPath)
        assertEquals(mapOf("status" to "plan_to_watch"), formFields(requests.last()))
        assertEquals("Bearer access", requests.last().header("Authorization"))
        assertEquals("completed", source.status)
        assertTrue(sequel.related.isEmpty())
    }

    @Test fun relatedShowsUseOfficialIdsAndNeverInheritTheParentProgress() {
        val requests = mutableListOf<Request>()
        val response = """{"id":42,"title":"First season","my_list_status":{"status":"watching","num_episodes_watched":8},
            "related_anime":[
            {"node":{"id":43,"title":"Second season","main_picture":{"medium":"https://example.test/poster"},
              "related_anime":[{"node":{"id":44,"title":"Nested"}}]},"relation_type":"sequel","relation_type_formatted":"Sequel"},
            {"node":{"id":43,"title":"Duplicate"},"relation_type":"sequel"},
            {"node":{"id":41,"title":"Origin"},"relation_type":"alternative_version"},
            {"node":{"id":45,"title":"Other"}},
            {"node":{"id":42,"title":"Self"}}, {"node":{"id":0,"title":"Invalid"}},
            {"node":{"id":46}}, {}, null]}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body(response.toResponseBody()).build()
        }.build()
        val details = MyAnimeListApi(client).details("access", 42)
        assertEquals(listOf(43, 41, 45), details.related.map { it.anime.id })
        assertEquals(listOf("Sequel", "alternative version", "Related"), details.related.map { it.relation })
        assertEquals("https://example.test/poster", details.related.first().anime.poster)
        details.related.forEach {
            assertEquals(0, it.anime.watched)
            assertEquals(null, it.anime.status)
            assertTrue(it.anime.related.isEmpty())
        }
        assertEquals("GET", requests.single().method)
        assertTrue(requests.single().url.queryParameter("fields")!!.split(',').contains("related_anime"))
    }

    @Test fun listFiltersKeepTheirStatusAndOffsetWhenLoadingMore() {
        val statuses = listOf("watching", "completed", "on_hold", "dropped", "plan_to_watch")
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val status = request.url.queryParameter("status")
            val data = """{"data":[{"node":{"id":42,"title":"Example"},"list_status":{"status":"$status"}}],"paging":{"next":"more"}}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(data.toResponseBody()).build()
        }.build()
        val api = MyAnimeListApi(client)
        statuses.forEach { status ->
            val page = api.listEntries("access", status, 25)
            assertEquals(status, page.entries.single().status)
            assertEquals(50, page.nextOffset)
        }
        assertEquals(statuses, requests.map { it.url.queryParameter("status") })
        requests.forEach {
            assertEquals("/v2/users/@me/animelist", it.url.encodedPath)
            assertEquals("25", it.url.queryParameter("offset"))
            assertEquals("list_updated_at", it.url.queryParameter("sort"))
        }
    }

    @Test fun removalUsesAuthenticatedDeleteAndAcceptsEmptySuccessResponses() {
        val requests = mutableListOf<Request>()
        val codes = listOf(200, 204, 403)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val code = codes[requests.lastIndex]
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("Test response")
                .body((if (code == 200) "[]" else "").toResponseBody()).build()
        }.build()
        val api = MyAnimeListApi(client)
        api.remove("access", 42)
        api.remove("access", 42)
        val failure = assertThrows(MyAnimeListApi.Failure::class.java) { api.remove("access", 42) }
        assertEquals(403, failure.httpCode)
        requests.forEach {
            assertEquals("DELETE", it.method)
            assertEquals("/v2/anime/42/my_list_status", it.url.encodedPath)
            assertEquals("Bearer access", it.header("Authorization"))
        }
    }

    @Test fun checksAccountBeforeAndAfterSecretlessRefresh() {
        val requests = mutableListOf<Request>()
        val responses = listOf(
            """{"access_token":"original","refresh_token":"renew"}""",
            """{"id":123,"name":"test-user"}""",
            """{"access_token":"replacement","refresh_token":"next"}""",
            """{"id":123,"name":"test-user"}"""
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(responses[requests.lastIndex].toResponseBody()).build()
        }.build()

        val api = MyAnimeListApi(client)
        val tokens = api.exchange("callback-code", "pkce-verifier")
        assertEquals("test-user", api.profile(tokens.access).name)
        val refreshed = api.refresh(tokens.refresh)
        assertEquals(com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListAccount(123L, "test-user"), api.profile(refreshed.access))
        assertEquals(listOf("POST", "GET", "POST", "GET"), requests.map { it.method })
        assertEquals(listOf("/v1/oauth2/token", "/v2/users/@me", "/v1/oauth2/token", "/v2/users/@me"),
            requests.map { it.url.encodedPath })
        val exchange = formFields(requests[0])
        val refresh = formFields(requests[2])
        assertEquals("authorization_code", exchange["grant_type"])
        assertEquals("com.squirrelly.slimbrowser://myanimelist-auth", exchange["redirect_uri"])
        assertEquals("pkce-verifier", exchange["code_verifier"])
        assertEquals("refresh_token", refresh["grant_type"])
        assertEquals("renew", refresh["refresh_token"])
        assertEquals(exchange.getValue("client_id"), refresh.getValue("client_id"))
        assertFalse("client_secret" in exchange || "client_secret" in refresh)
        assertEquals("Bearer original", requests[1].header("Authorization"))
        assertEquals("Bearer replacement", requests[3].header("Authorization"))
    }

    @Test fun searchWatchingAddAndEpisodeUpdateUseMyAnimeListResults() {
        val requests = mutableListOf<Request>()
        val title = """{"id":42,"title":"Example Season 2","num_episodes":12,"start_season":{"year":2025}}"""
        val responses = listOf(
            """{"data":[{"node":$title,"list_status":{"status":"watching","num_episodes_watched":2}}],"paging":{"next":"next"}}""",
            """{"data":[{"node":$title}]}""",
            """{"status":"watching","num_episodes_watched":0}""",
            """{"status":"watching","num_episodes_watched":3}"""
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(responses[requests.lastIndex].toResponseBody()).build()
        }.build()
        val api = MyAnimeListApi(client)
        val watching = api.listEntries("access", "watching", 0)
        assertEquals(2, watching.entries.single().watched)
        assertEquals(25, watching.nextOffset)
        assertEquals("watching", requests[0].url.queryParameter("status"))
        val result = api.search("access", "Example & Season").entries.single()
        assertEquals("Example & Season", requests[1].url.queryParameter("q"))
        assertEquals(2025, result.year)
        val saved = api.update("access", result, watched = null, status = "watching")
        assertEquals("watching", saved.status)
        assertEquals(3, api.update("access", saved, watched = 3).watched)
        assertEquals(listOf("GET", "GET", "PATCH", "PATCH"), requests.map { it.method })
        assertEquals("/v2/anime/42/my_list_status", requests[2].url.encodedPath)
        assertEquals(mapOf("status" to "watching"), formFields(requests[2]))
        assertEquals(mapOf("num_watched_episodes" to "3"), formFields(requests[3]))
    }

    private fun formFields(request: Request): Map<String, String> {
        val body = request.body as FormBody
        return (0 until body.size).associate { body.name(it) to body.value(it) }
    }

    @Test fun seasonalReadsAllPagesAndDetailsPreserveMetadataAndProgress() {
        val requests = mutableListOf<Request>()
        val first = """{"id":1,"title":"First","genres":[{"name":"Drama"}]}"""
        val second = """{"id":2,"title":"Second","genres":[{"name":"Action"}]}"""
        val responses = listOf(
            """{"data":[{"node":$first}],"paging":{"next":"more"}}""",
            """{"data":[{"node":$second}]}""",
            """{"id":2,"title":"Second","synopsis":"Synopsis","status":"currently_airing",
                "start_season":{"season":"winter","year":2026},"num_episodes":12,
                "main_picture":{"medium":"https://cdn.myanimelist.net/poster.jpg","large":"https://cdn.myanimelist.net/large.jpg"},
                "alternative_titles":{"en":"Second","ja":"別名","synonyms":[" Alternate ","Alternate",""]},
                "studios":[{"id":2,"name":"Example Studio"}],"mean":8.25,"rank":80,
                "media_type":"tv","average_episode_duration":1440,
                "my_list_status":{"status":"watching","num_episodes_watched":7}}""",
            """{"status":"plan_to_watch","num_episodes_watched":0}""",
            """{"status":"dropped","num_episodes_watched":7}"""
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(responses[requests.lastIndex].toResponseBody()).build()
        }.build()
        val api = MyAnimeListApi(client)
        val season = AnimeSeason(2026, Season.WINTER)
        val anime = api.seasonal("access", season)
        assertEquals(listOf(1, 2), anime.map { it.id })
        assertEquals(listOf("Drama", "Action"), anime.flatMap { it.genres })
        assertEquals(AnimeSeason(2025, Season.FALL), season.previous())
        assertEquals("/v2/anime/season/2026/winter", requests[0].url.encodedPath)
        assertEquals("anime_num_list_users", requests[0].url.queryParameter("sort"))
        assertEquals("100", requests[1].url.queryParameter("offset"))
        val details = api.details("access", 2)
        assertEquals("Synopsis", details.synopsis)
        assertEquals("winter", details.season)
        assertEquals(7, details.watched)
        assertEquals("https://cdn.myanimelist.net/poster.jpg", details.poster)
        assertEquals("https://cdn.myanimelist.net/large.jpg", details.largePoster)
        assertEquals(listOf("Second", "別名", "Alternate"), details.titles)
        assertEquals(2, details.information.studios.single().id)
        assertEquals("Example Studio", details.information.studios.single().name)
        assertEquals(8.25, details.information.score)
        assertEquals(80, details.information.rank)
        assertEquals(1440, details.information.episodeSeconds)
        assertTrue(requests[2].url.queryParameter("fields")!!.split(',').containsAll(listOf("alternative_titles", "studios")))
        assertEquals("plan_to_watch", api.update("access", anime[0], null, "plan_to_watch").status)
        assertEquals(mapOf("status" to "plan_to_watch"), formFields(requests[3]))
        val dropped = api.update("access", details, null, "dropped")
        assertEquals("dropped", dropped.status)
        assertEquals(7, dropped.watched)
        assertEquals(mapOf("status" to "dropped"), formFields(requests[4]))
    }
}
