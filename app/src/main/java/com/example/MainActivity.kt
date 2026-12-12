package com.example

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.apkupdate.ApkDownloadResult
import com.example.apkupdate.ApkUpdateCheckResult
import com.example.apkupdate.ApkUpdateConfig
import com.example.apkupdate.ApkUpdateManager
import com.example.apkupdate.ApkUpdateManifest
import com.example.auth.authStateFlow
import com.example.auth.signOutUser
import com.example.data.TrackerRepository
import com.example.ui.components.ApkUpdateDialog
import com.example.ui.components.ApkUpdateDialogState
import com.example.ui.components.TrackerCard
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.SamygrapherWorkspaceScreen
import com.example.ui.theme.SamygrapherTheme
import com.example.ui.theme.TrackerColors
import com.example.viewmodel.TrackerViewModel
import com.google.firebase.Firebase
import com.google.firebase.appdistribution.FirebaseAppDistribution
import com.google.firebase.appdistribution.FirebaseAppDistributionException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.persistentCacheSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        setContent {
            val darkTheme = isSystemInDarkTheme()
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                onDispose {}
            }
            SamygrapherTheme(darkTheme = darkTheme) {
                AppNavigation()
            }
        }
    }

    companion object {
        private const val APP_DIST_PREFS = "firebase_app_distribution_prefs"
        private const val KEY_SIGN_IN_DISMISSED_VERSION = "sign_in_dismissed_version_code"
        private val hasCheckedAppDistributionThisSession = AtomicBoolean(false)
        internal val hasCheckedSignedApkOtaThisSession = AtomicBoolean(false)

        /**
         * Triggers Firebase App Distribution OTA update check safely:
         * - Runs at most once per app process session (prevents re-triggering on activity recreation or browser return).
         * - Runs only AFTER SAMYGRAPHER Google Sign-In finishes and MainActivity is settled in RESUMED state,
         *   preventing TesterSignInManager collisions with AuthScreen / CredentialManager.
         * - If the user previously canceled tester sign-in on this build, avoids re-opening the sign-in flow
         *   until a newer APK version is installed; signed-in testers always get automatic update popups.
         */
        internal fun checkForAppDistributionUpdateSafely(context: Context) {
            if (!hasCheckedAppDistributionThisSession.compareAndSet(false, true)) return
            runCatching {
                val appDistribution = FirebaseAppDistribution.getInstance()
                val prefs = context.applicationContext.getSharedPreferences(APP_DIST_PREFS, Context.MODE_PRIVATE)
                val isTesterSignedIn = appDistribution.isTesterSignedIn
                val dismissedVersion = prefs.getInt(KEY_SIGN_IN_DISMISSED_VERSION, -1)

                if (!isTesterSignedIn && dismissedVersion == BuildConfig.VERSION_CODE) {
                    return
                }

                appDistribution.updateIfNewReleaseAvailable()
                    .addOnFailureListener { ex ->
                        val fadEx = ex as? FirebaseAppDistributionException
                        if (fadEx?.errorCode == FirebaseAppDistributionException.Status.AUTHENTICATION_CANCELED) {
                            prefs.edit()
                                .putInt(KEY_SIGN_IN_DISMISSED_VERSION, BuildConfig.VERSION_CODE)
                                .apply()
                        }
                    }
            }
        }
    }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val authFlow = remember(auth) { auth.authStateFlow() }
    val currentUser by authFlow.collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = { /* AuthStateListener reactively updates currentUser */ })
    } else {
        key(user.uid) {
            TrackerWorkspace(currentUser = user)
        }
    }
}

