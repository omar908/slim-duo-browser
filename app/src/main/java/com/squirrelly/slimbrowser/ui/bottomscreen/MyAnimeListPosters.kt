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
    private val images = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    }

    suspend fun load(value: String, fullSize: Boolean = false): Bitmap? {
        val url = value.toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.host == "cdn.myanimelist.net" && it.port == 443 &&
                it.username.isEmpty() && it.password.isEmpty()
        } ?: return null
        if (!fullSize) images.get(value)?.let { return it }
        val maxBytes = if (fullSize) 2 * 1024 * 1024L else 512 * 1024L
        val maxDimension = if (fullSize) 1600 else 256
        return withContext(Dispatchers.IO) {
            try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    val body = response.body ?: return@use null
                    if (!response.isSuccessful || body.contentLength() > maxBytes) return@use null
                    val source = body.source()
                    if (source.request(maxBytes + 1)) return@use null
                    val bytes = source.readByteArray()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return@use null
                    val options = BitmapFactory.Options()
                    while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize.coerceAtLeast(1) > maxDimension) {
                        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { if (!fullSize) images.put(value, it) }
                }
            } catch (_: IOException) {
                null
            }
        }
    }
}
