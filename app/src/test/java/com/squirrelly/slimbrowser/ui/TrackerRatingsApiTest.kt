package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class TrackerRatingsApiTest {
    private fun api(body:()->String,requests:MutableList<Request>)=MyAnimeListApi(OkHttpClient.Builder().addInterceptor{ chain ->
        requests+=chain.request();Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body().toResponseBody()).build()
    }.build())
    private fun item(id:Int,score:String)="""{"node":{"id":$id,"title":"Show $id"},"list_status":{"status":"watching","num_episodes_watched":3$score}}"""
    private val anime=TrackedAnime(1,"Show",12,3,"watching",2025,personalScore=8)
    @Test fun ratedUsesServerScoreOrderAcrossStatusesAndStopsAtExplicitZero() {
        val requests=mutableListOf<Request>()
        val body="""{"data":[${item(1,",\"score\":10")},${item(2,",\"score\":8")},${item(3,",\"score\":0")}],"paging":{"next":"next"}}"""
        val page=api({body},requests).ratedEntries("token",25)
        assertEquals("list_score",requests.single().url.queryParameter("sort"))
        assertNull(requests.single().url.queryParameter("status"))
        assertEquals("25",requests.single().url.queryParameter("offset"))
        assertEquals(listOf(10,8),page.entries.map{it.personalScore});assertNull(page.nextOffset)
    }
    @Test fun positivePagesContinueAndMissingScoresAreErrorsRatherThanAnUnratedCutoff() {
        val requests=mutableListOf<Request>()
        var body="""{"data":[${item(1,",\"score\":8")}],"paging":{"next":"next"}}"""
        val api=api({body},requests)
        assertEquals(25,api.ratedEntries("token",0).nextOffset)
        body="""{"data":[${item(2,"")}],"paging":{"next":"next"}}"""
        assertThrows(MyAnimeListApi.Failure::class.java){api.ratedEntries("token",25)}
        body="""{"data":[],"paging":{}}"""
        assertNull(api.ratedEntries("token",25).nextOffset)
    }
    @Test fun scoreOnlyClearAndCompletionWritesAreConfirmedWithoutChangingUnrequestedFields() {
        val requests=mutableListOf<Request>()
        var body="""{"status":"watching","num_episodes_watched":3,"score":9}"""
        val api=api({body},requests)
        val saved=api.update("token",anime,null,score=9)
        assertEquals(9,saved.personalScore);assertEquals(3,saved.watched)
        fun fields()=(requests.last().body as FormBody).let{form->(0 until form.size).associate{form.name(it) to form.value(it)}}
        assertEquals(mapOf("score" to "9"),fields())
        body="""{"status":"watching","num_episodes_watched":3,"score":0}"""
        assertEquals(0,api.update("token",saved,null,score=0).personalScore)
        assertEquals(mapOf("score" to "0"),fields())
        body="""{"status":"completed","num_episodes_watched":12,"score":10}"""
        assertEquals(10,api.update("token",anime.copy(watched=12),null,"completed",10).personalScore)
        assertEquals(mapOf("status" to "completed","score" to "10"),fields())
    }
    @Test fun missingOrDifferentConfirmationIsAFailureAndInvalidScoresNeverSend() {
        val requests=mutableListOf<Request>()
        val api=api({"""{"status":"watching","num_episodes_watched":3}"""},requests)
        assertThrows(MyAnimeListApi.Failure::class.java){api.update("token",anime,null,score=9)}
        assertThrows(IllegalArgumentException::class.java){api.update("token",anime,null,score=11)}
        assertEquals(1,requests.size)
    }
}