@Composable
fun TrackerWorkspace(currentUser: FirebaseUser) {
    val c = TrackerColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: TrackerViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                // Enable persistent local disk cache for instant cold-start loading & smooth offline responsiveness
                runCatching {
                    db.firestoreSettings = firestoreSettings {
                        setLocalCacheSettings(persistentCacheSettings {})
                    }
                }
                TrackerViewModel(
                    repository = TrackerRepository(db),
                    currentUserId = currentUser.uid,
                    initialUser = currentUser
                )
            }
        }
    )

    // Auto-hide amounts on background and auto-switch dashboard month when a new calendar month starts
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                viewModel.lockAmounts()
            } else if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshCalendarMonthIfNeeded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isSubmitting by viewModel.isSubmitting.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    val apkUpdateManager = remember(context) { ApkUpdateManager(context) }
    var pendingApkUpdate by remember(apkUpdateManager) { mutableStateOf<ApkUpdateManifest?>(apkUpdateManager.getPendingUpdate()) }
    var apkUpdateDialogState by remember { mutableStateOf<ApkUpdateDialogState>(ApkUpdateDialogState.Hidden) }
    var activeDownloadJob by remember { mutableStateOf<Job?>(null) }

    var activeUpdateCheckJob by remember { mutableStateOf<Job?>(null) }
    var hasCompletedInitialUpdateCheck by remember(currentUser.uid) { mutableStateOf(false) }
    var wasBackgrounded by remember(currentUser.uid) { mutableStateOf(false) }

    val handleUpdateCheckResult: (ApkUpdateCheckResult) -> Unit = { check ->
        when (check) {
            is ApkUpdateCheckResult.UpdateAvailable -> {
                hasCompletedInitialUpdateCheck = true
                pendingApkUpdate = check.manifest
                if (apkUpdateDialogState is ApkUpdateDialogState.Hidden) {
                    apkUpdateDialogState = ApkUpdateDialogState.Available(check.manifest)
                }
            }
            is ApkUpdateCheckResult.UpToDate -> {
                hasCompletedInitialUpdateCheck = true
                pendingApkUpdate = null
            }
            is ApkUpdateCheckResult.Skipped -> {
                val isTransientSkip = check.reason == "Device is offline." ||
                    check.reason == "Foreground update check throttled."
                if (!isTransientSkip) {
                    hasCompletedInitialUpdateCheck = true
                }
                pendingApkUpdate = check.pendingManifest ?: apkUpdateManager.getPendingUpdate()
            }
            is ApkUpdateCheckResult.Failed -> {
                // Keep any valid persisted pending update visible and allow retry on next resume
                pendingApkUpdate = apkUpdateManager.getPendingUpdate()
            }
        }
    }

    val triggerUpdateCheck: (Boolean, Long) -> Unit = { isColdStart, throttleIntervalMs ->
        if (
            !uiState.isLoading &&
            apkUpdateDialogState is ApkUpdateDialogState.Hidden &&
            activeDownloadJob?.isActive != true &&
            activeUpdateCheckJob?.isActive != true
        ) {
            activeUpdateCheckJob = scope.launch {
                val result = apkUpdateManager.checkForUpdateIfDue(
                    isColdStart = isColdStart,
                    throttleIntervalMs = throttleIntervalMs
                )
                handleUpdateCheckResult(result)
            }
        }
    }

    val openPendingUpdateDetails: () -> Unit = {
        val pending = pendingApkUpdate ?: apkUpdateManager.getPendingUpdate()
        if (pending != null) {
            pendingApkUpdate = pending
            if (apkUpdateDialogState is ApkUpdateDialogState.Hidden) {
                apkUpdateDialogState = ApkUpdateDialogState.Available(pending)
            }
        }
    }

    // Lifecycle-driven GitHub latest.json check:
    // 1. On ON_STOP, mark app as backgrounded so reopening from launcher/recent apps (including Android 12+
    //    back-to-home) checks promptly instead of waiting 15 minutes.
    // 2. On ON_RESUME, refresh persisted pending update, handle Install-unknown-apps return, and trigger
    //    either the initial cold-start check (if not yet completed) or a throttled resume check.
    DisposableEffect(lifecycleOwner, apkUpdateManager, uiState.isLoading) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                wasBackgrounded = true
            } else if (event == Lifecycle.Event.ON_RESUME) {
                pendingApkUpdate = apkUpdateManager.getPendingUpdate()
                val pendingPerm = apkUpdateDialogState as? ApkUpdateDialogState.PermissionRequired
                if (pendingPerm != null && ApkUpdateManager.canInstallPackages(context)) {
                    apkUpdateDialogState = ApkUpdateDialogState.ReadyToInstall(
                        manifest = pendingPerm.manifest,
                        verifiedApkFile = pendingPerm.verifiedApkFile
                    )
                } else if (!uiState.isLoading) {
                    if (!hasCompletedInitialUpdateCheck) {
                        triggerUpdateCheck(true, ApkUpdateConfig.FOREGROUND_CHECK_THROTTLE_MS)
                    } else if (wasBackgrounded) {
                        wasBackgrounded = false
                        triggerUpdateCheck(false, ApkUpdateConfig.BACKGROUND_RETURN_THROTTLE_MS)
                    } else {
                        triggerUpdateCheck(false, ApkUpdateConfig.FOREGROUND_CHECK_THROTTLE_MS)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Check GitHub latest.json APK release manifest silently after initial sign-in & load settle.
    // If the activity is temporarily paused during settle, ON_RESUME above will run the cold-start check immediately.
    LaunchedEffect(currentUser.uid, uiState.isLoading) {
        if (!uiState.isLoading && !hasCompletedInitialUpdateCheck) {
            delay(500L)
            if (
                !hasCompletedInitialUpdateCheck &&
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) {
                triggerUpdateCheck(true, ApkUpdateConfig.FOREGROUND_CHECK_THROTTLE_MS)
            }
        }
    }

    val performSignOut: () -> Unit = remember(viewModel, credentialManager, scope) {
        {
            viewModel.lockAmounts()
            signOutUser(credentialManager = credentialManager, scope = scope)
        }
    }

    Scaffold(
        containerColor = c.pageBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = c.snackbarBg,
                    contentColor = c.snackbarContent,
                    actionColor = c.orangePrimary
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.pageBackground)
                .padding(innerPadding)
        ) {
            when {
                uiState.isLoading -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = c.orangePrimary)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "SAMYGRAPHER load ho raha hai...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.inkSecondary
                        )
                    }
                }

                uiState.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        TrackerCard(modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp)) {
                            Text(
                                text = "Cloud Sync Issue",
                                style = MaterialTheme.typography.titleLarge,
                                color = c.inkPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = uiState.errorMessage ?: "Firestore se connect nahi ho paya.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.inkSecondary
                            )
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = performSignOut,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.orangePrimary,
                                    contentColor = Color.White
                                )
                            ) {
                                Text("Sign Out & Retry")
                            }
                        }
                    }
                }

                else -> {
                    SamygrapherWorkspaceScreen(
                        currentUser = currentUser,
                        state = uiState,
                        isSubmitting = isSubmitting,
                        viewModel = viewModel,
                        onSignOutClick = performSignOut,
                        pendingApkUpdate = pendingApkUpdate,
                        onOpenPendingUpdate = openPendingUpdateDetails
                    )
                }
            }

            ApkUpdateDialog(
                state = apkUpdateDialogState,
                onStartDownload = { manifest ->
                    if (activeDownloadJob?.isActive == true) return@ApkUpdateDialog
                    apkUpdateDialogState = ApkUpdateDialogState.Downloading(
                        manifest = manifest,
                        downloadedBytes = 0L,
                        totalBytes = manifest.apkSize
                    )
                    activeDownloadJob = scope.launch {
                        val result = apkUpdateManager.downloadAndVerifyApk(
                            manifest = manifest,
                            onProgress = { downloaded, total ->
                                scope.launch {
                                    val current = apkUpdateDialogState
                                    if (current is ApkUpdateDialogState.Downloading &&
                                        current.manifest.versionCode == manifest.versionCode
                                    ) {
                                        apkUpdateDialogState = current.copy(
                                            downloadedBytes = downloaded,
                                            totalBytes = total
                                        )
                                    }
                                }
                            }
                        )
                        when (result) {
                            is ApkDownloadResult.ReadyToInstall -> {
                                if (ApkUpdateManager.canInstallPackages(context)) {
                                    apkUpdateDialogState = ApkUpdateDialogState.ReadyToInstall(
                                        result.manifest,
                                        result.apkFile
                                    )
                                    // Immediately hand off to the official Android package installer after verification
                                    apkUpdateManager.verifyReadyForInstall(result.apkFile, result.manifest)
                                        .onSuccess { confirmedFile ->
                                            ApkUpdateManager.launchSafeInstaller(context, confirmedFile)
                                                .onFailure { err ->
                                                    apkUpdateDialogState = ApkUpdateDialogState.Error(
                                                        manifest = result.manifest,
                                                        message = err.localizedMessage
                                                            ?: "Installer start nahi ho saka. Aapka current app surakshit hai."
                                                    )
                                                }
                                        }
                                        .onFailure { err ->
                                            apkUpdateDialogState = ApkUpdateDialogState.Error(
                                                manifest = result.manifest,
                                                message = err.localizedMessage
                                                    ?: "Update verification failed before installation. Existing app remains safe."
                                            )
                                        }
                                } else {
                                    apkUpdateDialogState = ApkUpdateDialogState.PermissionRequired(
                                        result.manifest,
                                        result.apkFile
                                    )
                                }
                            }
                            is ApkDownloadResult.Failed -> {
                                apkUpdateDialogState = ApkUpdateDialogState.Error(manifest, result.reason)
                            }
                        }
                    }
                },
                onOpenInstallPermissionSettings = {
                    runCatching {
                        context.startActivity(ApkUpdateManager.buildUnknownSourcesSettingsIntent(context))
                    }.onFailure {
                        viewModel.showMessage("Android Settings mein 'Install unknown apps' enable karein.")
                    }
                },
                onInstallVerifiedApk = { manifest, verifiedFile ->
                    if (!ApkUpdateManager.canInstallPackages(context)) {
                        apkUpdateDialogState = ApkUpdateDialogState.PermissionRequired(manifest, verifiedFile)
                    } else {
                        scope.launch {
                            apkUpdateManager.verifyReadyForInstall(verifiedFile, manifest)
                                .fold(
                                    onSuccess = { confirmedFile ->
                                        ApkUpdateManager.launchSafeInstaller(context, confirmedFile)
                                            .onSuccess { apkUpdateDialogState = ApkUpdateDialogState.Hidden }
                                            .onFailure { err ->
                                                apkUpdateDialogState = ApkUpdateDialogState.Error(
                                                    manifest = manifest,
                                                    message = err.localizedMessage
                                                        ?: "Installer start nahi ho saka. Aapka current app surakshit hai."
                                                )
                                            }
                                    },
                                    onFailure = { err ->
                                        apkUpdateDialogState = ApkUpdateDialogState.Error(
                                            manifest = manifest,
                                            message = err.localizedMessage
                                                ?: "Update verification failed before installation. Existing app remains safe."
                                        )
                                    }
                                )
                        }
                    }
                },
                onDismiss = {
                    val dismissedVersion = when (val current = apkUpdateDialogState) {
                        is ApkUpdateDialogState.Available -> current.manifest.versionCode
                        is ApkUpdateDialogState.PermissionRequired -> current.manifest.versionCode
                        is ApkUpdateDialogState.ReadyToInstall -> current.manifest.versionCode
                        is ApkUpdateDialogState.Error -> null
                        is ApkUpdateDialogState.Downloading -> null
                        ApkUpdateDialogState.Hidden -> null
                    }
                    if (dismissedVersion != null) {
                        apkUpdateManager.dismissUpdate(dismissedVersion)
                    }
                    apkUpdateDialogState = ApkUpdateDialogState.Hidden
                }
            )
        }
    }
}
