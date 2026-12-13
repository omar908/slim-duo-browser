package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerApiRetryTest {
    @Test fun okhttpInternal503FollowupsCannotExceedTheLogicalBudget() {
        val count = java.util.concurrent.atomic.AtomicInteger()
        val server = java.net.ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        val worker = kotlin.concurrent.thread(isDaemon = true) {
            try {
                while (!server.isClosed) server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    while (!input.readLine().isNullOrEmpty()) { }
                    count.incrementAndGet()
                    socket.getOutputStream().write("HTTP/1.1 503 Unavailable\r\nRetry-After: 0\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    socket.getOutputStream().flush()
                }
            } catch (_: java.net.SocketException) { }
        }
        try {
            val transport = TrackerApiTransport(OkHttpClient(), {})
            val request = Request.Builder().url("http://127.0.0.1:${server.localPort}/").build()
            assertEquals(503, transport.execute(request) { it.code })
            assertEquals(2, count.get())
        } finally { server.close(); worker.join(1000) }
    }
    private fun response(request: Request, code: Int, body: String = "{}", after: String? = null): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(body.toResponseBody()).apply { if (after != null) header("Retry-After", after) }.build()

    @Test fun transientFailuresHaveExactlyOneAdditionalAttempt() {
        for (code in listOf(408, 429, 500, 502, 503, 504)) {
            var attempts=0
            val waits=mutableListOf<Long>()
            val client=OkHttpClient.Builder().addInterceptor { chain -> response(chain.request(), if (++attempts==1) code else 200) }.build()
            val transport=TrackerApiTransport(client, { waits.add(it) })
            assertEquals(200, transport.execute(Request.Builder().url("https://example.test/").build()) { it.code })
            assertEquals(2,attempts); assertEquals(listOf(250L),waits)
        }
        var attempts=0
        val transport=TrackerApiTransport(OkHttpClient.Builder().addInterceptor { chain -> attempts++;response(chain.request(),503) }.build(), {})
        assertEquals(503,transport.execute(Request.Builder().url("https://example.test/").build()){it.code})
        assertEquals(2,attempts)
    }
    @Test fun transportFailureRecoversButMalformedAndPermanentFailuresDoNotRetry() {
        var attempts=0
        val transport=TrackerApiTransport(OkHttpClient.Builder().addInterceptor { chain ->
            if (++attempts==1) throw java.net.SocketTimeoutException("fixture")
            response(chain.request(),200)
        }.build(), {})
        assertEquals(200,transport.execute(Request.Builder().url("https://example.test/").build()){it.code})
        assertEquals(2,attempts)
        for (code in listOf(400,401,403,404,422)) {
            attempts=0
            val t=TrackerApiTransport(OkHttpClient.Builder().addInterceptor { chain -> attempts++;response(chain.request(),code) }.build(), { fail("No retry") })
            assertEquals(code,t.execute(Request.Builder().url("https://example.test/").build()){it.code})
            assertEquals(1,attempts)
        }
        attempts=0
        val api=MyAnimeListApi(OkHttpClient.Builder().addInterceptor { chain -> attempts++;response(chain.request(),200,"bad json") }.build())
        assertThrows(MyAnimeListApi.Failure::class.java){api.profile("token")};assertEquals(1,attempts)
    }
    @Test fun rateLimitWaitIsHonoredOrSurfacedWithoutEarlyRetry() {
        for (after in listOf("1","120","Fri, 11 Dec 2026 12:00:01 GMT","Fri, 11 Dec 2026 12:02:00 GMT")) {
            var attempts=0
            val waits=mutableListOf<Long>()
            val t=TrackerApiTransport(OkHttpClient.Builder().addInterceptor { chain -> attempts++;response(chain.request(),429,after=after) }.build(), { waits.add(it) }, { java.time.Instant.parse("2026-12-11T12:00:00Z").toEpochMilli() })
            assertEquals(429,t.execute(Request.Builder().url("https://example.test/").build()){it.code})
            if(after=="1" || after.contains("12:00:01")) { assertEquals(2,attempts);assertEquals(listOf(1000L),waits) }
            else {assertEquals(1,attempts);assertTrue(waits.isEmpty())}
        }
    }
    @Test fun oauthNeverRetriesAndSafeAbsoluteUpdatesReuseTheSamePayload() {
        var attempts=0
        val api=MyAnimeListApi(OkHttpClient.Builder().addInterceptor { chain -> attempts++;response(chain.request(),503) }.build())
        assertThrows(MyAnimeListApi.Failure::class.java){api.refresh("refresh")};assertEquals(1,attempts)
        attempts=0
        assertThrows(MyAnimeListApi.Failure::class.java){api.exchange("code","verifier")};assertEquals(1,attempts)
        val requests=mutableListOf<Request>()
        val saved=MyAnimeListApi(OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request());response(chain.request(),if(requests.size==1)503 else 200,"""{"status":"watching","num_episodes_watched":4}""")
        }.build()).update("token",TrackedAnime(42,"Show",12,3,"watching",2026),4)
        assertEquals(4,saved.watched);assertEquals(2,requests.size);assertEquals("PATCH",requests[0].method)
        assertSame(requests[0].body,requests[1].body)
    }
    @Test fun catalogUsesTheSameRetryAndFailurePolicy() {
        var attempts=0
        val catalog=TenraiTrackerCatalog(OkHttpClient.Builder().addInterceptor { chain ->
            attempts++;response(chain.request(),if(attempts==1)502 else 200,"""{"data":[]}""")
        }.build())
        assertTrue(catalog.genres().isEmpty());assertEquals(2,attempts)
    }
    @Test fun securityAndInterruptedRequestsAreNotRetried() {
        for (failure in listOf(IOException("connection"),javax.net.ssl.SSLException("tls"),java.io.InterruptedIOException("cancelled"))) {
            var attempts=0
            val t=TrackerApiTransport(OkHttpClient.Builder().addInterceptor { attempts++;throw failure }.build(), {})
            assertThrows(IOException::class.java){t.execute(Request.Builder().url("https://example.test/").build()){it.code}}
            assertEquals(if(failure.javaClass==IOException::class.java)2 else 1,attempts)
        }
    }
}
