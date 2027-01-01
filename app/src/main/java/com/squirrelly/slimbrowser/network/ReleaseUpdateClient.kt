package com.squirrelly.slimbrowser.network

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal sealed interface ReleaseCheck {
    data class Available(val version: String, val versionCode: Long, val page: String,
                         val apkUrl: String, val sha256: String) : ReleaseCheck
    data object Current : ReleaseCheck
    data object FeedUnavailable : ReleaseCheck
    data object Failed : ReleaseCheck
}

/** A manual check against the public feed. Private releases stay behind GitHub sign-in. */
internal class ReleaseUpdateClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()
) {
    fun check(installedCode: Long, applicationId: String): ReleaseCheck {
        return try {
            val release = client.newCall(Request.Builder().url(LATEST_API)
                .header("Accept", "application/vnd.github+json").build()).execute().use { response ->
                if (response.code == 401 || response.code == 404) return ReleaseCheck.FeedUnavailable
                response.readJson()
            }
            val tag = release.string("tag_name")
            require(TAG.matches(tag))
            val baseName = "Slim-Duo-Browser-$tag"
            val assets = release.getAsJsonArray("assets").map { it.asJsonObject.string("name") }
            require("$baseName.apk" in assets && "$baseName.json" in assets)
            val metadataUrl = "$RELEASES_URL/download/$tag/$baseName.json"
            val metadata = client.newCall(Request.Builder().url(metadataUrl).build()).execute().use { it.readJson() }
            require(metadata.string("tag") == tag && metadata.string("version") == tag.removePrefix("v"))
            require(metadata.string("applicationId") == applicationId && metadata.string("apk") == "$baseName.apk")
            require(SHA256.matches(metadata.string("sha256")))
            val code = metadata.getAsJsonPrimitive("versionCode").let {
                require(it.isNumber)
                it.asString.toLong()
            }
            require(code in 1L..2_100_000_000L)
            if (code > installedCode) {
                ReleaseCheck.Available(tag.removePrefix("v"), code, "$RELEASES_URL/tag/$tag",
                    "$RELEASES_URL/download/$tag/$baseName.apk", metadata.string("sha256"))
            } else ReleaseCheck.Current
        } catch (_: IOException) {
            ReleaseCheck.Failed
        } catch (_: RuntimeException) {
            ReleaseCheck.Failed
        }
    }

    private fun okhttp3.Response.readJson(): JsonObject {
        if (!isSuccessful) throw IOException("Release feed HTTP $code")
        val source = body?.source() ?: throw IOException("Missing release metadata")
        if (source.request(MAX_JSON_BYTES + 1)) throw IOException("Release metadata exceeds size limit")
        return JsonParser.parseString(source.readUtf8()).asJsonObject
    }

    private fun JsonObject.string(field: String): String {
        val value = getAsJsonPrimitive(field)
        require(value.isString)
        return value.asString
    }

    companion object {
        const val RELEASES_URL = "https://github.com/omar908/slim-duo-browser/releases"
        private const val LATEST_API = "https://api.github.com/repos/omar908/slim-duo-browser/releases/latest"
        private const val MAX_JSON_BYTES = 256 * 1024L
        private val TAG = Regex("v[0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9}")
        private val SHA256 = Regex("[a-fA-F0-9]{64}")
    }
}
