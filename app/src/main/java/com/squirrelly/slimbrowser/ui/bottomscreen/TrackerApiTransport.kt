package com.squirrelly.slimbrowser.ui.bottomscreen

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException

/** One additional attempt for replay-safe Tracker operations; OAuth POSTs are excluded. */
internal class TrackerApiTransport(
    http: OkHttpClient,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val now: () -> Long = System::currentTimeMillis
) {
    private class AttemptBudget(val limit: Int) {
        var used = 0
        @Synchronized fun acquire(): Boolean = if (used < limit) { used++; true } else false
    }
    private val client = http.newBuilder().retryOnConnectionFailure(false)
        .addNetworkInterceptor { chain ->
            val budget = chain.request().tag(AttemptBudget::class.java)
            // OkHttp can follow a 503/Retry-After: 0 independently of connection retries.
            // Count those exchanges too, so a logical operation never sends a third request.
            if (budget != null && !budget.acquire()) throw ProtocolException("Tracker retry limit reached")
            chain.proceed(chain.request())
        }.build()

    fun <T> execute(request: Request, replaySafe: Boolean = request.method in listOf("GET", "HEAD", "DELETE"),
                    read: (Response) -> T): T {
        val budget = AttemptBudget(if (replaySafe) 2 else 1)
        val tagged = request.newBuilder().tag(AttemptBudget::class.java, budget).build()
        for (attempt in 0..1) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Tracker request interrupted")
            var delay = 250L
            try {
                client.newCall(tagged).execute().use { response ->
                    val wait = if (replaySafe && attempt == 0 && budget.used < budget.limit && response.code in listOf(408, 429, 500, 502, 503, 504))
                        retryDelay(response.header("Retry-After")) else null
                    if (wait == null) return read(response)
                    delay = wait
                }
            } catch (failure: IOException) {
                if (!replaySafe || attempt != 0 || budget.used >= budget.limit || failure is SSLException || failure is ProtocolException ||
                    Thread.currentThread().isInterrupted ||
                    (failure is InterruptedIOException && failure !is java.net.SocketTimeoutException && failure.message != "timeout")) throw failure
            }
            try { pause(delay) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Tracker retry interrupted")
            }
        }
        error("Unreachable retry state")
    }

    // Never sleep for a long rate limit or retry earlier than the server requested.
    private fun retryDelay(header: String?): Long? {
        if (header == null) return 250L
        val seconds = header.trim().toLongOrNull()
        val millis = if (seconds != null) {
            if (seconds !in 0..2) return null
            seconds * 1000
        } else try {
            (ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now()).coerceAtLeast(0)
        } catch (_: java.time.format.DateTimeParseException) { return 250L }
        return millis.takeIf { it <= 2000 }?.coerceAtLeast(250)
    }
}
