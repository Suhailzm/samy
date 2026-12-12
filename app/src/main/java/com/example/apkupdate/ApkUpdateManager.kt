package com.example.apkupdate

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

interface DismissedUpdateStore {
    fun getDismissedVersionCode(): Int
    fun markVersionDismissed(versionCode: Int)
    fun getLastCheckTimestampMs(): Long = 0L
    fun recordCheckTimestampMs(timestampMs: Long) {}
    fun getPendingManifestJson(): String? = null
    fun savePendingManifestJson(json: String?) {}
    fun clearPendingManifest() {
        savePendingManifestJson(null)
    }
}

class SharedPreferencesDismissedUpdateStore(context: Context) : DismissedUpdateStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getDismissedVersionCode(): Int = prefs.getInt(KEY_DISMISSED_VERSION_CODE, 0)

    override fun markVersionDismissed(versionCode: Int) {
        if (versionCode <= 0) return
        val existing = getDismissedVersionCode()
        if (versionCode > existing) {
            prefs.edit().putInt(KEY_DISMISSED_VERSION_CODE, versionCode).apply()
        }
    }

    override fun getLastCheckTimestampMs(): Long = prefs.getLong(KEY_LAST_CHECK_TIMESTAMP_MS, 0L)

    override fun recordCheckTimestampMs(timestampMs: Long) {
        if (timestampMs > 0L) {
            prefs.edit().putLong(KEY_LAST_CHECK_TIMESTAMP_MS, timestampMs).apply()
        }
    }

    override fun getPendingManifestJson(): String? =
        prefs.getString(KEY_PENDING_MANIFEST_JSON, null)?.takeIf { it.isNotBlank() }

    override fun savePendingManifestJson(json: String?) {
        val editor = prefs.edit()
        if (json.isNullOrBlank()) {
            editor.remove(KEY_PENDING_MANIFEST_JSON)
        } else {
            editor.putString(KEY_PENDING_MANIFEST_JSON, json)
        }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "samygrapher_apk_update_prefs"
        private const val KEY_DISMISSED_VERSION_CODE = "dismissed_version_code"
        private const val KEY_LAST_CHECK_TIMESTAMP_MS = "last_check_timestamp_ms"
        private const val KEY_PENDING_MANIFEST_JSON = "pending_update_manifest_json"
    }
}

class InMemoryDismissedUpdateStore(initialDismissedVersionCode: Int = 0) : DismissedUpdateStore {
    @Volatile
    private var dismissedVersionCode: Int = initialDismissedVersionCode

    @Volatile
    private var lastCheckTimestampMs: Long = 0L

    @Volatile
    private var pendingManifestJson: String? = null

    override fun getDismissedVersionCode(): Int = dismissedVersionCode

    override fun markVersionDismissed(versionCode: Int) {
        if (versionCode > dismissedVersionCode) {
            dismissedVersionCode = versionCode
        }
    }

    override fun getLastCheckTimestampMs(): Long = lastCheckTimestampMs

    override fun recordCheckTimestampMs(timestampMs: Long) {
        if (timestampMs > 0L) {
            lastCheckTimestampMs = timestampMs
        }
    }

    override fun getPendingManifestJson(): String? = pendingManifestJson?.takeIf { it.isNotBlank() }

    override fun savePendingManifestJson(json: String?) {
        pendingManifestJson = json?.takeIf { it.isNotBlank() }
    }
}

interface ApkHttpClient {
    suspend fun fetchText(httpsUrl: String): String
    suspend fun downloadToFile(
        httpsUrl: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    )
}

/**
 * Thrown when a download fails due to a non-retryable validation error (e.g., HTML response,
 * size limit exceeded, or blocked URL) so the updater surfaces the error immediately instead of
 * wasting bandwidth retrying.
 */
class ApkDownloadValidationException(message: String) : IllegalStateException(message)

/**
 * Thrown when a download is interrupted or truncated before reaching the expected Content-Length
 * so the updater can safely clean up and retry once before reporting failure.
 */
class ApkDownloadIncompleteException(message: String) : java.io.IOException(message)

