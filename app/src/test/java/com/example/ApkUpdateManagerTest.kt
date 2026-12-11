package com.example

import android.content.Intent
import android.provider.Settings
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.apkupdate.ApkArchiveIdentity
import com.example.apkupdate.ApkCompatibilityResult
import com.example.apkupdate.ApkDownloadResult
import com.example.apkupdate.ApkHttpClient
import com.example.apkupdate.ApkPackageCompatibilityChecker
import com.example.apkupdate.ApkPackageInspector
import com.example.apkupdate.ApkUpdateCheckResult
import com.example.apkupdate.ApkUpdateConfig
import com.example.apkupdate.ApkUpdateManager
import com.example.apkupdate.ApkUpdateManifest
import com.example.apkupdate.ApkUpdateValidator
import com.example.apkupdate.ConfigurableHttpUrlConnectionApkClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApkUpdateManagerTest {

    private lateinit var tempDir: File
    private lateinit var authorizedKeyPair: KeyPair
    private lateinit var authorizedPublicKeyB64: String
    private lateinit var attackerKeyPair: KeyPair

    private val appPkg = "com.aistudio.samygrapher.kxrmvq"
    private val manifestUrl = "https://updates.samygrapher.app/apk-manifest.json"
    private val apkUrl = "https://updates.samygrapher.app/releases/samygrapher-v1.1.0.apk"
    private val installedSignerDigest = "a".repeat(64)

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("samygrapher_apk_ota_test").toFile()
        authorizedKeyPair = generateEcP256KeyPair()
        authorizedPublicKeyB64 = Base64.encodeToString(authorizedKeyPair.public.encoded, Base64.NO_WRAP)
        attackerKeyPair = generateEcP256KeyPair()
    }

    private fun generateEcP256KeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"))
        return gen.generateKeyPair()
    }

    private fun signText(payload: String, keyPair: KeyPair): String {
        val signer = Signature.getInstance(ApkUpdateConfig.SIGNATURE_ALGORITHM)
        signer.initSign(keyPair.private)
        signer.update(payload.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(signer.sign(), Base64.NO_WRAP)
    }

    private fun buildSignedManifestJson(
        apkBytes: ByteArray,
        versionName: String = "1.1.0",
        versionCode: Int = 2,
        packageName: String = appPkg,
        downloadUrl: String = apkUrl,
        releaseNotes: String = "Performance and OTA security improvements.",
        signingKeyPair: KeyPair? = authorizedKeyPair,
        tamperUrlAfterSigning: String? = null
    ): String {
        val sha256 = ApkUpdateValidator.sha256Hex(apkBytes)
        val size = apkBytes.size.toLong()
        val notesHash = ApkUpdateValidator.sha256Hex(releaseNotes.toByteArray(Charsets.UTF_8))
        val canonical = buildString {
            append(ApkUpdateConfig.MANIFEST_SIGNATURE_HEADER).append('\n')
            append("packageName=").append(packageName).append('\n')
            append("versionCode=").append(versionCode).append('\n')
            append("versionName=").append(versionName).append('\n')
            append("apkUrl=").append(downloadUrl).append('\n')
            append("apkSize=").append(size).append('\n')
            append("apkSha256=").append(sha256).append('\n')
            append("releaseNotesSha256=").append(notesHash)
        }
        return JSONObject().apply {
            put("packageName", packageName)
            put("versionName", versionName)
            put("versionCode", versionCode)
            put("releaseNotes", releaseNotes)
            put("apkUrl", tamperUrlAfterSigning ?: downloadUrl)
            put("apkSha256", sha256)
            put("apkSize", size)
            if (signingKeyPair != null) {
                put("signatureAlgorithm", ApkUpdateConfig.SIGNATURE_ALGORITHM)
                put("signature", signText(canonical, signingKeyPair))
            }
        }.toString()
    }

    private fun fakeInspector(
        installedVersionCode: Long = 1L,
        archivePackageName: String = appPkg,
        archiveVersionCode: Long = 2L,
        archiveSignerDigest: String = installedSignerDigest
    ): ApkPackageInspector = object : ApkPackageInspector {
        override fun inspectInstalledApp() = ApkArchiveIdentity(
            packageName = appPkg,
            versionCode = installedVersionCode,
            signerSha256Digests = setOf(installedSignerDigest)
        )

        override fun inspectArchiveApk(apkFile: File) = ApkArchiveIdentity(
            packageName = archivePackageName,
            versionCode = archiveVersionCode,
            signerSha256Digests = setOf(archiveSignerDigest)
        )
    }

    @Test
    fun urlAndKeyValidation_blocksHttpPrivateHostsAndPlaceholders() {
        assertTrue(ApkUpdateConfig.isConfiguredManifestUrl(manifestUrl))
        assertFalse(ApkUpdateConfig.isConfiguredManifestUrl(ApkUpdateConfig.PLACEHOLDER_MANIFEST_URL))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("http://updates.samygrapher.app/manifest.json"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://127.0.0.1/manifest.json"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://localhost/manifest.json"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://192.168.1.5/manifest.json"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://10.0.0.2/manifest.json"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://169.254.169.254/latest/meta-data"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://user:pass@updates.samygrapher.app/manifest.json"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://[::1]/manifest.json"))
        assertFalse(ApkUpdateValidator.isTrustedHttpsUrl("https://[::ffff:127.0.0.1]/manifest.json"))

        assertTrue(ApkUpdateConfig.isConfiguredPinnedPublicKey(authorizedPublicKeyB64))
        assertFalse(ApkUpdateConfig.isConfiguredPinnedPublicKey(ApkUpdateConfig.PLACEHOLDER_PUBLIC_KEY))
        assertFalse(ApkUpdateConfig.isConfiguredPinnedPublicKey(""))
    }

    @Test
    fun checkForUpdate_rejectsUnsignedWrongKeyAndTamperedDownloadUrl() = runTest {
        val apkBytes = "FAKE_SIGNED_APK_PAYLOAD_V2".toByteArray()
        var currentManifestJson = ""

        val http = object : ApkHttpClient {
            override suspend fun fetchText(httpsUrl: String) = currentManifestJson
            override suspend fun downloadToFile(
                httpsUrl: String,
                destFile: File,
                expectedSize: Long,
                onProgress: (Long, Long) -> Unit
            ) = Unit
        }

        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = http,
            packageInspector = fakeInspector(),
            manifestUrlProvider = { manifestUrl },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        // 1. Unsigned manifest -> rejected
        currentManifestJson = buildSignedManifestJson(apkBytes, signingKeyPair = null)
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // 2. Signed by unauthorized attacker key -> rejected
        currentManifestJson = buildSignedManifestJson(apkBytes, signingKeyPair = attackerKeyPair)
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // 3. Valid signature, but download URL tampered afterward -> rejected
        currentManifestJson = buildSignedManifestJson(
            apkBytes,
            signingKeyPair = authorizedKeyPair,
            tamperUrlAfterSigning = "https://evil.attacker.org/malware.apk"
        )
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // 4. Signed for a different packageName -> rejected
        currentManifestJson = buildSignedManifestJson(apkBytes, packageName = "com.other.app")
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // 5. Valid signed manifest with same or older versionCode -> UpToDate
        currentManifestJson = buildSignedManifestJson(apkBytes, versionCode = 1)
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.UpToDate)
    }

    @Test
    fun endToEndSignedUpdate_downloadsVerifiesChecksumPackageAndCertificate() = runTest {
        val apkBytes = ByteArray(128 * 1024) { (it % 251).toByte() }
        val signedManifestJson = buildSignedManifestJson(apkBytes, versionName = "1.1.0", versionCode = 2)
        val progressEvents = mutableListOf<Pair<Long, Long>>()

        val http = object : ApkHttpClient {
            override suspend fun fetchText(httpsUrl: String) = signedManifestJson
            override suspend fun downloadToFile(
                httpsUrl: String,
                destFile: File,
                expectedSize: Long,
                onProgress: (Long, Long) -> Unit
            ) {
                destFile.parentFile?.mkdirs()
                destFile.writeBytes(apkBytes)
                onProgress(expectedSize / 2, expectedSize)
                onProgress(expectedSize, expectedSize)
            }
        }

        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = http,
            packageInspector = fakeInspector(archiveVersionCode = 2L, archiveSignerDigest = installedSignerDigest),
            manifestUrlProvider = { manifestUrl },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        val check = manager.checkForUpdate()
        assertTrue(check is ApkUpdateCheckResult.UpdateAvailable)
        val manifest = (check as ApkUpdateCheckResult.UpdateAvailable).manifest
        assertEquals("1.1.0", manifest.versionName)
        assertEquals(2, manifest.versionCode)

        val download = manager.downloadAndVerifyApk(manifest) { d, t -> progressEvents.add(d to t) }
        assertTrue("Verified APK must be ready to install", download is ApkDownloadResult.ReadyToInstall)
        val ready = download as ApkDownloadResult.ReadyToInstall
        assertTrue(ready.apkFile.isFile)
        assertEquals(apkBytes.size.toLong(), ready.apkFile.length())
        assertTrue(progressEvents.isNotEmpty())
    }

    @Test
    fun downloadAndVerifyApk_rejectsCorruptedBytesAndMismatchedSigningCertificate() = runTest {
        val goodApkBytes = "ORIGINAL_GOOD_APK_BYTES".toByteArray()
        val corruptedApkBytes = "TAMPERED_CORRUPTED_BYTE".toByteArray()
        val signedManifestJson = buildSignedManifestJson(goodApkBytes, versionCode = 2)
        val manifest = ApkUpdateValidator.parseAndVerifyManifest(signedManifestJson, appPkg, authorizedPublicKeyB64)

        // Case 1: Corrupted bytes during download -> discarded & failed
        val corruptManager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = signedManifestJson
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) {
                    destFile.parentFile?.mkdirs()
                    destFile.writeBytes(corruptedApkBytes)
                }
            },
            packageInspector = fakeInspector(),
            manifestUrlProvider = { manifestUrl },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )
        val corruptRes = corruptManager.downloadAndVerifyApk(manifest)
        assertTrue(corruptRes is ApkDownloadResult.Failed)
        assertFalse(File(tempDir, "verified_v2.apk").exists())

        // Case 2: Valid checksum, but APK signed with incompatible Android keystore certificate -> blocked!
        val wrongCertManager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = signedManifestJson
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) {
                    destFile.parentFile?.mkdirs()
                    destFile.writeBytes(goodApkBytes)
                }
            },
            packageInspector = fakeInspector(archiveSignerDigest = "f".repeat(64)),
            manifestUrlProvider = { manifestUrl },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )
        val wrongCertRes = wrongCertManager.downloadAndVerifyApk(manifest)
        assertTrue("Incompatible signing certificate must be rejected", wrongCertRes is ApkDownloadResult.Failed)
        assertTrue((wrongCertRes as ApkDownloadResult.Failed).reason.contains("signing certificate", ignoreCase = true))
        assertFalse(File(tempDir, "verified_v2.apk").exists())
    }

    @Test
    fun verifyReadyForInstall_blocksPostDownloadTamperingAndPathEscape() = runTest {
        val goodApkBytes = "VERIFIED_APK_BINARY_CONTENT".toByteArray()
        val signedManifestJson = buildSignedManifestJson(goodApkBytes, versionCode = 2)
        val manifest = ApkUpdateValidator.parseAndVerifyManifest(signedManifestJson, appPkg, authorizedPublicKeyB64)

        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = signedManifestJson
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) {
                    destFile.parentFile?.mkdirs()
                    destFile.writeBytes(goodApkBytes)
                }
            },
            packageInspector = fakeInspector(),
            manifestUrlProvider = { manifestUrl },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        val ready = manager.downloadAndVerifyApk(manifest) as ApkDownloadResult.ReadyToInstall
        assertTrue(manager.verifyReadyForInstall(ready.apkFile, manifest).isSuccess)

        // Path confinement check: file outside updatesDir must be rejected
        val outsideFile = Files.createTempFile("outside_apk", ".apk").toFile().apply {
            writeBytes(goodApkBytes)
            deleteOnExit()
        }
        assertTrue(manager.verifyReadyForInstall(outsideFile, manifest).isFailure)

        // Post-download TOCTOU tampering check: modified bytes must fail & delete file
        ready.apkFile.writeBytes("TAMPERED_APK_BINARY_CONTENT".toByteArray())
        assertTrue(manager.verifyReadyForInstall(ready.apkFile, manifest).isFailure)
        assertFalse("Tampered APK file must be deleted", ready.apkFile.exists())
    }

    @Test
    fun multiSignerCompatibility_requiresExactSignerSetMatch() {
        val certA = "1".repeat(64)
        val certB = "2".repeat(64)
        val installedMulti = ApkArchiveIdentity(
            packageName = appPkg,
            versionCode = 1L,
            signerSha256Digests = setOf(certA, certB),
            hasMultipleSigners = true
        )
        val partialArchive = ApkArchiveIdentity(
            packageName = appPkg,
            versionCode = 2L,
            signerSha256Digests = setOf(certA),
            hasMultipleSigners = false
        )
        val exactArchive = ApkArchiveIdentity(
            packageName = appPkg,
            versionCode = 2L,
            signerSha256Digests = setOf(certA, certB),
            hasMultipleSigners = true
        )

        assertTrue(
            ApkPackageCompatibilityChecker.verifyCompatibility(installedMulti, partialArchive, 2)
                is ApkCompatibilityResult.Incompatible
        )
        assertTrue(
            ApkPackageCompatibilityChecker.verifyCompatibility(installedMulti, exactArchive, 2)
                is ApkCompatibilityResult.Compatible
        )
    }

    @Test
    fun openSslPythonPublisherManifest_verifiesCleanlyInAndroidValidator() {
        // Ephemeral test-only public key & signed manifest generated by scripts/publish_apk_release.py (OpenSSL ECDSA P-256)
        val openSslPublicKeyB64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEZdzK87w5nRmoLby+2iMmSRWxrFDBjS5aHWKNAos7VTCywWDKO7eB0u9bNy3b7ufXkq0j72fFYu2R8Qc9eJS4NA=="
        val signedJson = """
            {
              "packageName": "com.aistudio.samygrapher.kxrmvq",
              "versionName": "1.1.0",
              "versionCode": 2,
              "releaseNotes": "Security & stability update",
              "apkUrl": "https://updates.samygrapher.app/releases/samygrapher-v1.1.0.apk",
              "apkSha256": "50d39802fa6af3f93d00d6cc4c7bb68e148e06199c69d66aebe0cc21e96ee682",
              "apkSize": 31,
              "signatureAlgorithm": "SHA256withECDSA",
              "signature": "MEUCIBgFom94uoonx4oYJfG4ohkexZgHMg/Yp/5D8cMIeYKnAiEA+qHvgZeUNM75xawrkRm/h063h2aYDxejRHQq+7B/uHw="
            }
        """.trimIndent()

        val manifest = ApkUpdateValidator.parseAndVerifyManifest(
            rawJson = signedJson,
            expectedPackageName = appPkg,
            pinnedPublicKeyRaw = openSslPublicKeyB64
        )
        assertEquals("1.1.0", manifest.versionName)
        assertEquals(2, manifest.versionCode)
        assertEquals(31L, manifest.apkSize)
        assertEquals("Security & stability update", manifest.releaseNotes)
    }

    private fun buildGitHubLatestJson(
        versionCode: Int,
        versionName: String = "1.$versionCode",
        packageName: String = appPkg,
        apkUrl: String = "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/SAMYGRAPHER_v$versionCode.apk",
        signingCertSha256: String = installedSignerDigest,
        apkBytes: ByteArray? = null,
        apkSha256Override: String? = null,
        omitApkSha256: Boolean = false,
        releaseDate: String = "2026-12-11T20:00:00Z",
        releaseNotes: String = "Update v$versionName"
    ): String {
        return JSONObject().apply {
            put("packageName", packageName)
            put("versionCode", versionCode)
            put("versionName", versionName)
            put("apkUrl", apkUrl)
            put("signingCertSha256", signingCertSha256)
            put("releaseNotes", releaseNotes)
            if (releaseDate.isNotEmpty()) {
                put("releaseDate", releaseDate)
            }
            if (apkBytes != null) {
                put("apkSize", apkBytes.size.toLong())
            }
            if (!omitApkSha256) {
                val resolvedSha = apkSha256Override
                    ?: apkBytes?.let { ApkUpdateValidator.sha256Hex(it) }
                    ?: "c".repeat(64)
                put("apkSha256", resolvedSha)
            }
        }.toString()
    }

    @Test
    fun githubLatestJson_equalAndOlderVersionsNeverOfferUpdate_onlyStrictlyNewerDoes() = runTest {
        val githubManifestUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL
        var remoteJson = ""

        val http = object : ApkHttpClient {
            override suspend fun fetchText(httpsUrl: String): String {
                assertEquals(githubManifestUrl, httpsUrl)
                return remoteJson
            }

            override suspend fun downloadToFile(
                httpsUrl: String,
                destFile: File,
                expectedSize: Long,
                onProgress: (Long, Long) -> Unit
            ) = Unit
        }

        // Installed app has actual Android PackageManager versionCode = 3
        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1, // Deliberately stale fallback to prove PackageInspector wins
            isNetworkAvailable = { true },
            httpClient = http,
            packageInspector = fakeInspector(installedVersionCode = 3L, archiveVersionCode = 4L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" }
        )

        // 1. Equal versionCode (remote 3 == installed 3) -> UpToDate (no popup)
        remoteJson = buildGitHubLatestJson(versionCode = 3)
        val equalRes = manager.checkForUpdate()
        assertTrue("Equal version must return UpToDate", equalRes is ApkUpdateCheckResult.UpToDate)
        assertEquals(3, (equalRes as ApkUpdateCheckResult.UpToDate).currentVersionCode)

        // 2. Older versionCode (remote 2 < installed 3) -> UpToDate (no popup)
        remoteJson = buildGitHubLatestJson(versionCode = 2)
        val olderRes = manager.checkForUpdate()
        assertTrue("Older version must return UpToDate", olderRes is ApkUpdateCheckResult.UpToDate)

        // 3. Strictly newer versionCode (remote 4 > installed 3) -> UpdateAvailable
        remoteJson = buildGitHubLatestJson(versionCode = 4, versionName = "1.4")
        val newerRes = manager.checkForUpdate()
        assertTrue("Strictly newer version must offer update", newerRes is ApkUpdateCheckResult.UpdateAvailable)
        assertEquals(4, (newerRes as ApkUpdateCheckResult.UpdateAvailable).manifest.versionCode)
    }

    @Test
    fun githubLatestJson_dismissedVersionIsNotShownRepeatedly_untilNewerVersionArrives() = runTest {
        val githubManifestUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL
        var remoteJson = buildGitHubLatestJson(versionCode = 2, versionName = "1.1")

        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = remoteJson
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) = Unit
            },
            packageInspector = fakeInspector(installedVersionCode = 1L, archiveVersionCode = 2L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" }
        )

        // First launch: version 2 is offered
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.UpdateAvailable)

        // User taps "Later" / dismisses version 2
        manager.dismissUpdate(2)

        // Next app launch: version 2 must NOT be shown again
        val afterDismiss = manager.checkForUpdate()
        assertTrue("Dismissed version must be skipped", afterDismiss is ApkUpdateCheckResult.Skipped)

        // Later, version 3 is released -> MUST be offered again
        remoteJson = buildGitHubLatestJson(versionCode = 3, versionName = "1.2")
        val newerAfterDismiss = manager.checkForUpdate()
        assertTrue("Newer release after dismissal must be offered", newerAfterDismiss is ApkUpdateCheckResult.UpdateAvailable)
        assertEquals(3, (newerAfterDismiss as ApkUpdateCheckResult.UpdateAvailable).manifest.versionCode)
    }

    @Test
    fun githubLatestJson_unavailableOfflineOr404_silentlyFailsWithoutPopup() = runTest {
        val githubManifestUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL

        // 1. Offline device -> Skipped
        val offlineManager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { false },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String): String {
                    throw AssertionError("Network should not be called while offline")
                }

                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) = Unit
            },
            packageInspector = fakeInspector(installedVersionCode = 1L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" }
        )
        assertTrue(offlineManager.checkForUpdate() is ApkUpdateCheckResult.Skipped)

        // 2. GitHub 404 / network exception -> Failed (no crash, no popup)
        val failingManager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String): String {
                    throw IllegalStateException("Update server returned HTTP 404.")
                }

                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) = Unit
            },
            packageInspector = fakeInspector(installedVersionCode = 1L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" }
        )
        assertTrue(failingManager.checkForUpdate() is ApkUpdateCheckResult.Failed)
    }

    @Test
    fun githubLatestJson_rejectsBlobUrl_packageMismatch_andSigningCertMismatchBeforeOffering() = runTest {
        val githubManifestUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL
        var remoteJson = ""

        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 1,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = remoteJson
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) = Unit
            },
            packageInspector = fakeInspector(installedVersionCode = 1L, archiveVersionCode = 2L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" }
        )

        // Direct raw GitHub URL is valid; /blob/ webpage URL is rejected
        assertTrue(
            ApkUpdateValidator.isAuthorizedGitHubApkUrl(
                "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/SAMYGRAPHER_v1.apk"
            )
        )
        assertFalse(
            ApkUpdateValidator.isAuthorizedGitHubApkUrl(
                "https://github.com/Suhailzm/samy/blob/main/APK_BUILDS/SAMYGRAPHER_v1.apk"
            )
        )

        // 1. GitHub /blob/ webpage URL in manifest -> rejected
        remoteJson = buildGitHubLatestJson(
            versionCode = 2,
            apkUrl = "https://github.com/Suhailzm/samy/blob/main/APK_BUILDS/SAMYGRAPHER_v2.apk"
        )
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // 2. Different packageName -> rejected
        remoteJson = buildGitHubLatestJson(
            versionCode = 2,
            packageName = "com.wrong.package"
        )
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // 3. Incompatible signingCertSha256 -> Skipped BEFORE showing popup
        remoteJson = buildGitHubLatestJson(
            versionCode = 2,
            signingCertSha256 = "b".repeat(64)
        )
        assertTrue(
            "Incompatible signing certificate must be rejected before offering popup",
            manager.checkForUpdate() is ApkUpdateCheckResult.Skipped
        )
    }

    @Test
    fun checkForUpdateIfDue_throttlesForegroundResumeAndReChecksAfterInterval() = runTest {
        val githubManifestUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL
        var remoteJson = buildGitHubLatestJson(versionCode = 5, versionName = "1.4", releaseDate = "2026-12-11T10:00:00Z")
        var fetchCount = 0
        var nowMs = 1_700_000_000_000L

        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 5,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String): String {
                    fetchCount += 1
                    return remoteJson
                }

                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) = Unit
            },
            packageInspector = fakeInspector(installedVersionCode = 5L, archiveVersionCode = 6L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" },
            clockMs = { nowMs }
        )

        // 1. Cold start checks immediately -> UpToDate (version 5 == 5)
        val coldStart = manager.checkForUpdateIfDue(isColdStart = true)
        assertTrue(coldStart is ApkUpdateCheckResult.UpToDate)
        assertEquals(1, fetchCount)

        // 2. Foreground resume 5 minutes later -> throttled (Skipped, zero HTTP calls)
        nowMs += 5L * 60L * 1000L
        remoteJson = buildGitHubLatestJson(versionCode = 6, versionName = "1.5", releaseDate = "2026-12-11T10:05:00Z")
        val throttledResume = manager.checkForUpdateIfDue(isColdStart = false)
        assertTrue("Foreground resume inside throttle window must be skipped", throttledResume is ApkUpdateCheckResult.Skipped)
        assertEquals("Throttled resume must not issue network requests", 1, fetchCount)

        // 3. Foreground resume 16 minutes after initial check -> re-checks and finds v6!
        nowMs += 11L * 60L * 1000L
        val resumedAfterWindow = manager.checkForUpdateIfDue(isColdStart = false)
        assertTrue("Foreground resume after throttle window must detect new release", resumedAfterWindow is ApkUpdateCheckResult.UpdateAvailable)
        assertEquals(2, fetchCount)
        val manifest = (resumedAfterWindow as ApkUpdateCheckResult.UpdateAvailable).manifest
        assertEquals(6, manifest.versionCode)
        assertEquals("1.5", manifest.versionName)
        assertEquals("2026-12-11T10:05:00Z", manifest.releaseDate)
    }

    @Test
    fun githubLatestJson_requiresValidApkSha256AndVerifiesDownloadedFileStrictSha256() = runTest {
        val githubManifestUrl = ApkUpdateConfig.DEFAULT_GITHUB_MANIFEST_URL
        var remoteJson = buildGitHubLatestJson(versionCode = 7, omitApkSha256 = true)

        val manager = ApkUpdateManager(
            updatesDir = tempDir,
            currentPackageName = appPkg,
            currentVersionCode = 6,
            isNetworkAvailable = { true },
            httpClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = remoteJson
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) = Unit
            },
            packageInspector = fakeInspector(installedVersionCode = 6L, archiveVersionCode = 7L),
            manifestUrlProvider = { githubManifestUrl },
            pinnedPublicKeyProvider = { "" }
        )

        // Missing apkSha256 must be rejected
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // Malformed apkSha256 must be rejected
        remoteJson = buildGitHubLatestJson(versionCode = 7, apkSha256Override = "not-a-sha256")
        assertTrue(manager.checkForUpdate() is ApkUpdateCheckResult.Failed)

        // Direct file verification must also reject blank or mismatched apkSha256
        val sampleFile = File(tempDir, "sample.apk").apply { writeBytes("SAMPLE_APK".toByteArray()) }
        val blankShaManifest = ApkUpdateManifest(
            packageName = appPkg,
            versionName = "1.6",
            versionCode = 7,
            releaseNotes = "Notes",
            apkUrl = "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/SAMYGRAPHER_v7.apk",
            apkSha256 = "",
            apkSize = sampleFile.length()
        )
        assertFalse(ApkUpdateValidator.verifyDownloadedApkFile(sampleFile, blankShaManifest))
    }

    @Test
    fun buildUnknownSourcesSettingsIntent_targetsOfficialAndroidUnknownAppSourcesScreen() {
        val context = RuntimeEnvironment.getApplication()
        val intent = ApkUpdateManager.buildUnknownSourcesSettingsIntent(context)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        assertEquals("package:${context.packageName}", intent.data?.toString())
    }

    private fun resolveRealV8ApkAndManifest(): Pair<File, JSONObject> {
        val candidates = listOf(
            File("APK_BUILDS/SAMYGRAPHER_v8.apk") to File("APK_BUILDS/latest.json"),
            File("../APK_BUILDS/SAMYGRAPHER_v8.apk") to File("../APK_BUILDS/latest.json")
        )
        val (apk, latestJson) = candidates.firstOrNull { (a, m) -> a.isFile && m.isFile }
            ?: error("Real 26.1 MB APK_BUILDS/SAMYGRAPHER_v8.apk not found in workspace")
        return apk to JSONObject(latestJson.readText())
    }

    @Test
    fun real26MbV17Apk_downloadsVerifiesSizeSha256SigningAndOpensInstaller() = runTest {
        val (realApkFile, latestJson) = resolveRealV8ApkAndManifest()
        val realSize = realApkFile.length()
        val realSha256 = ApkUpdateValidator.sha256Hex(realApkFile)
        val realCertSha256 = latestJson.optString("signingCertSha256", "").ifBlank { installedSignerDigest }
        assertTrue("Real v1.7 APK must be > 25 MB (actual: $realSize)", realSize > 25L * 1024L * 1024L)
        assertTrue("Default limit must be at least 150 MB", ApkUpdateConfig.DEFAULT_MAX_APK_BYTES >= 150L * 1024L * 1024L)

        // Spin up a real local HTTP server streaming the actual 26.1 MB SAMYGRAPHER_v8.apk
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/APK_BUILDS/SAMYGRAPHER_v8.apk") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
            exchange.sendResponseHeaders(200, realSize)
            realApkFile.inputStream().use { input ->
                exchange.responseBody.use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
        }
        server.start()
        try {
            val localApkUrl = "http://127.0.0.1:${server.address.port}/APK_BUILDS/SAMYGRAPHER_v8.apk"
            val httpClient = ConfigurableHttpUrlConnectionApkClient(
                maxApkBytes = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES,
                urlValidator = { it.startsWith("http://127.0.0.1:") }
            )

            // Use Robolectric application filesDir so FileProvider & launchSafeInstaller execute end-to-end
            val context = RuntimeEnvironment.getApplication()
            runCatching {
                val field = FileProvider::class.java.getDeclaredField("sCache")
                field.isAccessible = true
                (field.get(null) as? MutableMap<*, *>)?.clear()
            }
            val updatesDir = File(context.filesDir, "apk_updates").apply {
                deleteRecursively()
                mkdirs()
            }

            // Build a valid GitHub-style manifest pointing to the real 26.1 MB APK with real SHA-256 & cert
            val manifest = ApkUpdateManifest(
                packageName = appPkg,
                versionName = "1.7",
                versionCode = 8,
                releaseNotes = "Real 26.1 MB v1.7 APK test",
                apkUrl = "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/SAMYGRAPHER_v8.apk",
                apkSha256 = realSha256,
                apkSize = realSize,
                signingCertSha256 = realCertSha256
            )
            // Proxy the GitHub URL to our local real HTTP server so full URL trust + real HTTP streaming both run
            val proxyingClient = object : ApkHttpClient {
                override suspend fun fetchText(httpsUrl: String) = ""
                override suspend fun downloadToFile(
                    httpsUrl: String,
                    destFile: File,
                    expectedSize: Long,
                    onProgress: (Long, Long) -> Unit
                ) {
                    assertEquals(manifest.apkUrl, httpsUrl)
                    httpClient.downloadToFile(localApkUrl, destFile, expectedSize, onProgress)
                }
            }

            val inspector = object : ApkPackageInspector {
                override fun inspectInstalledApp() = ApkArchiveIdentity(
                    packageName = appPkg,
                    versionCode = 7L,
                    signerSha256Digests = setOf(realCertSha256)
                )

                override fun inspectArchiveApk(apkFile: File): ApkArchiveIdentity {
                    assertTrue("Downloaded APK must start with valid ZIP/APK header", ApkUpdateValidator.isValidApkHeaderBytes(apkFile.inputStream().use { it.readNBytes(4) }))
                    return ApkArchiveIdentity(
                        packageName = appPkg,
                        versionCode = 8L,
                        signerSha256Digests = setOf(realCertSha256)
                    )
                }
            }

            val manager = ApkUpdateManager(
                updatesDir = updatesDir,
                currentPackageName = appPkg,
                currentVersionCode = 7,
                isNetworkAvailable = { true },
                httpClient = proxyingClient,
                packageInspector = inspector,
                pinnedPublicKeyProvider = { "" }
            )

            val progressEvents = mutableListOf<Pair<Long, Long>>()
            val downloadResult = manager.downloadAndVerifyApk(
                manifest = manifest,
                onProgress = { downloaded, total -> progressEvents.add(downloaded to total) }
            )

            assertTrue(
                "26.1 MB APK download & verification must succeed, got: $downloadResult",
                downloadResult is ApkDownloadResult.ReadyToInstall
            )
            val ready = downloadResult as ApkDownloadResult.ReadyToInstall
            assertTrue(ready.apkFile.isFile)
            assertEquals(realSize, ready.apkFile.length())
            assertEquals(realSha256, ApkUpdateValidator.sha256Hex(ready.apkFile))
            assertTrue("Should emit multiple progress updates for 26.1 MB file", progressEvents.size >= 5)
            assertEquals(realSize, progressEvents.last().first)
            assertEquals(realSize, progressEvents.last().second)

            // Re-verify right before install (TOCTOU guard)
            val preInstall = manager.verifyReadyForInstall(ready.apkFile, manifest)
            assertTrue("verifyReadyForInstall must pass: ${preInstall.exceptionOrNull()}", preInstall.isSuccess)

            // Launch Android installer via FileProvider and inspect the fired Intent
            val installLaunch = ApkUpdateManager.launchSafeInstaller(context, preInstall.getOrThrow())
            assertTrue("launchSafeInstaller must succeed: ${installLaunch.exceptionOrNull()}", installLaunch.isSuccess)
            val launchedIntent = Shadows.shadowOf(context).nextStartedActivity
            assertNotNull("Android installer intent must be launched", launchedIntent)
            assertEquals(Intent.ACTION_VIEW, launchedIntent.action)
            assertEquals("application/vnd.android.package-archive", launchedIntent.type)
            assertTrue((launchedIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
            assertTrue(launchedIntent.data.toString().contains(".fileprovider"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun chunkedUnknownContentLength_handles26MbApkAccuratelyAndVerifiesSha256() = runTest {
        val (realApkFile, latestJson) = resolveRealV8ApkAndManifest()
        val realSize = realApkFile.length()
        val realSha256 = ApkUpdateValidator.sha256Hex(realApkFile)
        val realCertSha256 = latestJson.getString("signingCertSha256")

        // Server omits Content-Length (Transfer-Encoding: chunked via responseLength = 0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chunked.apk") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, 0)
            realApkFile.inputStream().use { input ->
                exchange.responseBody.use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/chunked.apk"
            val httpClient = ConfigurableHttpUrlConnectionApkClient(
                maxApkBytes = ApkUpdateConfig.DEFAULT_MAX_APK_BYTES,
                urlValidator = { it.startsWith("http://127.0.0.1:") }
            )
            val destFile = File(tempDir, "chunked_v8.apk")
            val progressEvents = mutableListOf<Pair<Long, Long>>()
            // Pass expectedSize = 0L so BOTH Content-Length and expectedSize are unknown
            httpClient.downloadToFile(url, destFile, expectedSize = 0L) { d, t ->
                progressEvents.add(d to t)
            }

            assertTrue(destFile.isFile)
            assertEquals(realSize, destFile.length())
            assertEquals(realSha256, ApkUpdateValidator.sha256Hex(destFile))
            // Mid-download progress must report totalBytes = -1L (indeterminate), NOT fake 100%!
            assertTrue("Mid-stream chunked progress should report unknown total (-1L)", progressEvents.first().second == -1L)
            assertEquals(realSize to realSize, progressEvents.last())
            assertTrue(realCertSha256.length == 64)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun downloader_enforcesConfigurableMaxSize_rejectsHtml_andCleansUpIncompleteDownloads() = runTest {
        val validZipPrefix = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        val retryCounter = AtomicInteger(0)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        // 1. Oversized stream with NO Content-Length (tests not blindly trusting Content-Length!)
        server.createContext("/oversized-chunked.apk") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out ->
                out.write(validZipPrefix)
                val block = ByteArray(16 * 1024) { 0x41 }
                repeat(10) { out.write(block) } // 160 KB > 64 KB test cap
            }
        }
        // 2. HTML page disguised as application/octet-stream (e.g. misconfigured GitHub page)
        server.createContext("/disguised-html.apk") { exchange ->
            val html = "<!DOCTYPE html><html><body>GitHub Sign In</body></html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, html.size.toLong())
            exchange.responseBody.use { it.write(html) }
        }
        // 3. Flaky endpoint: drops connection after partial write on attempt 1, succeeds on attempt 2
        val goodPayload = validZipPrefix + ByteArray(8 * 1024) { (it % 127).toByte() }
        server.createContext("/flaky.apk") { exchange ->
            val attempt = retryCounter.incrementAndGet()
            exchange.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
            exchange.sendResponseHeaders(200, goodPayload.size.toLong())
            exchange.responseBody.use { out ->
                if (attempt == 1) {
                    out.write(goodPayload, 0, 1024) // truncated!
                } else {
                    out.write(goodPayload)
                }
            }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val cappedClient = ConfigurableHttpUrlConnectionApkClient(
                maxApkBytes = 64L * 1024L,
                urlValidator = { it.startsWith("http://127.0.0.1:") }
            )

            // 1. Oversized chunked stream rejected and partial file deleted
            val overFile = File(tempDir, "over.part")
            val overErr = runCatching {
                cappedClient.downloadToFile("$base/oversized-chunked.apk", overFile, 0L) { _, _ -> }
            }.exceptionOrNull()
            assertNotNull("Stream exceeding configured maxApkBytes must fail", overErr)
            assertTrue(overErr!!.message.orEmpty().contains("maximum allowed size", ignoreCase = true))
            assertFalse("Incomplete oversized .part file must be deleted", overFile.exists())

            // 2. HTML body disguised as binary rejected and partial file deleted
            val htmlFile = File(tempDir, "html.part")
            val htmlErr = runCatching {
                cappedClient.downloadToFile("$base/disguised-html.apk", htmlFile, 0L) { _, _ -> }
            }.exceptionOrNull()
            assertNotNull("Disguised HTML response must be rejected", htmlErr)
            assertTrue(htmlErr!!.message.orEmpty().contains("HTML", ignoreCase = true))
            assertFalse("Rejected HTML .part file must be deleted", htmlFile.exists())

            // 3. Flaky truncated download automatically cleans up & retries cleanly via ApkUpdateManager
            val flakyManifest = ApkUpdateManifest(
                packageName = appPkg,
                versionName = "1.7",
                versionCode = 8,
                releaseNotes = "Flaky retry test",
                apkUrl = "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS/SAMYGRAPHER_v8.apk",
                apkSha256 = ApkUpdateValidator.sha256Hex(goodPayload),
                apkSize = goodPayload.size.toLong(),
                signingCertSha256 = installedSignerDigest
            )
            val manager = ApkUpdateManager(
                updatesDir = File(tempDir, "flaky_updates"),
                currentPackageName = appPkg,
                currentVersionCode = 7,
                isNetworkAvailable = { true },
                httpClient = object : ApkHttpClient {
                    override suspend fun fetchText(httpsUrl: String) = ""
                    override suspend fun downloadToFile(
                        httpsUrl: String,
                        destFile: File,
                        expectedSize: Long,
                        onProgress: (Long, Long) -> Unit
                    ) {
                        cappedClient.downloadToFile("$base/flaky.apk", destFile, expectedSize, onProgress)
                    }
                },
                packageInspector = fakeInspector(installedVersionCode = 7L, archiveVersionCode = 8L),
                pinnedPublicKeyProvider = { "" },
                maxApkBytes = 64L * 1024L
            )
            val retryResult = manager.downloadAndVerifyApk(flakyManifest)
            assertTrue("Truncated first download must safely clean up and succeed on retry: $retryResult", retryResult is ApkDownloadResult.ReadyToInstall)
            assertEquals("Should have retried exactly once", 2, retryCounter.get())
        } finally {
            server.stop(0)
        }
    }
}

