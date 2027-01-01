package com.squirrelly.slimbrowser.network

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest

class ApkUpdateDownloadTest {
    @get:Rule val temporary = TemporaryFolder()
    private val bytes = "controlled APK bytes".toByteArray()
    private val checksum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val release = ReleaseCheck.Available("0.1.2", 4, "https://github.com/release",
        "https://github.com/omar908/slim-duo-browser/releases/download/v0.1.2/Slim-Duo-Browser-v0.1.2.apk", checksum)
    private fun downloader(body: ByteArray = bytes, status: Int = 200) = ApkUpdateDownload(OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("Fixture")
                .body(body.toResponseBody()).build()
        }.build())

    @Test fun promotesOnlyChecksumAndSignatureVerifiedBytes() = runBlocking {
        val directory = temporary.newFolder()
        var verified = false
        val apk = downloader().download(release, directory, {
            assertArrayEquals(bytes, it.readBytes()); verified = true
        }) { _, _ -> }
        assertTrue(verified)
        assertTrue(apk.extension == "apk")
        assertArrayEquals(bytes, apk.readBytes())
        assertEquals(listOf(apk), directory.listFiles()!!.toList())
    }

    @Test fun checksumFailureNeverInvokesVerifierOrLeavesAnApk() {
        val directory = temporary.newFolder()
        assertThrows(IOException::class.java) {
            runBlocking { downloader("corrupted".toByteArray()).download(release, directory, { fail("Unverified checksum") }) { _, _ -> } }
        }
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun signatureFailureAndHttpFailureRemovePartialFiles() {
        for (status in listOf(200, 404)) {
            val directory = temporary.newFolder()
            assertThrows(IOException::class.java) {
                runBlocking { downloader(status = status).download(release, directory, { throw IOException("Wrong signer") }) { _, _ -> } }
            }
            assertTrue(directory.listFiles()!!.isEmpty())
        }
    }

    @Test fun cancellationNeverPromotesTheDownload() {
        val directory = temporary.newFolder()
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            runBlocking { downloader().download(release, directory, { }) { _, _ -> cancel() } }
        }
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun rejectsOversizedContentBeforeVerification() {
        val directory = temporary.newFolder()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val body = object : okhttp3.ResponseBody() {
                override fun contentType(): okhttp3.MediaType? = null
                override fun contentLength() = ApkUpdateDownload.MAX_APK_BYTES + 1
                override fun source() = okio.Buffer()
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Fixture").body(body).build()
        }.build()
        assertThrows(IOException::class.java) {
            runBlocking { ApkUpdateDownload(client).download(release, directory, { fail("Too large") }) { _, _ -> } }
        }
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun restrictsDownloadsAndRedirectsToHttpsGitHubReleaseHosts() {
        for (url in listOf("http://github.com/file", "https://github.com.evil.test/file", "https://evil.test/file",
            "https://github.com:444/file", "https://user:secret@github.com/file")) {
            assertFalse(url, ApkUpdateDownload.trustedUpdateUrl(url))
        }
        for (host in listOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")) {
            assertTrue(ApkUpdateDownload.trustedUpdateUrl("https://$host/path"))
        }
    }
}
