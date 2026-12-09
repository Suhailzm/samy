package com.example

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
}
