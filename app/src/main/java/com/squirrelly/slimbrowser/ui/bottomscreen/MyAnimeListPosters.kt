package com.squirrelly.slimbrowser.ui.bottomscreen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

internal object MyAnimeListPosters {
    private const val MAX_IMAGE_BYTES = 512 * 1024L
    private val images = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    }

    suspend fun load(value: String): Bitmap? {
        val url = value.toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.host == "cdn.myanimelist.net" && it.port == 443 &&
                it.username.isEmpty() && it.password.isEmpty()
        } ?: return null
        images.get(value)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    val body = response.body ?: return@use null
                    if (!response.isSuccessful || body.contentLength() > MAX_IMAGE_BYTES) return@use null
                    val source = body.source()
                    if (source.request(MAX_IMAGE_BYTES + 1)) return@use null
                    val bytes = source.readByteArray()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return@use null
                    val options = BitmapFactory.Options()
                    while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > 256) {
                        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { images.put(value, it) }
                }
            } catch (_: IOException) {
                null
            }
        }
    }
}
