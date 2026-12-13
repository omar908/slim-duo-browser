package com.squirrelly.slimbrowser.ui.bottomscreen

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class RemoteCollectionFailure(message: String): Exception(message)
internal data class RemoteCollectionDownload(val collection: ShortcutCollection?, val etag: String? = null, val modified: String? = null)

/** Public collection data uses its own client: no browser cookies, credentials, or page execution. */
internal class RemoteShortcutClient(http: OkHttpClient = OkHttpClient()) {
    private val client = http.newBuilder().cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .authenticator(okhttp3.Authenticator.NONE).proxyAuthenticator(okhttp3.Authenticator.NONE)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(20,TimeUnit.SECONDS).connectTimeout(8,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS).build()
    fun fetch(source: RemoteShortcutSource): RemoteCollectionDownload {
        val url = remoteShortcutUrl(source.url) ?: throw RemoteCollectionFailure("Use an HTTPS collection URL.")
        val request = Request.Builder().url(url).header("Accept","application/json").apply {
            source.etag?.let { header("If-None-Match",it) }
            source.modified?.let { header("If-Modified-Since",it) }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 304) {
                if (source.collectionId == null) throw RemoteCollectionFailure("The server returned no collection and no cached version exists.")
                return RemoteCollectionDownload(null)
            }
            if (response.isRedirect) throw RemoteCollectionFailure("Collection redirects are not followed. Use the final HTTPS JSON URL.")
            if (!response.isSuccessful) throw RemoteCollectionFailure("Collection request failed (HTTP ${response.code}). Previous version retained.")
            val body = response.body ?: throw RemoteCollectionFailure("Collection response was empty. Previous version retained.")
            if (body.contentLength() > ShortcutJson.MAX_BYTES) throw RemoteCollectionFailure("Collection exceeds the 2 MB limit. Previous version retained.")
            val collection = try { body.byteStream().use { ShortcutJson.decode(ShortcutJson.read(it), applyPreferences = false) } }
                catch (_: Exception) { throw RemoteCollectionFailure("Collection file is invalid, oversized, or unsupported. Previous version retained.") }
            if (collection.invalid != 0) throw RemoteCollectionFailure("Collection contains invalid entries. Previous version retained.")
            fun validator(name:String,max:Int)=response.header(name)?.takeIf { value -> value.length<=max && value.all { it.code in 32..126 } }
            return RemoteCollectionDownload(collection,validator("ETag",1024),validator("Last-Modified",128))
        }
    }
}

/** No startup or scheduled fetches: download and apply are explicit user actions. */
internal class RemoteShortcutCollections(private val store: ShortcutStore, private val scope: CoroutineScope,
    private val client: RemoteShortcutClient = RemoteShortcutClient()) {
    private val updates = MutableStateFlow(RemoteCollectionUi())
    val state = updates.asStateFlow()
    fun cancelPreview() { if (!updates.value.busy) updates.value = RemoteCollectionUi() }
    private fun available() = !updates.value.busy && updates.value.preview == null
    fun subscribe(url: String) {
        if (!available()) return
        updates.value = RemoteCollectionUi(busy=true)
        scope.launch {
            try { download(withContext(Dispatchers.IO) { store.addRemoteSource(url) }) }
            catch (failure: Exception) { failed(failure) }
        }
    }
    fun refresh(id: String) {
        if (!available()) return
        val source = store.remoteSources.value.firstOrNull { it.id==id && it.enabled } ?: return
        updates.value = RemoteCollectionUi(busy=true)
        scope.launch { try { download(source) } catch (failure: Exception) { failed(failure) } }
    }
    private suspend fun download(source: RemoteShortcutSource) {
        try {
            val result = withContext(Dispatchers.IO) { client.fetch(source) }
            if (result.collection == null) {
                withContext(Dispatchers.IO) { store.recordRemoteCheck(source,null,unchanged=true) }
                updates.value = RemoteCollectionUi(notice=com.squirrelly.slimbrowser.R.string.remote_collection_current)
            } else {
                val preview = withContext(Dispatchers.IO) {
                    store.remotePreview(source,result.collection,result.etag,result.modified).also { store.recordRemoteCheck(source,null) }
                }
                updates.value = RemoteCollectionUi(preview=preview)
            }
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            val message = message(failure)
            withContext(Dispatchers.IO) { store.recordRemoteCheck(source,message) }
            updates.value = RemoteCollectionUi(error=message)
        }
    }
    fun applyPreview() {
        if (updates.value.busy) return
        val preview = updates.value.preview ?: return
        mutate { store.applyRemote(preview) }
    }
    fun enable(id: String, enabled: Boolean) { if (available()) mutate { store.enableRemoteSource(id,enabled) } }
    fun remove(id: String, keepCopies: Boolean) { if (available()) mutate { store.removeRemoteSource(id,keepCopies) } }
    private fun mutate(action: ()->Unit) {
        updates.value = RemoteCollectionUi(busy=true)
        scope.launch {
            try { withContext(Dispatchers.IO) { action() }; updates.value = RemoteCollectionUi() }
            catch (failure: Exception) { failed(failure) }
        }
    }
    private fun failed(failure: Exception) {
        if (failure is CancellationException) throw failure
        updates.value = RemoteCollectionUi(error=message(failure))
    }
    private fun message(failure: Exception): String = when(failure) {
        is RemoteCollectionFailure, is IllegalStateException -> failure.message ?: "Could not update collection. Previous version retained."
        is IOException -> "Could not reach the collection. Previous version retained."
        else -> "Could not update collection. Previous version retained."
    }
}
