package com.example.apkupdate

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature as AndroidSignature
import android.os.Build
import java.io.File

data class ApkArchiveIdentity(
    val packageName: String,
    val versionCode: Long,
    val signerSha256Digests: Set<String>,
    val hasMultipleSigners: Boolean = false
)

sealed class ApkCompatibilityResult {
    data object Compatible : ApkCompatibilityResult()
    data class Incompatible(val reason: String) : ApkCompatibilityResult()
}

interface ApkPackageInspector {
    fun inspectInstalledApp(): ApkArchiveIdentity?
    fun inspectArchiveApk(apkFile: File): ApkArchiveIdentity?
}

/**
 * Verifies that a downloaded APK matches the installed app's package identity,
 * strictly upgrades versionCode (no downgrade), and shares a compatible Android
 * signing certificate so in-place installation preserves all user data and sessions.
 */
object ApkPackageCompatibilityChecker {
    fun verifyCompatibility(
        installed: ApkArchiveIdentity?,
        archive: ApkArchiveIdentity?,
        expectedManifestVersionCode: Int
    ): ApkCompatibilityResult {
        if (installed == null) {
            return ApkCompatibilityResult.Incompatible("Unable to read installed app signing info.")
        }
        if (archive == null) {
            return ApkCompatibilityResult.Incompatible("Downloaded file is not a valid Android APK package.")
        }
        if (archive.packageName != installed.packageName) {
            return ApkCompatibilityResult.Incompatible(
                "APK package '${archive.packageName}' does not match installed app '${installed.packageName}'."
            )
        }
        if (archive.versionCode != expectedManifestVersionCode.toLong()) {
            return ApkCompatibilityResult.Incompatible(
                "APK versionCode (${archive.versionCode}) does not match signed manifest ($expectedManifestVersionCode)."
            )
        }
        if (archive.versionCode <= installed.versionCode) {
            return ApkCompatibilityResult.Incompatible(
                "APK versionCode (${archive.versionCode}) is not newer than installed version (${installed.versionCode})."
            )
        }
        if (installed.signerSha256Digests.isEmpty() || archive.signerSha256Digests.isEmpty()) {
            return ApkCompatibilityResult.Incompatible("Missing APK signing certificate.")
        }
        val hasCompatibleSigner = if (installed.hasMultipleSigners || archive.hasMultipleSigners) {
            installed.signerSha256Digests == archive.signerSha256Digests
        } else {
            installed.signerSha256Digests.any { it in archive.signerSha256Digests }
        }
        if (!hasCompatibleSigner) {
            return ApkCompatibilityResult.Incompatible(
                "APK signing certificate does not match the installed app. Refusing update to protect app data."
            )
        }
        return ApkCompatibilityResult.Compatible
    }

    /**
     * Validates package ID, strict versionCode upgrade, and (when provided in latest.json)
     * signing certificate compatibility BEFORE offering the update popup to the user.
     */
    fun verifyManifestCompatibility(
        installed: ApkArchiveIdentity?,
        manifest: ApkUpdateManifest
    ): ApkCompatibilityResult {
        if (installed == null) {
            return ApkCompatibilityResult.Incompatible("Unable to read installed app identity.")
        }
        if (manifest.packageName != installed.packageName) {
            return ApkCompatibilityResult.Incompatible(
                "Manifest package '${manifest.packageName}' does not match installed app '${installed.packageName}'."
            )
        }
        if (manifest.versionCode.toLong() <= installed.versionCode) {
            return ApkCompatibilityResult.Incompatible(
                "Manifest versionCode (${manifest.versionCode}) is not newer than installed version (${installed.versionCode})."
            )
        }
        if (manifest.signingCertSha256.isNotBlank()) {
            if (installed.signerSha256Digests.isEmpty()) {
                return ApkCompatibilityResult.Incompatible("Unable to verify installed app signing certificate.")
            }
            val expectedDigest = ApkUpdateValidator.normalizeSha256Hex(manifest.signingCertSha256)
            val isCompatible = if (installed.hasMultipleSigners) {
                installed.signerSha256Digests.size == 1 && expectedDigest in installed.signerSha256Digests
            } else {
                expectedDigest in installed.signerSha256Digests
            }
            if (!isCompatible) {
                return ApkCompatibilityResult.Incompatible(
                    "Release APK signing certificate does not match the installed app."
                )
            }
        }
        return ApkCompatibilityResult.Compatible
    }
}

class AndroidApkPackageInspector(private val context: Context) : ApkPackageInspector {
    override fun inspectInstalledApp(): ApkArchiveIdentity? {
        return runCatching {
            val pm = context.packageManager
            val info = getInstalledPackageInfo(pm, context.packageName) ?: return@runCatching null
            toIdentity(info)
        }.getOrNull()
    }

    override fun inspectArchiveApk(apkFile: File): ApkArchiveIdentity? {
        if (!apkFile.isFile) return null
        return runCatching {
            val pm = context.packageManager
            val info = getArchivePackageInfo(pm, apkFile.absolutePath) ?: return@runCatching null
            toIdentity(info)
        }.getOrNull()
    }

    private fun getInstalledPackageInfo(pm: PackageManager, pkg: String): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val primary = pm.getPackageInfo(
                pkg,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
            if (primary.signingInfo != null) {
                primary
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(
                    pkg,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNATURES.toLong())
                )
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            val primary = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            if (primary.signingInfo != null) {
                primary
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
    }

    private fun getArchivePackageInfo(pm: PackageManager, archivePath: String): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val primary = pm.getPackageArchiveInfo(
                archivePath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
            if (primary?.signingInfo != null) {
                primary
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(
                    archivePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNATURES.toLong())
                ) ?: primary
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            val primary = pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNING_CERTIFICATES)
            if (primary?.signingInfo != null) {
                primary
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNATURES) ?: primary
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNATURES)
        }
    }

    private fun toIdentity(info: PackageInfo): ApkArchiveIdentity {
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        var multipleSigners = false
        val signers: List<AndroidSignature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            when {
                signingInfo == null -> {
                    @Suppress("DEPRECATION")
                    val legacy = info.signatures?.toList().orEmpty()
                    multipleSigners = legacy.size > 1
                    legacy
                }
                signingInfo.hasMultipleSigners() -> {
                    multipleSigners = true
                    signingInfo.apkContentsSigners?.toList().orEmpty()
                }
                else -> signingInfo.signingCertificateHistory?.takeIf { it.isNotEmpty() }?.toList()
                    ?: signingInfo.apkContentsSigners?.toList().orEmpty()
            }
        } else {
            @Suppress("DEPRECATION")
            val legacy = info.signatures?.toList().orEmpty()
            multipleSigners = legacy.size > 1
            legacy
        }
        val digests = signers.map { ApkUpdateValidator.sha256Hex(it.toByteArray()) }.toSet()
        return ApkArchiveIdentity(
            packageName = info.packageName.orEmpty(),
            versionCode = versionCode,
            signerSha256Digests = digests,
            hasMultipleSigners = multipleSigners
        )
    }
}
