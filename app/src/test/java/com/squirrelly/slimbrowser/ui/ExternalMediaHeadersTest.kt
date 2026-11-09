package com.squirrelly.slimbrowser.ui

import android.content.Intent
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExternalMediaHeadersTest {
    @Test fun browserOptionRequiresDirectWebViewVideoFile() {
        for (file in listOf("movie.MP4?token=abc#start", "movie.webm", "movie.m4v", "movie.3gp")) {
            val url = "https://media.example/$file"
            assertTrue(file, canOpenMediaInBrowser(url, detected = false))
            assertFalse(file, canOpenMediaInBrowser(url, detected = true))
        }
        for (file in listOf("master.m3u8?name=movie.mp4", "manifest.mpd", "segment.ts", "movie.avi")) {
            val url = "https://media.example/$file"
            assertFalse(file, canOpenMediaInBrowser(url, detected = false))
            assertFalse(file, canOpenMediaInBrowser(url, detected = true))
        }
    }

    @Test fun mxFormatUnlocksControlledManifestAndSegmentAndPreservesLegacyExtras() {
        val context = mediaRequestContext(mapOf(
            "referer" to "https://embed.example/player",
            "ORIGIN" to "https://embed.example",
            "Authorization" to "must-not-forward",
            "Cookie" to "must-not-reuse"
        ))
        assertEquals(mapOf("Referer" to "https://embed.example/player", "Origin" to "https://embed.example"), context)
        val headers = linkedMapOf("User-Agent" to "SlimBrowser-test", "Cookie" to "fixture=allowed") + context
        val intent = Intent(Intent.ACTION_VIEW)
        putExternalMediaHeaders(intent, headers)
        val legacy = Intent(intent).apply { removeExtra("headers") }
        val generic = intent.getBundleExtra("android.media.intent.extra.HTTP_HEADERS")!!
        headers.forEach { (name, value) -> assertEquals(value, generic.getString(name)) }
        assertEquals("fixture=allowed", intent.getStringExtra("cookies"))
        assertEquals("SlimBrowser-test", intent.getStringExtra("user-agent"))
        assertArrayEquals(arrayOf("User-Agent", "SlimBrowser-test", "Cookie", "fixture=allowed",
            "Referer", "https://embed.example/player", "Origin", "https://embed.example"),
            intent.getStringArrayExtra("headers"))

        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true) {
            repeat(4) {
                server.accept().use { socket ->
                    socket.soTimeout = 3000
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine().split(" ")[1]
                    val received = generateSequence { reader.readLine() }
                        .takeWhile { it.isNotEmpty() }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    val allowed = headers.all { (name, value) -> received[name.lowercase()] == value }
                    val body = when {
                        !allowed -> ""
                        path == "/fixture.m3u8" ->
                            "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n#EXTINF:1,\nsegment.ts\n#EXT-X-ENDLIST\n"
                        else -> "fixture segment"
                    }
                    val status = if (allowed) "200 OK" else "403 Forbidden"
                    socket.getOutputStream().write(
                        "HTTP/1.1 $status\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()
                    )
                }
            }
        }
        try {
            val manifest = URL("http://127.0.0.1:${server.localPort}/fixture.m3u8")
            assertEquals(403, requestAsMx(manifest, legacy).first)
            val (status, playlist) = requestAsMx(manifest, intent)
            assertEquals(200, status)
            val segment = playlist.lineSequence().first { it.endsWith(".ts") }
            assertEquals(403, requestAsMx(URL(manifest, segment), legacy).first)
            assertEquals(200 to "fixture segment", requestAsMx(URL(manifest, segment), intent))
        } finally {
            server.close()
            worker.join(3000)
        }
    }

    // Models the documented extra format. Actual MX Player is exercised on-device.
    private val client = OkHttpClient()

    private fun requestAsMx(url: URL, intent: Intent): Pair<Int, String> {
        val request = Request.Builder().url(url)
        intent.getStringArrayExtra("headers").orEmpty().asList().chunked(2).forEach { (name, value) ->
            request.header(name, value)
        }
        return client.newCall(request.build()).execute().use { response ->
            response.code to response.body?.string().orEmpty()
        }
    }
}
