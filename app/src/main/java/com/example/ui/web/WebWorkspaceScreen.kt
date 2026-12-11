package com.example.ui.web

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.util.Log
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.example.apkupdate.ApkUpdateManifest
import com.example.data.TrackerProject
import com.example.data.YearMonthFilter
import com.example.ui.quickupdate.QuickUpdateDialog
import com.example.ui.screens.InvoiceDialog
import com.example.ui.screens.LockSettingsDialog
import com.example.ui.screens.TrackerHomeScreen
import com.example.ui.screens.UnlockAmountsDialog
import com.example.ui.screens.WipeAllDataDialog
import com.example.ui.theme.TrackerColors
import com.example.ui.whatsapp.WhatsAppDeliveryDialog
import com.example.viewmodel.TrackerUiState
import com.example.viewmodel.TrackerViewModel
import com.example.webupdate.BundleSource
import com.example.webupdate.ResolvedWebBundle
import com.example.webupdate.WebBundleUpdateManager
import com.example.webupdate.WebUpdateConfig
import com.example.webupdate.WebUpdateResult
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TAG = "WebWorkspaceScreen"

internal data class WebWorkspaceBundleState(
    val activeBundle: ResolvedWebBundle,
    val reloadNonce: Int = 0,
    val webViewInstanceKey: Int = 0,
    val isWebReady: Boolean = false,
    val useNativeFallback: Boolean = false
)

/**
 * Pure state-transition reducer for WebView bundle failures and rollbacks.
 * Prevents stale/duplicate error callbacks from corrupting state or rolling back a healthy replacement bundle.
 */
internal object WebBundleFailureReducer {
    fun onFailure(
        current: WebWorkspaceBundleState,
        failedBundle: ResolvedWebBundle,
        failedNonce: Int,
        recreateWebView: Boolean,
        rollbackDownloaded: (String) -> ResolvedWebBundle
    ): WebWorkspaceBundleState {
        if (current.useNativeFallback) return current
        // Reject stale or duplicate callbacks from an older bundle or reload cycle
        if (failedBundle.source != current.activeBundle.source ||
            failedBundle.version != current.activeBundle.version ||
            failedNonce != current.reloadNonce
        ) {
            return current
        }

        return if (current.activeBundle.source == BundleSource.DOWNLOADED) {
            val rolledBack = rollbackDownloaded(current.activeBundle.version)
            current.copy(
                activeBundle = rolledBack,
                reloadNonce = current.reloadNonce + 1,
                webViewInstanceKey = if (recreateWebView) current.webViewInstanceKey + 1 else current.webViewInstanceKey,
                isWebReady = false
            )
        } else {
            // Ultimate safety net: fall back to preserved native Compose UI (never a blank screen)
            current.copy(
                isWebReady = false,
                useNativeFallback = true
            )
        }
    }
}

