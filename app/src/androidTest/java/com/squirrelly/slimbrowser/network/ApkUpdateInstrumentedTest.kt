package com.squirrelly.slimbrowser.network

import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.apksig.ApkSigner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import javax.security.auth.x500.X500Principal

/** Real APK signatures are exercised on Android, not replaced by a verifier mock. */
@RunWith(AndroidJUnit4::class)
class ApkUpdateInstrumentedTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun release(apk: File): ReleaseCheck.Available {
        val digest = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return ReleaseCheck.Available(info.versionName!!,
            androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info), "https://github.com/",
            "https://github.com/fixture.apk", digest.digest().joinToString("") { "%02x".format(it) })
    }

    @Test fun installedApkPassesSignatureButIsRejectedAsANonUpdate() {
        val source = File(context.applicationInfo.sourceDir)
        // Downloads are verified before rename: PackageManager must parse the .partial path too.
        val partial = File.createTempFile("verified-", ".partial", context.cacheDir)
        try {
            source.copyTo(partial, overwrite = true)
            val error = assertThrows(IOException::class.java) { ApkUpdateVerifier(context).verify(partial, release(source)) }
            assertEquals("APK identity or version mismatch", error.message)
        } finally { partial.delete() }
    }

    @Test fun tamperedApkIsRejectedEvenWhenMetadataChecksumMatches() {
        val apk = File.createTempFile("tampered-", ".apk", context.cacheDir)
        try {
            File(context.applicationInfo.sourceDir).copyTo(apk, overwrite = true)
            RandomAccessFile(apk, "rw").use {
                val offset = it.length() / 2
                it.seek(offset); val byte = it.read(); it.seek(offset); it.write(byte xor 1)
            }
            assertThrows(Exception::class.java) { ApkUpdateVerifier(context).verify(apk, release(apk)) }
        } finally { apk.delete() }
    }

    @Test fun validApkSignedWithAnotherKeyIsRejected() {
        val alias = "update-regression-${System.nanoTime()}"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val apk = File.createTempFile("other-key-", ".apk", context.cacheDir)
        try {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setCertificateSubject(X500Principal("CN=Update regression fixture")).build())
            }.generateKeyPair()
            val signer = ApkSigner.SignerConfig.Builder("fixture", store.getKey(alias, null) as java.security.PrivateKey,
                listOf(store.getCertificate(alias) as java.security.cert.X509Certificate)).build()
            ApkSigner.Builder(listOf(signer)).setInputApk(File(context.applicationInfo.sourceDir)).setOutputApk(apk)
                .setMinSdkVersion(24).setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(false)
                .build().sign()
            val error = assertThrows(IOException::class.java) { ApkUpdateVerifier(context).verify(apk, release(apk)) }
            assertEquals("Update uses a different signing key", error.message)
        } finally { apk.delete(); store.deleteEntry(alias) }
    }

    @Test fun installerUriSharesOnlyThePrivateUpdateDirectory() {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val apk = File.createTempFile("provider-", ".apk", directory)
        val outside = File.createTempFile("private-", ".txt", context.cacheDir)
        try {
            apk.writeText("fixture")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
            assertEquals("content", uri.scheme)
            assertEquals("application/vnd.android.package-archive", context.contentResolver.getType(uri))
            assertEquals("fixture", context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            assertThrows(IllegalArgumentException::class.java) {
                FileProvider.getUriForFile(context, "${context.packageName}.updates", outside)
            }
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            assertNotNull(context.packageManager.resolveActivity(intent, 0))
        } finally { apk.delete(); outside.delete() }
    }
}
