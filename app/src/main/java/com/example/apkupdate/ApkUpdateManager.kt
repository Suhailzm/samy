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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

interface ApkHttpClient {
    suspend fun fetchText(httpsUrl: String): String
    suspend fun downloadToFile(
        httpsUrl: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    )
}

object HttpUrlConnectionApkClient : ApkHttpClient {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val MAX_REDIRECTS = 5

    private fun openVerifiedHttpsConnection(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        for (redirectCount in 0..MAX_REDIRECTS) {
            require(ApkUpdateValidator.isTrustedHttpsUrl(currentUrl)) {
                "Blocked non-HTTPS or untrusted URL."
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location").orEmpty().trim()
                conn.disconnect()
                if (location.isEmpty() || redirectCount == MAX_REDIRECTS) {
                    throw IllegalStateException("Too many or invalid redirects while fetching update.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("Update server returned HTTP $code.")
            }
            return conn
        }
        throw IllegalStateException("Redirect limit exceeded.")
    }

    override suspend fun fetchText(httpsUrl: String): String = withContext(Dispatchers.IO) {
        val conn = openVerifiedHttpsConnection(httpsUrl)
        try {
            BufferedInputStream(conn.inputStream).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > ApkUpdateConfig.MAX_MANIFEST_BYTES) {
                        throw IllegalStateException("Manifest exceeded max allowed size.")
                    }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } finally {
            conn.disconnect()
        }
    }

    override suspend fun downloadToFile(
        httpsUrl: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val conn = openVerifiedHttpsConnection(httpsUrl)
        try {
            destFile.parentFile?.mkdirs()
            val totalExpected = expectedSize.coerceAtLeast(1L)
            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var lastReported = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        downloaded += read
                        if (downloaded > expectedSize || downloaded > ApkUpdateConfig.MAX_APK_BYTES) {
                            throw IllegalStateException("Downloaded APK exceeded signed manifest size.")
                        }
                        output.write(buf, 0, read)
                        if (downloaded - lastReported >= 64 * 1024 || downloaded == totalExpected) {
                            lastReported = downloaded
                            onProgress(downloaded, totalExpected)
                        }
                    }
                    output.flush()
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * End-to-end secure APK Over-The-Air (OTA) update manager:
 * 1. Checks the authorized HTTPS manifest URL only when both URL and pinned ECDSA P-256 public key are configured.
 * 2. Verifies the manifest's digital signature BEFORE trusting version info, release notes, or APK download URL.
 * 3. Downloads the APK into isolated staging storage with live progress reporting.
 * 4. Verifies exact byte size, SHA-256 checksum, packageName, versionCode upgrade, and signing certificate
 *    compatibility with the currently installed app BEFORE allowing installation.
 * 5. Launches Android's in-place package installer via scoped FileProvider URI (never uninstalling existing app).
 */
class ApkUpdateManager(
    private val updatesDir: File,
    private val currentPackageName: String,
    private val currentVersionCode: Int,
    private val isNetworkAvailable: () -> Boolean,
    private val httpClient: ApkHttpClient = HttpUrlConnectionApkClient,
    private val packageInspector: ApkPackageInspector,
    private val manifestUrlProvider: () -> String = { ApkUpdateConfig.resolveManifestUrl() },
    private val pinnedPublicKeyProvider: () -> String = { ApkUpdateConfig.resolvePinnedPublicKey() }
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
        pinnedPublicKeyProvider = { ApkUpdateConfig.resolvePinnedPublicKey() }
    )

    suspend fun checkForUpdate(
        manifestUrl: String = manifestUrlProvider(),
        pinnedPublicKey: String = pinnedPublicKeyProvider()
    ): ApkUpdateCheckResult = withContext(Dispatchers.IO) {
        if (!ApkUpdateConfig.isConfiguredManifestUrl(manifestUrl)) {
            return@withContext ApkUpdateCheckResult.Skipped("APK update server URL is not configured yet.")
        }
        if (!ApkUpdateConfig.isConfiguredPinnedPublicKey(pinnedPublicKey)) {
            return@withContext ApkUpdateCheckResult.Skipped("Pinned APK signing public key is not configured yet.")
        }
        if (!isNetworkAvailable()) {
            return@withContext ApkUpdateCheckResult.Skipped("Device is offline.")
        }

        val rawManifest = try {
            httpClient.fetchText(manifestUrl.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext ApkUpdateCheckResult.Failed("Update check failed: ${e.message}")
        }

        val manifest = try {
            ApkUpdateValidator.parseAndVerifyManifest(
                rawJson = rawManifest,
                expectedPackageName = currentPackageName,
                pinnedPublicKeyRaw = pinnedPublicKey
            )
        } catch (e: Exception) {
            return@withContext ApkUpdateCheckResult.Failed("Untrusted update manifest rejected: ${e.message}")
        }

        if (manifest.versionCode <= currentVersionCode) {
            return@withContext ApkUpdateCheckResult.UpToDate(currentVersionCode)
        }

        ApkUpdateCheckResult.UpdateAvailable(manifest)
    }

    suspend fun downloadAndVerifyApk(
        manifest: ApkUpdateManifest,
        pinnedPublicKey: String = pinnedPublicKeyProvider(),
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        opMutex.withLock {
            // Re-verify manifest signature & package identity before downloading
            if (!ApkUpdateValidator.verifyManifestSignature(manifest, pinnedPublicKey)) {
                return@withLock ApkDownloadResult.Failed("Digital signature verification failed. Update blocked.")
            }
            if (manifest.packageName != currentPackageName) {
                return@withLock ApkDownloadResult.Failed("Package identity mismatch. Update blocked.")
            }
            if (manifest.versionCode <= currentVersionCode) {
                return@withLock ApkDownloadResult.Failed("Update version is not newer than installed app.")
            }

            // Reuse already-verified cached APK if still intact and compatible
            val finalApk = File(updatesDir, "verified_v${manifest.versionCode}.apk")
            if (finalApk.isFile && ApkUpdateValidator.verifyDownloadedApkFile(finalApk, manifest)) {
                val compat = verifyArchiveCompatibility(finalApk, manifest.versionCode)
                if (compat is ApkCompatibilityResult.Compatible) {
                    onProgress(manifest.apkSize, manifest.apkSize)
                    return@withLock ApkDownloadResult.ReadyToInstall(finalApk, manifest)
                } else {
                    finalApk.delete()
                }
            }

            val stagedApk = File(stagingDir, "update_v${manifest.versionCode}.apk.part")
            try {
                stagingDir.mkdirs()
                if (stagedApk.exists()) stagedApk.delete()

                httpClient.downloadToFile(
                    httpsUrl = manifest.apkUrl,
                    destFile = stagedApk,
                    expectedSize = manifest.apkSize,
                    onProgress = onProgress
                )

                if (!ApkUpdateValidator.verifyDownloadedApkFile(stagedApk, manifest)) {
                    stagedApk.delete()
                    return@withLock ApkDownloadResult.Failed(
                        "Downloaded APK checksum/size verification failed. Corrupted file discarded."
                    )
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

    /**
     * Re-verifies file confinement, manifest signature, APK SHA-256 checksum, and package/certificate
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
            require(ApkUpdateValidator.verifyManifestSignature(manifest, pinnedPublicKey)) {
                "Update manifest signature verification failed."
            }
            require(ApkUpdateValidator.verifyDownloadedApkFile(apkFile, manifest)) {
                apkFile.delete()
                "APK integrity check failed before installation. Corrupted file removed."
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