/**
 * Full-screen offline-first WebView workspace powered by the verified local/OTA HTML/CSS/JS bundle.
 *
 * Safety & Preservation Guarantees:
 * - Native Compose Google Sign-In (`AuthScreen`) runs BEFORE entering this workspace.
 * - All Firebase Auth, Firestore offline cache, earnings, workflow transitions, and Undo execute in native Kotlin.
 * - Privacy Unlock, Lock Settings, and Wipe All Data always run in native Compose security dialogs.
 * - Boot Watchdog + HTTP/MainFrame/RenderProcessGone handlers automatically roll back broken remote bundles
 *   to the previous good release -> bundled APK assets -> preserved native `TrackerHomeScreen` (never a blank screen).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebWorkspaceScreen(
    currentUser: FirebaseUser,
    state: TrackerUiState,
    isSubmitting: Boolean,
    viewModel: TrackerViewModel,
    onSignOutClick: () -> Unit,
    pendingApkUpdate: ApkUpdateManifest? = null,
    onOpenPendingUpdate: () -> Unit = {}
) {
    val c = TrackerColors
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val isDarkTheme = isSystemInDarkTheme()
    val currentOnOpenPendingUpdate by rememberUpdatedState(onOpenPendingUpdate)

    val updateManager = remember(context) { WebBundleUpdateManager(context) }
    val bundleStateHolder = remember(updateManager) {
        mutableStateOf(WebWorkspaceBundleState(activeBundle = updateManager.resolveActiveBundle()))
    }
    val bundleState = bundleStateHolder.value
    val activeBundle = bundleState.activeBundle
    val reloadNonce = bundleState.reloadNonce
    val isWebReady = bundleState.isWebReady
    val useNativeFallback = bundleState.useNativeFallback

    // Native security & invoice dialog states (PIN / Fingerprint / Wipe All Data / PDF Invoice stay strictly native)
    var showUnlockDialog by remember { mutableStateOf(false) }
    var showLockSettingsDialog by remember { mutableStateOf(false) }
    var showWipeAllDataDialog by remember { mutableStateOf(false) }
    var wipeErrorText by remember { mutableStateOf<String?>(null) }
    var showInvoiceDialog by remember { mutableStateOf(false) }
    var invoiceMonthFilter by remember { mutableStateOf<YearMonthFilter?>(null) }
    var whatsappDeliveryProject by remember { mutableStateOf<TrackerProject?>(null) }
    var pendingOpenInvoiceAfterUnlock by remember { mutableStateOf(false) }
    var pendingOpenMonthlyInvoiceAfterUnlock by remember { mutableStateOf(false) }
    var showQuickUpdateDialog by remember { mutableStateOf(false) }

    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    // Background OTA check for newer cryptographically signed Cloudflare Pages bundle
    LaunchedEffect(updateManager, currentUser.uid) {
        val result = updateManager.checkAndDownloadUpdate()
        when (result) {
            is WebUpdateResult.Updated -> {
                val refreshed = updateManager.resolveActiveBundle()
                val live = bundleStateHolder.value
                if (!live.useNativeFallback &&
                    (refreshed.version != live.activeBundle.version || refreshed.source != live.activeBundle.source)
                ) {
                    bundleStateHolder.value = live.copy(
                        activeBundle = refreshed,
                        reloadNonce = live.reloadNonce + 1,
                        isWebReady = false
                    )
                    viewModel.showMessage("UI update v${refreshed.version} applied")
                }
            }
            is WebUpdateResult.UpToDate -> {
                Log.d(TAG, "Web bundle up to date: v${result.version}")
            }
            is WebUpdateResult.Skipped -> {
                Log.d(TAG, "Web bundle check skipped: ${result.reason}")
            }
            is WebUpdateResult.Failed -> {
                Log.w(TAG, "Web bundle update failed safely (keeping active version): ${result.reason}")
            }
        }
    }

    // Always reads live bundleStateHolder.value so activeBundle / reloadNonce can never be stale
    val handleBundleFailure: (ResolvedWebBundle, Int, String, Boolean) -> Unit = remember(updateManager, bundleStateHolder) {
        { failedBundle, failedNonce, reason, recreateWebView ->
            val live = bundleStateHolder.value
            val next = WebBundleFailureReducer.onFailure(
                current = live,
                failedBundle = failedBundle,
                failedNonce = failedNonce,
                recreateWebView = recreateWebView,
                rollbackDownloaded = { brokenVersion ->
                    Log.w(TAG, "WebView bundle failure ($reason) on DOWNLOADED v$brokenVersion; rolling back & blocking")
                    updateManager.rollbackCurrentBundle(brokenVersion)
                }
            )
            if (next !== live) {
                if (next.useNativeFallback) {
                    Log.w(TAG, "WebView bundle failure ($reason) on ${live.activeBundle.source} v${live.activeBundle.version}; switching to native fallback")
                }
                bundleStateHolder.value = next
            }
        }
    }

    // Boot Watchdog: capture the exact bundle & reloadNonce being watched so stale timeouts never roll back a newer bundle
    LaunchedEffect(activeBundle.version, activeBundle.source, reloadNonce, isWebReady, useNativeFallback) {
        val watchedBundle = activeBundle
        val watchedNonce = reloadNonce
        if (!useNativeFallback && !isWebReady) {
            delay(WebUpdateConfig.BOOT_WATCHDOG_TIMEOUT_MS)
            val live = bundleStateHolder.value
            if (!live.isWebReady && !live.useNativeFallback) {
                handleBundleFailure(watchedBundle, watchedNonce, "Boot watchdog timeout", false)
            }
        }
    }

    if (useNativeFallback) {
        TrackerHomeScreen(
            currentUser = currentUser,
            state = state,
            isSubmitting = isSubmitting,
            viewModel = viewModel,
            onSignOutClick = onSignOutClick,
            pendingApkUpdate = pendingApkUpdate,
            onOpenPendingUpdate = onOpenPendingUpdate
        )
        return
    }

    val notifyWebAction: (String) -> Unit = remember {
        { eventName ->
            val quoted = JSONObject.quote(eventName)
            webViewRef.value?.evaluateJavascript(
                "window.__SAMYGRAPHER__ && window.__SAMYGRAPHER__.onNativeEvent($quoted);",
                null
            )
        }
    }

    var hasOpenWebModal by remember { mutableStateOf(false) }

    val bridge = remember(viewModel, currentUser.uid, bundleStateHolder) {
        SamygrapherWebBridge(
            viewModel = viewModel,
            onAppReadyCallback = {
                val live = bundleStateHolder.value
                if (!live.isWebReady) {
                    bundleStateHolder.value = live.copy(isWebReady = true)
                }
            },
            onOpenUnlockDialog = { showUnlockDialog = true },
            onOpenLockSettingsDialog = { showLockSettingsDialog = true },
            onOpenWipeAllDataDialog = {
                wipeErrorText = null
                showWipeAllDataDialog = true
            },
            onOpenInvoiceDialog = {
                val liveState = viewModel.uiState.value
                if (!liveState.isDateRangeActive) {
                    viewModel.showMessage("Invoice banane ke liye pehle valid Start Date aur End Date select karein.")
                } else if (!liveState.amountsUnlocked) {
                    invoiceMonthFilter = null
                    pendingOpenInvoiceAfterUnlock = true
                    pendingOpenMonthlyInvoiceAfterUnlock = false
                    viewModel.showMessage("Invoice dekhne ke liye pehle amounts unlock karein.")
                    showUnlockDialog = true
                } else {
                    invoiceMonthFilter = null
                    showInvoiceDialog = true
                }
            },
            onOpenMonthlyInvoiceDialog = {
                val liveState = viewModel.uiState.value
                val targetMonth = liveState.selectedMonthFilter ?: liveState.currentCalendarMonth
                if (!liveState.amountsUnlocked) {
                    invoiceMonthFilter = targetMonth
                    pendingOpenMonthlyInvoiceAfterUnlock = true
                    pendingOpenInvoiceAfterUnlock = false
                    viewModel.showMessage("Monthly invoice dekhne ke liye pehle amounts unlock karein.")
                    showUnlockDialog = true
                } else {
                    invoiceMonthFilter = targetMonth
                    showInvoiceDialog = true
                }
            },
            onOpenQuickUpdate = { showQuickUpdateDialog = true },
            onOpenWhatsAppDelivery = { projectId ->
                val target = viewModel.uiState.value.projects.firstOrNull { it.id == projectId }
                if (target != null) {
                    whatsappDeliveryProject = target
                } else {
                    viewModel.showMessage("Selected project nahi mila.")
                }
            },
            onOpenApkUpdate = { currentOnOpenPendingUpdate() },
            onCopyToClipboard = { json -> clipboardManager.setText(AnnotatedString(json)) },
            onSignOutClick = onSignOutClick,
            onActionCompleted = notifyWebAction,
            onModalOpenChanged = { isOpen -> hasOpenWebModal = isOpen }
        )
    }

    val lastPushedStateJson = remember(bundleState.webViewInstanceKey, reloadNonce) {
        mutableStateOf<String?>(null)
    }

    // Serialize UI state off the main thread and push into WebView reactively (skipping identical payloads)
    LaunchedEffect(
        state,
        isDarkTheme,
        isSubmitting,
        isWebReady,
        activeBundle.version,
        activeBundle.source,
        pendingApkUpdate
    ) {
        if (!isWebReady) return@LaunchedEffect
        val json = withContext(Dispatchers.Default) {
            WebStateSerializer.buildStateJson(
                state = state,
                user = currentUser,
                isDarkTheme = isDarkTheme,
                isSubmitting = isSubmitting,
                bundleVersion = activeBundle.version,
                bundleSource = activeBundle.source.name,
                pendingApkUpdate = pendingApkUpdate
            )
        }
        if (lastPushedStateJson.value == json) return@LaunchedEffect
        lastPushedStateJson.value = json
        webViewRef.value?.evaluateJavascript(
            "window.__SAMYGRAPHER__ && window.__SAMYGRAPHER__.render($json);",
            null
        )
    }

    // Close open WebView modals/menus on Android Back press; let system Back work normally when none are open
    BackHandler(enabled = hasOpenWebModal && !showUnlockDialog && !showLockSettingsDialog && !showWipeAllDataDialog && !showInvoiceDialog && !showQuickUpdateDialog && whatsappDeliveryProject == null) {
        val wv = webViewRef.value
        if (wv != null && isWebReady) {
            wv.evaluateJavascript("window.__SAMYGRAPHER__ && window.__SAMYGRAPHER__.handleBack();", null)
        }
        hasOpenWebModal = false
    }

    // Keep WebView asset loader synchronized with activeBundle
    val assetLoader = remember(context, activeBundle) {
        buildAssetLoader(context, activeBundle)
    }
    val currentAssetLoader by rememberUpdatedState(assetLoader)
    val currentFailureHandler by rememberUpdatedState(handleBundleFailure)

    DisposableEffect(bundleState.webViewInstanceKey) {
        onDispose {
            webViewRef.value?.let { wv ->
                wv.stopLoading()
                wv.removeJavascriptInterface("SamygrapherNative")
                wv.destroy()
            }
            webViewRef.value = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.pageBackground)
            .imePadding()
            .testTag("samygrapher_web_workspace")
    ) {
        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            key(bundleState.webViewInstanceKey) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val initialLive = bundleStateHolder.value
                    val initialTag = "${initialLive.activeBundle.source.name}:${initialLive.activeBundle.version}:${initialLive.reloadNonce}"
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        overScrollMode = WebView.OVER_SCROLL_NEVER

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                            databaseEnabled = false
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            builtInZoomControls = false
                            displayZoomControls = false
                            setSupportZoom(false)
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }

                        addJavascriptInterface(bridge, "SamygrapherNative")

                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val uri = request?.url ?: return null
                                if (uri.host.equals(WebUpdateConfig.VIRTUAL_HOST, ignoreCase = true)) {
                                    return currentAssetLoader.shouldInterceptRequest(uri)
                                }
                                // Allow HTTPS avatar images (Google profile photos) to load normally
                                if (uri.scheme.equals("https", ignoreCase = true) &&
                                    uri.host?.endsWith("googleusercontent.com", ignoreCase = true) == true
                                ) {
                                    return null
                                }
                                return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), null)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val uri = request?.url ?: return true
                                // Restrict in-WebView navigation strictly to the local virtual bundle origin
                                return !uri.host.equals(WebUpdateConfig.VIRTUAL_HOST, ignoreCase = true)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        error?.description?.toString().orEmpty()
                                    } else {
                                        "Main frame load error"
                                    }
                                    val live = bundleStateHolder.value
                                    currentFailureHandler(live.activeBundle, live.reloadNonce, desc, false)
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                if (request?.isForMainFrame == true &&
                                    request.url?.host.equals(WebUpdateConfig.VIRTUAL_HOST, ignoreCase = true) &&
                                    (errorResponse?.statusCode ?: 200) >= 400
                                ) {
                                    val live = bundleStateHolder.value
                                    currentFailureHandler(
                                        live.activeBundle,
                                        live.reloadNonce,
                                        "HTTP ${errorResponse?.statusCode}",
                                        false
                                    )
                                }
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                val live = bundleStateHolder.value
                                currentFailureHandler(
                                    live.activeBundle,
                                    live.reloadNonce,
                                    "WebView renderer crashed",
                                    true
                                )
                                return true
                            }
                        }

                        tag = initialTag
                        webViewRef.value = this
                        loadUrl(initialLive.activeBundle.entryUrl)
                    }
                },
                update = { wv ->
                    val targetTag = "${activeBundle.source.name}:${activeBundle.version}:$reloadNonce"
                    if (wv.tag != targetTag) {
                        wv.tag = targetTag
                        if (bundleStateHolder.value.isWebReady) {
                            bundleStateHolder.value = bundleStateHolder.value.copy(isWebReady = false)
                        }
                        wv.clearCache(true)
                        wv.loadUrl(activeBundle.entryUrl)
                    }
                }
            )
        }
        }
    }

    // Native Security Dialogs (Fingerprint / SHA-256 PIN / Two-Step Wipe All Data)
    if (showUnlockDialog) {
        UnlockAmountsDialog(
            settings = state.privacySettings,
            onUnlocked = {
                viewModel.unlockAmounts()
                showUnlockDialog = false
                val liveState = viewModel.uiState.value
                if (pendingOpenMonthlyInvoiceAfterUnlock) {
                    pendingOpenMonthlyInvoiceAfterUnlock = false
                    pendingOpenInvoiceAfterUnlock = false
                    invoiceMonthFilter = invoiceMonthFilter ?: liveState.selectedMonthFilter ?: liveState.currentCalendarMonth
                    showInvoiceDialog = true
                } else if (pendingOpenInvoiceAfterUnlock && liveState.isDateRangeActive) {
                    pendingOpenInvoiceAfterUnlock = false
                    invoiceMonthFilter = null
                    showInvoiceDialog = true
                } else {
                    pendingOpenInvoiceAfterUnlock = false
                    pendingOpenMonthlyInvoiceAfterUnlock = false
                }
            },
            onSetInitialPinAndUnlock = { pinHash ->
                viewModel.savePrivacySettings(
                    pinHash = pinHash,
                    biometricEnabled = state.privacySettings.biometricEnabled,
                    autoLockSeconds = state.privacySettings.autoLockSeconds
                ) {
                    viewModel.unlockAmounts()
                    showUnlockDialog = false
                    val liveState = viewModel.uiState.value
                    if (pendingOpenMonthlyInvoiceAfterUnlock) {
                        pendingOpenMonthlyInvoiceAfterUnlock = false
                        pendingOpenInvoiceAfterUnlock = false
                        invoiceMonthFilter = invoiceMonthFilter ?: liveState.selectedMonthFilter ?: liveState.currentCalendarMonth
                        showInvoiceDialog = true
                    } else if (pendingOpenInvoiceAfterUnlock && liveState.isDateRangeActive) {
                        pendingOpenInvoiceAfterUnlock = false
                        invoiceMonthFilter = null
                        showInvoiceDialog = true
                    } else {
                        pendingOpenInvoiceAfterUnlock = false
                        pendingOpenMonthlyInvoiceAfterUnlock = false
                    }
                }
            },
            onOpenSettings = {
                showUnlockDialog = false
                pendingOpenInvoiceAfterUnlock = false
                pendingOpenMonthlyInvoiceAfterUnlock = false
                showLockSettingsDialog = true
            },
            onDismiss = {
                showUnlockDialog = false
                pendingOpenInvoiceAfterUnlock = false
                pendingOpenMonthlyInvoiceAfterUnlock = false
            }
        )
    }

    if (showLockSettingsDialog) {
        LockSettingsDialog(
            settings = state.privacySettings,
            isSubmitting = isSubmitting,
            onSaveSettings = { pinHash, biometricEnabled, autoLockSeconds ->
                viewModel.savePrivacySettings(pinHash, biometricEnabled, autoLockSeconds) {
                    showLockSettingsDialog = false
                }
            },
            onDismiss = { showLockSettingsDialog = false }
        )
    }

    if (showWipeAllDataDialog) {
        WipeAllDataDialog(
            settings = state.privacySettings,
            isSubmitting = isSubmitting,
            externalError = wipeErrorText,
            onClearExternalError = { wipeErrorText = null },
            onOpenLockSettings = {
                showWipeAllDataDialog = false
                wipeErrorText = null
                showLockSettingsDialog = true
            },
            onConfirmWipe = {
                viewModel.wipeAllUserData(
                    authVerified = true,
                    onDone = {
                        showWipeAllDataDialog = false
                        wipeErrorText = null
                        notifyWebAction("data_wiped")
                    },
                    onError = { err ->
                        wipeErrorText = err
                    }
                )
            },
            onDismiss = {
                showWipeAllDataDialog = false
                wipeErrorText = null
            }
        )
    }

    if (showInvoiceDialog && (invoiceMonthFilter != null || state.isDateRangeActive)) {
        InvoiceDialog(
            projects = state.projects,
            shoots = state.shoots,
            payments = state.payments,
            dashboard = state.dashboard,
            startDateIso = invoiceMonthFilter?.startDateIso() ?: state.dateRangeStart,
            endDateIso = invoiceMonthFilter?.endDateIso() ?: state.dateRangeEnd,
            monthlyFilter = invoiceMonthFilter,
            onShowMessage = { msg -> viewModel.showMessage(msg) },
            onDismiss = {
                showInvoiceDialog = false
                invoiceMonthFilter = null
            }
        )
    }

    if (showQuickUpdateDialog) {
        QuickUpdateDialog(
            projects = state.projects,
            isSubmitting = isSubmitting,
            onApplyUpdates = { entries, onDone ->
                viewModel.applyQuickBatchUpdates(entries) {
                    onDone()
                }
            },
            onDismiss = { showQuickUpdateDialog = false }
        )
    }

    whatsappDeliveryProject?.let { targetProject ->
        WhatsAppDeliveryDialog(
            project = targetProject,
            onShowMessage = { msg -> viewModel.showMessage(msg) },
            onDismiss = { whatsappDeliveryProject = null }
        )
    }
}

private fun buildAssetLoader(
    context: android.content.Context,
    bundle: ResolvedWebBundle
): WebViewAssetLoader {
    val builder = WebViewAssetLoader.Builder()
        .setDomain(WebUpdateConfig.VIRTUAL_HOST)
    if (bundle.source == BundleSource.DOWNLOADED && bundle.directory != null && bundle.directory.isDirectory) {
        builder.addPathHandler(
            WebUpdateConfig.VIRTUAL_BUNDLE_PREFIX,
            WebViewAssetLoader.InternalStoragePathHandler(context, bundle.directory)
        )
    } else {
        builder.addPathHandler(
            WebUpdateConfig.VIRTUAL_BUNDLE_PREFIX,
            object : WebViewAssetLoader.PathHandler {
                private val assetsHandler = WebViewAssetLoader.AssetsPathHandler(context)
                override fun handle(path: String): WebResourceResponse? {
                    val clean = path.trimStart('/')
                    return assetsHandler.handle("${WebUpdateConfig.BUNDLED_ASSET_DIR}/$clean")
                }
            }
        )
    }
    return builder.build()
}
