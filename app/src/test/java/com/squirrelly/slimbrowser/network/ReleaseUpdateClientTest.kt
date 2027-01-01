package com.squirrelly.slimbrowser.network

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseUpdateClientTest {
    private val applicationId = "com.squirrelly.slimbrowser"
    private val tag = "v0.1.1"
    private val file = "Slim-Duo-Browser-$tag"
    private val release = """{"tag_name":"$tag","assets":[{"name":"$file.apk"},{"name":"$file.json"}]}"""
    private val metadata = """{
        "tag":"$tag","version":"0.1.1","versionCode":3,"applicationId":"$applicationId",
        "apk":"$file.apk","sha256":"${"a".repeat(64)}"
    }"""

    private fun client(handler: (Request) -> Pair<Int, String>): ReleaseUpdateClient =
        ReleaseUpdateClient(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val (status, body) = handler(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("Fixture").body(body.toResponseBody()).build()
        }.build())

    @Test fun aPrivateFeed404OffersTheBrowserFallbackWithoutRequestingAssets() {
        val requests = mutableListOf<String>()
        val service = client {
            requests.add(it.url.host)
            assertEquals(null, it.header("Authorization"))
            404 to "{}"
        }
        assertEquals(ReleaseCheck.FeedUnavailable, service.check(2, applicationId))
        assertEquals(listOf("api.github.com"), requests)
    }

    @Test fun comparesAndroidVersionCodesAndLinksToTheMatchingRelease() {
        val service = client {
            if (it.url.host == "api.github.com") 200 to release else {
                assertEquals("${ReleaseUpdateClient.RELEASES_URL}/download/$tag/$file.json", it.url.toString())
                200 to metadata
            }
        }
        assertEquals(ReleaseCheck.Available("0.1.1", 3, "${ReleaseUpdateClient.RELEASES_URL}/tag/$tag",
            "${ReleaseUpdateClient.RELEASES_URL}/download/$tag/$file.apk", "a".repeat(64)),
            service.check(2, applicationId))
        assertEquals(ReleaseCheck.Current, service.check(3, applicationId))
        assertEquals(ReleaseCheck.Current, service.check(4, applicationId))
    }

    @Test fun refusesIncompleteReleasesAndUnrelatedApkMetadata() {
        for (badMetadata in listOf(
            metadata.replace(applicationId, "com.example.other"),
            metadata.replace("\"versionCode\":3", "\"versionCode\":3.5"),
            metadata.replace("\"version\":\"0.1.1\"", "\"version\":\"0.1.2\"")
        )) {
            val service = client { 200 to if (it.url.host == "api.github.com") release else badMetadata }
            assertEquals(ReleaseCheck.Failed, service.check(2, applicationId))
        }
        val incomplete = client { 200 to """{"tag_name":"$tag","assets":[{"name":"$file.json"}]}""" }
        assertEquals(ReleaseCheck.Failed, incomplete.check(2, applicationId))
    }
}
