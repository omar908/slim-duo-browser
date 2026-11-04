package com.squirrelly.slimbrowser.privacy

import android.util.AtomicFile
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.*
import java.security.DigestOutputStream
import java.security.MessageDigest

interface CompiledFilterCache {
    val writable: Boolean get() = true
    fun key(selected: List<FilterSourceSpec>, candidates: Map<String, CachedFilterSource>): String
    fun read(key: String, selected: List<FilterSourceSpec>, candidates: Map<String, CachedFilterSource>): ActiveFilterSnapshot?
    fun write(key: String, snapshot: ActiveFilterSnapshot)
    fun clear()
}

/** Disposable acceleration only. Original sources and Clear remain authoritative. */
class DiskCompiledFilterCache(private val directory: File, private val engineStamp: String,
    private val readOnly: Boolean = false) : CompiledFilterCache {
    override val writable: Boolean get() = !readOnly
    private val manifest get() = AtomicFile(File(directory, "snapshot.json"))
    private val hostsFile get() = AtomicFile(File(directory, "snapshot.hosts"))
    private val nativeFile get() = AtomicFile(File(directory, "snapshot.native"))

    override fun key(selected: List<FilterSourceSpec>, candidates: Map<String, CachedFilterSource>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val sink = DigestOutputStream(object : OutputStream() { override fun write(value: Int) {}
            override fun write(bytes: ByteArray, offset: Int, length: Int) {} }, digest)
        val fields = DataOutputStream(sink)
        fields.writeUTF("VB-FILTER-CACHE-1"); fields.writeUTF(engineStamp)
        fields.writeInt(selected.size)
        val writer = OutputStreamWriter(sink, Charsets.UTF_8)
        selected.forEach { spec ->
            fields.writeUTF(spec.id); fields.writeUTF(spec.format?.name.orEmpty())
            fields.writeBoolean(spec.bundledText != null)
            val record = candidates[spec.id]
            fields.writeBoolean(record != null)
            if (record != null) {
                fields.writeUTF(record.format.name); fields.writeInt(record.text.length)
                var offset = 0
                while (offset < record.text.length) {
                    val size = minOf(4096, record.text.length - offset)
                    writer.write(record.text, offset, size)
                    offset += size
                }
                writer.flush()
            }
        }
        return hex(digest.digest())
    }

    override fun read(key: String, selected: List<FilterSourceSpec>, candidates: Map<String, CachedFilterSource>): ActiveFilterSnapshot? =
        locked {
            var native: NativeFilterEngine? = null
            try {
                val header = manifest.openRead().use { input ->
                    require(input.channel.size() <= 1_048_576)
                    JsonParser.parseReader(input.bufferedReader(Charsets.UTF_8)).asJsonObject
                }
                require(header.get("version").asInt == 1 && header.get("key").asString == key)
                require(header.get("hostsHash").asString == hash(hostsFile, 128L * 1024 * 1024))
                val hasNative = header.get("native").asBoolean
                if (hasNative) require(header.get("nativeHash").asString == hash(nativeFile, 512L * 1024 * 1024))
                val hosts = hostsFile.openRead().use { stream ->
                    DataInputStream(BufferedInputStream(stream)).let { input ->
                        ExactHostsRules.readCompiled(input).also { require(input.read() == -1) }
                    }
                }
                if (hasNative) native = NativeFilterEngine.restoreCompiled(nativeFile.baseFile)
                val rules = MaintainedFilterRules.restored(hosts, native)
                require(rules.canActivate && rules.acceptedRules == header.get("accepted").asInt)
                val ids = header.getAsJsonArray("records").map { it.asString }
                require(ids.size <= 40 && ids.distinct().size == ids.size && ids.all { it in candidates })
                val reportsArray = header.getAsJsonArray("reports")
                require(reportsArray.size() <= 40)
                val reports = reportsArray.associate { item ->
                    val value = item.asJsonObject
                    val id = value.get("id").asString
                    val old = FilterSourceReport(id, FilterSourceStatus.valueOf(value.get("status").asString),
                        accepted = value.get("accepted").asInt, skipped = value.get("skipped").asInt,
                        message = value.get("message")?.takeUnless { it.isJsonNull }?.asString)
                    require(old.accepted in 0..FilterSourceRepository.MAX_ACTIVE_RULES && old.skipped in 0..16_000_000)
                    id to if (id in ids) old.copy(downloadedAt = candidates.getValue(id).downloadedAt,
                        status = if (selected.first { it.id == id }.bundledText != null) FilterSourceStatus.BUNDLED else FilterSourceStatus.CACHED)
                    else old
                }
                require(reports.keys == selected.map { it.id }.toSet())
                require(ids.all { reports.getValue(it).accepted > 0 })
                require(reports.filterKeys { it in ids }.values.sumOf { it.accepted } == rules.acceptedRules)
                ActiveFilterSnapshot(rules, candidates.filterKeys { it in ids }, reports)
            } catch (_: Exception) { native?.close(); null }
            catch (error: OutOfMemoryError) { native?.close(); throw error }
        }

    override fun write(key: String, snapshot: ActiveFilterSnapshot) {
        if (readOnly || snapshot.rules.healthError != null || snapshot.rules.acceptedRules == 0) return
        locked {
            // A terminated writer can leave an uncommitted native staging file.
            directory.listFiles().orEmpty().filter { it.name.startsWith("native-") && it.name.endsWith(".tmp") }.forEach { it.delete() }
            val parts = when (val rules = snapshot.rules) {
                is ExactHostsRules -> rules to null
                is MaintainedFilterRules -> rules.hosts to rules.native
                else -> return@locked
            }
            val header = JsonObject().apply {
                addProperty("version", 1); addProperty("key", key); addProperty("accepted", snapshot.rules.acceptedRules)
                addProperty("native", parts.second != null)
                add("records", JsonArray().apply { snapshot.records.keys.forEach { add(it) } })
                add("reports", JsonArray().apply { snapshot.reports.values.forEach { report -> add(JsonObject().apply {
                    addProperty("id", report.id); addProperty("status", report.status.name)
                    addProperty("accepted", report.accepted); addProperty("skipped", report.skipped)
                    addProperty("message", report.message?.take(4096))
                }) } })
            }
            atomic(hostsFile) { output ->
                val data = DataOutputStream(BufferedOutputStream(output))
                parts.first.writeCompiled(data); data.flush()
            }
            header.addProperty("hostsHash", hash(hostsFile, 128L * 1024 * 1024))
            parts.second?.let { engine ->
                val temporary = File.createTempFile("native-", ".tmp", directory)
                try {
                    engine.saveCompiled(temporary)
                    atomic(nativeFile) { output -> temporary.inputStream().use { it.copyTo(output) } }
                    header.addProperty("nativeHash", hash(nativeFile, 512L * 1024 * 1024))
                } finally { temporary.delete() }
            }
            if (parts.second == null) nativeFile.delete()
            // Commit the manifest last. Partial replacements fail checksums and rebuild from raw sources.
            atomic(manifest) { it.write(header.toString().toByteArray(Charsets.UTF_8)) }
        }
    }
    override fun clear() {
        if (readOnly) return
        locked { manifest.delete(); hostsFile.delete(); nativeFile.delete() }
    }
    private fun atomic(file: AtomicFile, write: (FileOutputStream) -> Unit) {
        val output = file.startWrite()
        try { write(output); output.fd.sync(); file.finishWrite(output) }
        catch (error: Throwable) { file.failWrite(output); throw error }
    }
    private fun hash(file: AtomicFile, maximum: Long): String = file.openRead().use { input ->
        require(input.channel.size() <= maximum)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) { val size = input.read(buffer); if (size < 0) break; digest.update(buffer, 0, size) }
        hex(digest.digest())
    }
    private fun <T> locked(action: () -> T): T? = synchronized(lock) {
        if (readOnly && (!directory.isDirectory || !File(directory, "cache.lock").isFile)) return@synchronized null
        check(directory.isDirectory || directory.mkdirs())
        RandomAccessFile(File(directory, "cache.lock"), if (readOnly) "r" else "rw").use { file ->
            file.channel.lock(0L, Long.MAX_VALUE, readOnly).use { action() }
        }
    }
    companion object {
        private val lock = Any()
        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    }
}
