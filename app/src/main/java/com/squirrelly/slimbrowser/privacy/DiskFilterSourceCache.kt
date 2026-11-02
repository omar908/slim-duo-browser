package com.squirrelly.slimbrowser.privacy

import android.util.AtomicFile
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Atomic source files plus a clear/backoff manifest. Locks coordinate normal/private-process readers. */
class DiskFilterSourceCache(private val directory: File) : FilterSourceCache {
    override fun read(id: String): CachedFilterSource? = locked {
        val file = sourceFile(id)
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return@locked null
        val json = readJson(file, FilterSourceRepository.MAX_SOURCE_BYTES * 7L)
        require(json.get("version").asInt == 1 && json.get("id").asString == id) { "Invalid source cache" }
        CachedFilterSource(id, FilterListFormat.valueOf(json.get("format").asString), json.get("text").asString,
            json.get("downloadedAt").asLong)
    }

    override fun write(source: CachedFilterSource) = locked {
        writeJson(sourceFile(source.id), JsonObject().apply {
            addProperty("version", 1); addProperty("id", source.id); addProperty("format", source.format.name)
            addProperty("text", source.text); addProperty("downloadedAt", source.downloadedAt)
        })
    }

    override fun state(): FilterCacheState = locked {
        val file = AtomicFile(File(directory, "state.json"))
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return@locked FilterCacheState()
        // A damaged manifest must not silently resurrect rules that may have been explicitly cleared.
        try {
            val json = readJson(file, 4096)
            require(json.get("version").asInt == 1)
            FilterCacheState(json.get("cleared").asBoolean, json.get("lastAttemptAt").asLong)
        } catch (_: RuntimeException) { FilterCacheState(cleared = true) }
    }

    override fun writeState(state: FilterCacheState) = locked {
        writeJson(AtomicFile(File(directory, "state.json")), JsonObject().apply {
            addProperty("version", 1); addProperty("cleared", state.cleared); addProperty("lastAttemptAt", state.lastAttemptAt)
        })
    }

    override fun clear() = locked {
        directory.listFiles().orEmpty().filter { it.name.matches(Regex("[a-f0-9]{64}\\.json(?:\\.bak|\\.new)?")) }
            .forEach { AtomicFile(File(directory, it.name.removeSuffix(".bak").removeSuffix(".new"))).delete() }
    }

    private fun sourceFile(id: String): AtomicFile {
        val key = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
        return AtomicFile(File(directory, "$key.json"))
    }

    private fun readJson(file: AtomicFile, limit: Long): JsonObject {
        file.openRead().use { input ->
            require(input.channel.size() <= limit) { "Cache file exceeds size limit" }
            return JsonParser.parseString(input.bufferedReader(Charsets.UTF_8).readText()).asJsonObject
        }
    }

    private fun writeJson(file: AtomicFile, value: JsonObject) {
        val stream = file.startWrite()
        try {
            val bytes = value.toString().toByteArray(Charsets.UTF_8)
            stream.write(bytes)
            stream.fd.sync()
            file.finishWrite(stream)
            // AtomicFile logs some rename failures rather than throwing. Never acknowledge
            // a source/tombstone as durable when replacement silently failed.
            check(file.baseFile.length() == bytes.size.toLong() &&
                file.openRead().use { it.readBytes().contentEquals(bytes) }) { "Atomic cache replacement failed" }
        } catch (error: Exception) { file.failWrite(stream); throw error }
    }

    private fun <T> locked(action: () -> T): T = synchronized(processLock) {
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create filter cache directory" }
        RandomAccessFile(File(directory, "cache.lock"), "rw").use { lock ->
            lock.channel.lock().use { action() }
        }
    }

    companion object { private val processLock = Any() }
}
