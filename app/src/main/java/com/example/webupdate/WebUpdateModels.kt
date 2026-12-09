package com.example.webupdate

import android.util.Base64
import com.example.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec

object WebUpdateConfig {
    const val BRIDGE_VERSION: Int = 1
    const val BUNDLED_ASSET_DIR: String = "web_bundle"
    const val MANIFEST_FILE_NAME: String = "manifest.json"
    const val VIRTUAL_HOST: String = "appassets.androidplatform.net"
    const val VIRTUAL_BUNDLE_PREFIX: String = "/bundle/"
    const val VIRTUAL_ENTRY_URL: String = "https://$VIRTUAL_HOST${VIRTUAL_BUNDLE_PREFIX}index.html"
    const val PLACEHOLDER_HOST: String = "your-samygrapher.pages.dev"
    const val DEFAULT_PLACEHOLDER_URL: String = "https://$PLACEHOLDER_HOST"
    const val PLACEHOLDER_PUBLIC_KEY: String = "REPLACE_WITH_YOUR_ECDSA_P256_PUBLIC_KEY_BASE64"
    const val SIGNATURE_ALGORITHM: String = "SHA256withECDSA"
    const val MANIFEST_SIGNATURE_HEADER: String = "SAMYGRAPHER-OTA-MANIFEST-V1"
    const val BOOT_WATCHDOG_TIMEOUT_MS: Long = 4_500L

    /**
     * Resolves the configured HTTPS base URL for Cloudflare Pages OTA web updates.
     * Configured via WEB_UPDATE_BASE_URL in .env / Secrets panel (default placeholder in .env.example).
     */
    fun resolveConfiguredBaseUrl(): String {
        val raw = runCatching { BuildConfig.WEB_UPDATE_BASE_URL }.getOrDefault("").trim()
        return raw.trimEnd('/')
    }

    /**
     * Resolves the pinned ECDSA P-256 public key (X.509 SPKI Base64 or PEM) compiled into BuildConfig.
     */
    fun resolvePinnedPublicKey(): String {
        return runCatching { BuildConfig.WEB_UPDATE_PUBLIC_KEY }.getOrDefault("").trim()
    }

    fun isConfiguredLiveHttpsUrl(url: String): Boolean {
        val clean = url.trim().trimEnd('/')
        if (!WebUpdateValidator.isHttpsUrl(clean)) return false
        val host = runCatching { URI(clean).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isBlank() || host == PLACEHOLDER_HOST || host.contains("example.com")) {
            return false
        }
        return true
    }

    fun isConfiguredPinnedPublicKey(rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty() || trimmed == PLACEHOLDER_PUBLIC_KEY) return false
        return WebUpdateValidator.decodePinnedEcPublicKey(trimmed) != null
    }
}

data class WebBundleFileSpec(
    val path: String,
    val sha256: String,
    val size: Long
)

data class WebBundleManifest(
    val version: String,
    val minAppVersionCode: Int,
    val minBridgeVersion: Int,
    val entry: String,
    val files: List<WebBundleFileSpec>,
    val signatureAlgorithm: String? = null,
    val signature: String? = null
)

data class ActiveWebBundleState(
    val activeVersion: String? = null,
    val previousGoodVersion: String? = null,
    val blockedVersions: Set<String> = emptySet()
)

enum class BundleSource {
    DOWNLOADED,
    BUNDLED_ASSETS
}

data class ResolvedWebBundle(
    val source: BundleSource,
    val version: String,
    val directory: File?,
    val entryPath: String
) {
    val entryUrl: String
        get() = "https://${WebUpdateConfig.VIRTUAL_HOST}${WebUpdateConfig.VIRTUAL_BUNDLE_PREFIX}${entryPath.trimStart('/')}"
}

sealed class WebUpdateResult {
    data class Updated(val version: String) : WebUpdateResult()
    data class UpToDate(val version: String) : WebUpdateResult()
    data class Skipped(val reason: String) : WebUpdateResult()
    data class Failed(val reason: String) : WebUpdateResult()
}

