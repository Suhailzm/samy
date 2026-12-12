package com.example.apkupdate

import android.util.Base64
import com.example.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec

object ApkUpdateConfig {
    const val SIGNATURE_ALGORITHM: String = "SHA256withECDSA"
    const val MANIFEST_SIGNATURE_HEADER: String = "SAMYGRAPHER-APK-OTA-V1"
    const val PLACEHOLDER_HOST: String = "your-update-server.example.com"
    const val PLACEHOLDER_MANIFEST_URL: String = "https://$PLACEHOLDER_HOST/apk-manifest.json"
    const val PLACEHOLDER_PUBLIC_KEY: String = "REPLACE_WITH_YOUR_ECDSA_P256_APK_PUBLIC_KEY_BASE64"
    const val DEFAULT_GITHUB_MANIFEST_URL: String =
        "https://raw.githubusercontent.com/Suhailzm/samy/main/APK_BUILDS/latest.json"
    const val DEFAULT_GITHUB_APK_RAW_BASE: String =
        "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/"
    const val MAX_MANIFEST_BYTES: Int = 256 * 1024
    const val DEFAULT_MAX_APK_BYTES: Long = 150L * 1024L * 1024L
    const val MAX_APK_BYTES: Long = DEFAULT_MAX_APK_BYTES
    const val FOREGROUND_CHECK_THROTTLE_MS: Long = 15L * 60L * 1000L
    const val BACKGROUND_RETURN_THROTTLE_MS: Long = 30L * 1000L

    /**
     * Always points to the authoritative GitHub latest.json manifest so stale secrets
     * (e.g., legacy test worker URLs) cannot trigger false update popups.
     */
    fun resolveManifestUrl(): String = DEFAULT_GITHUB_MANIFEST_URL

    fun resolvePinnedPublicKey(): String =
        runCatching { BuildConfig.APK_UPDATE_PUBLIC_KEY }.getOrDefault("").trim()

    fun isConfiguredManifestUrl(url: String): Boolean {
        val clean = url.trim()
        if (!ApkUpdateValidator.isTrustedHttpsUrl(clean)) return false
        val host = runCatching { URI(clean).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank() || host == PLACEHOLDER_HOST || host.endsWith(".example.com") || host == "example.com") {
            return false
        }
        return true
    }

    fun isConfiguredPinnedPublicKey(rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty() || trimmed == PLACEHOLDER_PUBLIC_KEY) return false
        return ApkUpdateValidator.decodePinnedEcPublicKey(trimmed) != null
    }
}

data class ApkUpdateManifest(
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val releaseNotes: String,
    val apkUrl: String,
    val apkSha256: String = "",
    val apkSize: Long = 0L,
    val signingCertSha256: String = "",
    val releaseDate: String = "",
    val signatureAlgorithm: String = "",
    val signature: String = ""
) {
    val isCryptographicallySigned: Boolean
        get() = signatureAlgorithm == ApkUpdateConfig.SIGNATURE_ALGORITHM && signature.isNotBlank()

    fun toJsonString(): String = JSONObject().apply {
        put("packageName", packageName)
        put("versionName", versionName)
        put("versionCode", versionCode)
        put("releaseNotes", releaseNotes)
        put("apkUrl", apkUrl)
        put("apkSha256", apkSha256)
        put("apkSize", apkSize)
        put("signingCertSha256", signingCertSha256)
        put("releaseDate", releaseDate)
        put("signatureAlgorithm", signatureAlgorithm)
        put("signature", signature)
    }.toString()
}

sealed class ApkUpdateCheckResult {
    data class UpdateAvailable(val manifest: ApkUpdateManifest) : ApkUpdateCheckResult()
    data class UpToDate(val currentVersionCode: Int) : ApkUpdateCheckResult()
    data class Skipped(
        val reason: String,
        val pendingManifest: ApkUpdateManifest? = null
    ) : ApkUpdateCheckResult()
    data class Failed(val reason: String) : ApkUpdateCheckResult()
}

sealed class ApkDownloadResult {
    data class ReadyToInstall(val apkFile: File, val manifest: ApkUpdateManifest) : ApkDownloadResult()
    data class Failed(val reason: String) : ApkDownloadResult()
}

