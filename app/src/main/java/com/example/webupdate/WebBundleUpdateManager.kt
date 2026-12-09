package com.example.webupdate

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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

fun interface WebUpdateFetcher {
    suspend fun fetchBytes(httpsUrl: String): ByteArray
}

object HttpWebUpdateFetcher : WebUpdateFetcher {
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 12_000
    private const val MAX_DOWNLOAD_BYTES = 15 * 1024 * 1024

    override suspend fun fetchBytes(httpsUrl: String): ByteArray = withContext(Dispatchers.IO) {
        require(WebUpdateValidator.isHttpsUrl(httpsUrl)) { "Only HTTPS URLs are permitted." }
        val conn = (URL(httpsUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Accept", "*/*")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code for $httpsUrl")
            }
            BufferedInputStream(conn.inputStream).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw IllegalStateException("Remote file exceeded max allowed size.")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Safe, offline-first OTA Web Bundle manager.
 * - Keeps active verified bundles under filesDir/web_updates/releases/<version>/
 * - Downloads into staging/ first and verifies exact size + SHA-256 for every file before promoting.
 * - Never overwrites the currently active working version on partial/corrupted download.
 * - Supports automatic rollback to previousGoodVersion -> bundled APK assets (never a blank screen).
 */
class WebBundleUpdateManager(
    private val rootDir: File,
    private val bundledVersionProvider: () -> String,
    private val isNetworkAvailable: () -> Boolean,
    private val fetcher: WebUpdateFetcher = HttpWebUpdateFetcher,
    private val pinnedPublicKeyProvider: () -> String = { WebUpdateConfig.resolvePinnedPublicKey() }
) {
    private val updateMutex = Mutex()
    private val releasesDir: File get() = File(rootDir, "releases")
    private val stagingDir: File get() = File(rootDir, "staging")
    private val stateFile: File get() = File(rootDir, "active_state.json")

    constructor(context: Context) : this(
        rootDir = File(context.applicationContext.filesDir, "web_updates"),
        bundledVersionProvider = { readBundledManifestVersion(context.applicationContext) },
        isNetworkAvailable = { hasActiveInternet(context.applicationContext) },
        fetcher = HttpWebUpdateFetcher,
        pinnedPublicKeyProvider = { WebUpdateConfig.resolvePinnedPublicKey() }
    )

    fun readBundledVersion(): String = bundledVersionProvider()

    fun readState(): ActiveWebBundleState {
        if (!stateFile.exists()) return ActiveWebBundleState()
        return runCatching { WebUpdateValidator.parseState(stateFile.readText(Charsets.UTF_8)) }
            .getOrDefault(ActiveWebBundleState())
    }

    private fun writeStateAtomically(state: ActiveWebBundleState) {
        rootDir.mkdirs()
        val serialized = WebUpdateValidator.serializeState(state)
        val tmp = File(rootDir, "active_state.json.tmp")
        tmp.writeText(serialized, Charsets.UTF_8)
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(serialized, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun releaseDirFor(version: String): File = File(releasesDir, version)

    private fun verifyInstalledRelease(version: String?): ResolvedWebBundle? {
        if (version.isNullOrBlank() || !WebUpdateValidator.isValidVersion(version)) return null
        val dir = releaseDirFor(version)
        val manifestFile = File(dir, WebUpdateConfig.MANIFEST_FILE_NAME)
        if (!dir.isDirectory || !manifestFile.isFile) return null

        val pinnedKey = pinnedPublicKeyProvider()
        if (!WebUpdateConfig.isConfiguredPinnedPublicKey(pinnedKey)) return null

        return runCatching {
            val manifest = WebUpdateValidator.parseManifestJson(manifestFile.readText(Charsets.UTF_8))
            if (manifest.version != version) return null
            if (!WebUpdateValidator.verifyManifestSignature(manifest, pinnedKey)) return null
            val entryFile = File(dir, manifest.entry)
            if (!entryFile.isFile || entryFile.length() <= 0L) return null
            // Ensure all declared files exist on disk with exact expected size and SHA-256
            for (spec in manifest.files) {
                val target = File(dir, spec.path)
                if (!target.isFile || target.length() != spec.size) return null
                if (!WebUpdateValidator.sha256Hex(target).equals(spec.sha256, ignoreCase = true)) return null
            }
            ResolvedWebBundle(
                source = BundleSource.DOWNLOADED,
                version = manifest.version,
                directory = dir,
                entryPath = manifest.entry
            )
        }.getOrNull()
    }

    /**
     * Resolves the best available verified local bundle:
     * 1. Active downloaded release (if intact, signature-valid, and not blocked)
     * 2. Previous known-good downloaded release (if intact, signature-valid, and not blocked)
     * 3. Bundled APK assets/web_bundle/ fallback (always available offline)
     */
    fun resolveActiveBundle(): ResolvedWebBundle {
        val state = readState()
        if (state.activeVersion != null && state.activeVersion !in state.blockedVersions) {
            verifyInstalledRelease(state.activeVersion)?.let { return it }
        }
        if (state.previousGoodVersion != null && state.previousGoodVersion !in state.blockedVersions) {
            verifyInstalledRelease(state.previousGoodVersion)?.let { fallback ->
                writeStateAtomically(
                    state.copy(
                        activeVersion = fallback.version,
                        previousGoodVersion = null
                    )
                )
                return fallback
            }
        }
        return ResolvedWebBundle(
            source = BundleSource.BUNDLED_ASSETS,
            version = readBundledVersion(),
            directory = null,
            entryPath = "index.html"
        )
    }

    /**
     * Called when a downloaded bundle fails to boot or crashes the WebView renderer.
     * Persistently blocks the broken version, deletes its directory on disk, and restores
     * the previous known-good release or bundled APK assets so the broken version never loads again.
     */
    fun rollbackCurrentBundle(failedVersion: String): ResolvedWebBundle {
        val cleanFailed = failedVersion.trim()
        val state = readState()
        val updatedBlocked = if (WebUpdateValidator.isValidVersion(cleanFailed)) {
            state.blockedVersions + cleanFailed
        } else {
            state.blockedVersions
        }
        val nextActive = state.previousGoodVersion
            ?.takeIf { it != cleanFailed && it !in updatedBlocked }
        val newState = ActiveWebBundleState(
            activeVersion = nextActive,
            previousGoodVersion = null,
            blockedVersions = updatedBlocked
        )
        writeStateAtomically(newState)
        if (WebUpdateValidator.isValidVersion(cleanFailed)) {
            runCatching { releaseDirFor(cleanFailed).deleteRecursively() }
        }
        pruneObsoleteReleases(newState)
        return resolveActiveBundle()
    }

    /**
     * Checks the configured HTTPS Cloudflare Pages server for a newer cryptographically signed web UI bundle.
     * Runs strictly in the background; never breaks offline operation or overwrites the active bundle on error.
     */
    suspend fun checkAndDownloadUpdate(
        baseUrl: String = WebUpdateConfig.resolveConfiguredBaseUrl(),
        currentAppVersionCode: Int = BuildConfig.VERSION_CODE,
        currentBridgeVersion: Int = WebUpdateConfig.BRIDGE_VERSION,
        pinnedPublicKey: String = pinnedPublicKeyProvider()
    ): WebUpdateResult = withContext(Dispatchers.IO) {
        updateMutex.withLock {
            if (!WebUpdateConfig.isConfiguredLiveHttpsUrl(baseUrl)) {
                return@withLock WebUpdateResult.Skipped("Remote update URL placeholder not configured yet.")
            }
            if (!WebUpdateConfig.isConfiguredPinnedPublicKey(pinnedPublicKey)) {
                return@withLock WebUpdateResult.Skipped("Pinned OTA manifest signing public key is not configured.")
            }
            if (!isNetworkAvailable()) {
                return@withLock WebUpdateResult.Skipped("Device is offline; using local bundle.")
            }

            val cleanBase = baseUrl.trim().trimEnd('/')
            val currentBundle = resolveActiveBundle()
            val state = readState()

            val manifestBytes = try {
                fetcher.fetchBytes("$cleanBase/${WebUpdateConfig.MANIFEST_FILE_NAME}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withLock WebUpdateResult.Failed("Manifest fetch failed: ${e.message}")
            }

            val manifestRaw = manifestBytes.toString(Charsets.UTF_8)
            val manifest = try {
                WebUpdateValidator.parseManifestJson(manifestRaw)
            } catch (e: Exception) {
                return@withLock WebUpdateResult.Failed("Invalid manifest: ${e.message}")
            }

            // Mandatory pinned public-key digital signature verification BEFORE any file download
            if (!WebUpdateValidator.verifyManifestSignature(manifest, pinnedPublicKey)) {
                return@withLock WebUpdateResult.Failed("Manifest digital signature verification failed.")
            }

            if (manifest.minAppVersionCode > currentAppVersionCode) {
                return@withLock WebUpdateResult.Skipped("Update ${manifest.version} requires newer APK.")
            }
            if (manifest.minBridgeVersion > currentBridgeVersion) {
                return@withLock WebUpdateResult.Skipped("Update ${manifest.version} requires newer native bridge.")
            }
            if (manifest.version in state.blockedVersions) {
                return@withLock WebUpdateResult.Skipped("Update ${manifest.version} previously failed verification.")
            }
            if (!WebUpdateValidator.isNewerVersion(manifest.version, currentBundle.version)) {
                return@withLock WebUpdateResult.UpToDate(currentBundle.version)
            }

            // Stage download cleanly in an isolated temporary directory
            val stagedVersionDir = File(stagingDir, manifest.version)
            try {
                if (stagedVersionDir.exists()) stagedVersionDir.deleteRecursively()
                stagedVersionDir.mkdirs()

                for (spec in manifest.files) {
                    val remoteFileUrl = "$cleanBase/${spec.path}"
                    val bytes = fetcher.fetchBytes(remoteFileUrl)
                    if (bytes.size.toLong() != spec.size) {
                        throw IllegalStateException("Size mismatch for ${spec.path}: expected ${spec.size}, got ${bytes.size}")
                    }
                    val actualHash = WebUpdateValidator.sha256Hex(bytes)
                    if (!actualHash.equals(spec.sha256, ignoreCase = true)) {
                        throw IllegalStateException("SHA-256 mismatch for ${spec.path}")
                    }
                    val destFile = File(stagedVersionDir, spec.path)
                    // Canonical path guard against any sneaky traversal
                    val canonicalRoot = stagedVersionDir.canonicalPath
                    val canonicalDest = destFile.canonicalPath
                    check(canonicalDest.startsWith("$canonicalRoot${File.separator}")) {
                        "Invalid target path: ${spec.path}"
                    }
                    destFile.parentFile?.mkdirs()
                    FileOutputStream(destFile).use { it.write(bytes) }
                }

                // Save verified manifest alongside staged files
                File(stagedVersionDir, WebUpdateConfig.MANIFEST_FILE_NAME).writeText(manifestRaw, Charsets.UTF_8)

                // Verify entry file exists and is non-empty
                val stagedEntry = File(stagedVersionDir, manifest.entry)
                check(stagedEntry.isFile && stagedEntry.length() > 0L) {
                    "Entry file ${manifest.entry} missing after staging."
                }

                // Promote staged bundle into releases/<version>/ atomically
                releasesDir.mkdirs()
                val finalDir = releaseDirFor(manifest.version)
                if (finalDir.exists()) finalDir.deleteRecursively()
                if (!stagedVersionDir.renameTo(finalDir)) {
                    stagedVersionDir.copyRecursively(finalDir, overwrite = true)
                    stagedVersionDir.deleteRecursively()
                }

                val previousGood = if (currentBundle.source == BundleSource.DOWNLOADED) {
                    currentBundle.version
                } else {
                    state.previousGoodVersion
                }
                val newState = ActiveWebBundleState(
                    activeVersion = manifest.version,
                    previousGoodVersion = previousGood?.takeIf { it != manifest.version },
                    blockedVersions = state.blockedVersions
                )
                writeStateAtomically(newState)
                pruneObsoleteReleases(newState)

                WebUpdateResult.Updated(manifest.version)
            } catch (e: CancellationException) {
                stagedVersionDir.deleteRecursively()
                throw e
            } catch (e: Exception) {
                stagedVersionDir.deleteRecursively()
                WebUpdateResult.Failed(e.message ?: "Update verification failed.")
            }
        }
    }

    private fun pruneObsoleteReleases(state: ActiveWebBundleState) {
        val keep = setOfNotNull(state.activeVersion, state.previousGoodVersion)
        releasesDir.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name !in keep) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    companion object {
        private fun readBundledManifestVersion(context: Context): String {
            return runCatching {
                val raw = context.assets
                    .open("${WebUpdateConfig.BUNDLED_ASSET_DIR}/${WebUpdateConfig.MANIFEST_FILE_NAME}")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                WebUpdateValidator.parseManifestJson(raw).version
            }.getOrDefault("1.0.0")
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
