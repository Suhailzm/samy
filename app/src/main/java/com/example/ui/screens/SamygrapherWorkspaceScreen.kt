package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.accounts.*
import com.example.apkupdate.ApkUpdateManifest
import com.example.data.*
import com.example.ui.accounts.SulokEditingAccountsScreen
import com.example.ui.accounts.SulokPaymentsScreen
import com.example.ui.accounts.SulokProjectHistoryScreen
import com.example.ui.accounts.SulokReportsScreen
import com.example.ui.components.*
import com.example.ui.quickupdate.QuickUpdateDialog
import com.example.ui.theme.TrackerColors
import com.example.ui.whatsapp.WhatsAppDeliveryDialog
import com.example.viewmodel.TrackerUiState
import com.example.viewmodel.TrackerViewModel
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch

/**
 * All 7 Navigation Drawer destinations in SAMYGRAPHER.
 * Only the 4 primary destinations appear in the compact Bottom Navigation Bar so
 * the interface stays clean, fast, and uncluttered.
 */
enum class AppDestination(
    val title: String,
    val shortLabel: String,
    val icon: ImageVector,
    val showInBottomBar: Boolean
) {
    DASHBOARD("Dashboard", "Home", Icons.Default.Dashboard, true),
    PROJECTS("Projects", "Projects", Icons.Default.MovieCreation, true),
    EDITING_ACCOUNTS("Sulok Editing Accounts", "Accounts", Icons.Default.AccountBalanceWallet, true),
    PAYMENTS("Payments", "Payments", Icons.Default.Payments, false),
    REPORTS("Reports", "Reports", Icons.Default.PictureAsPdf, true),
    HISTORY("History", "History", Icons.Default.History, false),
    SETTINGS("Settings", "Settings", Icons.Default.Settings, false);

    companion object {
        val bottomBarItems: List<AppDestination> = entries.filter { it.showInBottomBar }
    }
}

private const val WORKSPACE_PAGE_SIZE = 25

