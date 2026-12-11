package com.example.ui.accounts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.accounts.*
import com.example.data.*
import com.example.ui.components.StudioDatePickerField
import com.example.ui.components.TrackerCard
import com.example.ui.theme.TrackerColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Dedicated Reports & PDF Generation Screen supporting all 6 Sulok Editing Account report types,
 * in-app preview, zero-permission SAF Download PDF, FileProvider Share PDF, and Classic Invoice access.
 */
@Composable
fun SulokReportsScreen(
    projects: List<TrackerProject>,
    payments: List<TrackerPayment>,
    amountsUnlocked: Boolean,
    initialPeriod: SulokPeriodSelection,
    onRequestUnlock: () -> Unit,
    onOpenClassicInvoice: (YearMonthFilter) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val todayIso = remember { KolkataTime.todayIso() }

    var selectedType by remember { mutableStateOf(SulokReportType.MONTHLY_EDITING) }
    var selectedMonthYear by remember {
        mutableStateOf(
            (initialPeriod as? SulokPeriodSelection.MonthYear)?.yearMonth
                ?: YearMonthFilter.currentMonth(todayIso)
        )
    }
    var useCustomRange by remember {
        mutableStateOf(initialPeriod is SulokPeriodSelection.CustomRange)
    }
    var customStart by remember {
        mutableStateOf(
            (initialPeriod as? SulokPeriodSelection.CustomRange)?.startDateIso
                ?: selectedMonthYear.startDateIso()
        )
    }
    var customEnd by remember {
        mutableStateOf(
            (initialPeriod as? SulokPeriodSelection.CustomRange)?.endDateIso ?: todayIso
        )
    }
    var showMonthYearPicker by remember { mutableStateOf(false) }
    var isExportingPdf by remember { mutableStateOf(false) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }

    val effectivePeriodSelection: SulokPeriodSelection = remember(
        selectedType, selectedMonthYear, useCustomRange, customStart, customEnd
    ) {
        when (selectedType) {
            SulokReportType.ALL_TIME_EDITING -> SulokPeriodSelection.AllTime
            SulokReportType.MONTHLY_EDITING -> SulokPeriodSelection.MonthYear(selectedMonthYear)
            SulokReportType.CUSTOM_DATE_RANGE -> SulokPeriodSelection.CustomRange(customStart, customEnd)
            else -> if (useCustomRange) {
                SulokPeriodSelection.CustomRange(customStart, customEnd)
            } else {
                SulokPeriodSelection.MonthYear(selectedMonthYear)
            }
        }
    }

    val reportData = remember(selectedType, projects, payments, effectivePeriodSelection, todayIso) {
        SulokReportPdfExporter.buildReportData(
            reportType = selectedType,
            projects = projects,
            payments = payments,
            selection = effectivePeriodSelection,
            todayIso = todayIso
        )
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val file = pendingSaveFile
        pendingSaveFile = null
        if (uri != null && file != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    SulokReportPdfExporter.writePdfToUri(context, file, uri)
                }
                res.fold(
                    onSuccess = { onShowMessage("PDF report save ho gaya!") },
                    onFailure = { onShowMessage(it.localizedMessage ?: "PDF save nahi ho saka.") }
                )
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("sulok_reports_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Report Type Selector
        item(key = "report_type_selector") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "REPORTS & PDF STATEMENTS",
                    style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = c.orangePrimary
                )
                Text(
                    text = "Sulok Editing Account Reports",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = c.inkPrimary
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SulokReportType.entries.forEach { type ->
                        val isSel = selectedType == type
                        FilterChip(
                            selected = isSel,
                            onClick = {
                                selectedType = type
                                if (type == SulokReportType.CUSTOM_DATE_RANGE) useCustomRange = true
                                if (type == SulokReportType.MONTHLY_EDITING) useCustomRange = false
                            },
                            label = {
                                Text(
                                    text = type.shortLabel,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.orangePrimary,
                                selectedLabelColor = Color.White,
                                containerColor = c.cardSurface,
                                labelColor = c.inkSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSel,
                                borderColor = c.cardBorder,
                                selectedBorderColor = c.orangePrimary
                            ),
                            modifier = Modifier.testTag("report_type_${type.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = selectedType.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary
                )
            }
        }

        // 2. Period Selector Card (unless All-Time)
        if (selectedType != SulokReportType.ALL_TIME_EDITING) {
            item(key = "report_period_picker") {
                TrackerCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Report Period",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = c.inkPrimary
                        )
                        if (selectedType !in setOf(SulokReportType.MONTHLY_EDITING, SulokReportType.CUSTOM_DATE_RANGE)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = !useCustomRange,
                                    onClick = { useCustomRange = false },
                                    label = { Text("Month", style = MaterialTheme.typography.labelSmall) }
                                )
                                FilterChip(
                                    selected = useCustomRange,
                                    onClick = { useCustomRange = true },
                                    label = { Text("Custom", style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (selectedType == SulokReportType.CUSTOM_DATE_RANGE ||
                        (selectedType != SulokReportType.MONTHLY_EDITING && useCustomRange)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioDatePickerField(
                                label = "Start Date",
                                value = customStart,
                                onValueChange = { customStart = it },
                                modifier = Modifier.weight(1f)
                            )
                            StudioDatePickerField(
                                label = "End Date",
                                value = customEnd,
                                onValueChange = { customEnd = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        reportData.dashboard.period.errorMessage?.let { err ->
                            Spacer(Modifier.height(6.dp))
                            Text(text = err, style = MaterialTheme.typography.bodySmall, color = c.dangerRed)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { selectedMonthYear = selectedMonthYear.previousMonth() }) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Month", tint = c.inkPrimary)
                            }
                            TextButton(onClick = { showMonthYearPicker = true }) {
                                Icon(
                                    Icons.Default.CalendarMonth,
                                    contentDescription = null,
                                    tint = c.orangePrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = selectedMonthYear.fullLabel(),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = c.inkPrimary
                                )
                            }
                            IconButton(onClick = { selectedMonthYear = selectedMonthYear.nextMonth() }) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Next Month", tint = c.inkPrimary)
                            }
                        }
                    }
                }
            }
        }

        // 3. Privacy Gate or Live Preview + PDF Export Actions
        if (!amountsUnlocked) {
            item(key = "reports_locked_gate") {
                TrackerCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = c.orangeBorder,
                    containerColor = c.orangeSoftBg
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Locked",
                            tint = c.orangePrimary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Amounts Locked",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Text(
                                text = "Report preview aur PDF download/share karne ke liye pehle PIN ya Fingerprint se unlock karein.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onRequestUnlock,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reports_unlock_button")
                    ) {
                        Text("Unlock Amounts", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            // Live Report Preview Card
            item(key = "report_live_preview") {
                val d = reportData.dashboard
                val isDue = d.hasPaymentDue
                TrackerCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("report_preview_card"),
                    borderColor = c.orangeBorder
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = reportData.heading,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = c.inkPrimary
                            )
                            Text(
                                text = "${selectedType.title} • ${reportData.periodLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.orangePrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = c.surfaceSoft
                        ) {
                            Text(
                                text = "PREVIEW",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.inkSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = c.cardBorder)
                    Spacer(Modifier.height(10.dp))

                    // Summary figures
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ReportMiniStat(
                            label = "Paise Mile",
                            value = FormatUtils.formatCurrency(d.paiseMile),
                            color = c.paidGreen,
                            modifier = Modifier.weight(1f)
                        )
                        ReportMiniStat(
                            label = "Editing Kaam",
                            value = FormatUtils.formatCurrency(d.editingKaamHua),
                            color = c.orangePrimary,
                            modifier = Modifier.weight(1f)
                        )
                        ReportMiniStat(
                            label = if (isDue) "Payment Due" else "Advance Bacha",
                            value = FormatUtils.formatCurrency(if (isDue) d.paymentLenaHai else d.advanceBachaHai),
                            color = if (isDue) c.orangePrimary else c.advanceTeal,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (!d.period.isAllTime && (d.openingAdvanceBalance > 0.005 || d.openingPaymentDue > 0.005)) {
                        Spacer(Modifier.height(8.dp))
                        val openStr = if (d.openingPaymentDue > 0.005) {
                            "Opening Due carried forward: ${FormatUtils.formatCurrency(d.openingPaymentDue)}"
                        } else {
                            "Opening Advance carried forward: ${FormatUtils.formatCurrency(d.openingAdvanceBalance)}"
                        }
                        Text(
                            text = openStr,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = c.inkSecondary
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = c.cardBorder)
                    Spacer(Modifier.height(10.dp))

                    // Preview Rows by Report Type
                    when (selectedType) {
                        SulokReportType.ADVANCE_BALANCE -> {
                            Text(
                                text = "Running Advance Ledger (${reportData.ledgerRows.size} entries)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            if (reportData.ledgerRows.isEmpty()) {
                                Text("No ledger entries in this period.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    reportData.ledgerRows.take(8).forEach { row ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = row.description,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = c.inkPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${row.dateDisplay} • ${row.typeLabel}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = c.inkMuted
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                if (row.creditAmount > 0.005) {
                                                    Text(
                                                        text = "+ ${FormatUtils.formatCurrency(row.creditAmount)}",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                        color = c.paidGreen
                                                    )
                                                } else if (row.debitAmount > 0.005) {
                                                    Text(
                                                        text = "- ${FormatUtils.formatCurrency(row.debitAmount)}",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                        color = c.orangePrimary
                                                    )
                                                }
                                                val balText = if (row.runningDue > 0.005) {
                                                    "Due ${FormatUtils.formatCurrency(row.runningDue)}"
                                                } else {
                                                    "Adv ${FormatUtils.formatCurrency(row.runningAdvance)}"
                                                }
                                                Text(
                                                    text = balText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (row.runningDue > 0.005) c.orangePrimary else c.advanceTeal
                                                )
                                            }
                                        }
                                    }
                                    if (reportData.ledgerRows.size > 8) {
                                        Text(
                                            text = "+ ${reportData.ledgerRows.size - 8} more entries included in full PDF",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.inkMuted
                                        )
                                    }
                                }
                            }
                        }

                        SulokReportType.PAYMENT_HISTORY -> {
                            Text(
                                text = "Editing Payments (${d.editingPaymentsCount})",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            if (d.editingPayments.isEmpty()) {
                                Text("No editing payments in this period.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    d.editingPayments.take(8).forEach { pay ->
                                        val meta = PaymentMetadataHelper.parseNote(pay.note)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${meta.purpose.label} (${meta.method.label})",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = c.inkPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = FormatUtils.formatDateDisplay(ProjectFilterAndInvoice.effectivePaymentDateIso(pay)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = c.inkMuted
                                                )
                                            }
                                            Text(
                                                text = FormatUtils.formatCurrency(pay.amount),
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                                color = c.paidGreen
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            Text(
                                text = "Completed Projects (${d.completedProjectsCount}) & Payments (${d.editingPaymentsCount})",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            if (d.completedProjects.isEmpty()) {
                                Text("No completed editing projects in this period.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    d.completedProjects.take(6).forEach { proj ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${proj.client} • ${proj.projectName}",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = c.inkPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${SulokEditingAccountsEngine.resolveWorkTypeLabel(proj)} • " +
                                                        FormatUtils.formatDateDisplay(ProjectFilterAndInvoice.effectiveDashboardDateIso(proj)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = c.inkMuted
                                                )
                                            }
                                            Text(
                                                text = FormatUtils.formatCurrency(proj.amount),
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                                color = c.inkPrimary
                                            )
                                        }
                                    }
                                    if (d.completedProjects.size > 6) {
                                        Text(
                                            text = "+ ${d.completedProjects.size - 6} more projects included in full PDF",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.inkMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // PDF Export & Share Buttons
            item(key = "report_export_buttons") {
                val valid = reportData.dashboard.period.isValid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (!valid || isExportingPdf) return@Button
                            isExportingPdf = true
                            scope.launch {
                                val fileRes = withContext(Dispatchers.IO) {
                                    runCatching { SulokReportPdfExporter.generatePdfFile(context, reportData) }
                                }
                                isExportingPdf = false
                                fileRes.fold(
                                    onSuccess = { pdfFile ->
                                        pendingSaveFile = pdfFile
                                        createPdfLauncher.launch(SulokReportPdfExporter.suggestedFileName(reportData))
                                    },
                                    onFailure = { err ->
                                        onShowMessage(err.localizedMessage ?: "PDF generate nahi ho saka.")
                                    }
                                )
                            }
                        },
                        enabled = valid && !isExportingPdf,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("report_download_pdf_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isExportingPdf) "Creating..." else "Download PDF", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            if (!valid || isExportingPdf) return@OutlinedButton
                            isExportingPdf = true
                            scope.launch {
                                val fileRes = withContext(Dispatchers.IO) {
                                    runCatching { SulokReportPdfExporter.generatePdfFile(context, reportData) }
                                }
                                isExportingPdf = false
                                fileRes.fold(
                                    onSuccess = { pdfFile ->
                                        runCatching {
                                            val shareIntent = SulokReportPdfExporter.buildSharePdfIntent(
                                                context = context,
                                                pdfFile = pdfFile,
                                                report = reportData
                                            )
                                            context.startActivity(shareIntent)
                                        }.onFailure {
                                            onShowMessage("Share sheet open nahi ho saka.")
                                        }
                                    },
                                    onFailure = { err ->
                                        onShowMessage(err.localizedMessage ?: "PDF generate nahi ho saka.")
                                    }
                                )
                            }
                        },
                        enabled = valid && !isExportingPdf,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.orangeBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = c.orangeSoftBg,
                            contentColor = c.orangePrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("report_share_pdf_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share PDF", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 4. Classic SAMYGRAPHER Monthly Invoice Access (100% Preserved)
        item(key = "classic_invoice_shortcut") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Classic Employer Invoice",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = c.inkPrimary
                        )
                        Text(
                            text = "Existing SAMYGRAPHER Invoice & Work Report PDF for ${selectedMonthYear.fullLabel()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { onOpenClassicInvoice(selectedMonthYear) },
                        modifier = Modifier.testTag("open_classic_invoice_button")
                    ) {
                        Text("Open", color = c.orangePrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showMonthYearPicker) {
        SulokMonthYearPickerDialog(
            initial = selectedMonthYear,
            onDismiss = { showMonthYearPicker = false },
            onSelect = { chosen ->
                selectedMonthYear = chosen
                showMonthYearPicker = false
            }
        )
    }
}

@Composable
private fun ReportMiniStat(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Column(
        modifier = modifier
            .background(c.surfaceSoft, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = c.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