open class ConfigurableHttpUrlConnectionApkClient(
    private val maxApkBytes: Long = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES,
    private val urlValidator: (String) -> Boolean = ApkUpdateValidator::isTrustedHttpsUrl
) : ApkHttpClient {

    private fun openVerifiedConnection(initialUrl: String, requestIdentityEncoding: Boolean = false): HttpURLConnection {
        var currentUrl = initialUrl
        for (redirectCount in 0..MAX_REDIRECTS) {
            if (!urlValidator(currentUrl)) {
                throw ApkDownloadValidationException("Blocked non-HTTPS or untrusted URL.")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache, no-store, max-age=0")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
                if (requestIdentityEncoding) {
                    setRequestProperty("Accept-Encoding", "identity")
                }
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location").orEmpty().trim()
                conn.disconnect()
                if (location.isEmpty() || redirectCount == MAX_REDIRECTS) {
                    throw ApkDownloadValidationException("Too many or invalid redirects while fetching update.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw java.io.IOException("Update server returned HTTP $code.")
            }
            return conn
        }
        throw ApkDownloadValidationException("Redirect limit exceeded.")
    }

    private fun buildCacheBustedManifestUrl(httpsUrl: String): String {
        val uri = runCatching { java.net.URI(httpsUrl) }.getOrNull() ?: return httpsUrl
        val host = uri.host?.lowercase().orEmpty()
        if (host != "raw.githubusercontent.com") return httpsUrl
        val separator = if (httpsUrl.contains('?')) '&' else '?'
        return "${httpsUrl}${separator}t=${System.currentTimeMillis()}"
    }

    override suspend fun fetchText(httpsUrl: String): String = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        val maxAttempts = 2
        for (attempt in 1..maxAttempts) {
            val requestUrl = buildCacheBustedManifestUrl(httpsUrl)
            var conn: HttpURLConnection? = null
            try {
                conn = openVerifiedConnection(requestUrl, requestIdentityEncoding = false)
                return@withContext BufferedInputStream(conn.inputStream).use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > ApkUpdateConfig.MAX_MANIFEST_BYTES) {
                            throw ApkDownloadValidationException("Manifest exceeded max allowed size.")
                        }
                        out.write(buf, 0, read)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApkDownloadValidationException) {
                throw e
            } catch (e: java.io.IOException) {
                lastError = e
                if (attempt == maxAttempts) throw e
                delay(MANIFEST_RETRY_DELAY_MS)
            } finally {
                conn?.disconnect()
            }
        }
        throw lastError ?: java.io.IOException("Failed to fetch update manifest.")
    }

    override suspend fun downloadToFile(
        httpsUrl: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val effectiveMaxBytes = maxApkBytes.coerceAtLeast(1L)
        val conn = openVerifiedConnection(httpsUrl, requestIdentityEncoding = true)
        var completed = false
        try {
            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.contains("text/html") ||
                contentType.contains("application/xhtml") ||
                contentType.contains("text/xml")
            ) {
                throw ApkDownloadValidationException(
                    "Download link returned an HTML webpage instead of an APK file."
                )
            }

            // Read server's Content-Length when available, but NEVER blindly trust it:
            // - Actual streamed bytes are always counted and capped at effectiveMaxBytes.
            // - If expectedSize from the verified manifest is known and valid, prefer it for progress
            //   and exact completion checks so unreliable proxy Content-Length headers do not falsely
            //   reject a complete, valid APK.
            val headerContentLength = conn.contentLengthLong
            val hasTrustedExpectedSize = expectedSize in 1L..effectiveMaxBytes
            if (!hasTrustedExpectedSize && headerContentLength > effectiveMaxBytes) {
                throw ApkDownloadValidationException(
                    "APK download size (${ApkUpdateValidator.formatBytesAsMb(headerContentLength)}) exceeds the maximum allowed limit (${ApkUpdateValidator.formatBytesAsMb(effectiveMaxBytes)})."
                )
            }

            // Use a reliable denominator for progress; pass -1L when total size is genuinely unknown.
            val progressTotalBytes: Long = when {
                hasTrustedExpectedSize -> expectedSize
                headerContentLength in 1L..effectiveMaxBytes -> headerContentLength
                else -> -1L
            }

            destFile.parentFile?.mkdirs()
            if (destFile.exists()) destFile.delete()

            val headerProbe = ByteArray(64)
            var headerProbeFilled = 0
            var headerValidated = false
            var downloaded = 0L
            var lastReported = 0L

            BufferedInputStream(conn.inputStream, STREAM_BUFFER_BYTES).use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        if (read == 0) continue

                        if (!headerValidated) {
                            val toCopy = minOf(read, headerProbe.size - headerProbeFilled)
                            System.arraycopy(buf, 0, headerProbe, headerProbeFilled, toCopy)
                            headerProbeFilled += toCopy
                            if (headerProbeFilled >= 4) {
                                if (ApkUpdateValidator.looksLikeHtmlPrefix(headerProbe, headerProbeFilled)) {
                                    throw ApkDownloadValidationException(
                                        "Download link returned an HTML webpage instead of an APK file."
                                    )
                                }
                                if (!ApkUpdateValidator.isValidApkHeaderBytes(headerProbe, headerProbeFilled)) {
                                    throw ApkDownloadValidationException(
                                        "Downloaded file is not a valid Android APK package."
                                    )
                                }
                                headerValidated = true
                            }
                        }

                        downloaded += read
                        if (downloaded > effectiveMaxBytes) {
                            throw ApkDownloadValidationException(
                                "Downloaded APK exceeded the maximum allowed size (${ApkUpdateValidator.formatBytesAsMb(effectiveMaxBytes)})."
                            )
                        }

                        output.write(buf, 0, read)

                        if (downloaded - lastReported >= PROGRESS_STEP_BYTES ||
                            (progressTotalBytes > 0L && downloaded >= progressTotalBytes)
                        ) {
                            lastReported = downloaded
                            val reportedTotal = if (progressTotalBytes > 0L) {
                                maxOf(progressTotalBytes, downloaded)
                            } else {
                                -1L
                            }
                            onProgress(downloaded, reportedTotal)
                        }
                    }
                    output.flush()
                }
            }

            if (downloaded <= 0L) {
                throw ApkDownloadIncompleteException("Downloaded APK file was empty. Please retry.")
            }
            if (!headerValidated) {
                if (ApkUpdateValidator.looksLikeHtmlPrefix(headerProbe, headerProbeFilled)) {
                    throw ApkDownloadValidationException(
                        "Download link returned an HTML webpage instead of an APK file."
                    )
                }
                throw ApkDownloadValidationException("Downloaded file is not a valid Android APK package.")
            }
            if (hasTrustedExpectedSize) {
                if (downloaded != expectedSize) {
                    throw ApkDownloadIncompleteException(
                        "Downloaded APK size (${ApkUpdateValidator.formatBytesAsMb(downloaded)}, $downloaded bytes) did not match expected size (${ApkUpdateValidator.formatBytesAsMb(expectedSize)}, $expectedSize bytes). Incomplete file discarded."
                    )
                }
            } else if (headerContentLength > 0L && downloaded != headerContentLength) {
                throw ApkDownloadIncompleteException(
                    "Download incomplete (${ApkUpdateValidator.formatBytesAsMb(downloaded)}, $downloaded bytes of ${ApkUpdateValidator.formatBytesAsMb(headerContentLength)}, $headerContentLength bytes received). Please retry."
                )
            }
            val actualDiskBytes = destFile.length()
            if (actualDiskBytes != downloaded) {
                throw ApkDownloadIncompleteException(
                    "Saved APK file was truncated on storage ($actualDiskBytes of $downloaded bytes). Free up space and retry."
                )
            }
            if (downloaded != lastReported || progressTotalBytes <= 0L) {
                onProgress(downloaded, downloaded)
            }
            completed = true
        } finally {
            conn.disconnect()
            if (!completed && destFile.exists()) {
                runCatching { destFile.delete() }
            }
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 5
        private const val STREAM_BUFFER_BYTES = 32 * 1024
        private const val PROGRESS_STEP_BYTES = 128 * 1024L
        private const val MANIFEST_RETRY_DELAY_MS = 600L
        private const val USER_AGENT = "SAMYGRAPHER-Android-Updater"
    }
}

