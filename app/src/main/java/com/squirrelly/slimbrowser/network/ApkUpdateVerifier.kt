package com.squirrelly.slimbrowser.network

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.android.apksig.ApkVerifier
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Trust comes from the installed APK, never from a certificate supplied by release metadata. */
internal class ApkUpdateVerifier(private val context: Context) {
    fun verify(apk: File, release: ReleaseCheck.Available) {
        val digest = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        if (!actual.equals(release.sha256, ignoreCase = true)) throw IOException("APK checksum mismatch")
        val result = ApkVerifier.Builder(apk)
            .setMinCheckedPlatformVersion(Build.VERSION.SDK_INT)
            .setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT)
            .build().verify()
        if (!result.isVerified) throw IOException("Invalid APK signature")
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        val candidate = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IOException("Invalid APK package")
        val trusted = installed.currentSignatures()
        val verified = result.signerCertificates.map { it.encoded }.toSetOfBytes()
        validateUpdateSigners(trusted, verified)
        validateUpdateIdentity(context.packageName, PackageInfoCompat.getLongVersionCode(installed),
            candidate.packageName, PackageInfoCompat.getLongVersionCode(candidate), candidate.versionName,
            release.versionCode, release.version)
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.currentSignatures(): Set<List<Byte>> =
        (if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures)
            ?.map { it.toByteArray() }?.toSetOfBytes().orEmpty()
}

private fun List<ByteArray>.toSetOfBytes(): Set<List<Byte>> = map { it.toList() }.toSet()

internal fun validateUpdateSigners(installed: Set<List<Byte>>, candidate: Set<List<Byte>>) {
    if (installed.isEmpty() || installed != candidate) throw IOException("Update uses a different signing key")
}

internal fun validateUpdateIdentity(
    installedPackage: String, installedCode: Long,
    candidatePackage: String, candidateCode: Long, candidateVersion: String?,
    expectedCode: Long, expectedVersion: String
) {
    if (candidatePackage != installedPackage || candidateCode != expectedCode ||
        candidateCode <= installedCode || candidateVersion != expectedVersion) {
        throw IOException("APK identity or version mismatch")
    }
}
