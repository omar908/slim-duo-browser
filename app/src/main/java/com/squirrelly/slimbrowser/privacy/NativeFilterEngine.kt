package com.squirrelly.slimbrowser.privacy

import androidx.annotation.Keep
import com.google.gson.JsonParser

/** JNI receiver stays live throughout each call. Registry handles are never raw pointers. */
@Keep
class NativeFilterEngine private constructor() : FilterRules {
    private var handle = 0L
    override var acceptedRules = 0; private set
    override var skippedRules = 0; private set
    override var skipped: List<SkippedFilterRule> = emptyList(); private set
    override var canActivate = false; private set
    override var compatibilityNotes: String? = null; private set
    @Volatile override var healthError: String? = null; private set
    override val hasScopedRules get() = acceptedRules > 0
    data class Result(val decision: AdBlockRuleDecision, val exception: Boolean, val failed: Boolean = false)
    private external fun nativeCompile(ids: Array<String>, texts: Array<String>, validationOnly: Boolean): Long
    private external fun nativeSave(handle: Long, path: String)
    private external fun nativeRestore(path: String): Long
    @Synchronized internal fun saveCompiled(file: java.io.File) {
        check(handle != 0L && canActivate && healthError == null)
        nativeSave(handle, file.absolutePath)
    }
    private external fun nativeMetadata(handle: Long): String
    private external fun nativeEvaluate(handle: Long, url: String, page: String, type: String, method: String): String
    private external fun nativeDestroy(handle: Long)

    @Synchronized fun result(request: FilterRequest): Result {
        check(handle != 0L && canActivate)
        // Unknown page context cannot safely establish domain/party scope for ABP rules.
        if (request.topLevelUrl?.let { SiteKey.fromUrl(it) } == null) return Result(AdBlockRuleDecision(false), false)
        return try {
            val kind = when (request.type) {
                FilterResourceType.DOCUMENT -> "document"
                FilterResourceType.FRAME -> "subdocument"
                FilterResourceType.UNKNOWN -> "unknown"
                else -> request.type.name.lowercase()
            }
            val json = JsonParser.parseString(nativeEvaluate(handle, request.url, request.topLevelUrl!!, kind, request.method.orEmpty())).asJsonObject
            fun optional(name: String) = json.get(name)?.takeUnless { it.isJsonNull }?.asString
            Result(AdBlockRuleDecision(json.get("blocked").asBoolean, optional("ruleId"), optional("sourceId")),
                json.get("exception").asBoolean)
        } catch (_: RuntimeException) {
            healthError = "Native filtering failed; affected requests are allowed to preserve exception safety. Reload sources."
            Result(AdBlockRuleDecision(false), false, failed = true)
        }
    }
    override fun evaluate(request: FilterRequest) = result(request).decision
    @Synchronized override fun close() {
        if (handle != 0L) { nativeDestroy(handle); handle = 0 }
    }
    @Suppress("deprecation")
    protected fun finalize() { runCatching { close() } }

    private fun readMetadata() {
        val metadata = JsonParser.parseString(this.nativeMetadata(this.handle)).asJsonObject
        val conservative = metadata.get("conservativeExceptions").asInt
        this.compatibilityNotes = if (conservative > 0) "$conservative resource exceptions use broader allow scopes for compatibility (strict-party/denyallow)." else null
        this.acceptedRules = metadata.get("acceptedRules").asInt
        this.skippedRules = metadata.get("skippedCount").asInt
        this.canActivate = metadata.get("canActivate").asBoolean
        this.skipped = metadata.getAsJsonArray("skipped").map { item ->
            val value = item.asJsonObject
            SkippedFilterRule(value.get("sourceId").asString, value.get("line").asInt,
                value.get("reason").asString, value.get("exceptionRule").asBoolean)
        }
    }

    companion object {
        @Volatile private var loaded = false
        @Synchronized private fun load() {
            if (loaded) return
            try {
                val host = System.getProperty("vbrowser.filtering.library")
                if (host != null) {
                    // Robolectric SDK sandboxes each have their own classloader. A JVM
                    // native image cannot be loaded by multiple loaders at the same path.
                    val original = java.io.File(host)
                    val copies = java.io.File(original.parentFile, "test-copies").apply { mkdirs() }
                    val copy = java.io.File.createTempFile("filter-", ".${original.extension}", copies)
                    original.inputStream().use { input -> copy.outputStream().use { input.copyTo(it) } }
                    System.load(copy.absolutePath)
                } else System.loadLibrary("vbrowser_filtering")
                loaded = true
            } catch (error: LinkageError) { throw IllegalStateException("Native filtering library unavailable for this ABI", error) }
        }
        internal fun restoreCompiled(file: java.io.File): NativeFilterEngine {
            load()
            val result = NativeFilterEngine()
            try {
                result.handle = result.nativeRestore(file.absolutePath)
                check(result.handle != 0L)
                result.readMetadata()
                check(result.canActivate)
                return result
            } catch (error: Throwable) { result.close(); throw error }
        }
        fun compile(sources: List<FilterRuleInput>, validationOnly: Boolean = false): NativeFilterEngine {
            load()
            // Pass existing source strings directly. A combined JSON tree/string can
            // exceed Android's heap before native compilation even starts.
            val ids = sources.map { it.sourceId }.toTypedArray()
            val texts = sources.map { it.text() }.toTypedArray()
            val result = NativeFilterEngine()
            try {
                result.handle = result.nativeCompile(ids, texts, validationOnly)
                check(result.handle != 0L)
                result.readMetadata()
                return result
            } catch (error: Throwable) { result.close(); throw error }
        }
    }
}
