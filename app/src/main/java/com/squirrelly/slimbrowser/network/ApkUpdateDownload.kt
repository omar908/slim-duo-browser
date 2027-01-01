package com.squirrelly.slimbrowser.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** App-private, bounded downloads. Only verified files are promoted to an installable APK. */
internal class ApkUpdateDownload(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.MINUTES)
        .readTimeout(15, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            val url = chain.request().url
            if (!trustedUpdateUrl(url.toString())) throw IOException("Untrusted update host")
            chain.proceed(chain.request())
        }.build()
) {
    suspend fun download(
        release: ReleaseCheck.Available,
        directory: File,
        verify: (File) -> Unit,
        progress: (Long, Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        require(trustedUpdateUrl(release.apkUrl))
        require(Regex("[a-fA-F0-9]{64}").matches(release.sha256))
        check(directory.isDirectory || directory.mkdirs())
        // Keep installer files briefly: Android may still be reading one after Settings closes.
        directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > TimeUnit.DAYS.toMillis(1) }
            ?.forEach { it.delete() }
        val partial = File.createTempFile("update-", ".partial", directory)
        val ready = File(directory, partial.name.removeSuffix(".partial") + ".apk")
        var complete = false
        val call = client.newCall(Request.Builder().url(release.apkUrl).build())
        // Closing Settings or pressing Cancel closes a blocked socket as well as cancelling the loop.
        val cancellation = CoroutineScope(coroutineContext).launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("Update download failed")
                val body = response.body ?: throw IOException("Missing APK")
                val length = body.contentLength()
                if (length > MAX_APK_BYTES) throw IOException("APK too large")
                val digest = MessageDigest.getInstance("SHA-256")
                var received = 0L
                body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > MAX_APK_BYTES) throw IOException("APK too large")
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            progress(received, length)
                        }
                    }
                }
                if (received == 0L || (length >= 0 && received != length)) throw IOException("Incomplete APK")
                val expected = release.sha256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                if (!MessageDigest.isEqual(expected, digest.digest())) throw IOException("APK checksum mismatch")
            }
            coroutineContext.ensureActive()
            verify(partial)
            coroutineContext.ensureActive()
            if (!partial.renameTo(ready)) throw IOException("Could not prepare APK")
            complete = true
            ready
        } finally {
            cancellation.cancel()
            partial.delete()
            if (!complete) ready.delete()
        }
    }

    companion object {
        const val MAX_APK_BYTES = 256L * 1024 * 1024
        internal fun trustedUpdateUrl(value: String): Boolean {
            val parsed = value.toHttpUrlOrNull() ?: return false
            return parsed.scheme == "https" && parsed.port == 443 &&
                parsed.username.isEmpty() && parsed.password.isEmpty() &&
                parsed.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
        }
    }
}
