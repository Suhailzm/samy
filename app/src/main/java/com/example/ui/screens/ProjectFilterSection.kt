package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.ui.components.StatusTag
import com.example.ui.components.StudioDatePickerField
import com.example.ui.components.TrackerCard
import com.example.ui.theme.TrackerColors

/**
 * Native Jetpack Compose Month-wise Sorting/Filtering + Custom Date Range Filter & Invoice Trigger Card.
 * Used in `TrackerHomeScreen` and matches the exact behavior of the WebView workspace filter panel.
 */
@Composable
fun ProjectMonthAndDateRangeCard(
    selectedMonthFilter: YearMonthFilter?,
    availableMonths: List<YearMonthFilter>,
    availableYears: List<Int>,
    dateRangeStart: String,
    dateRangeEnd: String,
    dateRangeSummary: DateRangeSummary?,
    amountsUnlocked: Boolean,
    onSelectMonthFilter: (YearMonthFilter?) -> Unit,
    onUpdateDateRange: (String, String) -> Unit,
    onClearDateRange: () -> Unit,
    onAmountTap: () -> Unit,
    onGenerateMonthlyInvoiceClick: () -> Unit = {},
    onGenerateInvoiceClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    var monthMenuExpanded by remember { mutableStateOf(false) }
    var yearMenuExpanded by remember { mutableStateOf(false) }

    val fallbackYear = remember(availableYears) {
        availableYears.firstOrNull()
            ?: YearMonthFilter.fromIsoDate(FormatUtils.todayIso())?.year
            ?: 2026
    }
    var pickerYear by remember(selectedMonthFilter, fallbackYear) {
        mutableIntStateOf(selectedMonthFilter?.year ?: fallbackYear)
    }

    TrackerCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("project_month_date_filter_card")
    ) {
        // 1. Month-wise Sorting & Filter
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    tint = c.orangePrimary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Month-wise Filter",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.inkPrimary
                )
            }
            if (selectedMonthFilter != null) {
                StatusTag(
                    label = selectedMonthFilter.shortLabel(),
                    backgroundColor = c.orangeSoftBg,
                    textColor = c.orangePrimary
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Quick Month Chips: All Months + Existing Project Months
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val allSelected = selectedMonthFilter == null
            FilterChip(
                selected = allSelected,
                onClick = { onSelectMonthFilter(null) },
                label = { Text("All Months", maxLines = 1) },
                modifier = Modifier.testTag("month_filter_all")
            )
            availableMonths.forEach { ym ->
                val isSelected = selectedMonthFilter == ym
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectMonthFilter(ym) },
                    label = { Text(ym.shortLabel(), maxLines = 1) }
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Any Month & Any Year Dropdown Selectors
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.weight(1.1f)) {
                OutlinedButton(
                    onClick = { monthMenuExpanded = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("month_dropdown_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, c.cardBorder)
                ) {
                    Text(
                        text = selectedMonthFilter?.let { YearMonthFilter.monthFullName(it.month) } ?: "Select Month",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = c.inkPrimary
                    )
                }
                DropdownMenu(
                    expanded = monthMenuExpanded,
                    onDismissRequest = { monthMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("All Months") },
                        onClick = {
                            monthMenuExpanded = false
                            onSelectMonthFilter(null)
                        }
                    )
                    for (m in 1..12) {
                        DropdownMenuItem(
                            text = { Text(YearMonthFilter.monthFullName(m)) },
                            onClick = {
                                monthMenuExpanded = false
                                onSelectMonthFilter(YearMonthFilter(year = pickerYear, month = m))
                            }
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(0.9f)) {
                val selectableYears = remember(availableYears, pickerYear) {
                    val set = LinkedHashSet<Int>()
                    set.addAll(availableYears)
                    for (offset in -3..1) {
                        set.add((fallbackYear + offset).coerceIn(2020, 2035))
                    }
                    set.sortedDescending()
                }
                OutlinedButton(
                    onClick = { yearMenuExpanded = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("year_dropdown_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, c.cardBorder)
                ) {
                    Text(
                        text = "Year: $pickerYear",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = c.inkPrimary
                    )
                }
                DropdownMenu(
                    expanded = yearMenuExpanded,
                    onDismissRequest = { yearMenuExpanded = false }
                ) {
                    selectableYears.forEach { yr ->
                        DropdownMenuItem(
                            text = { Text(yr.toString()) },
                            onClick = {
                                yearMenuExpanded = false
                                pickerYear = yr
                                selectedMonthFilter?.let { current ->
                                    onSelectMonthFilter(YearMonthFilter(year = yr, month = current.month))
                                }
                            }
                        )
                    }
                }
            }
        }

        if (selectedMonthFilter != null) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onGenerateMonthlyInvoiceClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("generate_monthly_invoice_button"),
                shape = RoundedCornerShape(11.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.orangePrimary,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Description,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Monthly Invoice & Work Report (${selectedMonthFilter.shortLabel()})",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = c.cardBorder)
        Spacer(Modifier.height(12.dp))

        // 2. Custom Date Range Filter
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DateRange,
                    contentDescription = null,
                    tint = c.shootBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Custom Date Range & Invoice",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = c.inkPrimary
                )
            }
            if (dateRangeStart.isNotBlank() || dateRangeEnd.isNotBlank()) {
                TextButton(
                    onClick = onClearDateRange,
                    modifier = Modifier.testTag("date_range_clear_button")
                ) {
                    Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudioDatePickerField(
                label = "Start Date",
                value = dateRangeStart,
                onValueChange = { newStart ->
                    val effectiveEnd = dateRangeEnd.ifBlank { newStart }
                    onUpdateDateRange(newStart, effectiveEnd)
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("date_range_start_input")
            )
            StudioDatePickerField(
                label = "End Date",
                value = dateRangeEnd,
                onValueChange = { newEnd ->
                    val effectiveStart = dateRangeStart.ifBlank { newEnd }
                    onUpdateDateRange(effectiveStart, newEnd)
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("date_range_end_input")
            )
        }

        if (dateRangeSummary != null) {
            Spacer(Modifier.height(10.dp))
            if (!dateRangeSummary.isValidRange) {
                dateRangeSummary.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = c.dangerRed
                    )
                }
            } else {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("date_range_summary_card"),
                    shape = RoundedCornerShape(12.dp),
                    color = c.surfaceSoft,
                    border = BorderStroke(1.dp, c.orangeBorder)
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
                                text = "${FormatUtils.formatDateDisplay(dateRangeSummary.startDateIso)} – ${FormatUtils.formatDateDisplay(dateRangeSummary.endDateIso)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            StatusTag(
                                label = "${dateRangeSummary.completedProjectCount} Completed",
                                backgroundColor = c.orangeSoftBg,
                                textColor = c.orangePrimary
                            )
                        }

                        if (dateRangeSummary.openingPaymentDue > 0.005) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = c.orangeSoftBg,
                                border = BorderStroke(1.dp, c.orangeBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onAmountTap)
                            ) {
                                Text(
                                    text = "Opening Payment Due before range: ${FormatUtils.formatMaskedCurrency(dateRangeSummary.openingPaymentDue, amountsUnlocked)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = c.orangePrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RangeMetricTile(
                                label = "Opening Advance Balance",
                                value = FormatUtils.formatMaskedCurrency(dateRangeSummary.openingAdvanceBalance, amountsUnlocked),
                                accentColor = c.advanceTeal,
                                onClick = onAmountTap,
                                modifier = Modifier.weight(1f)
                            )
                            RangeMetricTile(
                                label = "Advance Received During Period",
                                value = FormatUtils.formatMaskedCurrency(dateRangeSummary.paymentReceived, amountsUnlocked),
                                accentColor = c.paidGreen,
                                onClick = onAmountTap,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RangeMetricTile(
                                label = "Editing Work Completed During Period",
                                value = FormatUtils.formatMaskedCurrency(dateRangeSummary.totalWorkAmount, amountsUnlocked),
                                accentColor = c.orangePrimary,
                                onClick = onAmountTap,
                                modifier = Modifier.weight(1f)
                            )
                            RangeMetricTile(
                                label = "Payments Adjusted",
                                value = FormatUtils.formatMaskedCurrency(dateRangeSummary.paymentsAdjusted, amountsUnlocked),
                                accentColor = c.inkPrimary,
                                onClick = onAmountTap,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RangeMetricTile(
                                label = "Closing Advance Balance",
                                value = FormatUtils.formatMaskedCurrency(dateRangeSummary.advanceAmount, amountsUnlocked),
                                accentColor = if (dateRangeSummary.advanceAmount > 0.005) c.advanceTeal else c.inkSecondary,
                                onClick = onAmountTap,
                                modifier = Modifier.weight(1f)
                            )
                            RangeMetricTile(
                                label = "Closing Payment Due",
                                value = FormatUtils.formatMaskedCurrency(dateRangeSummary.remainingBalance, amountsUnlocked),
                                accentColor = if (dateRangeSummary.remainingBalance > 0.005) c.orangePrimary else c.paidGreen,
                                onClick = onAmountTap,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // 3. Generate Invoice Button
                        Button(
                            onClick = onGenerateInvoiceClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("generate_invoice_button"),
                            shape = RoundedCornerShape(11.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.orangePrimary,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Custom Range Invoice & Work Report",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RangeMetricTile(
    label: String,
    value: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = c.cardSurface,
        border = BorderStroke(1.dp, c.cardBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = c.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