object WebUpdateValidator {
    private val SAFE_VERSION_REGEX = Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]{0,48}$")
    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")

    fun isHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        return runCatching {
            val uri = URI(trimmed)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun isValidVersion(version: String): Boolean = SAFE_VERSION_REGEX.matches(version.trim())

    /**
     * Prevents path traversal, absolute paths, Windows separators, query strings, or null bytes.
     */
    fun isSafeRelativePath(path: String): Boolean {
        val clean = path.trim()
        if (clean.isEmpty() || clean.length > 200) return false
        if (clean.startsWith("/") || clean.startsWith("\\")) return false
        if (clean.contains("\\") || clean.contains("\u0000") || clean.contains("://")) return false
        if (clean.contains("?") || clean.contains("#")) return false
        val segments = clean.split("/")
        return segments.all { seg ->
            seg.isNotEmpty() && seg != "." && seg != ".." && !seg.contains("..")
        }
    }

    fun isValidSha256(hash: String): Boolean = SHA256_REGEX.matches(hash.trim())

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Builds the deterministic canonical signing payload for a manifest.
     * Matches scripts/publish_web_bundle.py byte-for-byte (UTF-8, LF-separated, paths sorted).
     */
    fun buildCanonicalManifestPayload(manifest: WebBundleManifest): String {
        val sortedFiles = manifest.files.sortedBy { it.path }
        return buildString {
            append(WebUpdateConfig.MANIFEST_SIGNATURE_HEADER).append('\n')
            append("version=").append(manifest.version).append('\n')
            append("minAppVersionCode=").append(manifest.minAppVersionCode).append('\n')
            append("minBridgeVersion=").append(manifest.minBridgeVersion).append('\n')
            append("entry=").append(manifest.entry).append('\n')
            append("files=").append(sortedFiles.size)
            for (file in sortedFiles) {
                append('\n')
                append(file.path).append('|')
                append(file.size).append('|')
                append(file.sha256.lowercase())
            }
        }
    }

    /**
     * Decodes a pinned X.509 SPKI ECDSA P-256 public key (raw Base64 or PEM format).
     * Returns null if malformed or not a 256-bit EC key.
     */
    fun decodePinnedEcPublicKey(rawKey: String): ECPublicKey? {
        val cleaned = rawKey
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\\s+".toRegex(), "")
            .trim()
        if (cleaned.isEmpty() || cleaned == WebUpdateConfig.PLACEHOLDER_PUBLIC_KEY) return null
        return runCatching {
            val derBytes = Base64.decode(cleaned, Base64.DEFAULT)
            val keySpec = X509EncodedKeySpec(derBytes)
            val key = KeyFactory.getInstance("EC").generatePublic(keySpec)
            val ecKey = key as? ECPublicKey ?: return@runCatching null
            if (ecKey.params?.curve?.field?.fieldSize != 256) return@runCatching null
            ecKey
        }.getOrNull()
    }

    /**
     * Verifies the manifest's SHA256withECDSA digital signature against the app's pinned P-256 public key.
     * Strictly fail-closed: returns false if signature, algorithm, or pinned key is missing or invalid.
     */
    fun verifyManifestSignature(manifest: WebBundleManifest, pinnedPublicKeyRaw: String): Boolean {
        val algorithm = manifest.signatureAlgorithm?.trim().orEmpty()
        val sigBase64 = manifest.signature?.trim().orEmpty()
        if (algorithm != WebUpdateConfig.SIGNATURE_ALGORITHM || sigBase64.isEmpty()) {
            return false
        }
        val publicKey = decodePinnedEcPublicKey(pinnedPublicKeyRaw) ?: return false
        return runCatching {
            val signatureBytes = Base64.decode(sigBase64, Base64.DEFAULT)
            val canonicalBytes = buildCanonicalManifestPayload(manifest).toByteArray(Charsets.UTF_8)
            val verifier = Signature.getInstance(WebUpdateConfig.SIGNATURE_ALGORITHM)
            verifier.initVerify(publicKey)
            verifier.update(canonicalBytes)
            verifier.verify(signatureBytes)
        }.getOrDefault(false)
    }

    /**
     * Parses and validates a remote or bundled manifest.json payload.
     * Throws IllegalArgumentException if any required field, path, or checksum is malformed.
     */
    fun parseManifestJson(rawJson: String): WebBundleManifest {
        val root = JSONObject(rawJson.trim())
        val version = root.optString("version", "").trim()
        require(isValidVersion(version)) { "Invalid manifest version: '$version'" }

        val minAppVersionCode = root.optInt("minAppVersionCode", 1).coerceAtLeast(1)
        val minBridgeVersion = root.optInt("minBridgeVersion", 1).coerceAtLeast(1)
        val entry = root.optString("entry", "index.html").trim()
        require(isSafeRelativePath(entry)) { "Unsafe manifest entry path: '$entry'" }

        val filesArr = root.optJSONArray("files") ?: JSONArray()
        require(filesArr.length() > 0) { "Manifest files list cannot be empty." }

        val files = ArrayList<WebBundleFileSpec>(filesArr.length())
        val seenPaths = HashSet<String>(filesArr.length())
        for (i in 0 until filesArr.length()) {
            val item = filesArr.optJSONObject(i)
                ?: throw IllegalArgumentException("Invalid file entry at index $i")
            val path = item.optString("path", "").trim()
            val sha256 = item.optString("sha256", "").trim().lowercase()
            val size = item.optLong("size", -1L)

            require(isSafeRelativePath(path)) { "Unsafe file path in manifest: '$path'" }
            require(seenPaths.add(path)) { "Duplicate file path in manifest: '$path'" }
            require(isValidSha256(sha256)) { "Invalid SHA-256 hash for '$path'" }
            require(size > 0L && size <= 15L * 1024L * 1024L) { "Invalid file size for '$path': $size" }

            files.add(WebBundleFileSpec(path = path, sha256 = sha256, size = size))
        }

        require(seenPaths.contains(entry)) { "Manifest entry '$entry' missing from files list." }

        val sigAlg = root.optString("signatureAlgorithm", "").trim().takeIf { it.isNotEmpty() }
        val sig = root.optString("signature", "").trim().takeIf { it.isNotEmpty() }

        return WebBundleManifest(
            version = version,
            minAppVersionCode = minAppVersionCode,
            minBridgeVersion = minBridgeVersion,
            entry = entry,
            files = files,
            signatureAlgorithm = sigAlg,
            signature = sig
        )
    }

    /**
     * Returns true when remoteVersion is strictly newer than currentVersion (or when currentVersion is null/blank).
     * Never returns true if the two version strings are identical, preventing redundant re-downloads.
     */
    fun isNewerVersion(remoteVersion: String, currentVersion: String?): Boolean {
        val remote = remoteVersion.trim()
        val current = currentVersion?.trim().orEmpty()
        if (remote.isEmpty()) return false
        if (current.isEmpty()) return true
        if (remote == current) return false

        val remoteParts = remote.split(".", "-", "_").mapNotNull { it.toIntOrNull() }
        val currentParts = current.split(".", "-", "_").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        if (maxLen > 0) {
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
        }
        return remote != current
    }

    fun serializeState(state: ActiveWebBundleState): String {
        val obj = JSONObject()
        if (!state.activeVersion.isNullOrBlank()) obj.put("activeVersion", state.activeVersion)
        if (!state.previousGoodVersion.isNullOrBlank()) obj.put("previousGoodVersion", state.previousGoodVersion)
        val blocked = JSONArray()
        state.blockedVersions.sorted().forEach { blocked.put(it) }
        obj.put("blockedVersions", blocked)
        return obj.toString()
    }

    fun parseState(rawJson: String): ActiveWebBundleState {
        return runCatching {
            val obj = JSONObject(rawJson.trim())
            val active = obj.optString("activeVersion", "").trim().takeIf { isValidVersion(it) }
            val previous = obj.optString("previousGoodVersion", "").trim().takeIf { isValidVersion(it) }
            val blockedArr = obj.optJSONArray("blockedVersions") ?: JSONArray()
            val blocked = buildSet {
                for (i in 0 until blockedArr.length()) {
                    val v = blockedArr.optString(i, "").trim()
                    if (isValidVersion(v)) add(v)
                }
            }
            ActiveWebBundleState(
                activeVersion = active,
                previousGoodVersion = previous,
                blockedVersions = blocked
            )
        }.getOrDefault(ActiveWebBundleState())
    }
}
