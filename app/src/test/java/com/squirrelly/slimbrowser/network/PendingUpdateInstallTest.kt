package com.squirrelly.slimbrowser.network

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PendingUpdateInstallTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val release = ReleaseCheck.Available("99.0.0", 2_000_000_000,
        "https://github.com/release", "https://github.com/apk", "a".repeat(64))
    private fun reset(): File {
        context.getSharedPreferences(PendingUpdateInstall.PREFS, 0).edit().clear().commit()
        return File(context.cacheDir, "updates").apply { mkdirs() }.let { File.createTempFile("update-", ".apk", it).apply { writeText("controlled fixture") } }
    }

    @Test fun grantingPermissionAfterSettingsRecreationResumesTheSameCachedApkOnce() = runBlocking {
        val file = reset(); var allowed = false; var verified = 0; var installed = 0
        try {
            PendingUpdateInstall(context).stage(file, release, false)
            val recreated = PendingUpdateInstall(context)
            assertEquals(file.canonicalFile, recreated.cached(release, false))
            recreated.resume(this, false, { true }, { allowed }, { _, _ -> verified++ }, { installed++ }, { fail("Unexpected error") }).join()
            assertEquals(0, verified); assertEquals(0, installed)
            assertNotNull(recreated.load(false))
            allowed = true
            PendingUpdateInstall(context).resume(this, false, { true }, { allowed }, { apk, metadata ->
                assertEquals(file.canonicalFile, apk); assertEquals(release.sha256, metadata.sha256); verified++
            }, { assertEquals(file.canonicalFile, it); installed++ }, { fail("Unexpected error") }).join()
            assertEquals(1, verified); assertEquals(1, installed)
            assertNull(recreated.load(false))
            recreated.resume(this, false, { true }, { true }, { _, _ -> fail("Already handed off") }, { fail("Duplicate install") }).join()
        } finally { file.delete() }
    }

    @Test fun backgroundingDefersHandoffAndReturningReverifiesTheApk() = runBlocking {
        val file = reset(); val store = PendingUpdateInstall(context); var verified = 0; var installs = 0
        try {
            store.stage(file, release, false)
            store.resume(this, false, { false }, { true }, { _, _ -> verified++ }, { installs++ }).join()
            assertEquals(1, verified); assertEquals(0, installs); assertNotNull(store.load(false))
            store.resume(this, false, { true }, { true }, { _, _ -> verified++ }, { installs++ }).join()
            assertEquals(2, verified); assertEquals(1, installs)
        } finally { file.delete() }
    }

    @Test fun verificationFailureCannotLaunchInstallerAndClearsThePendingRequest() = runBlocking {
        val file = reset(); val store = PendingUpdateInstall(context); var failures = 0
        try {
            store.stage(file, release, false)
            file.writeText("changed after initial verification")
            store.resume(this, false, { true }, { true }, { _, _ -> throw IOException("Checksum or signing verification failed") },
                { fail("Tampered file must not install") }, { failures++ }).join()
            assertEquals(1, failures); assertNull(store.load(false))
        } finally { file.delete() }
    }

    @Test fun privateAndRegularInstallRequestsRemainSeparate() = runBlocking {
        val file = reset(); val store = PendingUpdateInstall(context)
        try {
            store.stage(file, release, true)
            assertNull(store.load(false)); assertNotNull(store.load(true))
            store.resume(this, false, { true }, { true }, { _, _ -> fail("Wrong profile") }, { fail("Wrong profile") }).join()
            assertNotNull(store.load(true))
            store.resume(this, true, { true }, { true }, { _, _ -> }, { }).join()
            assertNull(store.load(true))
        } finally { file.delete() }
    }

    @Test fun expiredMissingAndAlreadyInstalledUpdatesAreDiscarded() {
        val file = reset(); var clock = 1000L; val store = PendingUpdateInstall(context) { clock }
        try {
            store.stage(file, release, false)
            clock += java.util.concurrent.TimeUnit.DAYS.toMillis(1) + 1
            assertNull(store.load(false))
            store.stage(file, release.copy(versionCode = 1), false)
            assertNull(store.load(false))
            store.stage(file, release, false); file.delete()
            assertNull(store.load(false))
        } finally { file.delete() }
    }

    @Test fun malformedRecordsAndPathsCannotExposeOtherFilesAndCacheMatchesOnlyExactRelease() {
        val file = reset(); val store = PendingUpdateInstall(context)
        try {
            store.stage(file, release, false)
            assertNull(store.cached(release.copy(sha256 = "b".repeat(64)), false))
            assertNull(store.cached(release.copy(versionCode = 2_000_000_001), false))
            assertEquals(file.canonicalFile, store.cached(release, false))
            val prefs = context.getSharedPreferences(PendingUpdateInstall.PREFS, 0)
            val value = org.json.JSONObject(prefs.getString(PendingUpdateInstall.KEY, "")!!)
            value.put("file", "../private.apk")
            prefs.edit().putString(PendingUpdateInstall.KEY, value.toString()).commit()
            assertNull(store.load(false)); assertFalse(prefs.contains(PendingUpdateInstall.KEY))
            prefs.edit().putBoolean(PendingUpdateInstall.KEY, true).commit()
            assertNull(store.load(false)); assertFalse(prefs.contains(PendingUpdateInstall.KEY))
        } finally { file.delete() }
    }

    @Test fun aNewerPendingRequestIsNotConsumedByAnOlderVerification() = runBlocking {
        val file = reset(); val second = File(file.parentFile, "update-second.apk").apply { writeText("second fixture") }
        val store = PendingUpdateInstall(context)
        try {
            store.stage(file, release, false)
            store.resume(this, false, { true }, { true }, { _, _ -> store.stage(second, release.copy(version = "99.0.1"), false) },
                { fail("Old request must not install") }).join()
            assertEquals(second.canonicalFile, store.load(false)!!.file)
        } finally { file.delete(); second.delete() }
    }

    @Test fun installerIntentUsesTheRestrictedReadOnlyProviderUri() {
        val file = reset()
        try {
            val intent = PendingUpdateInstall.intent(context, file)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals("content", intent.data!!.scheme)
            assertEquals("${context.packageName}.updates", intent.data!!.authority)
            assertEquals("application/vnd.android.package-archive", intent.type)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } finally { file.delete() }
    }

    @Test fun explicitCancelPreventsResumeButCannotCancelADifferentPendingFile() = runBlocking {
        val file = reset(); val second = File(file.parentFile, "update-other.apk").apply { writeText("other fixture") }
        val store = PendingUpdateInstall(context)
        try {
            store.stage(file, release, false)
            store.cancel(second, false)
            assertNotNull(store.load(false))
            store.cancel(file, false)
            assertNull(store.load(false))
            store.resume(this, false, { true }, { true }, { _, _ -> fail("Cancelled") }, { fail("Cancelled") }).join()
        } finally { file.delete(); second.delete() }
    }
}
