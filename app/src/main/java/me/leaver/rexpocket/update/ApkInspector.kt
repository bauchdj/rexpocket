package me.leaver.rexpocket.update

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import me.leaver.rexpocket.core.ApkIdentity
import me.leaver.rexpocket.core.certificateSha256
import java.io.File

/**
 * What Android itself says about an APK file: its package, versionCode and signing certificates.
 * Asking for the signatures makes the platform verify the APK's signature block, so a tampered file
 * reads as nothing at all; null means the file could not be read or verified.
 */
internal fun readApkIdentity(pm: PackageManager, apk: File): ApkIdentity? =
    pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)?.identity()

/** The certificates of the installed [packageName], or null when it is not installed. */
internal fun installedSigners(pm: PackageManager, packageName: String): List<String>? =
    try {
        pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).identity().signerSha256
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

private fun PackageInfo.identity(): ApkIdentity {
    val signers = signingInfo?.apkContentsSigners.orEmpty()
    return ApkIdentity(packageName.orEmpty(), longVersionCode, signers.map { certificateSha256(it.toByteArray()) })
}