/**
 * Modern Native Jetpack Compose Workspace for SAMYGRAPHER:
 * - Three-line menu / ModalNavigationDrawer (7 destinations)
 * - Compact 4-item Material 3 Bottom NavigationBar (Dashboard, Projects, Accounts, Reports)
 * - Smooth AnimatedContent screen transitions + BackHandler support
 * - Preserves 100% of existing SAMYGRAPHER features (WhatsApp Delivery, Voice Quick Update,
 *   Undo / Pichhla step, PIN & Fingerprint Lock, Shoot Separation, Classic Invoice,
 *   Backup & Restore, Wipe All Data, Persistent APK Update Icon & Dialog, Firebase Auth/Firestore).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SamygrapherWorkspaceScreen(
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
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    var currentDestination by remember { mutableStateOf(AppDestination.DASHBOARD) }
    var sulokSelectedPeriod by remember {
        mutableStateOf<SulokPeriodSelection>(SulokPeriodSelection.Quick(SulokQuickDateFilter.THIS_MONTH))
    }
    var reportsInitialPeriod by remember {
        mutableStateOf<SulokPeriodSelection>(SulokPeriodSelection.Quick(SulokQuickDateFilter.THIS_MONTH))
    }

    // Persistent Payment Audit Trail store
    val auditStore = remember(context) { PaymentAuditLogStore(context) }
    var paymentAuditEntries by remember(auditStore) { mutableStateOf(auditStore.getEntries()) }

    // Preserved Modal / Dialog States
    var editingProject by remember { mutableStateOf<TrackerProject?>(null) }
    var showProjectForm by remember { mutableStateOf(false) }
    var pendingWorkflowTransition by remember { mutableStateOf<WorkflowTransitionRequest?>(null) }

    var editingShoot by remember { mutableStateOf<TrackerShoot?>(null) }
    var showShootForm by remember { mutableStateOf(false) }

    var editingPayment by remember { mutableStateOf<TrackerPayment?>(null) }
    var defaultPaymentCategory by remember { mutableStateOf(PaymentCategory.EDITING) }
    var showPaymentForm by remember { mutableStateOf(false) }

    var showBackupRestoreDialog by remember { mutableStateOf(false) }
    var showWipeAllDataDialog by remember { mutableStateOf(false) }
    var wipeErrorText by remember { mutableStateOf<String?>(null) }
    var showUnlockDialog by remember { mutableStateOf(false) }
    var showLockSettingsDialog by remember { mutableStateOf(false) }
    var showInvoiceDialog by remember { mutableStateOf(false) }
    var invoiceMonthFilter by remember { mutableStateOf<YearMonthFilter?>(null) }
    var pendingInvoiceAfterUnlock by remember { mutableStateOf(false) }
    var showQuickUpdateDialog by remember { mutableStateOf(false) }
    var whatsappDeliveryProject by remember { mutableStateOf<TrackerProject?>(null) }

    var pendingDeleteProject by remember { mutableStateOf<TrackerProject?>(null) }
    var pendingDeleteShoot by remember { mutableStateOf<TrackerShoot?>(null) }
    var pendingDeletePayment by remember { mutableStateOf<TrackerPayment?>(null) }

    // BackHandler: close drawer first, or navigate back to Dashboard from secondary destinations
    BackHandler(enabled = drawerState.isOpen || currentDestination != AppDestination.DASHBOARD) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            currentDestination = AppDestination.DASHBOARD
        }
    }

    val avatarRequest = remember(currentUser.photoUrl, context) {
        currentUser.photoUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(true)
                .size(128)
                .build()
        }
    }

    val handleEyeClick: () -> Unit = {
        if (state.amountsUnlocked) {
            viewModel.lockAmounts()
            viewModel.showMessage("Amounts hide ho gaye")
        } else {
            showUnlockDialog = true
        }
    }

    val handleAmountTap: () -> Unit = {
        if (!state.amountsUnlocked) showUnlockDialog = true
        else viewModel.recordUserActivity()
    }

    val openDestination: (AppDestination) -> Unit = { dest ->
        viewModel.recordUserActivity()
        currentDestination = dest
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = c.cardSurface,
                drawerContentColor = c.inkPrimary,
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .testTag("studio_navigation_drawer")
            ) {
                // Drawer Header
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.orangeSoftBg)
                        .padding(horizontal = 18.dp, vertical = 20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(c.orangePrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            if (avatarRequest != null) {
                                AsyncImage(
                                    model = avatarRequest,
                                    contentDescription = "Profile photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    text = (currentUser.displayName?.firstOrNull() ?: 'S').uppercase(),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SAMYGRAPHER",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.6.sp
                                ),
                                color = c.inkPrimary
                            )
                            Text(
                                text = currentUser.displayName?.ifBlank { null }
                                    ?: currentUser.email
                                    ?: "Studio Workspace",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // All 7 Drawer Destinations
                AppDestination.entries.forEach { dest ->
                    val selected = currentDestination == dest
                    NavigationDrawerItem(
                        label = {
                            Text(
                                text = dest.title,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        selected = selected,
                        onClick = { openDestination(dest) },
                        icon = {
                            Icon(
                                imageVector = dest.icon,
                                contentDescription = dest.title
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = c.orangeSoftBg,
                            selectedIconColor = c.orangePrimary,
                            selectedTextColor = c.orangePrimary,
                            unselectedContainerColor = Color.Transparent,
                            unselectedIconColor = c.inkSecondary,
                            unselectedTextColor = c.inkPrimary
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .testTag("drawer_item_${dest.name.lowercase()}")
                    )
                }

                Spacer(Modifier.weight(1f))
                HorizontalDivider(color = c.cardBorder)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.inkMuted
                    )
                    TextButton(
                        onClick = {
                            scope.launch { drawerState.close() }
                            onSignOutClick()
                        },
                        modifier = Modifier.testTag("drawer_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Sign out",
                            tint = c.dangerRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Sign Out", color = c.dangerRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) {
        Scaffold(
            containerColor = c.pageBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Surface(
                    color = c.cardSurface,
                    shadowElevation = 1.dp,
                    border = BorderStroke(0.5.dp, c.cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(
                                onClick = { scope.launch { drawerState.open() } },
                                modifier = Modifier.testTag("top_menu_drawer_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = "Open Navigation Menu",
                                    tint = c.inkPrimary
                                )
                            }
                            Column(modifier = Modifier.padding(start = 2.dp)) {
                                Text(
                                    text = currentDestination.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = c.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (currentDestination == AppDestination.DASHBOARD) {
                                    Text(
                                        text = "SAMYGRAPHER Studio",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.inkMuted
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Persistent Pending APK Update Icon with Red Dot Badge (100% Preserved)
                            if (pendingApkUpdate != null) {
                                IconButton(
                                    onClick = onOpenPendingUpdate,
                                    modifier = Modifier.testTag("persistent_update_icon_button")
                                ) {
                                    BadgedBox(
                                        badge = {
                                            Badge(containerColor = c.dangerRed)
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SystemUpdate,
                                            contentDescription = "App Update Available",
                                            tint = c.orangePrimary
                                        )
                                    }
                                }
                            }

                            // Quick Voice Update Shortcut
                            IconButton(
                                onClick = {
                                    viewModel.recordUserActivity()
                                    showQuickUpdateDialog = true
                                },
                                modifier = Modifier.testTag("top_quick_update_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = "Quick Voice Update",
                                    tint = c.orangePrimary
                                )
                            }

                            // Privacy Lock Eye Toggle (100% Preserved)
                            IconButton(
                                onClick = handleEyeClick,
                                modifier = Modifier.testTag("privacy_eye_button")
                            ) {
                                Icon(
                                    imageVector = if (state.amountsUnlocked) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (state.amountsUnlocked) "Hide Amounts" else "Unlock Amounts",
                                    tint = if (state.amountsUnlocked) c.paidGreen else c.inkSecondary
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar(
                    containerColor = c.cardSurface,
                    tonalElevation = 2.dp,
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.testTag("studio_bottom_nav_bar")
                ) {
                    AppDestination.bottomBarItems.forEach { dest ->
                        val selected = currentDestination == dest
                        NavigationBarItem(
                            selected = selected,
                            onClick = { openDestination(dest) },
                            icon = {
                                Icon(
                                    imageVector = dest.icon,
                                    contentDescription = dest.title
                                )
                            },
                            label = {
                                Text(
                                    text = dest.shortLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    maxLines = 1
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = c.orangePrimary,
                                selectedTextColor = c.orangePrimary,
                                indicatorColor = c.orangeSoftBg,
                                unselectedIconColor = c.inkSecondary,
                                unselectedTextColor = c.inkSecondary
                            ),
                            modifier = Modifier.testTag("bottom_nav_${dest.name.lowercase()}")
                        )
                    }
                }
            }
        ) { innerPadding ->
            AnimatedContent(
                targetState = currentDestination,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                label = "workspace_destination_transition"
            ) { destination ->
                when (destination) {
                    AppDestination.DASHBOARD -> StudioDashboardTab(
                        state = state,
                        onAmountTap = handleAmountTap,
                        onOpenDestination = openDestination,
                        onOpenQuickUpdate = {
                            viewModel.recordUserActivity()
                            showQuickUpdateDialog = true
                        },
                        onNewProject = {
                            viewModel.recordUserActivity()
                            editingProject = null
                            showProjectForm = true
                        },
                        onNewShoot = {
                            viewModel.recordUserActivity()
                            editingShoot = null
                            showShootForm = true
                        },
                        onNewPayment = {
                            viewModel.recordUserActivity()
                            editingPayment = null
                            defaultPaymentCategory = PaymentCategory.EDITING
                            showPaymentForm = true
                        },
                        onStepMonth = { delta -> viewModel.stepDashboardMonth(delta) },
                        onResetCurrentMonth = { viewModel.selectCurrentMonth() },
                        onOpenWhatsApp = { proj ->
                            viewModel.recordUserActivity()
                            whatsappDeliveryProject = proj
                        },
                        onNextStage = { proj ->
                            viewModel.recordUserActivity()
                            proj.stageEnum().nextStage()?.let { next ->
                                pendingWorkflowTransition = WorkflowTransitionRequest(proj, next)
                            }
                        }
                    )

                    AppDestination.PROJECTS -> StudioProjectsTab(
                        state = state,
                        viewModel = viewModel,
                        onAmountTap = handleAmountTap,
                        onNewProject = {
                            viewModel.recordUserActivity()
                            editingProject = null
                            showProjectForm = true
                        },
                        onNewShoot = {
                            viewModel.recordUserActivity()
                            editingShoot = null
                            showShootForm = true
                        },
                        onEditProject = { proj ->
                            viewModel.recordUserActivity()
                            editingProject = proj
                            showProjectForm = true
                        },
                        onDeleteProject = { proj ->
                            viewModel.recordUserActivity()
                            pendingDeleteProject = proj
                        },
                        onRequestWorkflow = { req ->
                            viewModel.recordUserActivity()
                            pendingWorkflowTransition = req
                        },
                        onRevertStage = { proj -> viewModel.revertProjectStage(proj) },
                        onOpenWhatsApp = { proj ->
                            viewModel.recordUserActivity()
                            whatsappDeliveryProject = proj
                        },
                        onEditShoot = { sh ->
                            viewModel.recordUserActivity()
                            editingShoot = sh
                            showShootForm = true
                        },
                        onDeleteShoot = { sh ->
                            viewModel.recordUserActivity()
                            pendingDeleteShoot = sh
                        }
                    )

                    AppDestination.EDITING_ACCOUNTS -> SulokEditingAccountsScreen(
                        projects = state.projects,
                        payments = state.payments,
                        amountsUnlocked = state.amountsUnlocked,
                        selectedPeriod = sulokSelectedPeriod,
                        onSelectPeriod = { sulokSelectedPeriod = it },
                        onAmountTap = handleAmountTap,
                        onAddEditingPayment = {
                            viewModel.recordUserActivity()
                            editingPayment = null
                            defaultPaymentCategory = PaymentCategory.EDITING
                            showPaymentForm = true
                        },
                        onOpenReports = { period ->
                            reportsInitialPeriod = period
                            openDestination(AppDestination.REPORTS)
                        },
                        onOpenAllPayments = { openDestination(AppDestination.PAYMENTS) },
                        onOpenProjectHistory = { openDestination(AppDestination.HISTORY) }
                    )

                    AppDestination.PAYMENTS -> SulokPaymentsScreen(
                        payments = state.payments,
                        auditEntries = paymentAuditEntries,
                        amountsUnlocked = state.amountsUnlocked,
                        onAmountTap = handleAmountTap,
                        onAddPayment = { cat ->
                            viewModel.recordUserActivity()
                            editingPayment = null
                            defaultPaymentCategory = cat
                            showPaymentForm = true
                        },
                        onEditPayment = { pay ->
                            viewModel.recordUserActivity()
                            editingPayment = pay
                            defaultPaymentCategory = pay.categoryEnum()
                            showPaymentForm = true
                        },
                        onDeletePayment = { pay ->
                            viewModel.recordUserActivity()
                            pendingDeletePayment = pay
                        }
                    )

                    AppDestination.REPORTS -> SulokReportsScreen(
                        projects = state.projects,
                        payments = state.payments,
                        amountsUnlocked = state.amountsUnlocked,
                        initialPeriod = reportsInitialPeriod,
                        onRequestUnlock = { showUnlockDialog = true },
                        onOpenClassicInvoice = { ym ->
                            viewModel.recordUserActivity()
                            invoiceMonthFilter = ym
                            if (!state.amountsUnlocked) {
                                pendingInvoiceAfterUnlock = true
                                showUnlockDialog = true
                            } else {
                                showInvoiceDialog = true
                            }
                        },
                        onShowMessage = { msg -> viewModel.showMessage(msg) }
                    )

                    AppDestination.HISTORY -> SulokProjectHistoryScreen(
                        projects = state.projects,
                        paymentBadges = state.paymentBadges,
                        amountsUnlocked = state.amountsUnlocked,
                        onAmountTap = handleAmountTap,
                        onOpenWhatsApp = { proj ->
                            viewModel.recordUserActivity()
                            whatsappDeliveryProject = proj
                        },
                        onEditProject = { proj ->
                            viewModel.recordUserActivity()
                            editingProject = proj
                            showProjectForm = true
                        }
                    )

                    AppDestination.SETTINGS -> StudioSettingsTab(
                        currentUser = currentUser,
                        state = state,
                        isSubmitting = isSubmitting,
                        pendingApkUpdate = pendingApkUpdate,
                        onOpenPendingUpdate = onOpenPendingUpdate,
                        onToggleAmountsLock = handleEyeClick,
                        onOpenLockSettings = { showLockSettingsDialog = true },
                        onCopyBackup = {
                            viewModel.recordUserActivity()
                            viewModel.exportBackupJsonAsync { backupJson ->
                                clipboardManager.setText(AnnotatedString(backupJson))
                                viewModel.showMessage("Backup clipboard par copy ho gaya")
                            }
                        },
                        onOpenRestoreBackup = {
                            viewModel.recordUserActivity()
                            showBackupRestoreDialog = true
                        },
                        onOpenWipeAllData = {
                            viewModel.recordUserActivity()
                            wipeErrorText = null
                            showWipeAllDataDialog = true
                        },
                        onSignOutClick = onSignOutClick
                    )
                }
            }
        }
    }

    // =========================================================================
    // Preserved Dialogs & Forms (100% Existing Functionality Protected)
    // =========================================================================
    if (showProjectForm) {
        ProjectFormDialog(
            initial = editingProject,
            isSubmitting = isSubmitting,
            onDismiss = { showProjectForm = false },
            onSave = { project ->
                viewModel.saveProject(project) { showProjectForm = false }
            }
        )
    }

    pendingWorkflowTransition?.let { request ->
        WorkflowDateTimeDialog(
            request = request,
            isSubmitting = isSubmitting,
            onDismiss = { pendingWorkflowTransition = null },
            onConfirm = { chosenDate, chosenTime24 ->
                viewModel.confirmWorkflowTransition(
                    request = request,
                    selectedDateIso = chosenDate,
                    selectedTime24 = chosenTime24
                ) {
                    pendingWorkflowTransition = null
                }
            }
        )
    }

    if (showShootForm) {
        ShootFormDialog(
            initial = editingShoot,
            isSubmitting = isSubmitting,
            onDismiss = { showShootForm = false },
            onSave = { shoot ->
                viewModel.saveShoot(shoot) { showShootForm = false }
            }
        )
    }

    if (showPaymentForm) {
        val beforeSnapshot = editingPayment
        PaymentFormDialog(
            initial = beforeSnapshot,
            isSubmitting = isSubmitting,
            defaultCategory = defaultPaymentCategory,
            onDismiss = { showPaymentForm = false },
            onSave = { payment ->
                viewModel.savePayment(payment) {
                    paymentAuditEntries = if (beforeSnapshot == null) {
                        auditStore.recordAdded(payment)
                    } else {
                        auditStore.recordEdited(beforeSnapshot, payment)
                    }
                    showPaymentForm = false
                }
            }
        )
    }

    if (showBackupRestoreDialog) {
        BackupRestoreDialog(
            isSubmitting = isSubmitting,
            onDismiss = { showBackupRestoreDialog = false },
            onRestore = { rawJson, replaceExisting ->
                viewModel.restoreBackupJson(rawJson, replaceExisting) {
                    showBackupRestoreDialog = false
                }
            }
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
                    },
                    onError = { err -> wipeErrorText = err }
                )
            },
            onDismiss = {
                showWipeAllDataDialog = false
                wipeErrorText = null
            }
        )
    }

    if (showUnlockDialog) {
        UnlockAmountsDialog(
            settings = state.privacySettings,
            onUnlocked = {
                viewModel.unlockAmounts()
                showUnlockDialog = false
                if (pendingInvoiceAfterUnlock) {
                    pendingInvoiceAfterUnlock = false
                    showInvoiceDialog = true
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
                    if (pendingInvoiceAfterUnlock) {
                        pendingInvoiceAfterUnlock = false
                        showInvoiceDialog = true
                    }
                }
            },
            onOpenSettings = {
                showUnlockDialog = false
                pendingInvoiceAfterUnlock = false
                showLockSettingsDialog = true
            },
            onDismiss = {
                showUnlockDialog = false
                pendingInvoiceAfterUnlock = false
            }
        )
    }

    if (showInvoiceDialog && invoiceMonthFilter != null) {
        val targetYm = invoiceMonthFilter!!
        InvoiceDialog(
            projects = state.projects,
            shoots = state.shoots,
            payments = state.payments,
            dashboard = state.dashboard,
            startDateIso = targetYm.startDateIso(),
            endDateIso = targetYm.endDateIso(),
            monthlyFilter = targetYm,
            onShowMessage = { msg -> viewModel.showMessage(msg) },
            onDismiss = {
                showInvoiceDialog = false
                invoiceMonthFilter = null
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

    pendingDeleteProject?.let { project ->
        ConfirmDeleteDialog(
            title = "Project delete karein?",
            message = "\"${project.projectName}\" (${project.client}) permanently delete ho jayega.",
            onConfirm = { viewModel.deleteProject(project.id) },
            onDismiss = { pendingDeleteProject = null }
        )
    }

    pendingDeleteShoot?.let { shoot ->
        ConfirmDeleteDialog(
            title = "Shoot delete karein?",
            message = "\"${shoot.functionName}\" (${shoot.client}) permanently delete ho jayega.",
            onConfirm = { viewModel.deleteShoot(shoot.id) },
            onDismiss = { pendingDeleteShoot = null }
        )
    }

    pendingDeletePayment?.let { payment ->
        ConfirmDeleteDialog(
            title = "Payment delete karein?",
            message = "Yeh payment entry (${FormatUtils.formatDateDisplay(payment.date)}) delete ho jayegi aur Audit Trail mein log hogi.",
            onConfirm = {
                paymentAuditEntries = auditStore.recordDeleted(payment)
                viewModel.deletePayment(payment.id)
            },
            onDismiss = { pendingDeletePayment = null }
        )
    }

    if (showQuickUpdateDialog) {
        QuickUpdateDialog(
            projects = state.projects,
            isSubmitting = isSubmitting,
            onApplyUpdates = { entries, onDone ->
                viewModel.applyQuickBatchUpdates(entries) { onDone() }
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

// =============================================================================
// 1. Clean Studio Dashboard Home Tab
// =============================================================================

@Composable
private fun StudioDashboardTab(
    state: TrackerUiState,
    onAmountTap: () -> Unit,
    onOpenDestination: (AppDestination) -> Unit,
    onOpenQuickUpdate: () -> Unit,
    onNewProject: () -> Unit,
    onNewShoot: () -> Unit,
    onNewPayment: () -> Unit,
    onStepMonth: (Int) -> Unit,
    onResetCurrentMonth: () -> Unit,
    onOpenWhatsApp: (TrackerProject) -> Unit,
    onNextStage: (TrackerProject) -> Unit
) {
    val c = TrackerColors
    val activeMonth = state.selectedMonthFilter ?: state.currentCalendarMonth
    val sulokCurrent = remember(state.projects, state.payments, activeMonth) {
        SulokEditingAccountsEngine.computeDashboard(
            projects = state.projects,
            payments = state.payments,
            selection = SulokPeriodSelection.MonthYear(activeMonth)
        )
    }
    var shootSummaryExpanded by remember { mutableStateOf(false) }

    val activeProjects = remember(state.projects) {
        state.projects
            .filter { it.stageEnum() != ProjectStage.PROJECT_CLOSE }
            .sortedByDescending { ProjectFilterAndInvoice.effectiveDashboardDateIso(it) }
            .take(5)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("studio_dashboard_tab"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Month Switcher Strip
        item(key = "dash_month_switcher") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = c.cardSurface,
                border = BorderStroke(1.dp, c.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onStepMonth(-1) }) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Month", tint = c.inkPrimary)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { onResetCurrentMonth() }
                    ) {
                        Text(
                            text = activeMonth.fullLabel(),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = c.inkPrimary
                        )
                        if (activeMonth != state.currentCalendarMonth) {
                            Text(
                                text = "Tap for Current Month",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.orangePrimary
                            )
                        }
                    }
                    IconButton(onClick = { onStepMonth(1) }) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next Month", tint = c.inkPrimary)
                    }
                }
            }
        }

        // Prominent Sulok Editing Account Hero Snapshot
        item(key = "dash_sulok_snapshot") {
            val isDue = sulokCurrent.hasPaymentDue
            val accent = if (isDue) c.orangePrimary else c.advanceTeal
            val bg = if (isDue) c.orangeSoftBg else c.paidGreenSoftBg
            val border = if (isDue) c.orangeBorder else c.paidGreenBorder
            Surface(
                onClick = { onOpenDestination(AppDestination.EDITING_ACCOUNTS) },
                shape = RoundedCornerShape(18.dp),
                color = bg,
                border = BorderStroke(1.2.dp, border),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dash_sulok_hero_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SULOK EDITING ACCOUNT",
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 1.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = accent
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Open", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = accent)
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isDue) "Payment Lena Hai" else "Advance Bacha Hai",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = c.inkSecondary
                    )
                    Text(
                        text = FormatUtils.formatMaskedCurrency(
                            if (isDue) sulokCurrent.paymentLenaHai else sulokCurrent.advanceBachaHai,
                            state.amountsUnlocked
                        ),
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = accent,
                        modifier = Modifier.clickable { onAmountTap() }
                    )
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = border.copy(alpha = 0.7f))
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Paise Mile", style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
                            Text(
                                text = FormatUtils.formatMaskedCurrency(sulokCurrent.paiseMile, state.amountsUnlocked),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.paidGreen
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Editing Kaam Hua", style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
                            Text(
                                text = FormatUtils.formatMaskedCurrency(sulokCurrent.editingKaamHua, state.amountsUnlocked),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.orangePrimary
                            )
                        }
                    }
                }
            }
        }

        // Horizontally Scrollable Quick-Action Slider
        item(key = "dash_quick_action_slider") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("dash_quick_actions_slider"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionPill("Quick Update", Icons.Default.Mic, c.orangePrimary, c.orangeSoftBg, onOpenQuickUpdate, "qa_quick_update")
                QuickActionPill("+ Project", Icons.Default.AddCircleOutline, c.orangePrimary, c.cardSurface, onNewProject, "qa_new_project")
                QuickActionPill("+ Paisa Mila", Icons.Default.Payments, c.paidGreen, c.paidGreenSoftBg, onNewPayment, "qa_new_payment")
                QuickActionPill("+ Shoot", Icons.Default.PhotoCamera, c.shootBlue, c.shootBlueSoftBg, onNewShoot, "qa_new_shoot")
                QuickActionPill("PDF Report", Icons.Default.PictureAsPdf, c.advanceTeal, c.cardSurface, { onOpenDestination(AppDestination.REPORTS) }, "qa_reports")
                QuickActionPill("History", Icons.Default.History, c.inkPrimary, c.cardSurface, { onOpenDestination(AppDestination.HISTORY) }, "qa_history")
            }
        }

        // Collapsible Shoot Earnings Summary (100% Separate from Editing)
        item(key = "dash_shoot_collapsible") {
            val s = state.dashboard.shoot
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { shootSummaryExpanded = !shootSummaryExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = c.shootBlue, modifier = Modifier.size(19.dp))
                        Column {
                            Text(
                                text = "Shoot Earnings (Separate)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Text(
                                text = "${s.totalShoots} shoot${if (s.totalShoots == 1) "" else "s"} • Earned ${FormatUtils.formatMaskedCurrency(s.shootTotalEarned, state.amountsUnlocked)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.inkMuted
                            )
                        }
                    }
                    Icon(
                        imageVector = if (shootSummaryExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle Shoot Summary",
                        tint = c.inkSecondary
                    )
                }
                AnimatedVisibility(
                    visible = shootSummaryExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HorizontalDivider(color = c.cardBorder)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Shoot se kamaya", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                            Text(FormatUtils.formatMaskedCurrency(s.shootTotalEarned, state.amountsUnlocked), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = c.shootBlue)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Shoot paisa mil gaya", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                            Text(FormatUtils.formatMaskedCurrency(s.shootPaisaReceived, state.amountsUnlocked), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = c.paidGreen)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Shoot baaki", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                            Text(FormatUtils.formatMaskedCurrency(s.shootRemaining, state.amountsUnlocked), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = c.orangePrimary)
                        }
                    }
                }
            }
        }

        // Active Projects Overview
        item(key = "dash_active_projects") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Active Editing Projects (${activeProjects.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = c.inkPrimary
                    )
                    TextButton(onClick = { onOpenDestination(AppDestination.PROJECTS) }) {
                        Text("See All", color = c.orangePrimary, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (activeProjects.isEmpty()) {
                    Text(
                        text = "Sabhi active projects complete hain! '+ Project' se naya add karein.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        activeProjects.forEachIndexed { idx, proj ->
                            if (idx > 0) HorizontalDivider(color = c.cardBorder.copy(alpha = 0.6f))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = proj.projectName,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = c.inkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${proj.client} • ${FormatUtils.formatDateDisplay(proj.editDate)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.inkMuted
                                        )
                                    }
                                    StageBadge(stage = proj.stageEnum())
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    proj.stageEnum().nextActionLabel?.let { nextLabel ->
                                        SmallOutlinedButton(
                                            text = nextLabel,
                                            textColor = c.orangePrimary,
                                            borderColor = c.orangeBorder,
                                            onClick = { onNextStage(proj) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    SmallOutlinedButton(
                                        text = "WhatsApp",
                                        icon = Icons.AutoMirrored.Filled.Send,
                                        textColor = c.paidGreen,
                                        borderColor = c.paidGreenBorder,
                                        onClick = { onOpenWhatsApp(proj) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    icon: ImageVector,
    tint: Color,
    containerColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    val c = TrackerColors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, c.cardBorder),
        modifier = Modifier
            .height(46.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = c.inkPrimary,
                maxLines = 1
            )
        }
    }
}

// =============================================================================
// 2. Projects & Shoots Workspace Tab (100% Preserved Workflow + WhatsApp + Undo)
// =============================================================================

@Composable
private fun StudioProjectsTab(
    state: TrackerUiState,
    viewModel: TrackerViewModel,
    onAmountTap: () -> Unit,
    onNewProject: () -> Unit,
    onNewShoot: () -> Unit,
    onEditProject: (TrackerProject) -> Unit,
    onDeleteProject: (TrackerProject) -> Unit,
    onRequestWorkflow: (WorkflowTransitionRequest) -> Unit,
    onRevertStage: (TrackerProject) -> Unit,
    onOpenWhatsApp: (TrackerProject) -> Unit,
    onEditShoot: (TrackerShoot) -> Unit,
    onDeleteShoot: (TrackerShoot) -> Unit
) {
    val c = TrackerColors
    var shootsExpanded by remember { mutableStateOf(false) }
    var generalLimit by remember(state.searchQuery, state.selectedStageFilter) { mutableIntStateOf(WORKSPACE_PAGE_SIZE) }
    var editedLimit by remember(state.searchQuery, state.selectedStageFilter) { mutableIntStateOf(WORKSPACE_PAGE_SIZE) }

    val stageFilters = remember {
        listOf<Pair<ProjectStage?, String>>(
            null to "Sab",
            ProjectStage.EDITING_CHAL_RAHI_HAI to ProjectStage.EDITING_CHAL_RAHI_HAI.label,
            ProjectStage.EDITED to ProjectStage.EDITED.label,
            ProjectStage.CLIENT_KO_BHEJA to ProjectStage.CLIENT_KO_BHEJA.label,
            ProjectStage.CLIENT_NE_CHANGES_DIYE to ProjectStage.CLIENT_NE_CHANGES_DIYE.label,
            ProjectStage.CHANGES_HO_GAYE to ProjectStage.CHANGES_HO_GAYE.label,
            ProjectStage.PROJECT_CLOSE to ProjectStage.PROJECT_CLOSE.label
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("studio_projects_tab"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Search + Add Buttons + Stage Filter Slider
        item(key = "proj_controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onNewProject,
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.orangePrimary, contentColor = Color.White),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("projects_add_project_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Naya Project", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onNewShoot,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, c.shootBlueBorder),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.shootBlueSoftBg, contentColor = c.shootBlue),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("projects_add_shoot_button")
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("+ Shoot", fontWeight = FontWeight.Bold)
                    }
                }

                TrackerSearchBar(
                    query = viewModel.searchQueryInput,
                    onQueryChange = { viewModel.updateSearchQuery(it) },
                    placeholder = "Search client, project, drive number, shoot..."
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    stageFilters.forEach { (stage, label) ->
                        val isSel = state.selectedStageFilter == stage
                        FilterChip(
                            selected = isSel,
                            onClick = { viewModel.selectStageFilter(stage) },
                            label = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.orangePrimary,
                                selectedLabelColor = Color.White,
                                containerColor = c.cardSurface,
                                labelColor = c.inkSecondary
                            )
                        )
                    }
                }
            }
        }

        // General Projects
        if (state.showGeneralProjectsSection) {
            item(key = "proj_general_hdr") {
                Text(
                    text = "Projects (${state.generalProjects.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.inkPrimary
                )
            }
            if (state.generalProjects.isEmpty()) {
                item(key = "proj_general_empty") {
                    TrackerCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Is filter mein koi project nahi mila.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )
                    }
                }
            } else {
                val visible = state.generalProjects.take(generalLimit)
                items(items = visible, key = { "wp_proj_${it.id}" }) { proj ->
                    CompactProjectCard(
                        project = proj,
                        paymentBadge = state.paymentBadges[proj.id] ?: PaymentBadgeStatus.UNPAID,
                        amountsUnlocked = state.amountsUnlocked,
                        onAmountTap = onAmountTap,
                        onRequestWorkflow = onRequestWorkflow,
                        onRevertStage = { onRevertStage(proj) },
                        onOpenWhatsApp = { onOpenWhatsApp(proj) },
                        onEdit = { onEditProject(proj) },
                        onDelete = { onDeleteProject(proj) }
                    )
                }
                if (visible.size < state.generalProjects.size) {
                    item(key = "proj_gen_more") {
                        OutlinedButton(
                            onClick = { generalLimit += WORKSPACE_PAGE_SIZE },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Load More (${state.generalProjects.size - visible.size})")
                        }
                    }
                }
            }
        }

        // Common Edited Section
        if (state.showCommonEditedSection) {
            item(key = "proj_edited_hdr") {
                Text(
                    text = "Edited (${state.commonEditedProjects.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.inkPrimary
                )
            }
            val visibleEd = state.commonEditedProjects.take(editedLimit)
            items(items = visibleEd, key = { "wp_ed_${it.id}" }) { proj ->
                CompactProjectCard(
                    project = proj,
                    paymentBadge = state.paymentBadges[proj.id] ?: PaymentBadgeStatus.UNPAID,
                    amountsUnlocked = state.amountsUnlocked,
                    onAmountTap = onAmountTap,
                    onRequestWorkflow = onRequestWorkflow,
                    onRevertStage = { onRevertStage(proj) },
                    onOpenWhatsApp = { onOpenWhatsApp(proj) },
                    onEdit = { onEditProject(proj) },
                    onDelete = { onDeleteProject(proj) }
                )
            }
            if (visibleEd.size < state.commonEditedProjects.size) {
                item(key = "proj_ed_more") {
                    OutlinedButton(
                        onClick = { editedLimit += WORKSPACE_PAGE_SIZE },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Load More (${state.commonEditedProjects.size - visibleEd.size})")
                    }
                }
            }
        }

        // Collapsible Shoots Section
        item(key = "proj_shoots_collapsible") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { shootsExpanded = !shootsExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Shoots (${state.filteredShoots.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = c.shootBlue
                    )
                    Icon(
                        imageVector = if (shootsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle Shoots",
                        tint = c.inkSecondary
                    )
                }
                AnimatedVisibility(visible = shootsExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = c.cardBorder)
                        if (state.filteredShoots.isEmpty()) {
                            Text("Koi shoot record nahi mila.", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                        } else {
                            state.filteredShoots.take(25).forEach { shoot ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(c.surfaceSoft, RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${shoot.client} • ${shoot.functionName}",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = c.inkPrimary
                                        )
                                        Text(
                                            text = "${FormatUtils.formatDateDisplay(shoot.shootDate)} • ${shoot.durationEnum().label} • ${FormatUtils.formatMaskedCurrency(shoot.amount, state.amountsUnlocked)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.inkSecondary,
                                            modifier = Modifier.clickable { onAmountTap() }
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { onEditShoot(shoot) }) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit Shoot", tint = c.inkSecondary, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { onDeleteShoot(shoot) }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Shoot", tint = c.dangerRed, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactProjectCard(
    project: TrackerProject,
    paymentBadge: PaymentBadgeStatus,
    amountsUnlocked: Boolean,
    onAmountTap: () -> Unit,
    onRequestWorkflow: (WorkflowTransitionRequest) -> Unit,
    onRevertStage: () -> Unit,
    onOpenWhatsApp: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val c = TrackerColors
    val stage = project.stageEnum()
    TrackerCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = project.projectName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.inkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(project.client)
                        append(" • ")
                        append(FormatUtils.formatDateDisplay(ProjectFilterAndInvoice.effectiveDashboardDateIso(project)))
                        if (project.driveNumber.isNotBlank()) append(" • ${project.driveNumber}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary
                )
            }
            Text(
                text = FormatUtils.formatMaskedCurrency(project.amount, amountsUnlocked),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = c.inkPrimary,
                modifier = Modifier.clickable { onAmountTap() }
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StageBadge(stage = stage)
            PaymentBadge(status = paymentBadge)
            val changeCount = project.history.count { it.toStage == ProjectStage.CLIENT_NE_CHANGES_DIYE.name }
            if (changeCount > 0) {
                StatusTag(
                    label = "$changeCount Change${if (changeCount == 1) "" else "s"}",
                    backgroundColor = c.stageChangesBg,
                    textColor = c.stageChangesText
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            stage.nextStage()?.let { next ->
                SmallOutlinedButton(
                    text = stage.nextActionLabel ?: next.label,
                    textColor = c.orangePrimary,
                    borderColor = c.orangeBorder,
                    onClick = { onRequestWorkflow(WorkflowTransitionRequest(project, next)) }
                )
            }
            if (stage.canDirectClose()) {
                SmallOutlinedButton(
                    text = "Close",
                    textColor = c.stageClosedText,
                    borderColor = c.paidGreenBorder,
                    onClick = { onRequestWorkflow(WorkflowTransitionRequest(project, ProjectStage.PROJECT_CLOSE, isDirectClose = true)) }
                )
            }
            if (stage.previousStage() != null) {
                SmallOutlinedButton(
                    text = "Pichhla step",
                    icon = Icons.AutoMirrored.Filled.Undo,
                    onClick = onRevertStage
                )
            }
            SmallOutlinedButton(
                text = "WhatsApp",
                icon = Icons.AutoMirrored.Filled.Send,
                textColor = c.paidGreen,
                borderColor = c.paidGreenBorder,
                onClick = onOpenWhatsApp
            )
            SmallOutlinedButton(
                text = "Edit",
                icon = Icons.Default.Edit,
                onClick = onEdit
            )
            SmallOutlinedButton(
                text = "Delete",
                icon = Icons.Default.DeleteOutline,
                textColor = c.dangerRed,
                borderColor = c.dangerBorder,
                onClick = onDelete
            )
        }
    }
}

// =============================================================================
// 3. Settings Tab (Privacy Lock, Backup/Restore, Updates, Audit, Wipe, Sign Out)
// =============================================================================

@Composable
private fun StudioSettingsTab(
    currentUser: FirebaseUser,
    state: TrackerUiState,
    isSubmitting: Boolean,
    pendingApkUpdate: ApkUpdateManifest?,
    onOpenPendingUpdate: () -> Unit,
    onToggleAmountsLock: () -> Unit,
    onOpenLockSettings: () -> Unit,
    onCopyBackup: () -> Unit,
    onOpenRestoreBackup: () -> Unit,
    onOpenWipeAllData: () -> Unit,
    onSignOutClick: () -> Unit
) {
    val c = TrackerColors
    val audit = remember(state.projects, state.payments) {
        EditingAccountingEngine.auditRecords(state.projects, state.payments)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("studio_settings_tab"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Account & App Info
        item(key = "set_account") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Text("Account & App", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.inkPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = currentUser.displayName?.ifBlank { null } ?: currentUser.email ?: "Signed In",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.inkPrimary
                )
                currentUser.email?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "SAMYGRAPHER v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.inkMuted
                )
                if (pendingApkUpdate != null) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onOpenPendingUpdate,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.orangePrimary, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Update Available: v${pendingApkUpdate.versionName}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Privacy & Security
        item(key = "set_privacy") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Text("Privacy & Amount Lock", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.inkPrimary)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onToggleAmountsLock,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (state.amountsUnlocked) "Hide Amounts" else "Unlock Amounts", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onOpenLockSettings,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.orangePrimary, contentColor = Color.White)
                    ) {
                        Text("PIN / Biometric", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Data Health Audit
        item(key = "set_audit") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Text("Firebase Accounting Integrity", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.inkPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (!audit.hasIssues) {
                        "Healthy: ${state.projects.size} projects, ${state.shoots.size} shoots, ${state.payments.size} payments synced cleanly with zero duplicate IDs."
                    } else {
                        "Audit notice: ${audit.duplicateProjectIds.size} duplicate projects, ${audit.duplicatePaymentIds.size} duplicate payments guarded automatically."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!audit.hasIssues) c.paidGreen else c.orangePrimary
                )
            }
        }

        // Backup & Restore + Wipe All Data (100% Preserved)
        item(key = "set_backup") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Text("Backup & Data Safety", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = c.inkPrimary)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCopyBackup,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Backup Copy", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onOpenRestoreBackup,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, c.orangeBorder),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.orangeSoftBg, contentColor = c.orangePrimary)
                    ) {
                        Text("Restore Backup", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = c.cardBorder)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onOpenWipeAllData,
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, c.dangerBorder),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = c.dangerSoftBg, contentColor = c.dangerRed)
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Wipe All Data", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Sign Out
        item(key = "set_signout") {
            OutlinedButton(
                onClick = onSignOutClick,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, c.cardBorder)
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = c.dangerRed, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign Out", color = c.dangerRed, fontWeight = FontWeight.Bold)
            }
        }
    }
}
