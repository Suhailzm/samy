package com.example

import android.provider.Settings
import android.util.Base64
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
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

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
}