object ApkUpdateValidator {
    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    private val VERSION_NAME_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._\\- ]{0,48}$")

    private const val GITHUB_REPO_OWNER = "suhailzm"
    private const val GITHUB_REPO_NAME = "samy"

    /**
     * Enforces strict HTTPS URLs and blocks loopback, private, and link-local hosts.
     */
    fun isTrustedHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (!uri.rawUserInfo.isNullOrEmpty()) return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        if (host.isEmpty()) return false
        if (isPrivateOrLoopbackHost(host)) return false
        return true
    }

    /**
     * Validates that the download URL is a direct HTTPS file URL and rejects GitHub
     * HTML viewer URLs (such as `/blob/` or `/tree/`).
     */
    fun isDirectApkDownloadUrl(url: String): Boolean {
        if (!isTrustedHttpsUrl(url)) return false
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.trimEnd('.').orEmpty()
        val path = uri.path.orEmpty()
        val lowerPath = path.lowercase()
        if (path.isBlank() || path == "/" || path.endsWith("/")) return false
        if (host == "github.com" && (lowerPath.contains("/blob/") || lowerPath.contains("/tree/"))) {
            return false
        }
        return true
    }

    /**
     * Returns true when [url] points to the authorized SAMYGRAPHER GitHub repository manifest.
     */
    fun isAuthorizedGitHubManifestUrl(url: String): Boolean {
        if (!isTrustedHttpsUrl(url)) return false
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.trimEnd('.').orEmpty()
        val path = uri.path.orEmpty().lowercase()
        return host == "raw.githubusercontent.com" &&
            path.startsWith("/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME/") &&
            path.endsWith(".json")
    }

    /**
     * Returns true when [url] is a direct raw/release APK download URL on the authorized GitHub repo.
     * Explicitly rejects GitHub `/blob/` HTML webpage URLs.
     */
    fun isAuthorizedGitHubApkUrl(url: String): Boolean {
        if (!isDirectApkDownloadUrl(url)) return false
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.trimEnd('.').orEmpty()
        val path = uri.path.orEmpty().lowercase()
        if (!path.endsWith(".apk")) return false
        return when (host) {
            "github.com" -> {
                path.startsWith("/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME/raw/") ||
                    path.startsWith("/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME/releases/download/")
            }
            "raw.githubusercontent.com" -> {
                path.startsWith("/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME/")
            }
            else -> false
        }
    }

    fun normalizeSha256Hex(raw: String): String {
        return raw.trim().replace(":", "").replace(" ", "").lowercase()
    }

    private fun isPrivateOrLoopbackHost(host: String): Boolean {
        val clean = host.removePrefix("[").removeSuffix("]").lowercase()
        if (clean == "localhost" || clean.endsWith(".localhost") || clean.endsWith(".local")) return true
        if (clean == "::1" || clean == "::" || clean.startsWith("fe80:") ||
            clean.startsWith("fc") || clean.startsWith("fd") ||
            clean.startsWith("::ffff:") || clean.startsWith("0:")
        ) {
            return true
        }
        val ipv4Parts = clean.split(".")
        if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
            val a = ipv4Parts[0].toInt()
            val b = ipv4Parts[1].toInt()
            if (a == 127 || a == 10 || a == 0) return true
            if (a == 169 && b == 254) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
        }
        return false
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun decodePinnedEcPublicKey(rawKey: String): ECPublicKey? {
        val cleaned = rawKey
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s+".toRegex(), "")
            .trim()
        if (cleaned.isEmpty() || cleaned == ApkUpdateConfig.PLACEHOLDER_PUBLIC_KEY) return null
        return runCatching {
            val derBytes = Base64.decode(cleaned, Base64.DEFAULT)
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(derBytes))
            val ecKey = key as? ECPublicKey ?: return@runCatching null
            if (ecKey.params?.curve?.field?.fieldSize != 256) return@runCatching null
            ecKey
        }.getOrNull()
    }

    /**
     * Deterministic UTF-8 canonical payload covering every security-critical manifest field.
     * Matches scripts/publish_apk_release.py byte-for-byte.
     */
    fun buildCanonicalPayload(manifest: ApkUpdateManifest): String {
        val notesHash = sha256Hex(manifest.releaseNotes.toByteArray(Charsets.UTF_8))
        return buildString {
            append(ApkUpdateConfig.MANIFEST_SIGNATURE_HEADER).append('\n')
            append("packageName=").append(manifest.packageName).append('\n')
            append("versionCode=").append(manifest.versionCode).append('\n')
            append("versionName=").append(manifest.versionName).append('\n')
            append("apkUrl=").append(manifest.apkUrl).append('\n')
            append("apkSize=").append(manifest.apkSize).append('\n')
            append("apkSha256=").append(manifest.apkSha256.lowercase()).append('\n')
            append("releaseNotesSha256=").append(notesHash)
        }
    }

    fun verifyManifestSignature(manifest: ApkUpdateManifest, pinnedPublicKeyRaw: String): Boolean {
        if (manifest.signatureAlgorithm != ApkUpdateConfig.SIGNATURE_ALGORITHM) return false
        if (manifest.signature.isBlank()) return false
        val publicKey = decodePinnedEcPublicKey(pinnedPublicKeyRaw) ?: return false
        return runCatching {
            val sigBytes = Base64.decode(manifest.signature.trim(), Base64.DEFAULT)
            val payloadBytes = buildCanonicalPayload(manifest).toByteArray(Charsets.UTF_8)
            val verifier = Signature.getInstance(ApkUpdateConfig.SIGNATURE_ALGORITHM)
            verifier.initVerify(publicKey)
            verifier.update(payloadBytes)
            verifier.verify(sigBytes)
        }.getOrDefault(false)
    }

    /**
     * Parses and validates an APK release manifest (`latest.json` or signed `apk-manifest.json`).
     *
     * Security rules:
     * - Always enforces valid `packageName` matching [expectedPackageName], positive `versionCode`,
     *   valid `versionName`, and direct HTTPS `apkUrl` (explicitly rejecting GitHub `/blob/` pages).
     * - If an ECDSA signature is present, verifies it strictly against [pinnedPublicKeyRaw].
     * - If no ECDSA signature is present, ONLY permits manifests loaded from the authorized GitHub
     *   repository whose `apkUrl` also points directly to the same authorized GitHub repository.
     */
    fun parseAndVerifyManifest(
        rawJson: String,
        expectedPackageName: String,
        pinnedPublicKeyRaw: String,
        manifestSourceUrl: String = "",
        maxApkBytes: Long = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES
    ): ApkUpdateManifest {
        val root = JSONObject(rawJson.trim())
        val packageName = root.optString("packageName", "").trim()
        val versionName = root.optString("versionName", "").trim()
        val versionCode = root.optInt("versionCode", -1)
        val releaseNotes = root.optString("releaseNotes", "").trim()
        val apkUrl = root.optString("apkUrl", "").trim()
            .ifEmpty { root.optString("downloadUrl", "").trim() }
        val apkSha256 = normalizeSha256Hex(root.optString("apkSha256", ""))
        val apkSize = root.optLong("apkSize", 0L)
        val signingCertSha256 = normalizeSha256Hex(
            root.optString("signingCertSha256", "")
                .ifEmpty { root.optString("signerSha256", "") }
        )
        val releaseDate = root.optString("releaseDate", "").trim()
        val signatureAlgorithm = root.optString("signatureAlgorithm", "").trim()
        val signature = root.optString("signature", "").trim()

        require(PACKAGE_NAME_REGEX.matches(packageName)) { "Invalid packageName in update manifest." }
        require(VERSION_NAME_REGEX.matches(versionName)) { "Invalid versionName in update manifest." }
        require(versionCode > 0) { "Invalid versionCode in update manifest." }
        require(releaseNotes.length <= 4000) { "Release notes exceeded maximum allowed length." }
        require(releaseDate.length <= 64) { "Invalid releaseDate in update manifest." }
        require(isDirectApkDownloadUrl(apkUrl)) {
            "Download URL must be a direct trusted HTTPS APK link (GitHub /blob/ links are not allowed)."
        }
        require(apkSha256.isNotEmpty() && SHA256_REGEX.matches(apkSha256)) {
            "Update manifest must include a valid 64-character APK SHA-256 checksum."
        }
        val effectiveMaxBytes = maxApkBytes.coerceAtLeast(1L)
        if (apkSize != 0L) {
            require(apkSize in 1L..effectiveMaxBytes) {
                "Invalid APK size in manifest: $apkSize bytes (allowed maximum: $effectiveMaxBytes bytes)."
            }
        }
        if (signingCertSha256.isNotEmpty()) {
            require(SHA256_REGEX.matches(signingCertSha256)) {
                "Invalid signing certificate SHA-256 fingerprint in manifest."
            }
        }

        val manifest = ApkUpdateManifest(
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            releaseNotes = releaseNotes,
            apkUrl = apkUrl,
            apkSha256 = apkSha256,
            apkSize = apkSize,
            signingCertSha256 = signingCertSha256,
            releaseDate = releaseDate,
            signatureAlgorithm = signatureAlgorithm,
            signature = signature
        )

        val hasSignatureFields = signatureAlgorithm.isNotEmpty() || signature.isNotEmpty()
        if (hasSignatureFields) {
            require(apkSize > 0L) {
                "Signed manifest must include apkSize."
            }
            require(verifyManifestSignature(manifest, pinnedPublicKeyRaw)) {
                "Digital signature verification failed against pinned public key."
            }
        } else {
            val isOfficialGitHubRelease =
                isAuthorizedGitHubManifestUrl(manifestSourceUrl) && isAuthorizedGitHubApkUrl(apkUrl)
            require(isOfficialGitHubRelease) {
                "Update manifest is missing a valid SHA256withECDSA digital signature."
            }
        }

        require(manifest.packageName == expectedPackageName) {
            "Manifest packageName '${manifest.packageName}' does not match this app ('$expectedPackageName')."
        }

        return manifest
    }

    /**
     * Parses a previously verified manifest persisted locally for showing the persistent
     * update icon across app restarts. Re-checks structural and trust invariants.
     */
    fun parseCachedManifest(
        rawJson: String,
        expectedPackageName: String,
        pinnedPublicKeyRaw: String,
        maxApkBytes: Long = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES
    ): ApkUpdateManifest? = runCatching {
        parseAndVerifyManifest(
            rawJson = rawJson,
            expectedPackageName = expectedPackageName,
            pinnedPublicKeyRaw = pinnedPublicKeyRaw,
            manifestSourceUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL,
            maxApkBytes = maxApkBytes
        )
    }.getOrNull()

    /**
     * Checks whether the initial bytes of a downloaded file match the ZIP/APK local file header
     * (`PK\x03\x04`) and are not an HTML/XML webpage.
     */
    fun isValidApkHeaderBytes(prefix: ByteArray, length: Int = prefix.size): Boolean {
        if (length < 4 || prefix.size < 4) return false
        return prefix[0] == 0x50.toByte() &&
            prefix[1] == 0x4B.toByte() &&
            prefix[2] == 0x03.toByte() &&
            prefix[3] == 0x04.toByte()
    }

    fun looksLikeHtmlPrefix(prefix: ByteArray, length: Int = prefix.size): Boolean {
        val sampleLen = minOf(length, prefix.size, 256)
        if (sampleLen <= 0) return false
        val head = String(prefix, 0, sampleLen, Charsets.UTF_8).trimStart().lowercase()
        return head.startsWith("<!doctype html") ||
            head.startsWith("<html") ||
            head.startsWith("<head") ||
            head.startsWith("<?xml")
    }

    fun formatBytesAsMb(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    /**
     * Validates final downloaded file size (against configurable [maxApkBytes] and optional manifest
     * `apkSize`) and SHA-256 checksum. Returns `null` when valid, or a clear user-facing error reason.
     */
    fun validateDownloadedApkFile(
        file: File,
        manifest: ApkUpdateManifest,
        maxApkBytes: Long = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES
    ): String? {
        if (!file.isFile) {
            return "Downloaded APK file is missing. Please retry."
        }
        val actualLength = file.length()
        if (actualLength <= 0L) {
            return "Downloaded APK file is empty. Please retry."
        }
        val effectiveMaxBytes = maxApkBytes.coerceAtLeast(1L)
        if (actualLength > effectiveMaxBytes) {
            return "Downloaded APK (${formatBytesAsMb(actualLength)}) exceeded maximum allowed size (${formatBytesAsMb(effectiveMaxBytes)})."
        }
        if (manifest.apkSha256.isBlank() || !SHA256_REGEX.matches(manifest.apkSha256)) {
            return "Update manifest is missing a valid SHA-256 checksum."
        }
        if (manifest.apkSize > 0L && actualLength != manifest.apkSize) {
            return "Downloaded APK size (${formatBytesAsMb(actualLength)}, $actualLength bytes) did not match expected size (${formatBytesAsMb(manifest.apkSize)}, ${manifest.apkSize} bytes). Incomplete file discarded."
        }
        val actualSha256 = sha256Hex(file)
        if (!actualSha256.equals(manifest.apkSha256, ignoreCase = true)) {
            return "Downloaded APK SHA-256 checksum verification failed. Corrupted file discarded."
        }
        return null
    }

    fun verifyDownloadedApkFile(
        file: File,
        manifest: ApkUpdateManifest,
        maxApkBytes: Long = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES
    ): Boolean = validateDownloadedApkFile(file, manifest, maxApkBytes) == null
}
