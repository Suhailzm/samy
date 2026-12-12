package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.example.apkupdate.ApkUpdateManifest
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.quickupdate.QuickUpdateDialog
import com.example.ui.theme.TrackerColors
import com.example.ui.whatsapp.WhatsAppDeliveryDialog
import com.example.viewmodel.TrackerUiState
import com.example.viewmodel.TrackerViewModel
import com.google.firebase.auth.FirebaseUser

private const val LIST_PAGE_SIZE = 25

private val StageFilterOptions: List<Pair<ProjectStage?, String>> = listOf(
    null to "Sab",
    ProjectStage.EDITING_CHAL_RAHI_HAI to ProjectStage.EDITING_CHAL_RAHI_HAI.label,
    ProjectStage.EDITED to ProjectStage.EDITED.label,
    ProjectStage.CLIENT_KO_BHEJA to ProjectStage.CLIENT_KO_BHEJA.label,
    ProjectStage.CLIENT_NE_CHANGES_DIYE to ProjectStage.CLIENT_NE_CHANGES_DIYE.label,
    ProjectStage.CHANGES_HO_GAYE to ProjectStage.CHANGES_HO_GAYE.label,
    ProjectStage.PROJECT_CLOSE to ProjectStage.PROJECT_CLOSE.label
)

@Immutable
private data class SummaryCardItem(
    val label: String,
    val value: String,
    val accentColor: Color,
    val isMoney: Boolean
)

