package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.ui.web.WebBundleFailureReducer
import com.example.ui.web.WebWorkspaceBundleState
import com.example.webupdate.BundleSource
import com.example.webupdate.ResolvedWebBundle
import com.example.webupdate.WebBundleUpdateManager
import com.example.webupdate.WebUpdateConfig
import com.example.webupdate.WebUpdateFetcher
import com.example.webupdate.WebUpdateResult
import com.example.webupdate.WebUpdateValidator
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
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
class WebBundleUpdateManagerTest {

    private lateinit var tempRoot: File
    private lateinit var authorizedKeyPair: KeyPair
    private lateinit var authorizedPublicKeyB64: String
    private lateinit var attackerKeyPair: KeyPair

    @Before
    fun setUp() {
        tempRoot = Files.createTempDirectory("samygrapher_ota_test").toFile()
        authorizedKeyPair = generateEcP256KeyPair()
        authorizedPublicKeyB64 = Base64.encodeToString(authorizedKeyPair.public.encoded, Base64.NO_WRAP)
        attackerKeyPair = generateEcP256KeyPair()
    }

    private fun generateEcP256KeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"))
        return gen.generateKeyPair()
    }

    private fun signPayload(payload: String, keyPair: KeyPair): String {
        val signer = Signature.getInstance(WebUpdateConfig.SIGNATURE_ALGORITHM)
        signer.initSign(keyPair.private)
        signer.update(payload.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(signer.sign(), Base64.NO_WRAP)
    }

    private fun buildManifestJson(
        version: String,
        filesMap: Map<String, ByteArray>,
        minAppVersionCode: Int = 1,
        minBridgeVersion: Int = 1,
        entry: String = "index.html",
        overrideHashFor: Pair<String, String>? = null,
        overrideSizeFor: Pair<String, Long>? = null,
        signingKeyPair: KeyPair? = authorizedKeyPair
    ): String {
        val filesArr = JSONArray()
        filesMap.entries.sortedBy { it.key }.forEach { (path, bytes) ->
            val sha = if (overrideHashFor?.first == path) overrideHashFor.second else WebUpdateValidator.sha256Hex(bytes)
            val size = if (overrideSizeFor?.first == path) overrideSizeFor.second else bytes.size.toLong()
            filesArr.put(JSONObject().apply {
                put("path", path)
                put("sha256", sha)
                put("size", size)
            })
        }
        val root = JSONObject().apply {
            put("version", version)
            put("minAppVersionCode", minAppVersionCode)
            put("minBridgeVersion", minBridgeVersion)
            put("entry", entry)
            put("files", filesArr)
        }
        if (signingKeyPair != null) {
            val unsignedManifest = WebUpdateValidator.parseManifestJson(root.toString())
            val canonical = WebUpdateValidator.buildCanonicalManifestPayload(unsignedManifest)
            root.put("signatureAlgorithm", WebUpdateConfig.SIGNATURE_ALGORITHM)
            root.put("signature", signPayload(canonical, signingKeyPair))
        }
        return root.toString()
    }

    private fun sampleBundleFiles(versionLabel: String): Map<String, ByteArray> = mapOf(
        "index.html" to "<!doctype html><html><body>v$versionLabel</body></html>".toByteArray(),
        "styles.css" to "body { color: #000; /* $versionLabel */ }".toByteArray(),
        "app.js" to "console.log('samygrapher $versionLabel');".toByteArray()
    )

    @Test
    fun validator_enforcesHttpsPlaceholderRejectionPathSafetySemverAndPublicKey() {
        // HTTPS & placeholder rules
        assertTrue(WebUpdateValidator.isHttpsUrl("https://samygrapher-app.pages.dev"))
        assertFalse(WebUpdateValidator.isHttpsUrl("http://samygrapher-app.pages.dev"))
        assertFalse(WebUpdateValidator.isHttpsUrl("file:///android_asset/index.html"))
        assertFalse(WebUpdateConfig.isConfiguredLiveHttpsUrl("https://your-samygrapher.pages.dev"))
        assertFalse(WebUpdateConfig.isConfiguredLiveHttpsUrl(""))
        assertTrue(WebUpdateConfig.isConfiguredLiveHttpsUrl("https://samygrapher-prod.pages.dev/"))

        // Pinned public key validation (accepts raw Base64 SPKI and PEM, rejects placeholder/garbage)
        assertTrue(WebUpdateConfig.isConfiguredPinnedPublicKey(authorizedPublicKeyB64))
        val pemFormatted = "-----BEGIN PUBLIC KEY-----\n$authorizedPublicKeyB64\n-----END PUBLIC KEY-----"
        assertTrue(WebUpdateConfig.isConfiguredPinnedPublicKey(pemFormatted))
        assertFalse(WebUpdateConfig.isConfiguredPinnedPublicKey(""))
        assertFalse(WebUpdateConfig.isConfiguredPinnedPublicKey(WebUpdateConfig.PLACEHOLDER_PUBLIC_KEY))
        assertFalse(WebUpdateConfig.isConfiguredPinnedPublicKey("not-a-valid-key"))

        // Path traversal safety
        assertTrue(WebUpdateValidator.isSafeRelativePath("index.html"))
        assertTrue(WebUpdateValidator.isSafeRelativePath("assets/app.js"))
        assertFalse(WebUpdateValidator.isSafeRelativePath("../evil.js"))
        assertFalse(WebUpdateValidator.isSafeRelativePath("/etc/passwd"))
        assertFalse(WebUpdateValidator.isSafeRelativePath("sub\\win.js"))
        assertFalse(WebUpdateValidator.isSafeRelativePath("index.html?token=1"))
        assertFalse(WebUpdateValidator.isSafeRelativePath("https://evil.com/app.js"))

        // Version comparisons
        assertFalse(WebUpdateValidator.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(WebUpdateValidator.isNewerVersion("1.0.0", "1.0.1"))
        assertFalse(WebUpdateValidator.isNewerVersion("1.1.0", "1.2.0"))
        assertTrue(WebUpdateValidator.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(WebUpdateValidator.isNewerVersion("1.2.0", "1.1.9"))
        assertTrue(WebUpdateValidator.isNewerVersion("2.0.0", "1.9.9"))
    }

    @Test
    fun pinnedSignatureVerification_rejectsUnsignedWrongKeyTamperedAndUnconfiguredPin() = runTest {
        val baseUrl = "https://samygrapher-prod.pages.dev"
        val v110Files = sampleBundleFiles("1.1.0")
        var remoteManifest = ""
        val fetchedUrls = mutableListOf<String>()

        val fetcher = WebUpdateFetcher { url ->
            fetchedUrls.add(url)
            if (url == "$baseUrl/manifest.json") remoteManifest.toByteArray()
            else v110Files[url.removePrefix("$baseUrl/")] ?: throw IllegalStateException("404: $url")
        }

        // 1. Unconfigured / placeholder pinned public key must fail-closed with zero network fetches
        val managerUnpinned = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { true },
            fetcher = fetcher,
            pinnedPublicKeyProvider = { WebUpdateConfig.PLACEHOLDER_PUBLIC_KEY }
        )
        val unpinnedResult = managerUnpinned.checkAndDownloadUpdate(baseUrl = baseUrl)
        assertTrue(unpinnedResult is WebUpdateResult.Skipped)
        assertEquals(0, fetchedUrls.size)

        val managerPinned = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { true },
            fetcher = fetcher,
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        // 2. Unsigned remote manifest must be rejected BEFORE downloading any files
        fetchedUrls.clear()
        remoteManifest = buildManifestJson("1.1.0", v110Files, signingKeyPair = null)
        val unsignedResult = managerPinned.checkAndDownloadUpdate(baseUrl = baseUrl)
        assertTrue("Unsigned manifest must fail", unsignedResult is WebUpdateResult.Failed)
        assertEquals(listOf("$baseUrl/manifest.json"), fetchedUrls)

        // 3. Manifest signed with unauthorized attacker keypair must be rejected
        fetchedUrls.clear()
        remoteManifest = buildManifestJson("1.1.0", v110Files, signingKeyPair = attackerKeyPair)
        val wrongKeyResult = managerPinned.checkAndDownloadUpdate(baseUrl = baseUrl)
        assertTrue("Wrong-key signature must fail", wrongKeyResult is WebUpdateResult.Failed)
        assertEquals(listOf("$baseUrl/manifest.json"), fetchedUrls)

        // 4. Tampered manifest (signed as 1.1.0, then version modified to 1.1.1) must be rejected
        fetchedUrls.clear()
        val signedValid = JSONObject(buildManifestJson("1.1.0", v110Files, signingKeyPair = authorizedKeyPair))
        signedValid.put("version", "1.1.1")
        remoteManifest = signedValid.toString()
        val tamperedResult = managerPinned.checkAndDownloadUpdate(baseUrl = baseUrl)
        assertTrue("Tampered manifest must fail signature check", tamperedResult is WebUpdateResult.Failed)
        assertEquals(listOf("$baseUrl/manifest.json"), fetchedUrls)

        // Active bundle must remain untouched bundled assets
        assertEquals(BundleSource.BUNDLED_ASSETS, managerPinned.resolveActiveBundle().source)
    }

    @Test
    fun validator_rejectsManifestWithPathTraversal() {
        val badManifest = JSONObject().apply {
            put("version", "1.1.0")
            put("minAppVersionCode", 1)
            put("minBridgeVersion", 1)
            put("entry", "index.html")
            put("files", JSONArray().apply {
                put(JSONObject().apply {
                    put("path", "index.html")
                    put("sha256", WebUpdateValidator.sha256Hex("ok".toByteArray()))
                    put("size", 2L)
                })
                put(JSONObject().apply {
                    put("path", "../escape.js")
                    put("sha256", WebUpdateValidator.sha256Hex("bad".toByteArray()))
                    put("size", 3L)
                })
            })
        }.toString()

        var threw = false
        try {
            WebUpdateValidator.parseManifestJson(badManifest)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Manifest containing ../ path traversal must be rejected", threw)
    }

    @Test
    fun offlineAndPlaceholder_skipSafelyAndUseBundledAssets() = runTest {
        var fetchCalls = 0
        val managerOffline = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { false },
            fetcher = WebUpdateFetcher {
                fetchCalls++
                ByteArray(0)
            },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        val offlineResult = managerOffline.checkAndDownloadUpdate(baseUrl = "https://samygrapher-prod.pages.dev")
        assertTrue(offlineResult is WebUpdateResult.Skipped)
        assertEquals(0, fetchCalls)

        val managerPlaceholder = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { true },
            fetcher = WebUpdateFetcher {
                fetchCalls++
                ByteArray(0)
            },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )
        val placeholderResult = managerPlaceholder.checkAndDownloadUpdate(baseUrl = WebUpdateConfig.DEFAULT_PLACEHOLDER_URL)
        assertTrue(placeholderResult is WebUpdateResult.Skipped)
        assertEquals(0, fetchCalls)

        val active = managerOffline.resolveActiveBundle()
        assertEquals(BundleSource.BUNDLED_ASSETS, active.source)
        assertEquals("1.0.0", active.version)
        assertEquals(WebUpdateConfig.VIRTUAL_ENTRY_URL, active.entryUrl)
    }

    @Test
    fun validSignedUpdate_downloadsVerifiesPromotesAndAvoidsRedundantRedownload() = runTest {
        val baseUrl = "https://samygrapher-prod.pages.dev"
        val v110Files = sampleBundleFiles("1.1.0")
        val v110Manifest = buildManifestJson("1.1.0", v110Files, signingKeyPair = authorizedKeyPair)
        val fetchedUrls = mutableListOf<String>()

        val manager = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { true },
            fetcher = WebUpdateFetcher { url ->
                fetchedUrls.add(url)
                when (url) {
                    "$baseUrl/manifest.json" -> v110Manifest.toByteArray()
                    else -> {
                        val rel = url.removePrefix("$baseUrl/")
                        v110Files[rel] ?: throw IllegalStateException("404: $url")
                    }
                }
            },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        // First check verifies signature, downloads and activates 1.1.0
        val result1 = manager.checkAndDownloadUpdate(baseUrl = baseUrl, currentAppVersionCode = 1, currentBridgeVersion = 1)
        assertEquals(WebUpdateResult.Updated("1.1.0"), result1)

        val active = manager.resolveActiveBundle()
        assertEquals(BundleSource.DOWNLOADED, active.source)
        assertEquals("1.1.0", active.version)
        assertTrue(File(active.directory, "index.html").readText().contains("v1.1.0"))
        assertEquals(4, fetchedUrls.size) // manifest + 3 files

        // Second check sees 1.1.0 is already active and fetches ONLY manifest.json
        fetchedUrls.clear()
        val result2 = manager.checkAndDownloadUpdate(baseUrl = baseUrl, currentAppVersionCode = 1, currentBridgeVersion = 1)
        assertEquals(WebUpdateResult.UpToDate("1.1.0"), result2)
        assertEquals(listOf("$baseUrl/manifest.json"), fetchedUrls)
    }

    @Test
    fun corruptedFile_failsVerificationCleansStagingAndPreservesWorkingVersion() = runTest {
        val baseUrl = "https://samygrapher-prod.pages.dev"
        val v110Files = sampleBundleFiles("1.1.0")
        val v110Manifest = buildManifestJson("1.1.0", v110Files, signingKeyPair = authorizedKeyPair)

        var currentRemoteManifest = v110Manifest
        var currentRemoteFiles = v110Files

        val manager = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { true },
            fetcher = WebUpdateFetcher { url ->
                if (url == "$baseUrl/manifest.json") {
                    currentRemoteManifest.toByteArray()
                } else {
                    val rel = url.removePrefix("$baseUrl/")
                    currentRemoteFiles[rel] ?: throw IllegalStateException("404: $url")
                }
            },
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        // Activate healthy 1.1.0 first
        assertEquals(WebUpdateResult.Updated("1.1.0"), manager.checkAndDownloadUpdate(baseUrl = baseUrl))

        // Publish signed 1.2.0 whose remote file bytes don't match its manifest SHA-256
        val v120Files = sampleBundleFiles("1.2.0")
        currentRemoteManifest = buildManifestJson(
            version = "1.2.0",
            filesMap = v120Files,
            overrideHashFor = "app.js" to "0".repeat(64),
            signingKeyPair = authorizedKeyPair
        )
        currentRemoteFiles = v120Files

        val corruptResult = manager.checkAndDownloadUpdate(baseUrl = baseUrl)
        assertTrue("Corrupt SHA-256 must fail safely", corruptResult is WebUpdateResult.Failed)

        // Working 1.1.0 remains untouched & staging/1.2.0 is cleaned up
        val active = manager.resolveActiveBundle()
        assertEquals(BundleSource.DOWNLOADED, active.source)
        assertEquals("1.1.0", active.version)
        assertFalse(File(tempRoot, "staging/1.2.0").exists())
        assertFalse(File(tempRoot, "releases/1.2.0").exists())
    }

    @Test
    fun rollback_persistsBlockedVersionDeletesBrokenDirAndPreventsReloadAcrossRestarts() = runTest {
        val baseUrl = "https://samygrapher-prod.pages.dev"
        var currentRemoteManifest = ""
        var currentRemoteFiles: Map<String, ByteArray> = emptyMap()

        val fetcher = WebUpdateFetcher { url ->
            if (url == "$baseUrl/manifest.json") {
                currentRemoteManifest.toByteArray()
            } else {
                val rel = url.removePrefix("$baseUrl/")
                currentRemoteFiles[rel] ?: throw IllegalStateException("404: $url")
            }
        }

        val manager = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { true },
            fetcher = fetcher,
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )

        // 1. Update requiring newer APK or bridge must be skipped
        val v999Files = sampleBundleFiles("9.9.9")
        currentRemoteFiles = v999Files
        currentRemoteManifest = buildManifestJson("9.9.9", v999Files, minAppVersionCode = 5)
        assertTrue(manager.checkAndDownloadUpdate(baseUrl, currentAppVersionCode = 1) is WebUpdateResult.Skipped)

        currentRemoteManifest = buildManifestJson("9.9.9", v999Files, minBridgeVersion = 3)
        assertTrue(manager.checkAndDownloadUpdate(baseUrl, currentBridgeVersion = 1) is WebUpdateResult.Skipped)

        // 2. Install 1.1.0 then 1.2.0
        val v110 = sampleBundleFiles("1.1.0")
        currentRemoteFiles = v110
        currentRemoteManifest = buildManifestJson("1.1.0", v110)
        assertEquals(WebUpdateResult.Updated("1.1.0"), manager.checkAndDownloadUpdate(baseUrl))

        val v120 = sampleBundleFiles("1.2.0")
        currentRemoteFiles = v120
        currentRemoteManifest = buildManifestJson("1.2.0", v120)
        assertEquals(WebUpdateResult.Updated("1.2.0"), manager.checkAndDownloadUpdate(baseUrl))
        assertEquals("1.2.0", manager.resolveActiveBundle().version)
        assertTrue(File(tempRoot, "releases/1.2.0").isDirectory)

        // 3. Rollback broken 1.2.0 -> restores 1.1.0, blocks 1.2.0, deletes releases/1.2.0
        val afterFirstRollback = manager.rollbackCurrentBundle("1.2.0")
        assertEquals(BundleSource.DOWNLOADED, afterFirstRollback.source)
        assertEquals("1.1.0", afterFirstRollback.version)
        assertFalse(File(tempRoot, "releases/1.2.0").exists())

        // 4. Simulate fresh app restart with a brand-new manager reading persisted active_state.json
        val restartedManager = WebBundleUpdateManager(
            rootDir = tempRoot,
            bundledVersionProvider = { "1.0.0" },
            isNetworkAvailable = { true },
            fetcher = fetcher,
            pinnedPublicKeyProvider = { authorizedPublicKeyB64 }
        )
        assertEquals("1.1.0", restartedManager.resolveActiveBundle().version)
        assertTrue("1.2.0" in restartedManager.readState().blockedVersions)
        // Server still hosting broken 1.2.0 must be skipped on next launch too
        assertTrue(restartedManager.checkAndDownloadUpdate(baseUrl) is WebUpdateResult.Skipped)

        // 5. Rollback 1.1.0 too -> falls back safely to APK bundled assets (never blank!)
        val afterSecondRollback = restartedManager.rollbackCurrentBundle("1.1.0")
        assertEquals(BundleSource.BUNDLED_ASSETS, afterSecondRollback.source)
        assertEquals("1.0.0", afterSecondRollback.version)
    }

    @Test
    fun webBundleFailureReducer_preventsStaleCaptureDoubleRollbackAndRecreatesWebViewOnCrash() {
        val v120 = ResolvedWebBundle(BundleSource.DOWNLOADED, "1.2.0", File(tempRoot, "releases/1.2.0"), "index.html")
        val v110 = ResolvedWebBundle(BundleSource.DOWNLOADED, "1.1.0", File(tempRoot, "releases/1.1.0"), "index.html")
        val bundled = ResolvedWebBundle(BundleSource.BUNDLED_ASSETS, "1.0.0", null, "index.html")

        val rolledBackVersions = mutableListOf<String>()
        val rollbackFn: (String) -> ResolvedWebBundle = { failedVer ->
            rolledBackVersions.add(failedVer)
            if (failedVer == "1.2.0") v110 else bundled
        }

        // Initial state: active downloaded v1.2.0 (nonce = 1)
        val state0 = WebWorkspaceBundleState(activeBundle = v120, reloadNonce = 1, webViewInstanceKey = 0, isWebReady = false)

        // 1. Real failure on v1.2.0 (renderer crash) -> rolls back to v1.1.0, bumps reloadNonce & webViewInstanceKey
        val state1 = WebBundleFailureReducer.onFailure(
            current = state0,
            failedBundle = v120,
            failedNonce = 1,
            recreateWebView = true,
            rollbackDownloaded = rollbackFn
        )
        assertEquals(listOf("1.2.0"), rolledBackVersions)
        assertEquals(v110, state1.activeBundle)
        assertEquals(2, state1.reloadNonce)
        assertEquals(1, state1.webViewInstanceKey)
        assertFalse(state1.useNativeFallback)

        // 2. Stale/duplicate watchdog callback referencing old v1.2.0 & nonce 1 MUST be ignored (no double rollback!)
        val stateAfterStale = WebBundleFailureReducer.onFailure(
            current = state1,
            failedBundle = v120,
            failedNonce = 1,
            recreateWebView = false,
            rollbackDownloaded = rollbackFn
        )
        assertEquals(state1, stateAfterStale)
        assertEquals(listOf("1.2.0"), rolledBackVersions)

        // 3. Failure on v1.1.0 (matching current nonce 2) rolls back to bundled assets v1.0.0
        val state2 = WebBundleFailureReducer.onFailure(
            current = state1,
            failedBundle = v110,
            failedNonce = 2,
            recreateWebView = false,
            rollbackDownloaded = rollbackFn
        )
        assertEquals(listOf("1.2.0", "1.1.0"), rolledBackVersions)
        assertEquals(bundled, state2.activeBundle)
        assertEquals(3, state2.reloadNonce)
        assertFalse(state2.useNativeFallback)

        // 4. Failure on bundled assets activates preserved native Compose fallback
        val state3 = WebBundleFailureReducer.onFailure(
            current = state2,
            failedBundle = bundled,
            failedNonce = 3,
            recreateWebView = false,
            rollbackDownloaded = rollbackFn
        )
        assertTrue(state3.useNativeFallback)
    }

    @Test
    fun bundledAssetsManifest_existsAndMatchesAllBundledFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rawManifest = context.assets
            .open("${WebUpdateConfig.BUNDLED_ASSET_DIR}/${WebUpdateConfig.MANIFEST_FILE_NAME}")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val manifest = WebUpdateValidator.parseManifestJson(rawManifest)
        assertEquals("1.0.0", manifest.version)
        assertEquals("index.html", manifest.entry)
        assertTrue(manifest.files.size >= 3)

        manifest.files.forEach { spec ->
            val bytes = context.assets
                .open("${WebUpdateConfig.BUNDLED_ASSET_DIR}/${spec.path}")
                .use { it.readBytes() }
            assertEquals("Size mismatch in bundled asset ${spec.path}", spec.size, bytes.size.toLong())
            assertEquals(
                "SHA-256 mismatch in bundled asset ${spec.path}",
                spec.sha256,
                WebUpdateValidator.sha256Hex(bytes)
            )
        }
    }
}