object HttpUrlConnectionApkClient : ConfigurableHttpUrlConnectionApkClient(
    maxApkBytes = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES,
    urlValidator = ApkUpdateValidator::isTrustedHttpsUrl
)

/**
 * Safe APK update manager driven by remote `latest.json`:
 * 1. Reads the installed app's actual Android `versionCode`, `packageName`, and signing certificate
 *    via Android `PackageManager`.
 * 2. Fetches `latest.json` silently; if offline, unreachable, or missing, opens the app normally.
 * 3. Strictly requires `remoteVersionCode > installedVersionCode` (equal or older never triggers a popup).
 * 4. Validates package ID, direct HTTPS APK URL (rejecting `/blob/` pages), signing certificate
 *    compatibility, and dismissal state BEFORE showing any update popup.
 * 5. Downloads and verifies APK size bounds (configurable up to 150 MB default), SHA-256 checksum,
 *    package identity, version upgrade, and signing certificate before launching Android's in-place
 *    installer via scoped FileProvider URI.
 */
class ApkUpdateManager(
    private val updatesDir: File,
    private val currentPackageName: String,
    private val currentVersionCode: Int,
    private val isNetworkAvailable: () -> Boolean,
    private val httpClient: ApkHttpClient = HttpUrlConnectionApkClient,
    private val packageInspector: ApkPackageInspector,
    private val manifestUrlProvider: () -> String = { ApkUpdateConfig.resolveManifestUrl() },
    private val pinnedPublicKeyProvider: () -> String = { ApkUpdateConfig.resolvePinnedPublicKey() },
    private val dismissedStore: DismissedUpdateStore = InMemoryDismissedUpdateStore(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxApkBytes: Long = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES
) {
    private val opMutex = Mutex()
    private val stagingDir: File get() = File(updatesDir, "staging")

    constructor(context: Context) : this(
        updatesDir = File(context.applicationContext.filesDir, "apk_updates"),
        currentPackageName = context.applicationContext.packageName,
        currentVersionCode = BuildConfig.VERSION_CODE,
        isNetworkAvailable = { hasActiveInternet(context.applicationContext) },
        httpClient = HttpUrlConnectionApkClient,
        packageInspector = AndroidApkPackageInspector(context.applicationContext),
        manifestUrlProvider = { ApkUpdateConfig.resolveManifestUrl() },
        pinnedPublicKeyProvider = { ApkUpdateConfig.resolvePinnedPublicKey() },
        dismissedStore = SharedPreferencesDismissedUpdateStore(context.applicationContext),
        clockMs = { System.currentTimeMillis() }
    )

    private fun resolveInstalledIdentity(): ApkArchiveIdentity? = packageInspector.inspectInstalledApp()

    private fun resolveInstalledVersionCode(installed: ApkArchiveIdentity?): Long {
        return installed?.versionCode?.takeIf { it > 0L } ?: currentVersionCode.toLong()
    }

    private fun resolveInstalledPackageName(installed: ApkArchiveIdentity?): String {
        return installed?.packageName?.takeIf { it.isNotBlank() } ?: currentPackageName
    }

    fun dismissUpdate(versionCode: Int) {
        dismissedStore.markVersionDismissed(versionCode)
    }

    fun isVersionDismissed(versionCode: Int): Boolean {
        return versionCode <= dismissedStore.getDismissedVersionCode()
    }

    /**
     * Returns the currently pending compatible update if `pending.versionCode > installedVersionCode`.
     * Automatically clears the persisted pending update (and stale downloaded APK files) once the
     * installed app reaches or exceeds the pending versionCode so the update icon disappears cleanly
     * after successful installation.
     */
    fun getPendingUpdate(pinnedPublicKey: String = pinnedPublicKeyProvider()): ApkUpdateManifest? {
        val raw = dismissedStore.getPendingManifestJson() ?: return null
        val installed = resolveInstalledIdentity()
        val installedPackageName = resolveInstalledPackageName(installed)
        val installedVersionCode = resolveInstalledVersionCode(installed)

        val cached = ApkUpdateValidator.parseCachedManifest(
            rawJson = raw,
            expectedPackageName = installedPackageName,
            pinnedPublicKeyRaw = pinnedPublicKey,
            maxApkBytes = maxApkBytes
        )
        if (cached == null || cached.versionCode.toLong() <= installedVersionCode) {
            dismissedStore.clearPendingManifest()
            pruneAllApks()
            return null
        }
        val compat = ApkPackageCompatibilityChecker.verifyManifestCompatibility(installed, cached)
        if (compat is ApkCompatibilityResult.Incompatible) {
            dismissedStore.clearPendingManifest()
            return null
        }
        return cached
    }

    /**
     * Checks for an update on app launch ([isColdStart] = true) or when returning to foreground
     * ([isColdStart] = false) while enforcing [throttleIntervalMs] between foreground checks.
     */
    suspend fun checkForUpdateIfDue(
        isColdStart: Boolean = false,
        throttleIntervalMs: Long = ApkUpdateConfig.FOREGROUND_CHECK_THROTTLE_MS,
        manifestUrl: String = manifestUrlProvider(),
        pinnedPublicKey: String = pinnedPublicKeyProvider()
    ): ApkUpdateCheckResult {
        val now = clockMs()
        if (!isColdStart) {
            val lastCheck = dismissedStore.getLastCheckTimestampMs()
            val elapsed = now - lastCheck
            if (lastCheck > 0L && elapsed in 0L until throttleIntervalMs) {
                return ApkUpdateCheckResult.Skipped("Foreground update check throttled.")
            }
        }
        return checkForUpdate(
            manifestUrl = manifestUrl,
            pinnedPublicKey = pinnedPublicKey
        )
    }

    suspend fun checkForUpdate(
        manifestUrl: String = manifestUrlProvider(),
        pinnedPublicKey: String = pinnedPublicKeyProvider()
    ): ApkUpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanUrl = manifestUrl.trim()
        if (!ApkUpdateConfig.isConfiguredManifestUrl(cleanUrl)) {
            return@withContext ApkUpdateCheckResult.Skipped("APK update server URL is not configured.")
        }
        val isOfficialGitHubManifest = ApkUpdateValidator.isAuthorizedGitHubManifestUrl(cleanUrl)
        if (!isOfficialGitHubManifest && !ApkUpdateConfig.isConfiguredPinnedPublicKey(pinnedPublicKey)) {
            return@withContext ApkUpdateCheckResult.Skipped("Pinned APK signing public key is not configured.")
        }
        if (!isNetworkAvailable()) {
            return@withContext ApkUpdateCheckResult.Skipped("Device is offline.")
        }

        val rawManifest = try {
            httpClient.fetchText(cleanUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext ApkUpdateCheckResult.Failed("Update check failed: ${e.message}")
        }

        val installed = resolveInstalledIdentity()
        val installedPackageName = resolveInstalledPackageName(installed)
        val installedVersionCode = resolveInstalledVersionCode(installed)

        val manifest = try {
            ApkUpdateValidator.parseAndVerifyManifest(
                rawJson = rawManifest,
                expectedPackageName = installedPackageName,
                pinnedPublicKeyRaw = pinnedPublicKey,
                manifestSourceUrl = cleanUrl,
                maxApkBytes = maxApkBytes
            )
        } catch (e: Exception) {
            return@withContext ApkUpdateCheckResult.Failed("Untrusted or invalid update manifest rejected: ${e.message}")
        }

        // Record timestamp ONLY after the manifest was actually fetched and verified so transient
        // network errors or offline startups never trigger the foreground throttle cooldown.
        dismissedStore.recordCheckTimestampMs(clockMs())

        // Strict version comparison: offer an update ONLY when remoteVersionCode > installedVersionCode
        if (manifest.versionCode.toLong() <= installedVersionCode) {
            dismissedStore.clearPendingManifest()
            pruneAllApks()
            return@withContext ApkUpdateCheckResult.UpToDate(installedVersionCode.toInt())
        }

        // Pre-offer package ID & signing certificate compatibility validation
        when (val preCheck = ApkPackageCompatibilityChecker.verifyManifestCompatibility(installed, manifest)) {
            is ApkCompatibilityResult.Incompatible -> {
                dismissedStore.clearPendingManifest()
                return@withContext ApkUpdateCheckResult.Skipped(preCheck.reason)
            }
            ApkCompatibilityResult.Compatible -> Unit
        }

        // Persist the compatible pending update so the top-bar update icon stays visible even if
        // the popup is dismissed ("Later") or the app is closed and reopened.
        dismissedStore.savePendingManifestJson(manifest.toJsonString())

        // Never repeatedly auto-open the popup for a version the user already dismissed
        if (isVersionDismissed(manifest.versionCode)) {
            return@withContext ApkUpdateCheckResult.Skipped(
                reason = "Update v${manifest.versionCode} was already dismissed by the user.",
                pendingManifest = manifest
            )
        }

        ApkUpdateCheckResult.UpdateAvailable(manifest)
    }

    private fun verifyManifestTrustForInstall(
        manifest: ApkUpdateManifest,
        pinnedPublicKey: String
    ): Boolean {
        if (!ApkUpdateValidator.isDirectApkDownloadUrl(manifest.apkUrl)) return false
        return if (manifest.isCryptographicallySigned) {
            ApkUpdateValidator.verifyManifestSignature(manifest, pinnedPublicKey)
        } else {
            ApkUpdateValidator.isAuthorizedGitHubApkUrl(manifest.apkUrl)
        }
    }

    suspend fun downloadAndVerifyApk(
        manifest: ApkUpdateManifest,
        pinnedPublicKey: String = pinnedPublicKeyProvider(),
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        opMutex.withLock {
            val installed = resolveInstalledIdentity()
            val installedPackageName = resolveInstalledPackageName(installed)
            val installedVersionCode = resolveInstalledVersionCode(installed)

            if (!verifyManifestTrustForInstall(manifest, pinnedPublicKey)) {
                return@withLock ApkDownloadResult.Failed("Update trust verification failed. Update blocked.")
            }
            if (manifest.packageName != installedPackageName) {
                return@withLock ApkDownloadResult.Failed("Package identity mismatch. Update blocked.")
            }
            if (manifest.versionCode.toLong() <= installedVersionCode) {
                return@withLock ApkDownloadResult.Failed("Update version is not newer than installed app.")
            }

            // Reuse already-verified cached APK if still intact and compatible
            val finalApk = File(updatesDir, "verified_v${manifest.versionCode}.apk")
            if (finalApk.isFile && ApkUpdateValidator.verifyDownloadedApkFile(finalApk, manifest, maxApkBytes)) {
                val compat = verifyArchiveCompatibility(finalApk, manifest.versionCode)
                if (compat is ApkCompatibilityResult.Compatible) {
                    val finalSize = finalApk.length()
                    onProgress(finalSize, finalSize)
                    return@withLock ApkDownloadResult.ReadyToInstall(finalApk, manifest)
                } else {
                    finalApk.delete()
                }
            }

            // Clean any stale partial downloads before starting a fresh staged download
            clearStagingPartFiles()
            val stagedApk = File(stagingDir, "update_v${manifest.versionCode}.apk.part")
            try {
                stagingDir.mkdirs()
                downloadWithSafeRetry(
                    httpsUrl = manifest.apkUrl,
                    destFile = stagedApk,
                    expectedSize = manifest.apkSize,
                    onProgress = onProgress
                )

                val fileValidationError = ApkUpdateValidator.validateDownloadedApkFile(
                    file = stagedApk,
                    manifest = manifest,
                    maxApkBytes = maxApkBytes
                )
                if (fileValidationError != null) {
                    stagedApk.delete()
                    return@withLock ApkDownloadResult.Failed(fileValidationError)
                }

                when (val compat = verifyArchiveCompatibility(stagedApk, manifest.versionCode)) {
                    is ApkCompatibilityResult.Incompatible -> {
                        stagedApk.delete()
                        return@withLock ApkDownloadResult.Failed(compat.reason)
                    }
                    ApkCompatibilityResult.Compatible -> Unit
                }

                updatesDir.mkdirs()
                pruneOldApks(keepFileName = finalApk.name)
                if (finalApk.exists()) finalApk.delete()
                if (!stagedApk.renameTo(finalApk)) {
                    stagedApk.copyTo(finalApk, overwrite = true)
                    stagedApk.delete()
                }

                ApkDownloadResult.ReadyToInstall(finalApk, manifest)
            } catch (e: CancellationException) {
                stagedApk.delete()
                throw e
            } catch (e: Exception) {
                stagedApk.delete()
                ApkDownloadResult.Failed(e.message ?: "APK download failed. Existing app remains safe.")
            }
        }
    }

    private suspend fun downloadWithSafeRetry(
        httpsUrl: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        var lastError: Exception? = null
        val maxAttempts = 2
        for (attempt in 1..maxAttempts) {
            if (destFile.exists()) destFile.delete()
            try {
                httpClient.downloadToFile(
                    httpsUrl = httpsUrl,
                    destFile = destFile,
                    expectedSize = expectedSize,
                    onProgress = onProgress
                )
                return
            } catch (e: CancellationException) {
                destFile.delete()
                throw e
            } catch (e: ApkDownloadValidationException) {
                destFile.delete()
                throw e
            } catch (e: java.io.IOException) {
                destFile.delete()
                lastError = e
                if (attempt == maxAttempts) throw e
            } catch (e: Exception) {
                destFile.delete()
                throw e
            }
        }
        throw lastError ?: IllegalStateException("APK download failed.")
    }

    private fun clearStagingPartFiles() {
        if (!stagingDir.isDirectory) return
        stagingDir.listFiles()?.forEach { child ->
            if (child.isFile && child.name.endsWith(".part")) {
                runCatching { child.delete() }
            }
        }
    }

    /**
     * Re-verifies file confinement, manifest trust/signature, APK size/SHA-256 checksum, and package/certificate
     * compatibility right before launching Android's package installer (prevents TOCTOU tampering).
     */
    suspend fun verifyReadyForInstall(
        apkFile: File,
        manifest: ApkUpdateManifest,
        pinnedPublicKey: String = pinnedPublicKeyProvider()
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val baseCanonical = updatesDir.canonicalPath
            val fileCanonical = apkFile.canonicalPath
            require(fileCanonical.startsWith(baseCanonical + File.separator) && apkFile.isFile) {
                "Verified APK path is invalid or missing. Please re-download the update."
            }
            require(verifyManifestTrustForInstall(manifest, pinnedPublicKey)) {
                "Update manifest trust verification failed."
            }
            val fileValidationError = ApkUpdateValidator.validateDownloadedApkFile(apkFile, manifest, maxApkBytes)
            require(fileValidationError == null) {
                apkFile.delete()
                fileValidationError ?: "APK integrity check failed before installation. Corrupted file removed."
            }
            when (val compat = verifyArchiveCompatibility(apkFile, manifest.versionCode)) {
                is ApkCompatibilityResult.Incompatible -> {
                    apkFile.delete()
                    throw IllegalStateException(compat.reason)
                }
                ApkCompatibilityResult.Compatible -> apkFile
            }
        }
    }

    private fun verifyArchiveCompatibility(apkFile: File, expectedVersionCode: Int): ApkCompatibilityResult {
        val installed = packageInspector.inspectInstalledApp()
        val archive = packageInspector.inspectArchiveApk(apkFile)
        return ApkPackageCompatibilityChecker.verifyCompatibility(
            installed = installed,
            archive = archive,
            expectedManifestVersionCode = expectedVersionCode
        )
    }

    private fun pruneOldApks(keepFileName: String) {
        updatesDir.listFiles()?.forEach { child ->
            if (child.isFile && child.name.endsWith(".apk") && child.name != keepFileName) {
                runCatching { child.delete() }
            }
        }
    }

    private fun pruneAllApks() {
        updatesDir.listFiles()?.forEach { child ->
            if (child.isFile && child.name.endsWith(".apk")) {
                runCatching { child.delete() }
            }
        }
    }

    companion object {
        fun canInstallPackages(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.packageManager.canRequestPackageInstalls()
            } else {
                true
            }
        }

        fun buildUnknownSourcesSettingsIntent(context: Context): Intent {
            return Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        /**
         * Launches Android's standard in-place APK installer using a scoped FileProvider URI.
         * Never uninstalls the existing app; Android preserves all app data, login, and settings.
         */
        fun launchSafeInstaller(context: Context, verifiedApkFile: File): Result<Unit> = runCatching {
            val expectedBase = File(context.applicationContext.filesDir, "apk_updates").canonicalPath
            val fileCanonical = verifiedApkFile.canonicalPath
            require(fileCanonical.startsWith(expectedBase + File.separator) && verifiedApkFile.isFile) {
                "Verified APK file not found inside trusted update directory."
            }
            val authority = "${context.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(context, authority, verifiedApkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        private fun hasActiveInternet(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val network = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }.getOrDefault(false)
        }
    }
}
