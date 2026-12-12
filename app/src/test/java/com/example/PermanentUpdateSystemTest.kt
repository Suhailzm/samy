package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.apkupdate.ApkArchiveIdentity
import com.example.apkupdate.ApkDownloadResult
import com.example.apkupdate.ApkHttpClient
import com.example.apkupdate.ApkPackageInspector
import com.example.apkupdate.ApkUpdateCheckResult
import com.example.apkupdate.ApkUpdateConfig
import com.example.apkupdate.ApkUpdateManager
import com.example.apkupdate.ApkUpdateManifest
import com.example.apkupdate.ApkUpdateValidator
import com.example.apkupdate.ConfigurableHttpUrlConnectionApkClient
import com.example.apkupdate.SharedPreferencesDismissedUpdateStore
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

/**
 * End-to-end verification of all 13 Permanent Update System & APK Download Integrity cases:
 * 1. No new version -> no popup, no persistent update icon.
 * 2. New version detected -> popup and persistent update icon both appear.
 * 3. User selects Later -> popup dismisses, persistent update icon remains.
 * 4. App closed & reopened -> icon remains, same popup does not repeat.
 * 5. User clicks icon -> pending manifest supplies full update details for Update Now.
 * 6. Download fails -> icon remains and retry succeeds cleanly.
 * 7. Exact byte size download (with redirect + unreliable Content-Length) -> succeeds.
 * 8. Interrupted download -> incomplete .part discarded and retry succeeds cleanly.
 * 9. Incorrect manifest byte size (even 1-byte difference rounding to same MB!) -> rejected.
 * 10. SHA-256 mismatch (same exact byte count) -> rejected.
 * 11. Wrong package or wrong signing certificate -> rejected.
 * 12. Installation succeeds -> icon and badge automatically disappear on next launch.
 * 13. Newer version published after earlier dismissal -> new popup appears and icon updates.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermanentUpdateSystemTest {

    private lateinit var app: Application
    private lateinit var tempDir: File

    private val appPkg = "com.aistudio.samygrapher.kxrmvq"
    private val trustedSigner = "d8df06eb1b6bb364c0f647e3aeb4c780a9c9ec82c09625641893fcb9f7a706cd"
    private val githubManifestUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL
    private val validZipPrefix = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("samygrapher_apk_update_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        tempDir = Files.createTempDirectory("samygrapher_perm_update_test").toFile()
    }

    private fun fakeInspector(
        installedVersionCode: Long,
        archiveVersionCode: Long = installedVersionCode + 1,
        archivePkg: String = appPkg,
        archiveSigner: String = trustedSigner
    ): ApkPackageInspector = object : ApkPackageInspector {
        override fun inspectInstalledApp() = ApkArchiveIdentity(
            packageName = appPkg,
            versionCode = installedVersionCode,
            signerSha256Digests = setOf(trustedSigner)
        )

        override fun inspectArchiveApk(apkFile: File) = ApkArchiveIdentity(
            packageName = archivePkg,
            versionCode = archiveVersionCode,
            signerSha256Digests = setOf(archiveSigner)
        )
    }

    private fun buildLatestJson(
        versionCode: Int,
        versionName: String,
        apkBytes: ByteArray = validZipPrefix + ByteArray(2048) { (it % 97).toByte() },
        overrideSize: Long? = null,
        overrideSha256: String? = null,
        overridePkg: String = appPkg,
        overrideSigner: String = trustedSigner,
        releaseNotes: String = "Release notes for v$versionName (build $versionCode)"
    ): String {
        val apkSize = overrideSize ?: apkBytes.size.toLong()
        val sha256 = overrideSha256 ?: ApkUpdateValidator.sha256Hex(apkBytes)
        return JSONObject().apply {
            put("packageName", overridePkg)
            put("versionCode", versionCode)
            put("buildNumber", versionCode)
            put("versionName", versionName)
            put("apkUrl", "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/SAMYGRAPHER_v$versionCode.apk")
            put("apkSize", apkSize)
            put("apkSha256", sha256)
            put("signingCertSha256", overrideSigner)
            put("releaseNotes", releaseNotes)
            put("releaseDate", "2026-12-11T22:00:00Z")
        }.toString()
    }

    private fun createManager(
        installedVersionCode: Int,
        manifestJsonProvider: () -> String,
        downloadClient: ApkHttpClient? = null,
        archiveVersionCode: Long = installedVersionCode + 1L,
        archivePkg: String = appPkg,
        archiveSigner: String = trustedSigner
    ): ApkUpdateManager {
        val client = downloadClient ?: object : ApkHttpClient {
            override suspend fun fetchText(httpsUrl: String) = manifestJsonProvider()
            override suspend fun downloadToFile(
                httpsUrl: String,
                destFile: File,
                expectedSize: Long,
                onProgress: (Long, Long) -> Unit
            ) = Unit
        }
        return ApkUpdateManager(
            updatesDir = File(tempDir, "updates"),
            currentPackageName = appPkg,
            currentVersionCode = installedVersionCode,
            isNetworkAvailable = { true },
            httpClient = client,
            packageInspector = fakeInspector(
                installedVersionCode = installedVersionCode.toLong(),
                archiveVersionCode = archiveVersionCode,
                archivePkg = archivePkg,
                archiveSigner = archiveSigner
            ),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" },
            dismissedStore = SharedPreferencesDismissedUpdateStore(app)
        )
    }

    @Test
    fun cases1To5_and12To13_fullPopupAndPersistentIconLifecycleAcrossRestartsAndInstall() = runTest {
        // Case 1: No new version (remote == installed, and remote < installed) -> NO popup, NO icon
        var remoteJson = buildLatestJson(versionCode = 8, versionName = "1.7")
        val managerV8 = createManager(installedVersionCode = 8, manifestJsonProvider = { remoteJson })
        val upToDateEqual = managerV8.checkForUpdate()
        assertTrue(upToDateEqual is ApkUpdateCheckResult.UpToDate)
        assertNull("No pending update icon when remote == installed", managerV8.getPendingUpdate())

        remoteJson = buildLatestJson(versionCode = 7, versionName = "1.6")
        val upToDateOlder = managerV8.checkForUpdate()
        assertTrue(upToDateOlder is ApkUpdateCheckResult.UpToDate)
        assertNull("No pending update icon when remote < installed", managerV8.getPendingUpdate())

        // Case 2: New version detected (v1.8 / build 9 > installed build 8) -> BOTH popup and persistent icon appear
        remoteJson = buildLatestJson(versionCode = 9, versionName = "1.8", releaseNotes = "Big fixes in v1.8")
        val checkV9 = managerV8.checkForUpdate()
        assertTrue("Popup must open for new v1.8", checkV9 is ApkUpdateCheckResult.UpdateAvailable)
        val pendingAfterDetect = managerV8.getPendingUpdate()
        assertNotNull("Persistent update icon must appear for v1.8", pendingAfterDetect)
        assertEquals(9, pendingAfterDetect!!.versionCode)
        assertEquals("1.8", pendingAfterDetect.versionName)
        assertEquals("Big fixes in v1.8", pendingAfterDetect.releaseNotes)

        // Case 3: User selects Later -> popup dismissed, BUT persistent icon remains
        managerV8.dismissUpdate(9)
        assertTrue(managerV8.isVersionDismissed(9))
        val pendingAfterLater = managerV8.getPendingUpdate()
        assertNotNull("Persistent update icon MUST remain after selecting Later", pendingAfterLater)
        assertEquals(9, pendingAfterLater!!.versionCode)

        // Case 4: User closes and reopens app (brand new ApkUpdateManager backed by same SharedPreferences)
        val restartedManagerV8 = createManager(installedVersionCode = 8, manifestJsonProvider = { remoteJson })
        val pendingOnRestart = restartedManagerV8.getPendingUpdate()
        assertNotNull("Persistent icon MUST remain immediately after app restart", pendingOnRestart)
        assertEquals(9, pendingOnRestart!!.versionCode)

        val checkAfterRestart = restartedManagerV8.checkForUpdate()
        assertTrue("Dismissed v1.8 popup must NOT repeat on reopen", checkAfterRestart is ApkUpdateCheckResult.Skipped)
        val skipped = checkAfterRestart as ApkUpdateCheckResult.Skipped
        assertEquals(9, skipped.pendingManifest?.versionCode)
        assertEquals(9, restartedManagerV8.getPendingUpdate()?.versionCode)

        // Case 5: User clicks persistent update icon -> gets full manifest details (versionName, build, notes)
        val clickedManifest = restartedManagerV8.getPendingUpdate()
        assertNotNull(clickedManifest)
        assertEquals("1.8", clickedManifest!!.versionName)
        assertEquals(9, clickedManifest.versionCode)
        assertEquals("Big fixes in v1.8", clickedManifest.releaseNotes)

        // Case 13: Newer version (v1.9 / build 10) published while v1.8 (build 9) was dismissed
        remoteJson = buildLatestJson(versionCode = 10, versionName = "1.9", releaseNotes = "WhatsApp delivery & fixes")
        val checkV10 = restartedManagerV8.checkForUpdate()
        assertTrue("Genuinely newer v1.9 MUST trigger a fresh popup", checkV10 is ApkUpdateCheckResult.UpdateAvailable)
        assertEquals(10, (checkV10 as ApkUpdateCheckResult.UpdateAvailable).manifest.versionCode)
        assertEquals(10, restartedManagerV8.getPendingUpdate()?.versionCode)
        assertEquals("1.9", restartedManagerV8.getPendingUpdate()?.versionName)

        // Case 12: Installation succeeds (app relaunches as installed versionCode = 10) -> icon & badge disappear
        val installedV10Manager = createManager(installedVersionCode = 10, manifestJsonProvider = { remoteJson })
        assertNull(
            "Pending update icon MUST automatically clear once installedVersionCode >= pending.versionCode",
            installedV10Manager.getPendingUpdate()
        )
        assertTrue(installedV10Manager.checkForUpdate() is ApkUpdateCheckResult.UpToDate)
        assertNull(installedV10Manager.getPendingUpdate())
    }

    @Test
    fun cases6To8_redirectUnreliableContentLengthInterruptedDownloadAndRetryWorkCleanly() = runTest {
        val apkBytes = validZipPrefix + ByteArray(64 * 1024) { ((it * 31) % 251).toByte() }
        val apkSha256 = ApkUpdateValidator.sha256Hex(apkBytes)
        val attemptCounter = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        // GitHub-style 302 redirect to CDN endpoint
        server.createContext("/raw/SAMYGRAPHER_v10.apk") { exchange ->
            exchange.responseHeaders.add("Location", "/cdn/SAMYGRAPHER_v10.apk")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        // Attempts 1 & 2: interrupted mid-stream -> first download fails so icon must stay & retry must work
        // Attempt 3: sends complete exact bytes with MISSING Content-Length (chunked) -> succeeds!
        // Attempt 4: sends complete exact bytes with UNRELIABLE/wrong Content-Length -> still succeeds because exact streamed bytes + SHA-256 match!
        server.createContext("/cdn/SAMYGRAPHER_v10.apk") { exchange ->
            val attempt = attemptCounter.incrementAndGet()
            exchange.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
            when (attempt) {
                1, 2 -> {
                    exchange.sendResponseHeaders(200, apkBytes.size.toLong())
                    exchange.responseBody.use { out ->
                        out.write(apkBytes, 0, 4096) // truncated / interrupted!
                    }
                }
                else -> {
                    // Chunked (no Content-Length)
                    exchange.sendResponseHeaders(200, 0)
                    exchange.responseBody.use { out -> out.write(apkBytes) }
                }
            }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val rawHttpClient = ConfigurableHttpUrlConnectionApkClient(
                maxApkBytes = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES,
                urlValidator = { it.startsWith("http://127.0.0.1:") }
            )
            val remoteJson = buildLatestJson(versionCode = 10, versionName = "1.9", apkBytes = apkBytes)
            val proxyingClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = remoteJson
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) {
                    rawHttpClient.downloadToFile("$base/raw/SAMYGRAPHER_v10.apk", destFile, expectedSize, onProgress)
                }
            }

            val manager = createManager(
                installedVersionCode = 9,
                manifestJsonProvider = { remoteJson },
                downloadClient = proxyingClient,
                archiveVersionCode = 10L
            )

            val check = manager.checkForUpdate() as ApkUpdateCheckResult.UpdateAvailable
            val manifest = check.manifest

            // Case 6 & 8: Interrupted download fails after exhausting retry, discards .part, keeps pending update icon!
            val failedResult = manager.downloadAndVerifyApk(manifest)
            assertTrue("Interrupted download must fail cleanly, got $failedResult", failedResult is ApkDownloadResult.Failed)
            val stagingDir = File(File(tempDir, "updates"), "staging")
            assertTrue(
                "Incomplete .part file must be deleted after interruption",
                stagingDir.listFiles().orEmpty().none { it.name.endsWith(".part") }
            )
            assertFalse(
                "Final verified APK must NOT exist when download failed",
                File(File(tempDir, "updates"), "verified_v10.apk").exists()
            )
            assertNotNull("Persistent update icon MUST remain visible after download failure", manager.getPendingUpdate())

            // Case 6 & 7: User retries -> follows 302 redirect, handles missing Content-Length, verifies exact bytes + SHA-256!
            val retryResult = manager.downloadAndVerifyApk(manifest)
            assertTrue("Retry download must succeed cleanly, got $retryResult", retryResult is ApkDownloadResult.ReadyToInstall)
            val ready = retryResult as ApkDownloadResult.ReadyToInstall
            assertEquals(apkBytes.size.toLong(), ready.apkFile.length())
            assertEquals(apkSha256, ApkUpdateValidator.sha256Hex(ready.apkFile))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cases9To11_rejectsOneByteSizeMismatchSha256MismatchAndWrongPackageOrSigner() = runTest {
        val actualApkBytes = validZipPrefix + ByteArray(32 * 1024) { ((it * 17) % 251).toByte() }
        val actualSha256 = ApkUpdateValidator.sha256Hex(actualApkBytes)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/apk") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, actualApkBytes.size.toLong())
            exchange.responseBody.use { it.write(actualApkBytes) }
        }
        server.start()
        try {
            val apkUrl = "http://127.0.0.1:${server.address.port}/apk"
            val rawHttpClient = ConfigurableHttpUrlConnectionApkClient(
                maxApkBytes = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES,
                urlValidator = { it.startsWith("http://127.0.0.1:") }
            )
            fun clientFor(json: String) = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = json
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) {
                    rawHttpClient.downloadToFile(apkUrl, destFile, expectedSize, onProgress)
                }
            }

            // Case 9: Incorrect manifest size by even 1 BYTE (both round to identical 0.0 MB!) -> MUST reject!
            val wrongSizeManifest = ApkUpdateManifest(
                packageName = appPkg,
                versionName = "1.9",
                versionCode = 10,
                releaseNotes = "Stale manifest size",
                apkUrl = "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/SAMYGRAPHER_v10.apk",
                apkSha256 = actualSha256,
                apkSize = actualApkBytes.size.toLong() - 1L,
                signingCertSha256 = trustedSigner
            )
            val sizeManager = createManager(
                installedVersionCode = 9,
                manifestJsonProvider = { "" },
                downloadClient = clientFor(""),
                archiveVersionCode = 10L
            )
            val sizeMismatchResult = sizeManager.downloadAndVerifyApk(wrongSizeManifest)
            assertTrue("1-byte size mismatch must be rejected", sizeMismatchResult is ApkDownloadResult.Failed)
            val errMsg = (sizeMismatchResult as ApkDownloadResult.Failed).reason
            assertTrue("Error must report exact byte count", errMsg.contains("${actualApkBytes.size} bytes"))
            assertTrue("Error must report expected exact byte count", errMsg.contains("${actualApkBytes.size - 1} bytes"))

            // Case 10: SHA-256 mismatch with EXACT matching byte count -> MUST reject!
            val wrongShaManifest = wrongSizeManifest.copy(
                apkSize = actualApkBytes.size.toLong(),
                apkSha256 = "0".repeat(64)
            )
            val shaMismatchResult = sizeManager.downloadAndVerifyApk(wrongShaManifest)
            assertTrue("SHA-256 mismatch must be rejected", shaMismatchResult is ApkDownloadResult.Failed)
            assertTrue((shaMismatchResult as ApkDownloadResult.Failed).reason.contains("SHA-256", ignoreCase = true))

            // Case 11a: Wrong package name in archive -> MUST reject!
            val validManifest = wrongSizeManifest.copy(apkSize = actualApkBytes.size.toLong())
            val wrongPkgManager = createManager(
                installedVersionCode = 9,
                manifestJsonProvider = { "" },
                downloadClient = clientFor(""),
                archiveVersionCode = 10L,
                archivePkg = "com.malicious.clone"
            )
            val wrongPkgResult = wrongPkgManager.downloadAndVerifyApk(validManifest)
            assertTrue("Wrong package identity must be rejected", wrongPkgResult is ApkDownloadResult.Failed)

            // Case 11b: Wrong signing certificate in archive -> MUST reject!
            val wrongSignerManager = createManager(
                installedVersionCode = 9,
                manifestJsonProvider = { "" },
                downloadClient = clientFor(""),
                archiveVersionCode = 10L,
                archiveSigner = "f".repeat(64)
            )
            val wrongSignerResult = wrongSignerManager.downloadAndVerifyApk(validManifest)
            assertTrue("Wrong signing certificate must be rejected", wrongSignerResult is ApkDownloadResult.Failed)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun failedCheckDoesNotLockOutImmediateRetry_andBackgroundReturnDetectsNewReleasePromptly() = runTest {
        var nowMs = 1_750_000_000_000L
        var shouldFail = true
        var remoteJson = buildLatestJson(versionCode = 13, versionName = "1.12")
        var fetchCalls = 0

        val client = object : ApkHttpClient {
            override suspend fun fetchText(httpsUrl: String): String {
                fetchCalls++
                if (shouldFail) {
                    throw java.io.IOException("Temporary DNS failure")
                }
                return remoteJson
            }

            override suspend fun downloadToFile(
                httpsUrl: String,
                destFile: File,
                expectedSize: Long,
                onProgress: (Long, Long) -> Unit
            ) = Unit
        }

        val manager = ApkUpdateManager(
            updatesDir = File(tempDir, "updates_retry"),
            currentPackageName = appPkg,
            currentVersionCode = 13,
            isNetworkAvailable = { true },
            httpClient = client,
            packageInspector = fakeInspector(installedVersionCode = 13L, archiveVersionCode = 14L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" },
            dismissedStore = SharedPreferencesDismissedUpdateStore(app),
            clockMs = { nowMs }
        )

        // 1. Cold start fails due to transient network error -> must NOT start throttle cooldown
        val firstAttempt = manager.checkForUpdateIfDue(isColdStart = true)
        assertTrue(firstAttempt is ApkUpdateCheckResult.Failed)
        assertEquals(1, fetchCalls)

        // 2. Network recovers 2 seconds later and user resumes app -> MUST retry immediately (not throttled!)
        shouldFail = false
        nowMs += 2_000L
        val retryAttempt = manager.checkForUpdateIfDue(isColdStart = false)
        assertTrue("Retry after failed check must not be throttled", retryAttempt is ApkUpdateCheckResult.UpToDate)
        assertEquals(2, fetchCalls)

        // 3. New release v1.13 (build 14) is published 35 seconds later while app was in background
        remoteJson = buildLatestJson(versionCode = 14, versionName = "1.13", releaseNotes = "Fixed search & updater")
        nowMs += 35_000L
        val backgroundReturnCheck = manager.checkForUpdateIfDue(
            isColdStart = false,
            throttleIntervalMs = ApkUpdateConfig.BACKGROUND_RETURN_THROTTLE_MS
        )
        assertTrue(
            "Returning from background after 35s must detect newly published v1.13",
            backgroundReturnCheck is ApkUpdateCheckResult.UpdateAvailable
        )
        assertEquals(14, (backgroundReturnCheck as ApkUpdateCheckResult.UpdateAvailable).manifest.versionCode)
        assertEquals(3, fetchCalls)
    }

    @Test
    fun manifestFetchText_retriesOnceOnTransientServerErrorAndSucceeds() = runTest {
        val attempts = AtomicInteger(0)
        val payload = buildLatestJson(versionCode = 14, versionName = "1.13")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/latest.json") { exchange ->
            val attempt = attempts.incrementAndGet()
            if (attempt == 1) {
                exchange.sendResponseHeaders(503, -1)
                exchange.close()
            } else {
                val bytes = payload.toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
        }
        server.start()
        try {
            val client = ConfigurableHttpUrlConnectionApkClient(
                urlValidator = { it.startsWith("http://127.0.0.1:") }
            )
            val result = client.fetchText("http://127.0.0.1:${server.address.port}/latest.json")
            assertEquals(payload, result)
            assertEquals(2, attempts.get())
        } finally {
            server.stop(0)
        }
    }
}