@Composable
fun TrackerHomeScreen(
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
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val avatarRequest = remember(currentUser.photoUrl, context) {
        currentUser.photoUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(true)
                .size(128)
                .build()
        }
    }

    var generalProjectsLimit by remember(
        state.searchQuery,
        state.selectedStageFilter,
        state.selectedMonthFilter,
        state.dateRangeStart,
        state.dateRangeEnd
    ) { mutableIntStateOf(LIST_PAGE_SIZE) }
    var editedProjectsLimit by remember(
        state.searchQuery,
        state.selectedStageFilter,
        state.selectedMonthFilter,
        state.dateRangeStart,
        state.dateRangeEnd
    ) { mutableIntStateOf(LIST_PAGE_SIZE) }
    var shootsLimit by remember(state.searchQuery) { mutableIntStateOf(LIST_PAGE_SIZE) }
    var paymentsLimit by remember(state.searchQuery) { mutableIntStateOf(LIST_PAGE_SIZE) }

    val visibleGeneralProjects = remember(state.generalProjects, generalProjectsLimit) {
        if (state.generalProjects.size <= generalProjectsLimit) state.generalProjects
        else state.generalProjects.take(generalProjectsLimit)
    }
    val visibleEditedProjects = remember(state.commonEditedProjects, editedProjectsLimit) {
        if (state.commonEditedProjects.size <= editedProjectsLimit) state.commonEditedProjects
        else state.commonEditedProjects.take(editedProjectsLimit)
    }
    val visibleShoots = remember(state.filteredShoots, shootsLimit) {
        if (state.filteredShoots.size <= shootsLimit) state.filteredShoots
        else state.filteredShoots.take(shootsLimit)
    }
    val visiblePayments = remember(state.filteredPayments, paymentsLimit) {
        if (state.filteredPayments.size <= paymentsLimit) state.filteredPayments
        else state.filteredPayments.take(paymentsLimit)
    }

    var editingProject by remember { mutableStateOf<TrackerProject?>(null) }
    var showProjectForm by remember { mutableStateOf(false) }

    var pendingWorkflowTransition by remember { mutableStateOf<WorkflowTransitionRequest?>(null) }

    var editingShoot by remember { mutableStateOf<TrackerShoot?>(null) }
    var showShootForm by remember { mutableStateOf(false) }

    var editingPayment by remember { mutableStateOf<TrackerPayment?>(null) }
    var showPaymentForm by remember { mutableStateOf(false) }

    var showBackupRestoreDialog by remember { mutableStateOf(false) }
    var showWipeAllDataDialog by remember { mutableStateOf(false) }
    var wipeErrorText by remember { mutableStateOf<String?>(null) }
    var showUnlockDialog by remember { mutableStateOf(false) }
    var showLockSettingsDialog by remember { mutableStateOf(false) }
    var showAccountMenu by remember { mutableStateOf(false) }
    var showInvoiceDialog by remember { mutableStateOf(false) }
    var invoiceMonthFilter by remember { mutableStateOf<YearMonthFilter?>(null) }
    var pendingOpenInvoiceAfterUnlock by remember { mutableStateOf(false) }
    var pendingOpenMonthlyInvoiceAfterUnlock by remember { mutableStateOf(false) }
    var showQuickUpdateDialog by remember { mutableStateOf(false) }
    var whatsappDeliveryProject by remember { mutableStateOf<TrackerProject?>(null) }

    var pendingDeleteProject by remember { mutableStateOf<TrackerProject?>(null) }
    var pendingDeleteShoot by remember { mutableStateOf<TrackerShoot?>(null) }
    var pendingDeletePayment by remember { mutableStateOf<TrackerPayment?>(null) }

    val handleEyeClick: () -> Unit = {
        if (state.amountsUnlocked) {
            viewModel.lockAmounts()
            viewModel.showMessage("Amounts hide ho gaye")
        } else {
            showUnlockDialog = true
        }
    }

    // Strictly separate Editing Accounting cards (never mixed with Shoot income)
    val editingGridCards = remember(state.dashboard.editing, state.amountsUnlocked, c) {
        val e = state.dashboard.editing
        val unlocked = state.amountsUnlocked
        listOf(
            SummaryCardItem(
                label = "Total projects",
                value = e.totalProjects.toString(),
                accentColor = c.inkPrimary,
                isMoney = false
            ),
            SummaryCardItem(
                label = "Edited projects",
                value = e.editedProjectsCount.toString(),
                accentColor = c.orangePrimary,
                isMoney = false
            ),
            SummaryCardItem(
                label = "Editing Advance Received",
                value = FormatUtils.formatMaskedCurrency(e.editingPaisaReceived, unlocked),
                accentColor = c.paidGreen,
                isMoney = true
            ),
            SummaryCardItem(
                label = "Editing Work Completed",
                value = FormatUtils.formatMaskedCurrency(e.totalEditingEarnings, unlocked),
                accentColor = c.orangePrimary,
                isMoney = true
            ),
            SummaryCardItem(
                label = "Editing Advance Balance Remaining",
                value = FormatUtils.formatMaskedCurrency(e.editingAdvanceReceived, unlocked),
                accentColor = if (e.editingAdvanceReceived > 0.005) c.advanceTeal else c.inkPrimary,
                isMoney = true
            ),
            SummaryCardItem(
                label = "Edit pending (abhi chal raha)",
                value = FormatUtils.formatMaskedCurrency(e.editPending, unlocked),
                accentColor = c.pendingAmber,
                isMoney = true
            )
        )
    }

    val editingRemainingCard = remember(state.dashboard.editing, state.amountsUnlocked, c) {
        val due = state.dashboard.editing.editingRemaining
        SummaryCardItem(
            label = "Editing Payment Due",
            value = FormatUtils.formatMaskedCurrency(due, state.amountsUnlocked),
            accentColor = if (due > 0.005) c.orangePrimary else c.paidGreen,
            isMoney = true
        )
    }

    // Strictly separate Shoot Earnings cards (never mixed with Editing income)
    val shootGridCards = remember(state.dashboard.shoot, state.amountsUnlocked, c) {
        val s = state.dashboard.shoot
        val unlocked = state.amountsUnlocked
        listOf(
            SummaryCardItem(
                label = "Total shoots",
                value = s.totalShoots.toString(),
                accentColor = c.shootBlue,
                isMoney = false
            ),
            SummaryCardItem(
                label = "Shoot se kamaya",
                value = FormatUtils.formatMaskedCurrency(s.shootTotalEarned, unlocked),
                accentColor = c.shootBlue,
                isMoney = true
            ),
            SummaryCardItem(
                label = "Shoot paisa mil gaya",
                value = FormatUtils.formatMaskedCurrency(s.shootPaisaReceived, unlocked),
                accentColor = c.paidGreen,
                isMoney = true
            ),
            SummaryCardItem(
                label = "Shoot advance received",
                value = FormatUtils.formatMaskedCurrency(s.shootAdvanceReceived, unlocked),
                accentColor = c.advanceTeal,
                isMoney = true
            )
        )
    }

    val shootRemainingCard = remember(state.dashboard.shoot, state.amountsUnlocked, c) {
        SummaryCardItem(
            label = "Shoot ka itna paisa lena hai",
            value = FormatUtils.formatMaskedCurrency(state.dashboard.shoot.shootRemaining, state.amountsUnlocked),
            accentColor = c.shootBlue,
            isMoney = true
        )
    }

    val onSummaryCardClick: (SummaryCardItem) -> Unit = { card ->
        if (card.isMoney && !state.amountsUnlocked) {
            showUnlockDialog = true
        } else {
            viewModel.recordUserActivity()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.pageBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 12.dp,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Compact Top Header Bar (No manual theme selector — follows device theme automatically)
            item(key = "header", contentType = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SAMYGRAPHER",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp
                            ),
                            color = c.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (state.amountsUnlocked) "Amounts visible • Auto-lock on" else "Amounts hidden",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.inkMuted
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Persistent Update Available Icon + Badge (stays visible until update is installed)
                        if (pendingApkUpdate != null) {
                            Surface(
                                onClick = {
                                    viewModel.recordUserActivity()
                                    onOpenPendingUpdate()
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = c.orangeSoftBg,
                                border = BorderStroke(1.dp, c.orangeBorder),
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("pending_update_icon_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.SystemUpdate,
                                        contentDescription = "Update available v${pendingApkUpdate.versionName}",
                                        tint = c.orangePrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 6.dp, end = 6.dp)
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(c.dangerRed)
                                            .testTag("pending_update_badge")
                                    )
                                }
                            }
                        }

                        // Eye Button (Amount Privacy Lock)
                        Surface(
                            onClick = handleEyeClick,
                            shape = RoundedCornerShape(10.dp),
                            color = if (state.amountsUnlocked) c.orangeSoftBg else c.cardSurface,
                            border = BorderStroke(1.dp, if (state.amountsUnlocked) c.orangeBorder else c.cardBorder),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("privacy_eye_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (state.amountsUnlocked) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = if (state.amountsUnlocked) "Hide amounts" else "Show amounts",
                                    tint = if (state.amountsUnlocked) c.orangePrimary else c.inkPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Lock Settings Button
                        Surface(
                            onClick = { showLockSettingsDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            color = c.cardSurface,
                            border = BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("lock_settings_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Lock settings",
                                    tint = c.inkSecondary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        // User Account / Sign Out Button
                        Box {
                            Surface(
                                onClick = { showAccountMenu = true },
                                shape = CircleShape,
                                color = c.cardSurface,
                                border = BorderStroke(1.dp, c.cardBorder),
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("account_menu_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (avatarRequest != null) {
                                        AsyncImage(
                                            model = avatarRequest,
                                            contentDescription = "Account menu",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(2.dp)
                                                .clip(CircleShape)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = "Account menu",
                                            tint = c.inkSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            DropdownMenu(
                                expanded = showAccountMenu,
                                onDismissRequest = { showAccountMenu = false },
                                modifier = Modifier.background(c.cardSurface)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = currentUser.displayName?.ifBlank { "Studio Owner" } ?: "Studio Owner",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.inkPrimary
                                    )
                                    Text(
                                        text = currentUser.email.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.inkMuted
                                    )
                                }
                                HorizontalDivider(color = c.cardBorder)
                                DropdownMenuItem(
                                    text = { Text("Lock Settings", color = c.inkPrimary) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Lock, contentDescription = null, tint = c.inkSecondary)
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        showLockSettingsDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Sign Out", color = c.dangerRed, fontWeight = FontWeight.SemiBold) },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = c.dangerRed)
                                    },
                                    onClick = {
                                        showAccountMenu = false
                                        onSignOutClick()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // A0. Monthly Dashboard Switcher Bar (automatically defaults to current calendar month)
            item(key = "monthly_dashboard_bar", contentType = "monthly_dashboard_bar") {
                val activeMonthLabel = state.selectedMonthFilter?.fullLabel() ?: "All Months"
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.cardSurface,
                    border = BorderStroke(1.dp, c.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monthly_dashboard_bar")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            onClick = { viewModel.stepDashboardMonth(-1) },
                            shape = RoundedCornerShape(10.dp),
                            color = c.surfaceSoft,
                            border = BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("dashboard_prev_month_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Previous month",
                                    tint = c.inkPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = activeMonthLabel,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = c.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            if (state.isViewingCurrentMonth) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = c.orangeSoftBg,
                                    border = BorderStroke(1.dp, c.orangeBorder)
                                ) {
                                    Text(
                                        text = "Current Month",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = c.orangePrimary,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp)
                                    )
                                }
                            } else {
                                Surface(
                                    onClick = { viewModel.selectCurrentMonth() },
                                    shape = RoundedCornerShape(50),
                                    color = c.orangeSoftBg,
                                    border = BorderStroke(1.dp, c.orangeBorder),
                                    modifier = Modifier.testTag("dashboard_current_month_button")
                                ) {
                                    Text(
                                        text = "This Month (${state.currentCalendarMonth.shortLabel()})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = c.orangePrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = { viewModel.stepDashboardMonth(1) },
                            shape = RoundedCornerShape(10.dp),
                            color = c.surfaceSoft,
                            border = BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("dashboard_next_month_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Next month",
                                    tint = c.inkPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // A0b. Smart Quick Project Update CTA (1-tap Voice / Batch right from dashboard)
            item(key = "quick_update_cta", contentType = "quick_update_cta") {
                Surface(
                    onClick = {
                        viewModel.recordUserActivity()
                        showQuickUpdateDialog = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = c.orangeSoftBg,
                    border = BorderStroke(1.dp, c.orangeBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("quick_update_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(c.orangePrimary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = "Quick Voice Update",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Quick Update (Voice / Batch)",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = c.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Hindi/Hinglish bolkar ya 1-tap batch status badlein",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            tint = c.orangePrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // A1. Separate Editing Accounting Section
            item(key = "editing_earnings_section", contentType = "earnings_section") {
                val monthScope = state.selectedMonthFilter?.shortLabel() ?: "All Months"
                Column(
                    modifier = Modifier.testTag("editing_earnings_section"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EarningsSectionLabel(
                        title = "Editing Accounting • $monthScope",
                        dotColor = c.orangePrimary
                    )
                    editingGridCards.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { card ->
                                DashboardSummaryCard(
                                    item = card,
                                    onClick = { onSummaryCardClick(card) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    RemainingSummaryRowCard(
                        item = editingRemainingCard,
                        onClick = { onSummaryCardClick(editingRemainingCard) },
                        modifier = Modifier.testTag("editing_outstanding_card")
                    )

                    // Monthly Opening -> Period -> Closing Editing Accounting Report
                    state.monthlyEditingReport?.let { rep ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = c.surfaceSoft,
                            border = BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("monthly_editing_ledger_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Monthly Editing Report ($monthScope)",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = c.inkPrimary
                                    )
                                    if (rep.openingPaymentDue > 0.005) {
                                        StatusTag(
                                            label = "Opening Due: ${FormatUtils.formatMaskedCurrency(rep.openingPaymentDue, state.amountsUnlocked)}",
                                            backgroundColor = c.orangeSoftBg,
                                            textColor = c.orangePrimary
                                        )
                                    }
                                }
                                val ledgerItems = listOf(
                                    SummaryCardItem(
                                        label = "Opening Advance Balance",
                                        value = FormatUtils.formatMaskedCurrency(rep.openingAdvanceBalance, state.amountsUnlocked),
                                        accentColor = c.advanceTeal,
                                        isMoney = true
                                    ),
                                    SummaryCardItem(
                                        label = "Advance Received During Period",
                                        value = FormatUtils.formatMaskedCurrency(rep.advanceReceivedDuringPeriod, state.amountsUnlocked),
                                        accentColor = c.paidGreen,
                                        isMoney = true
                                    ),
                                    SummaryCardItem(
                                        label = "Editing Work Completed During Period",
                                        value = FormatUtils.formatMaskedCurrency(rep.editingWorkCompletedDuringPeriod, state.amountsUnlocked),
                                        accentColor = c.orangePrimary,
                                        isMoney = true
                                    ),
                                    SummaryCardItem(
                                        label = "Payments Adjusted",
                                        value = FormatUtils.formatMaskedCurrency(rep.paymentsAdjusted, state.amountsUnlocked),
                                        accentColor = c.inkPrimary,
                                        isMoney = true
                                    ),
                                    SummaryCardItem(
                                        label = "Closing Advance Balance",
                                        value = FormatUtils.formatMaskedCurrency(rep.closingAdvanceBalance, state.amountsUnlocked),
                                        accentColor = if (rep.closingAdvanceBalance > 0.005) c.advanceTeal else c.inkPrimary,
                                        isMoney = true
                                    ),
                                    SummaryCardItem(
                                        label = "Closing Payment Due",
                                        value = FormatUtils.formatMaskedCurrency(rep.closingPaymentDue, state.amountsUnlocked),
                                        accentColor = if (rep.closingPaymentDue > 0.005) c.orangePrimary else c.paidGreen,
                                        isMoney = true
                                    )
                                )
                                ledgerItems.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        pair.forEach { tile ->
                                            DashboardSummaryCard(
                                                item = tile,
                                                onClick = { onSummaryCardClick(tile) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.editingAudit.hasIssues) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.surfaceSoft,
                            border = BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editing_audit_banner")
                        ) {
                            Text(
                                text = "Data Audit Notice: ${state.editingAudit.summaryMessage()}",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = c.pendingAmber,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            // A2. Separate Shoot Earnings Section (NEVER mixed with Editing)
            item(key = "shoot_earnings_section", contentType = "earnings_section") {
                val monthScope = state.selectedMonthFilter?.shortLabel() ?: "All Months"
                Column(
                    modifier = Modifier.testTag("shoot_earnings_section"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EarningsSectionLabel(
                        title = "Shoot Earnings • $monthScope",
                        dotColor = c.shootBlue
                    )
                    shootGridCards.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { card ->
                                DashboardSummaryCard(
                                    item = card,
                                    onClick = { onSummaryCardClick(card) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    RemainingSummaryRowCard(
                        item = shootRemainingCard,
                        onClick = { onSummaryCardClick(shootRemainingCard) },
                        modifier = Modifier.testTag("shoot_outstanding_card")
                    )
                }
            }

            // B. Search Field below Dashboard
            item(key = "search_bar", contentType = "search_bar") {
                TrackerSearchBar(
                    query = viewModel.searchQueryInput,
                    onQueryChange = { viewModel.updateSearchQuery(it) }
                )
            }

            // C. Horizontally scrollable rounded Project Status Filters (including new Edited filter)
            item(key = "status_filters", contentType = "status_filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StageFilterOptions.forEach { (stage, label) ->
                        val selected = state.selectedStageFilter == stage
                        val count = state.stageCounts[stage] ?: 0
                        Surface(
                            onClick = { viewModel.selectStageFilter(stage) },
                            shape = RoundedCornerShape(50),
                            color = if (selected) c.orangePrimary else c.cardSurface,
                            border = BorderStroke(
                                1.dp,
                                if (selected) c.orangePrimary else c.cardBorder
                            ),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("filter_${stage?.name?.lowercase() ?: "sab"}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "$label ($count)",
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                    color = if (selected) Color.White else c.inkPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // D. Three Colored Main Action Buttons in ONE Row
            item(key = "main_actions", contentType = "main_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.recordUserActivity()
                            editingProject = null
                            showProjectForm = true
                        },
                        modifier = Modifier
                            .weight(1.15f)
                            .height(46.dp)
                            .testTag("action_new_project"),
                        shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "+ Naya Project",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = {
                            viewModel.recordUserActivity()
                            editingShoot = null
                            showShootForm = true
                        },
                        modifier = Modifier
                            .weight(0.85f)
                            .height(46.dp)
                            .testTag("action_new_shoot"),
                        shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.shootBlue,
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "+ Shoot",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = {
                            viewModel.recordUserActivity()
                            editingPayment = null
                            showPaymentForm = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("action_new_payment"),
                        shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.paidGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "+ Paisa mila",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // D2. Month-wise Sorting & Custom Date Range Filter + Invoice Generator
            item(key = "project_month_date_filter", contentType = "project_filter") {
                ProjectMonthAndDateRangeCard(
                    selectedMonthFilter = state.selectedMonthFilter,
                    availableMonths = state.availableMonths,
                    availableYears = state.availableYears,
                    dateRangeStart = state.dateRangeStart,
                    dateRangeEnd = state.dateRangeEnd,
                    dateRangeSummary = state.dateRangeSummary,
                    amountsUnlocked = state.amountsUnlocked,
                    onSelectMonthFilter = { viewModel.selectMonthFilter(it) },
                    onUpdateDateRange = { start, end -> viewModel.updateDateRange(start, end) },
                    onClearDateRange = { viewModel.clearDateRange() },
                    onAmountTap = {
                        if (!state.amountsUnlocked) showUnlockDialog = true
                        else viewModel.recordUserActivity()
                    },
                    onGenerateMonthlyInvoiceClick = {
                        viewModel.recordUserActivity()
                        val targetMonth = state.selectedMonthFilter ?: state.currentCalendarMonth
                        if (!state.amountsUnlocked) {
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
                    onGenerateInvoiceClick = {
                        viewModel.recordUserActivity()
                        if (!state.isDateRangeActive) {
                            viewModel.showMessage("Invoice banane ke liye pehle valid Start Date aur End Date select karein.")
                        } else if (!state.amountsUnlocked) {
                            invoiceMonthFilter = null
                            pendingOpenInvoiceAfterUnlock = true
                            pendingOpenMonthlyInvoiceAfterUnlock = false
                            viewModel.showMessage("Invoice dekhne ke liye pehle amounts unlock karein.")
                            showUnlockDialog = true
                        } else {
                            invoiceMonthFilter = null
                            showInvoiceDialog = true
                        }
                    }
                )
            }

            // E1. Projects Section (non-Edited projects on Sab, or selected non-Edited filter)
            if (state.showGeneralProjectsSection) {
                item(key = "projects_header", contentType = "section_header") {
                    SectionTitleRow(
                        title = "Projects",
                        count = state.generalProjects.size
                    )
                }

                if (state.generalProjects.isEmpty()) {
                    item(key = "projects_empty", contentType = "empty_card") {
                        TrackerCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = if (state.searchQuery.isNotBlank() || state.selectedStageFilter != null) {
                                    "Is filter ya search mein koi project nahi mila."
                                } else if (state.commonEditedProjects.isNotEmpty()) {
                                    "Saare active projects abhi Edited section mein hain."
                                } else {
                                    "Abhi koi project nahi hai. '+ Naya Project' se shuru karein."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.inkSecondary
                            )
                        }
                    }
                } else {
                    items(
                        items = visibleGeneralProjects,
                        key = { "project_${it.id}" },
                        contentType = { "project_card" }
                    ) { project ->
                        ProjectTrackerCard(
                            project = project,
                            paymentBadge = state.paymentBadges[project.id] ?: PaymentBadgeStatus.UNPAID,
                            amountsUnlocked = state.amountsUnlocked,
                            onAmountTap = {
                                if (!state.amountsUnlocked) showUnlockDialog = true
                            },
                            onMarkEditedClick = {
                                viewModel.recordUserActivity()
                                pendingWorkflowTransition = WorkflowTransitionRequest(
                                    project = project,
                                    targetStage = ProjectStage.EDITED
                                )
                            },
                            onNextStage = {
                                viewModel.recordUserActivity()
                                project.stageEnum().nextStage()?.let { next ->
                                    pendingWorkflowTransition = WorkflowTransitionRequest(
                                        project = project,
                                        targetStage = next
                                    )
                                }
                            },
                            onDirectClose = {
                                viewModel.recordUserActivity()
                                if (project.stageEnum().canDirectClose()) {
                                    pendingWorkflowTransition = WorkflowTransitionRequest(
                                        project = project,
                                        targetStage = ProjectStage.PROJECT_CLOSE,
                                        isDirectClose = true
                                    )
                                }
                            },
                            onPreviousStage = { viewModel.revertProjectStage(project) },
                            onWhatsAppClick = {
                                viewModel.recordUserActivity()
                                whatsappDeliveryProject = project
                            },
                            onEdit = {
                                viewModel.recordUserActivity()
                                editingProject = project
                                showProjectForm = true
                            },
                            onDelete = {
                                viewModel.recordUserActivity()
                                pendingDeleteProject = project
                            }
                        )
                    }
                    if (visibleGeneralProjects.size < state.generalProjects.size) {
                        val remaining = state.generalProjects.size - visibleGeneralProjects.size
                        item(key = "projects_load_more", contentType = "load_more") {
                            LoadMoreRowButton(
                                remainingCount = remaining,
                                onClick = {
                                    viewModel.recordUserActivity()
                                    generalProjectsLimit += LIST_PAGE_SIZE
                                }
                            )
                        }
                    }
                }
            }

            // E2. ONE Common "Edited" Section (all Edited projects together, newest Edited first, zero duplicates)
            if (state.showCommonEditedSection) {
                item(key = "common_edited_header", contentType = "section_header") {
                    if (state.showGeneralProjectsSection) {
                        Spacer(Modifier.height(4.dp))
                    }
                    SectionTitleRow(
                        title = "Edited",
                        count = state.commonEditedProjects.size,
                        modifier = Modifier.testTag("common_edited_section_header")
                    )
                }

                if (state.commonEditedProjects.isEmpty()) {
                    item(key = "common_edited_empty", contentType = "empty_card") {
                        TrackerCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = if (state.searchQuery.isNotBlank()) {
                                    "Search se koi Edited project match nahi hua."
                                } else {
                                    "Abhi koi Edited project nahi hai. Kisi project par 'Edited' dabakar date confirm karein."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.inkSecondary
                            )
                        }
                    }
                } else {
                    items(
                        items = visibleEditedProjects,
                        key = { "edited_${it.id}" },
                        contentType = { "project_card" }
                    ) { project ->
                        ProjectTrackerCard(
                            project = project,
                            paymentBadge = state.paymentBadges[project.id] ?: PaymentBadgeStatus.UNPAID,
                            amountsUnlocked = state.amountsUnlocked,
                            onAmountTap = {
                                if (!state.amountsUnlocked) showUnlockDialog = true
                            },
                            onMarkEditedClick = {
                                viewModel.recordUserActivity()
                                pendingWorkflowTransition = WorkflowTransitionRequest(
                                    project = project,
                                    targetStage = ProjectStage.EDITED
                                )
                            },
                            onNextStage = {
                                viewModel.recordUserActivity()
                                project.stageEnum().nextStage()?.let { next ->
                                    pendingWorkflowTransition = WorkflowTransitionRequest(
                                        project = project,
                                        targetStage = next
                                    )
                                }
                            },
                            onDirectClose = {
                                viewModel.recordUserActivity()
                                if (project.stageEnum().canDirectClose()) {
                                    pendingWorkflowTransition = WorkflowTransitionRequest(
                                        project = project,
                                        targetStage = ProjectStage.PROJECT_CLOSE,
                                        isDirectClose = true
                                    )
                                }
                            },
                            onPreviousStage = { viewModel.revertProjectStage(project) },
                            onWhatsAppClick = {
                                viewModel.recordUserActivity()
                                whatsappDeliveryProject = project
                            },
                            onEdit = {
                                viewModel.recordUserActivity()
                                editingProject = project
                                showProjectForm = true
                            },
                            onDelete = {
                                viewModel.recordUserActivity()
                                pendingDeleteProject = project
                            }
                        )
                    }
                    if (visibleEditedProjects.size < state.commonEditedProjects.size) {
                        val remaining = state.commonEditedProjects.size - visibleEditedProjects.size
                        item(key = "edited_load_more", contentType = "load_more") {
                            LoadMoreRowButton(
                                remainingCount = remaining,
                                onClick = {
                                    viewModel.recordUserActivity()
                                    editedProjectsLimit += LIST_PAGE_SIZE
                                }
                            )
                        }
                    }
                }
            }

            // F. Shoots Section
            item(key = "shoots_header", contentType = "section_header") {
                Spacer(Modifier.height(4.dp))
                SectionTitleRow(
                    title = "Shoots",
                    count = state.filteredShoots.size
                )
            }

            if (state.filteredShoots.isEmpty()) {
                item(key = "shoots_empty", contentType = "empty_card") {
                    TrackerCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = if (state.searchQuery.isNotBlank()) {
                                "Search se koi shoot match nahi hua."
                            } else {
                                "Abhi koi shoot record nahi hai. '+ Shoot' se add karein."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.inkSecondary
                        )
                    }
                }
            } else {
                items(
                    items = visibleShoots,
                    key = { "shoot_${it.id}" },
                    contentType = { "shoot_card" }
                ) { shoot ->
                    ShootTrackerCard(
                        shoot = shoot,
                        amountsUnlocked = state.amountsUnlocked,
                        onAmountTap = {
                            if (!state.amountsUnlocked) showUnlockDialog = true
                        },
                        onEdit = {
                            viewModel.recordUserActivity()
                            editingShoot = shoot
                            showShootForm = true
                        },
                        onDelete = {
                            viewModel.recordUserActivity()
                            pendingDeleteShoot = shoot
                        }
                    )
                }
                if (visibleShoots.size < state.filteredShoots.size) {
                    val remaining = state.filteredShoots.size - visibleShoots.size
                    item(key = "shoots_load_more", contentType = "load_more") {
                        LoadMoreRowButton(
                            remainingCount = remaining,
                            onClick = {
                                viewModel.recordUserActivity()
                                shootsLimit += LIST_PAGE_SIZE
                            }
                        )
                    }
                }
            }

            // G. Payments (jo mile) Section
            item(key = "payments_header", contentType = "section_header") {
                Spacer(Modifier.height(4.dp))
                SectionTitleRow(
                    title = "Payments (jo mile)",
                    count = state.filteredPayments.size
                )
            }

            if (state.filteredPayments.isEmpty()) {
                item(key = "payments_empty", contentType = "empty_card") {
                    TrackerCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = if (state.searchQuery.isNotBlank()) {
                                "Search se koi payment match nahi hua."
                            } else {
                                "Abhi koi payment entry nahi hai. '+ Paisa mila' se record karein."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.inkSecondary
                        )
                    }
                }
            } else {
                items(
                    items = visiblePayments,
                    key = { "payment_${it.id}" },
                    contentType = { "payment_card" }
                ) { payment ->
                    PaymentTrackerCard(
                        payment = payment,
                        amountsUnlocked = state.amountsUnlocked,
                        onAmountTap = {
                            if (!state.amountsUnlocked) showUnlockDialog = true
                        },
                        onEdit = {
                            viewModel.recordUserActivity()
                            editingPayment = payment
                            showPaymentForm = true
                        },
                        onDelete = {
                            viewModel.recordUserActivity()
                            pendingDeletePayment = payment
                        }
                    )
                }
                if (visiblePayments.size < state.filteredPayments.size) {
                    val remaining = state.filteredPayments.size - visiblePayments.size
                    item(key = "payments_load_more", contentType = "load_more") {
                        LoadMoreRowButton(
                            remainingCount = remaining,
                            onClick = {
                                viewModel.recordUserActivity()
                                paymentsLimit += LIST_PAGE_SIZE
                            }
                        )
                    }
                }
            }

            // H. Backup Section (ONLY two original buttons)
            item(key = "backup_section", contentType = "backup_section") {
                Spacer(Modifier.height(4.dp))
                TrackerCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Backup",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.inkPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Apne projects, shoots aur payments ka JSON backup copy ya restore karein.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.recordUserActivity()
                                viewModel.exportBackupJsonAsync { backupJson ->
                                    clipboardManager.setText(AnnotatedString(backupJson))
                                    viewModel.showMessage("Backup clipboard par copy ho gaya")
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("backup_copy_button"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, c.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.cardSurface,
                                contentColor = c.inkPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Backup copy karo",
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.recordUserActivity()
                                showBackupRestoreDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("backup_restore_button"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, c.orangeBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.orangeSoftBg,
                                contentColor = c.orangePrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Restore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Backup wapas lao",
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = c.cardBorder)
                    Spacer(Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = {
                            viewModel.recordUserActivity()
                            wipeErrorText = null
                            showWipeAllDataDialog = true
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wipe_all_data_button"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, c.dangerRed.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = c.dangerSoftBg,
                            contentColor = c.dangerRed
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteForever,
                            contentDescription = "Wipe All Data",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Wipe All Data",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    // Dialogs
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
        PaymentFormDialog(
            initial = editingPayment,
            isSubmitting = isSubmitting,
            onDismiss = { showPaymentForm = false },
            onSave = { payment ->
                viewModel.savePayment(payment) { showPaymentForm = false }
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
                        editingProject = null
                        editingShoot = null
                        editingPayment = null
                        pendingWorkflowTransition = null
                        pendingDeleteProject = null
                        pendingDeleteShoot = null
                        pendingDeletePayment = null
                        generalProjectsLimit = LIST_PAGE_SIZE
                        editedProjectsLimit = LIST_PAGE_SIZE
                        shootsLimit = LIST_PAGE_SIZE
                        paymentsLimit = LIST_PAGE_SIZE
                        coroutineScope.launch { listState.animateScrollToItem(0) }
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

    if (showUnlockDialog) {
        UnlockAmountsDialog(
            settings = state.privacySettings,
            onUnlocked = {
                viewModel.unlockAmounts()
                showUnlockDialog = false
                if (pendingOpenMonthlyInvoiceAfterUnlock) {
                    pendingOpenMonthlyInvoiceAfterUnlock = false
                    pendingOpenInvoiceAfterUnlock = false
                    invoiceMonthFilter = invoiceMonthFilter ?: state.selectedMonthFilter ?: state.currentCalendarMonth
                    showInvoiceDialog = true
                } else if (pendingOpenInvoiceAfterUnlock && state.isDateRangeActive) {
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
                    if (pendingOpenMonthlyInvoiceAfterUnlock) {
                        pendingOpenMonthlyInvoiceAfterUnlock = false
                        pendingOpenInvoiceAfterUnlock = false
                        invoiceMonthFilter = invoiceMonthFilter ?: state.selectedMonthFilter ?: state.currentCalendarMonth
                        showInvoiceDialog = true
                    } else if (pendingOpenInvoiceAfterUnlock && state.isDateRangeActive) {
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
            message = "Yeh payment entry (${FormatUtils.formatDateDisplay(payment.date)}) delete ho jayegi.",
            onConfirm = { viewModel.deletePayment(payment.id) },
            onDismiss = { pendingDeletePayment = null }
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

@Composable
private fun EarningsSectionLabel(
    title: String,
    dotColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier.padding(horizontal = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = TrackerColors.inkPrimary
        )
    }
}

@Composable
private fun DashboardSummaryCard(
    item: SummaryCardItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 80.dp),
        shape = RoundedCornerShape(14.dp),
        color = c.cardSurface,
        border = BorderStroke(1.dp, c.cardBorder),
        shadowElevation = 0.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.5.sp
                ),
                color = c.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.value,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 19.sp
                ),
                color = item.accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RemainingSummaryRowCard(
    item: SummaryCardItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = c.cardSurface,
        border = BorderStroke(1.dp, c.cardBorder),
        shadowElevation = 0.5.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            )
            Text(
                text = item.value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp
                ),
                color = item.accentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SectionTitleRow(
    title: String,
    count: Int,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = c.inkPrimary
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = c.surfaceSoft,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun LoadMoreRowButton(
    remainingCount: Int,
    onClick: () -> Unit
) {
    val c = TrackerColors
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, c.cardBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = c.cardSurface,
            contentColor = c.inkSecondary
        )
    ) {
        Text(
            text = "Aur dikhao (+$remainingCount)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun ProjectTrackerCard(
    project: TrackerProject,
    paymentBadge: PaymentBadgeStatus,
    amountsUnlocked: Boolean,
    onAmountTap: () -> Unit,
    onMarkEditedClick: () -> Unit,
    onNextStage: () -> Unit,
    onDirectClose: () -> Unit,
    onPreviousStage: () -> Unit,
    onWhatsAppClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val c = TrackerColors
    val stage = project.stageEnum()
    val nextStageLabel = stage.nextActionLabel
    val canDirectClose = stage.canDirectClose()
    val hasPrevStage = stage.previousStage() != null

    TrackerCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_card_${project.id}")
    ) {
        // Row 1: Project Name + Amount
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.projectName,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    ),
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = project.client,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = c.inkSecondary
                )
            }

            Spacer(Modifier.width(10.dp))

            Text(
                text = FormatUtils.formatMaskedCurrency(project.amount, amountsUnlocked),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                ),
                color = c.inkPrimary,
                modifier = Modifier.clickable(onClick = onAmountTap)
            )
        }

        Spacer(Modifier.height(8.dp))

        // Row 2: Metadata (Quantity, Edit date, Edited date when available, Drive number when available)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Qty: ${project.quantity}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = c.inkSecondary
                )
                Text(
                    text = "Date: ${FormatUtils.formatDateDisplay(project.editDate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted
                )
            }

            // Display recorded actual date & time for workflow steps up to the current active stage
            val editedStamp = project.timestampForStage(ProjectStage.EDITED)
            if (stage.ordinal >= ProjectStage.EDITED.ordinal && editedStamp.isNotBlank()) {
                WorkflowTimestampLine(
                    label = "Edited",
                    formattedValue = FormatUtils.formatDateTimeDisplay(editedStamp),
                    tint = c.stageEditedText
                )
            }
            if (stage.ordinal >= ProjectStage.CLIENT_KO_BHEJA.ordinal && project.sentToClientAt.isNotBlank()) {
                WorkflowTimestampLine(
                    label = "Client ko bheja",
                    formattedValue = FormatUtils.formatDateTimeDisplay(project.sentToClientAt),
                    tint = c.stageSentText
                )
            }
            if (stage.ordinal >= ProjectStage.CLIENT_NE_CHANGES_DIYE.ordinal && project.changesRequestedAt.isNotBlank()) {
                WorkflowTimestampLine(
                    label = "Changes diye",
                    formattedValue = FormatUtils.formatDateTimeDisplay(project.changesRequestedAt),
                    tint = c.stageChangesText
                )
            }
            if (stage.ordinal >= ProjectStage.CHANGES_HO_GAYE.ordinal && project.changesDoneAt.isNotBlank()) {
                WorkflowTimestampLine(
                    label = "Changes ho gaye",
                    formattedValue = FormatUtils.formatDateTimeDisplay(project.changesDoneAt),
                    tint = c.stageChangesDoneText
                )
            }
            if (stage == ProjectStage.PROJECT_CLOSE && project.closedAt.isNotBlank()) {
                WorkflowTimestampLine(
                    label = "Project close",
                    formattedValue = FormatUtils.formatDateTimeDisplay(project.closedAt),
                    tint = c.stageClosedText
                )
            }

            if (project.driveNumber.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = c.inkMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Drive: ${project.driveNumber}",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = c.inkSecondary
                    )
                }
            }

            if (project.notes.isNotBlank()) {
                Text(
                    text = project.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Row 3: Status & Paid labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StageBadge(stage = stage)
            PaymentBadge(status = paymentBadge)
        }

        Spacer(Modifier.height(12.dp))

        // Row 4: Primary Action Button — "Edited" (opens date dialog) BEFORE "Client ko bheja"
        if (stage == ProjectStage.EDITING_CHAL_RAHI_HAI) {
            Button(
                onClick = onMarkEditedClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .testTag("project_mark_edited_${project.id}"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.orangePrimary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.EventAvailable,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Edited",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
        } else if (nextStageLabel != null) {
            Button(
                onClick = onNextStage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .testTag("project_next_stage_${project.id}"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.orangePrimary,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = nextStageLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Row 5: Seedha close (no changes) when applicable
        if (canDirectClose) {
            OutlinedButton(
                onClick = onDirectClose,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .testTag("project_direct_close_${project.id}"),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, c.paidGreenBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = c.paidGreenSoftBg,
                    contentColor = c.paymentPaidText
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircleOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Seedha close (no changes)",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Row 5b: Project-wise WhatsApp Client Delivery (Google Drive link + message templates)
        OutlinedButton(
            onClick = onWhatsAppClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 42.dp)
                .testTag("project_whatsapp_${project.id}"),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, c.paidGreenBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = c.paidGreenSoftBg,
                contentColor = c.paidGreen
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Share,
                contentDescription = "Send project via WhatsApp",
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "WhatsApp Client Delivery",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(8.dp))

        // Row 6: Pichhla step (when available) + Outlined Edit + Outlined Delete
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasPrevStage) {
                SmallOutlinedButton(
                    text = "Pichhla step",
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = onPreviousStage,
                    textColor = c.inkSecondary,
                    borderColor = c.cardBorder,
                    modifier = Modifier
                        .weight(1.25f)
                        .testTag("project_prev_stage_${project.id}")
                )
            }
            SmallOutlinedButton(
                text = "Edit",
                onClick = onEdit,
                textColor = c.inkPrimary,
                borderColor = c.cardBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("project_edit_${project.id}")
            )
            SmallOutlinedButton(
                text = "Delete",
                onClick = onDelete,
                textColor = c.dangerRed,
                borderColor = c.dangerBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("project_delete_${project.id}")
            )
        }

        // Dashed separator above Project History / Log
        if (project.history.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            DashedDivider()
            Spacer(Modifier.height(9.dp))

            Text(
                text = "History / Log",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkMuted
            )
            Spacer(Modifier.height(5.dp))

            var showAllHistory by remember(project.id) { mutableStateOf(false) }
            val reversedHistory = remember(project.history) { project.history.asReversed() }
            val displayedHistory = remember(reversedHistory, showAllHistory) {
                if (showAllHistory || reversedHistory.size <= 6) reversedHistory else reversedHistory.take(6)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                displayedHistory.forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = buildString {
                                append("• ")
                                append(entry.action)
                                if (entry.note.isNotBlank()) {
                                    append(" (${entry.note})")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        if (entry.timestamp.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = entry.timestamp,
                                style = MaterialTheme.typography.labelSmall,
                                color = c.inkMuted
                            )
                        }
                    }
                }
                if (reversedHistory.size > 6) {
                    Text(
                        text = if (showAllHistory) "Kam history dikhayein" else "Poori history dekhein (+${reversedHistory.size - 6})",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = c.orangePrimary,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clickable { showAllHistory = !showAllHistory }
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkflowTimestampLine(
    label: String,
    formattedValue: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.Default.EventAvailable,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = "$label: $formattedValue",
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = tint
        )
    }
}

@Composable
private fun ShootTrackerCard(
    shoot: TrackerShoot,
    amountsUnlocked: Boolean,
    onAmountTap: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val c = TrackerColors
    TrackerCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shoot_card_${shoot.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = shoot.functionName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = c.inkPrimary
                )
                Text(
                    text = shoot.client,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.inkSecondary
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = FormatUtils.formatMaskedCurrency(shoot.amount, amountsUnlocked),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                color = c.shootBlue,
                modifier = Modifier.clickable(onClick = onAmountTap)
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusTag(
                label = shoot.styleEnum().label,
                backgroundColor = c.orangeSoftBg,
                textColor = c.orangePrimary
            )
            StatusTag(
                label = shoot.durationEnum().label,
                backgroundColor = c.shootBlueSoftBg,
                textColor = c.shootBlue
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = FormatUtils.formatDateDisplay(shoot.shootDate),
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted
            )
        }

        if (shoot.venue.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = c.inkMuted,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = shoot.venue,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary
                )
            }
        }

        if (shoot.notes.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = shoot.notes,
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SmallOutlinedButton(
                text = "Edit",
                onClick = onEdit,
                textColor = c.inkPrimary,
                borderColor = c.cardBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("shoot_edit_${shoot.id}")
            )
            SmallOutlinedButton(
                text = "Delete",
                onClick = onDelete,
                textColor = c.dangerRed,
                borderColor = c.dangerBorder,
                modifier = Modifier
                    .weight(1f)
                    .testTag("shoot_delete_${shoot.id}")
            )
        }
    }
}

@Composable
private fun PaymentTrackerCard(
    payment: TrackerPayment,
    amountsUnlocked: Boolean,
    onAmountTap: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val c = TrackerColors
    val category = payment.categoryEnum()
    TrackerCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("payment_card_${payment.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = FormatUtils.formatMaskedCurrency(payment.amount, amountsUnlocked),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = c.paidGreen,
                        modifier = Modifier.clickable(onClick = onAmountTap)
                    )
                    StatusTag(
                        label = category.label,
                        backgroundColor = if (category == PaymentCategory.EDITING) c.orangeSoftBg else c.shootBlueSoftBg,
                        textColor = if (category == PaymentCategory.EDITING) c.orangePrimary else c.shootBlue
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = FormatUtils.formatDateDisplay(payment.date),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted
                )
                if (payment.note.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = payment.note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkSecondary
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallOutlinedButton(
                    text = "Edit",
                    onClick = onEdit,
                    textColor = c.inkPrimary,
                    borderColor = c.cardBorder,
                    modifier = Modifier.testTag("payment_edit_${payment.id}")
                )
                SmallOutlinedButton(
                    text = "Delete",
                    onClick = onDelete,
                    textColor = c.dangerRed,
                    borderColor = c.dangerBorder,
                    modifier = Modifier.testTag("payment_delete_${payment.id}")
                )
            }
        }
    }
}
