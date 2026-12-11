package com.example.ui.accounts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.accounts.*
import com.example.data.*
import com.example.ui.components.StageBadge
import com.example.ui.components.StudioDatePickerField
import com.example.ui.components.TrackerCard
import com.example.ui.theme.TrackerColors
import kotlin.math.max

/**
 * Dedicated, uncluttered SULOK EDITING ACCOUNTS dashboard.
 * Shows only clear, user-friendly labels (Advance Bacha Hai / Payment Lena Hai, Paise Mile,
 * Editing Kaam Hua), period filters (any Month/Year, Custom Range, Quick Filters, All Time),
 * collapsible breakdown, expandable real-data analytics charts, and recent activity.
 */
@Composable
fun SulokEditingAccountsScreen(
    projects: List<TrackerProject>,
    payments: List<TrackerPayment>,
    amountsUnlocked: Boolean,
    selectedPeriod: SulokPeriodSelection,
    onSelectPeriod: (SulokPeriodSelection) -> Unit,
    onAmountTap: () -> Unit,
    onAddEditingPayment: () -> Unit,
    onOpenReports: (SulokPeriodSelection) -> Unit,
    onOpenAllPayments: () -> Unit,
    onOpenProjectHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    val todayIso = remember { KolkataTime.todayIso() }
    val dashboard = remember(projects, payments, selectedPeriod, todayIso) {
        SulokEditingAccountsEngine.computeDashboard(
            projects = projects,
            payments = payments,
            selection = selectedPeriod,
            todayIso = todayIso
        )
    }

    var showMonthYearPicker by remember { mutableStateOf(false) }
    var showCustomRangeEditor by remember { mutableStateOf(selectedPeriod is SulokPeriodSelection.CustomRange) }
    var customStart by remember {
        mutableStateOf(
            (selectedPeriod as? SulokPeriodSelection.CustomRange)?.startDateIso
                ?: YearMonthFilter.currentMonth(todayIso).startDateIso()
        )
    }
    var customEnd by remember {
        mutableStateOf(
            (selectedPeriod as? SulokPeriodSelection.CustomRange)?.endDateIso ?: todayIso
        )
    }

    var breakdownExpanded by remember { mutableStateOf(false) }
    var analyticsExpanded by remember { mutableStateOf(false) }
    var analyticsGranularity by remember { mutableStateOf(AnalyticsGranularity.MONTHLY) }

    val analyticsData = remember(projects, payments, analyticsGranularity, analyticsExpanded) {
        if (!analyticsExpanded) null
        else SulokEditingAccountsEngine.computeAnalytics(
            projects = projects,
            payments = payments,
            granularity = analyticsGranularity
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("sulok_accounts_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Header & Period Switcher
        item(key = "sulok_header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SULOK EDITING ACCOUNTS",
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 1.1.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = c.orangePrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = dashboard.period.label,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = c.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = dashboard.period.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = { showMonthYearPicker = true },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = c.orangeSoftBg,
                            contentColor = c.orangePrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("sulok_pick_month_year_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = "Select Month & Year",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Month / Year", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    }
                }

                // Horizontally scrollable Quick Date Filters
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SulokQuickDateFilter.entries.forEach { quick ->
                        val isSelected = when (selectedPeriod) {
                            is SulokPeriodSelection.Quick -> selectedPeriod.filter == quick
                            is SulokPeriodSelection.AllTime -> quick == SulokQuickDateFilter.ALL_TIME
                            is SulokPeriodSelection.CustomRange -> quick == SulokQuickDateFilter.CUSTOM_RANGE
                            is SulokPeriodSelection.MonthYear -> false
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                if (quick == SulokQuickDateFilter.CUSTOM_RANGE) {
                                    showCustomRangeEditor = true
                                    onSelectPeriod(SulokPeriodSelection.CustomRange(customStart, customEnd))
                                } else {
                                    showCustomRangeEditor = false
                                    if (quick == SulokQuickDateFilter.ALL_TIME) {
                                        onSelectPeriod(SulokPeriodSelection.AllTime)
                                    } else {
                                        onSelectPeriod(SulokPeriodSelection.Quick(quick))
                                    }
                                }
                            },
                            label = {
                                Text(
                                    text = quick.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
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
                                selected = isSelected,
                                borderColor = c.cardBorder,
                                selectedBorderColor = c.orangePrimary
                            ),
                            modifier = Modifier.testTag("sulok_quick_filter_${quick.name.lowercase()}")
                        )
                    }
                }

                // Inline Custom Date Range Picker when active
                AnimatedVisibility(
                    visible = showCustomRangeEditor || selectedPeriod is SulokPeriodSelection.CustomRange,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    TrackerCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = c.orangeBorder,
                        containerColor = c.cardSurface
                    ) {
                        Text(
                            text = "Custom Date Range (Inclusive)",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.inkPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioDatePickerField(
                                label = "Start Date",
                                value = customStart,
                                onValueChange = {
                                    customStart = it
                                    onSelectPeriod(SulokPeriodSelection.CustomRange(it, customEnd))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sulok_custom_start_input")
                            )
                            StudioDatePickerField(
                                label = "End Date",
                                value = customEnd,
                                onValueChange = {
                                    customEnd = it
                                    onSelectPeriod(SulokPeriodSelection.CustomRange(customStart, it))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sulok_custom_end_input")
                            )
                        }
                        dashboard.period.errorMessage?.let { err ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.dangerRed
                            )
                        }
                    }
                }
            }
        }

        // 2. Hero Card: Advance Bacha Hai OR Payment Lena Hai (never both positive)
        item(key = "sulok_hero_balance") {
            val isDue = dashboard.hasPaymentDue
            val heroBg = if (isDue) c.orangeSoftBg else c.paidGreenSoftBg
            val heroBorder = if (isDue) c.orangeBorder else c.paidGreenBorder
            val heroAccent = if (isDue) c.orangePrimary else c.advanceTeal
            val heroLabel = if (isDue) "Payment Lena Hai" else "Advance Bacha Hai"
            val heroHelper = when {
                isDue -> "Client se editing balance lena baki hai"
                dashboard.hasAdvanceBalance -> "Client ka advance balance surakshit hai"
                else -> "Is period ka hisab bilkul barabar (Settled) hai"
            }
            val heroAmount = if (isDue) dashboard.paymentLenaHai else dashboard.advanceBachaHai

            Surface(
                onClick = onAmountTap,
                shape = RoundedCornerShape(18.dp),
                color = heroBg,
                border = BorderStroke(1.2.dp, heroBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sulok_hero_balance_card")
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(heroAccent)
                            )
                            Text(
                                text = heroLabel,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = heroAccent
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = c.cardSurface.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, heroBorder)
                        ) {
                            Text(
                                text = if (isDue) "Due" else if (dashboard.hasAdvanceBalance) "Advance" else "Settled",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = heroAccent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    AnimatedContent(
                        targetState = FormatUtils.formatMaskedCurrency(heroAmount, amountsUnlocked),
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                        label = "hero_balance_anim"
                    ) { formatted ->
                        Text(
                            text = formatted,
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 32.sp
                            ),
                            color = heroAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = heroHelper,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                }
            }
        }

        // 3. Clean 2-Tile Metrics: Paise Mile + Editing Kaam Hua (No technical clutter)
        item(key = "sulok_primary_metrics") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SulokMetricTile(
                    label = "Paise Mile",
                    subtitle = "${dashboard.editingPaymentsCount} payment${if (dashboard.editingPaymentsCount == 1) "" else "s"}",
                    value = FormatUtils.formatMaskedCurrency(dashboard.paiseMile, amountsUnlocked),
                    accentColor = c.paidGreen,
                    onClick = onAmountTap,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sulok_paise_mile_card")
                )
                SulokMetricTile(
                    label = "Editing Kaam Hua",
                    subtitle = "${dashboard.completedProjectsCount} project${if (dashboard.completedProjectsCount == 1) "" else "s"}",
                    value = FormatUtils.formatMaskedCurrency(dashboard.editingKaamHua, amountsUnlocked),
                    accentColor = c.orangePrimary,
                    onClick = onAmountTap,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sulok_editing_kaam_card")
                )
            }
        }

        // 4. Quick Actions Row
        item(key = "sulok_quick_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onAddEditingPayment,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.paidGreen,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("sulok_add_payment_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Paisa Mila", fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onOpenReports(selectedPeriod) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, c.orangeBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = c.orangeSoftBg,
                        contentColor = c.orangePrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("sulok_open_reports_button")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("PDF Report", fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }

        // 5. Collapsible Accounting Breakdown (Progressive Disclosure)
        item(key = "sulok_collapsible_breakdown") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { breakdownExpanded = !breakdownExpanded }
                        .testTag("sulok_breakdown_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalanceWallet,
                            contentDescription = null,
                            tint = c.advanceTeal,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = "Period Calculation Breakdown",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = c.inkPrimary
                        )
                    }
                    Icon(
                        imageVector = if (breakdownExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (breakdownExpanded) "Collapse breakdown" else "Expand breakdown",
                        tint = c.inkSecondary
                    )
                }

                AnimatedVisibility(
                    visible = breakdownExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = c.cardBorder)
                        if (!dashboard.period.isAllTime) {
                            val openingLabel = if (dashboard.openingPaymentDue > 0.005) {
                                "Opening Payment Due"
                            } else {
                                "Opening Advance Balance"
                            }
                            val openingVal = if (dashboard.openingPaymentDue > 0.005) {
                                "- ${FormatUtils.formatMaskedCurrency(dashboard.openingPaymentDue, amountsUnlocked)}"
                            } else {
                                FormatUtils.formatMaskedCurrency(dashboard.openingAdvanceBalance, amountsUnlocked)
                            }
                            BreakdownLine(openingLabel, openingVal, c.inkPrimary)
                        }
                        BreakdownLine(
                            "+ Paise Mile (Period)",
                            FormatUtils.formatMaskedCurrency(dashboard.paiseMile, amountsUnlocked),
                            c.paidGreen
                        )
                        BreakdownLine(
                            "- Editing Kaam Hua (Period)",
                            FormatUtils.formatMaskedCurrency(dashboard.editingKaamHua, amountsUnlocked),
                            c.orangePrimary
                        )
                        HorizontalDivider(color = c.cardBorder)
                        val closingLabel = if (dashboard.hasPaymentDue) "Closing Payment Lena Hai" else "Closing Advance Bacha Hai"
                        val closingValue = if (dashboard.hasPaymentDue) dashboard.paymentLenaHai else dashboard.advanceBachaHai
                        BreakdownLine(
                            label = closingLabel,
                            value = FormatUtils.formatMaskedCurrency(closingValue, amountsUnlocked),
                            valueColor = if (dashboard.hasPaymentDue) c.orangePrimary else c.advanceTeal,
                            bold = true
                        )
                        Text(
                            text = "Note: Shoot payments bilkul alag rakhe jaate hain aur is hisab mein mix nahi hote.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkMuted
                        )
                        if (dashboard.audit.hasIssues) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = c.dangerSoftBg,
                                border = BorderStroke(1.dp, c.dangerBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Audit check: ${dashboard.audit.duplicateProjectIds.size} duplicate projects, " +
                                        "${dashboard.audit.duplicatePaymentIds.size} duplicate payments skipped safely.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.dangerRed,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Expandable Charts & Analytics (Real Firebase Data Only)
        item(key = "sulok_analytics_section") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { analyticsExpanded = !analyticsExpanded }
                        .testTag("sulok_analytics_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BarChart,
                            contentDescription = null,
                            tint = c.orangePrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "Charts & Analytics",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Text(
                                text = "Work trend, payments, advance balance & work types",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkMuted
                            )
                        }
                    }
                    Icon(
                        imageVector = if (analyticsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (analyticsExpanded) "Hide charts" else "Show charts",
                        tint = c.inkSecondary
                    )
                }

                AnimatedVisibility(
                    visible = analyticsExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        HorizontalDivider(color = c.cardBorder)

                        // Monthly / Yearly toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnalyticsGranularity.entries.forEach { gran ->
                                val selected = analyticsGranularity == gran
                                FilterChip(
                                    selected = selected,
                                    onClick = { analyticsGranularity = gran },
                                    label = {
                                        Text(
                                            text = gran.label,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = c.orangeSoftBg,
                                        selectedLabelColor = c.orangePrimary,
                                        containerColor = c.surfaceSoft,
                                        labelColor = c.inkSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = c.cardBorder,
                                        selectedBorderColor = c.orangePrimary
                                    ),
                                    modifier = Modifier.testTag("analytics_granularity_${gran.name.lowercase()}")
                                )
                            }
                        }

                        val data = analyticsData
                        if (data == null || data.buckets.isEmpty()) {
                            Text(
                                text = "Abhi analytics ke liye koi completed editing project ya payment record nahi hai.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary
                            )
                        } else {
                            // Chart 1: Work Completed vs Payments Received Grouped Bar Chart
                            Text(
                                text = "${data.granularity.label} Editing Work vs Payments Received",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                LegendDot("Editing Kaam", c.orangePrimary)
                                LegendDot("Paise Mile", c.paidGreen)
                            }
                            WorkVsPaymentsBarChart(
                                buckets = data.buckets,
                                workColor = c.orangePrimary,
                                paymentColor = c.paidGreen,
                                gridColor = c.cardBorder,
                                labelColor = c.inkSecondary
                            )

                            // Chart 2: Advance Balance Trend Line Chart
                            Text(
                                text = "Advance Balance Trend",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            AdvanceTrendLineChart(
                                buckets = data.buckets,
                                lineColor = c.advanceTeal,
                                dueColor = c.orangePrimary,
                                gridColor = c.cardBorder,
                                labelColor = c.inkSecondary
                            )

                            // Metric 3: Project Completion Count Strip
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.surfaceSoft)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Completed Editing Projects",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = c.inkSecondary
                                )
                                Text(
                                    text = "${data.totalCompletedCount} Projects",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = c.orangePrimary
                                )
                            }

                            // Chart 4: Work-Type Breakdown
                            if (data.workTypeBreakdown.isNotEmpty()) {
                                Text(
                                    text = "Work-Type Breakdown",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = c.inkPrimary
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    data.workTypeBreakdown.take(6).forEach { item ->
                                        val animatedProgress by animateFloatAsState(
                                            targetValue = (item.sharePercent / 100f).coerceIn(0f, 1f),
                                            animationSpec = tween(350),
                                            label = "wt_bar_${item.workType}"
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = "${item.workType} (${item.projectCount})",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = c.inkPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "${FormatUtils.formatMaskedCurrency(item.totalAmount, amountsUnlocked)} • ${item.sharePercent}%",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = c.inkSecondary
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(7.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(c.surfaceSoft)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth(animatedProgress)
                                                        .fillMaxHeight()
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(c.orangePrimary)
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
        }

        // 7. Recent Editing Projects in Period
        item(key = "sulok_recent_projects") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Editing Projects (${dashboard.completedProjectsCount})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = c.inkPrimary
                    )
                    TextButton(
                        onClick = onOpenProjectHistory,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("History", color = c.orangePrimary, fontWeight = FontWeight.Bold)
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = c.orangePrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (dashboard.completedProjects.isEmpty()) {
                    Text(
                        text = "Is period mein koi completed editing project nahi hai.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        dashboard.completedProjects.take(5).forEachIndexed { idx, proj ->
                            if (idx > 0) HorizontalDivider(color = c.cardBorder.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAmountTap() }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = proj.projectName.ifBlank { "Editing Project" },
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "${proj.client} • ${FormatUtils.formatDateDisplay(ProjectFilterAndInvoice.effectiveDashboardDateIso(proj))}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        StageBadge(stage = proj.stageEnum())
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = FormatUtils.formatMaskedCurrency(proj.amount, amountsUnlocked),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = c.inkPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 8. Recent Editing Payments in Period
        item(key = "sulok_recent_payments") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Payment Activity (${dashboard.editingPaymentsCount})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = c.inkPrimary
                    )
                    TextButton(
                        onClick = onOpenAllPayments,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("All Payments", color = c.paidGreen, fontWeight = FontWeight.Bold)
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = c.paidGreen,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (dashboard.editingPayments.isEmpty()) {
                    Text(
                        text = "Is period mein koi editing payment record nahi hai.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        dashboard.editingPayments.take(5).forEachIndexed { idx, pay ->
                            if (idx > 0) HorizontalDivider(color = c.cardBorder.copy(alpha = 0.6f))
                            val meta = PaymentMetadataHelper.parseNote(pay.note)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAmountTap() }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = meta.purpose.label,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildString {
                                        append(FormatUtils.formatDateDisplay(ProjectFilterAndInvoice.effectivePaymentDateIso(pay)))
                                        if (meta.method != PaymentMethod.UNSPECIFIED) append(" • ${meta.method.label}")
                                        if (meta.cleanNote.isNotBlank()) append(" • ${meta.cleanNote}")
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "+ ${FormatUtils.formatMaskedCurrency(pay.amount, amountsUnlocked)}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = c.paidGreen
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMonthYearPicker) {
        val currentYm = (selectedPeriod as? SulokPeriodSelection.MonthYear)?.yearMonth
            ?: YearMonthFilter.currentMonth(todayIso)
        SulokMonthYearPickerDialog(
            initial = currentYm,
            onDismiss = { showMonthYearPicker = false },
            onSelect = { chosen ->
                showMonthYearPicker = false
                showCustomRangeEditor = false
                onSelectPeriod(SulokPeriodSelection.MonthYear(chosen))
            }
        )
    }
}

@Composable
private fun SulokMetricTile(
    label: String,
    subtitle: String,
    value: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = c.cardSurface,
        border = BorderStroke(1.dp, c.cardBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = c.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 19.sp
                ),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = c.inkMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BreakdownLine(
    label: String,
    value: String,
    valueColor: Color,
    bold: Boolean = false
) {
    val c = TrackerColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (bold) c.inkPrimary else c.inkSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold
            ),
            color = valueColor
        )
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TrackerColors.inkSecondary
        )
    }
}

@Composable
private fun WorkVsPaymentsBarChart(
    buckets: List<SulokTrendBucket>,
    workColor: Color,
    paymentColor: Color,
    gridColor: Color,
    labelColor: Color
) {
    val displayBuckets = remember(buckets) { buckets.takeLast(6) }
    val maxVal = remember(displayBuckets) {
        max(1.0, displayBuckets.maxOfOrNull { max(it.editingWork, it.paymentsReceived) } ?: 1.0)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
        ) {
            val count = displayBuckets.size
            if (count == 0) return@Canvas
            val topPad = 10.dp.toPx()
            val bottomPad = 6.dp.toPx()
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

            // 3 subtle horizontal gridlines
            for (i in 0..2) {
                val y = topPad + chartH * (i / 2f)
                drawLine(
                    color = gridColor.copy(alpha = 0.7f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f
                )
            }

            val groupW = size.width / count
            val barW = (groupW * 0.28f).coerceAtMost(22.dp.toPx())
            val gap = 4.dp.toPx()
            val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())

            displayBuckets.forEachIndexed { idx, bucket ->
                val centerX = groupW * idx + groupW / 2f
                val workH = ((bucket.editingWork / maxVal).toFloat() * chartH).coerceAtLeast(if (bucket.editingWork > 0) 4f else 0f)
                val payH = ((bucket.paymentsReceived / maxVal).toFloat() * chartH).coerceAtLeast(if (bucket.paymentsReceived > 0) 4f else 0f)

                if (workH > 0f) {
                    drawRoundRect(
                        color = workColor,
                        topLeft = Offset(centerX - barW - gap / 2f, topPad + chartH - workH),
                        size = Size(barW, workH),
                        cornerRadius = radius
                    )
                }
                if (payH > 0f) {
                    drawRoundRect(
                        color = paymentColor,
                        topLeft = Offset(centerX + gap / 2f, topPad + chartH - payH),
                        size = Size(barW, payH),
                        cornerRadius = radius
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            displayBuckets.forEach { bucket ->
                Text(
                    text = bucket.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AdvanceTrendLineChart(
    buckets: List<SulokTrendBucket>,
    lineColor: Color,
    dueColor: Color,
    gridColor: Color,
    labelColor: Color
) {
    val displayBuckets = remember(buckets) { buckets.takeLast(6) }
    val minVal = remember(displayBuckets) {
        minOf(0.0, displayBuckets.minOfOrNull { it.closingNet } ?: 0.0)
    }
    val maxVal = remember(displayBuckets) {
        maxOf(1.0, displayBuckets.maxOfOrNull { it.closingNet } ?: 1.0)
    }
    val span = (maxVal - minVal).coerceAtLeast(1.0)

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
        ) {
            val count = displayBuckets.size
            if (count == 0) return@Canvas
            val padY = 12.dp.toPx()
            val chartH = (size.height - padY * 2f).coerceAtLeast(1f)

            // Zero baseline
            val zeroY = padY + ((maxVal - 0.0) / span).toFloat() * chartH
            drawLine(
                color = gridColor,
                start = Offset(0f, zeroY),
                end = Offset(size.width, zeroY),
                strokeWidth = 1.2f
            )

            val stepX = if (count == 1) 0f else size.width / (count - 1).toFloat()
            val points = displayBuckets.mapIndexed { idx, bucket ->
                val x = if (count == 1) size.width / 2f else stepX * idx
                val y = padY + ((maxVal - bucket.closingNet) / span).toFloat() * chartH
                Offset(x, y)
            }

            if (points.size >= 2) {
                val path = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    for (i in 1 until points.size) {
                        lineTo(points[i].x, points[i].y)
                    }
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            points.forEachIndexed { idx, pt ->
                val ptColor = if (displayBuckets[idx].closingNet < -0.005) dueColor else lineColor
                drawCircle(color = ptColor, radius = 4.5.dp.toPx(), center = pt)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            displayBuckets.forEach { bucket ->
                Text(
                    text = bucket.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = labelColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Reusable Month & Year Picker supporting ANY past or future year (2020..2035) and month (1..12).
 */
@Composable
fun SulokMonthYearPickerDialog(
    initial: YearMonthFilter,
    onDismiss: () -> Unit,
    onSelect: (YearMonthFilter) -> Unit
) {
    val c = TrackerColors
    var selectedYear by remember(initial) { mutableIntStateOf(initial.year) }
    var selectedMonth by remember(initial) { mutableIntStateOf(initial.month) }
    val monthNames = remember {
        listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Select Month & Year",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(12.dp))

                // Year stepper (any past or future year)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surfaceSoft)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { if (selectedYear > 2015) selectedYear-- },
                        modifier = Modifier.testTag("month_picker_prev_year")
                    ) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Year", tint = c.inkPrimary)
                    }
                    Text(
                        text = selectedYear.toString(),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = c.inkPrimary
                    )
                    IconButton(
                        onClick = { if (selectedYear < 2040) selectedYear++ },
                        modifier = Modifier.testTag("month_picker_next_year")
                    ) {
                        Icon(Icons.Default.ChevronRight, contentDescription = "Next Year", tint = c.inkPrimary)
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 4x3 Month Grid
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in 0 until 3) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (col in 0 until 4) {
                                val m = row * 4 + col + 1
                                val isSel = m == selectedMonth
                                Surface(
                                    onClick = { selectedMonth = m },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSel) c.orangePrimary else c.surfaceSoft,
                                    border = BorderStroke(1.dp, if (isSel) c.orangePrimary else c.cardBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .testTag("month_picker_m_$m")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = monthNames[m - 1],
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isSel) Color.White else c.inkPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = c.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onSelect(YearMonthFilter(selectedYear, selectedMonth)) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("month_picker_confirm")
                    ) {
                        Text("Apply", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
