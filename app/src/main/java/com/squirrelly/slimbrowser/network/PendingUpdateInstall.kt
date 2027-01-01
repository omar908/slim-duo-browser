package com.squirrelly.slimbrowser.network

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** A user-approved installer handoff survives the Settings module closing for system permission. */
internal class PendingUpdateInstall(private val context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    internal data class Pending(val file: File, val release: ReleaseCheck.Available, val raw: String)

    fun stage(file: File, release: ReleaseCheck.Available, incognito: Boolean) {
        require(safeFile(file.name) == file.canonicalFile && file.isFile && file.length() in 1..ApkUpdateDownload.MAX_APK_BYTES)
        require(VERSION.matches(release.version) && release.versionCode in 1..2_100_000_000L && SHA.matches(release.sha256))
        val value = JSONObject().put("id", UUID.randomUUID().toString()).put("created", now())
            .put("file", file.name).put("version", release.version).put("code", release.versionCode)
            .put("sha256", release.sha256).put("incognito", incognito).toString()
        synchronized(storageLock) { check(prefs.edit().putString(KEY, value).commit()) }
    }

    fun load(incognito: Boolean): Pending? = synchronized(storageLock) {
        val stored = prefs.all[KEY] ?: return null
        if (stored !is String) { prefs.edit().remove(KEY).commit(); return null }
        val raw = stored
        try {
            require(raw.length <= 4096)
            val value = JSONObject(raw)
            val created = value.getLong("created")
            require(now() >= created && now() - created <= TimeUnit.DAYS.toMillis(1))
            val file = requireNotNull(safeFile(value.getString("file")))
            require(file.isFile && file.length() in 1..ApkUpdateDownload.MAX_APK_BYTES)
            val version = value.getString("version")
            val code = value.get("code").toString().toLong()
            val sha = value.getString("sha256")
            require(VERSION.matches(version) && code in 1..2_100_000_000L && SHA.matches(sha))
            val installed = context.packageManager.getPackageInfo(context.packageName, 0)
            if (androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(installed) >= code) {
                prefs.edit().remove(KEY).commit(); return null
            }
            val owner = requireNotNull(value.get("incognito") as? Boolean)
            if (owner != incognito) return null
            val base = ReleaseUpdateClient.RELEASES_URL
            Pending(file, ReleaseCheck.Available(version, code, "$base/tag/v$version",
                "$base/download/v$version/Slim-Duo-Browser-v$version.apk", sha), raw)
        } catch (_: Exception) {
            prefs.edit().remove(KEY).commit()
            null
        }
    }

    fun cached(release: ReleaseCheck.Available, incognito: Boolean): File? = load(incognito)?.takeIf {
        it.release.version == release.version && it.release.versionCode == release.versionCode &&
            it.release.sha256.equals(release.sha256, ignoreCase = true)
    }?.file

    private fun safeFile(name: String): File? {
        if (!FILE.matches(name)) return null
        val directory = File(context.cacheDir, "updates").canonicalFile
        return File(directory, name).canonicalFile.takeIf { it.parentFile == directory }
    }

    private fun isCurrent(pending: Pending) = synchronized(storageLock) { prefs.getString(KEY, null) == pending.raw }
    fun cancel(file: File, incognito: Boolean) {
        load(incognito)?.takeIf { it.file == file.canonicalFile }?.let { clear(it) }
    }
    fun clear(pending: Pending) = synchronized(storageLock) {
        if (prefs.getString(KEY, null) == pending.raw) prefs.edit().remove(KEY).commit()
    }

    fun resume(
        scope: CoroutineScope, incognito: Boolean, foreground: () -> Boolean,
        allowed: () -> Boolean = { Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls() },
        verify: (File, ReleaseCheck.Available) -> Unit = { file, release -> ApkUpdateVerifier(context.applicationContext).verify(file, release) },
        install: (File) -> Unit = { context.startActivity(intent(context, it)) },
        failed: () -> Unit = { android.widget.Toast.makeText(context, com.squirrelly.slimbrowser.R.string.update_install_failed, android.widget.Toast.LENGTH_LONG).show() }
    ): Job = scope.launch {
        if (!resumeLock.tryLock()) return@launch
        var pending: Pending? = null
        try {
            pending = withContext(Dispatchers.IO) { load(incognito) }
            val ready = pending ?: return@launch
            if (!withContext(Dispatchers.IO) { allowed() }) return@launch
            withContext(Dispatchers.IO) { verify(ready.file, ready.release) }
            ensureActive()
            if (!foreground() || !isCurrent(ready)) return@launch
            install(ready.file)
            clear(ready)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            pending?.let { clear(it) }
            if (foreground()) failed()
        } finally { resumeLock.unlock() }
    }

    companion object {
        internal const val PREFS = "pending_app_update_install"
        internal const val KEY = "pending"
        private val resumeLock = Mutex()
        private val storageLock = Any()
        private val FILE = Regex("update-[a-zA-Z0-9-]+\\.apk")
        private val VERSION = Regex("[0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9}")
        private val SHA = Regex("[a-fA-F0-9]{64}")

        fun intent(context: Context, file: File): Intent {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .apply { clipData = ClipData.newRawUri("App update", uri) }
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
