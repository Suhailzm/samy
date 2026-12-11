package com.example.ui.accounts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import com.example.accounts.*
import com.example.data.*
import com.example.ui.components.*
import com.example.ui.theme.TrackerColors

private const val HISTORY_PAGE_SIZE = 25

/**
 * Dedicated Payments Screen keeping Editing Payments and Shoot Payments strictly separate,
 * displaying Payment Method & Editing Payment Purpose badges, Add/Edit/Delete controls,
 * and a collapsible persistent Audit Trail so financial history is never silently altered.
 */
@Composable
fun SulokPaymentsScreen(
    payments: List<TrackerPayment>,
    auditEntries: List<PaymentAuditEntry>,
    amountsUnlocked: Boolean,
    onAmountTap: () -> Unit,
    onAddPayment: (PaymentCategory) -> Unit,
    onEditPayment: (TrackerPayment) -> Unit,
    onDeletePayment: (TrackerPayment) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    var selectedCategory by remember { mutableStateOf(PaymentCategory.EDITING) }
    var searchQuery by remember { mutableStateOf("") }
    var auditExpanded by remember { mutableStateOf(false) }
    var visibleLimit by remember(selectedCategory, searchQuery) { mutableIntStateOf(HISTORY_PAGE_SIZE) }

    val filteredPayments = remember(payments, selectedCategory, searchQuery) {
        val q = searchQuery.trim()
        payments
            .filter { it.categoryEnum() == selectedCategory }
            .filter { pay ->
                if (q.isEmpty()) true
                else {
                    val meta = PaymentMetadataHelper.parseNote(pay.note)
                    pay.note.contains(q, ignoreCase = true) ||
                        pay.date.contains(q, ignoreCase = true) ||
                        meta.method.label.contains(q, ignoreCase = true) ||
                        meta.purpose.label.contains(q, ignoreCase = true) ||
                        pay.amount.toString().contains(q)
                }
            }
            .sortedWith(
                compareByDescending<TrackerPayment> { ProjectFilterAndInvoice.effectivePaymentDateIso(it) }
                    .thenByDescending { it.createdAt?.seconds ?: 0L }
            )
    }

    val categoryTotal = remember(filteredPayments) {
        FormatUtils.roundMoney(filteredPayments.sumOf { it.amount.coerceAtLeast(0.0) })
    }
    val visibleList = remember(filteredPayments, visibleLimit) {
        filteredPayments.take(visibleLimit)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("sulok_payments_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Header + Editing / Shoot strict separation tabs
        item(key = "payments_header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PAYMENTS & TRANSACTIONS",
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 1.1.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = c.paidGreen
                        )
                        Text(
                            text = if (selectedCategory == PaymentCategory.EDITING) "Sulok Editing Payments" else "Shoot Payments (Separate)",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = c.inkPrimary
                        )
                    }
                    Button(
                        onClick = { onAddPayment(selectedCategory) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selectedCategory == PaymentCategory.EDITING) c.paidGreen else c.shootBlue,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("payments_add_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add", fontWeight = FontWeight.Bold)
                    }
                }

                // Segmented Category Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PaymentCategory.entries.forEach { cat ->
                        val isSel = selectedCategory == cat
                        val accent = if (cat == PaymentCategory.EDITING) c.paidGreen else c.shootBlue
                        val soft = if (cat == PaymentCategory.EDITING) c.paidGreenSoftBg else c.shootBlueSoftBg
                        FilterChip(
                            selected = isSel,
                            onClick = { selectedCategory = cat },
                            label = {
                                Text(
                                    text = if (cat == PaymentCategory.EDITING) "Editing Payments" else "Shoot Payments",
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = soft,
                                selectedLabelColor = accent,
                                containerColor = c.cardSurface,
                                labelColor = c.inkSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSel,
                                borderColor = c.cardBorder,
                                selectedBorderColor = accent
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("payments_tab_${cat.name.lowercase()}")
                        )
                    }
                }

                // Summary Strip
                Surface(
                    onClick = onAmountTap,
                    shape = RoundedCornerShape(14.dp),
                    color = if (selectedCategory == PaymentCategory.EDITING) c.paidGreenSoftBg else c.shootBlueSoftBg,
                    border = BorderStroke(
                        1.dp,
                        if (selectedCategory == PaymentCategory.EDITING) c.paidGreenBorder else c.shootBlueBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (selectedCategory == PaymentCategory.EDITING) "Total Editing Paise Mile" else "Total Shoot Paise Mile",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.inkSecondary
                            )
                            Text(
                                text = "${filteredPayments.size} transaction${if (filteredPayments.size == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.inkMuted
                            )
                        }
                        Text(
                            text = FormatUtils.formatMaskedCurrency(categoryTotal, amountsUnlocked),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = if (selectedCategory == PaymentCategory.EDITING) c.paidGreen else c.shootBlue
                        )
                    }
                }

                TrackerSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search by UPI, purpose, date, amount, note..."
                )
            }
        }

        // 2. Payment Cards
        if (visibleList.isEmpty()) {
            item(key = "payments_empty") {
                TrackerCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (searchQuery.isNotBlank()) {
                            "Is search mein koi payment nahi mila."
                        } else {
                            "Abhi koi payment entry nahi hai. '+ Add' dabakar record karein."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkSecondary
                    )
                }
            }
        } else {
            items(items = visibleList, key = { "pay_row_${it.id}" }) { payment ->
                val meta = PaymentMetadataHelper.parseNote(payment.note)
                val isEditing = payment.categoryEnum() == PaymentCategory.EDITING
                TrackerCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onAmountTap() },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = FormatUtils.formatMaskedCurrency(payment.amount, amountsUnlocked),
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    color = if (isEditing) c.paidGreen else c.shootBlue
                                )
                                StatusTag(
                                    label = if (isEditing) meta.purpose.label else "Shoot",
                                    backgroundColor = if (isEditing) c.paidGreenSoftBg else c.shootBlueSoftBg,
                                    textColor = if (isEditing) c.paidGreen else c.shootBlue
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = FormatUtils.formatDateDisplay(ProjectFilterAndInvoice.effectivePaymentDateIso(payment)),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.inkSecondary
                                )
                                if (meta.method != PaymentMethod.UNSPECIFIED) {
                                    StatusTag(
                                        label = meta.method.label,
                                        backgroundColor = c.surfaceSoft,
                                        textColor = c.inkPrimary
                                    )
                                }
                            }
                            if (meta.cleanNote.isNotBlank()) {
                                Text(
                                    text = meta.cleanNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkMuted
                                )
                            }
                        }

                        Row {
                            IconButton(
                                onClick = { onEditPayment(payment) },
                                modifier = Modifier.testTag("payment_edit_${payment.id}")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Payment", tint = c.inkSecondary, modifier = Modifier.size(19.dp))
                            }
                            IconButton(
                                onClick = { onDeletePayment(payment) },
                                modifier = Modifier.testTag("payment_delete_${payment.id}")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Payment", tint = c.dangerRed, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }

            if (visibleList.size < filteredPayments.size) {
                item(key = "payments_more") {
                    OutlinedButton(
                        onClick = { visibleLimit += HISTORY_PAGE_SIZE },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Load More (${filteredPayments.size - visibleList.size} remaining)")
                    }
                }
            }
        }

        // 3. Collapsible Audit Trail Card
        item(key = "payments_audit_trail") {
            TrackerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { auditExpanded = !auditExpanded }
                        .testTag("payments_audit_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = c.orangePrimary,
                            modifier = Modifier.size(19.dp)
                        )
                        Column {
                            Text(
                                text = "Payment Audit Trail (${auditEntries.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary
                            )
                            Text(
                                text = "Every addition, edit, and deletion is logged safely",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.inkMuted
                            )
                        }
                    }
                    Icon(
                        imageVector = if (auditExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle audit trail",
                        tint = c.inkSecondary
                    )
                }

                AnimatedVisibility(
                    visible = auditExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = c.cardBorder)
                        if (auditEntries.isEmpty()) {
                            Text(
                                text = "Abhi koi audit entry record nahi hui hai. Naye changes yahan automatically log honge.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary
                            )
                        } else {
                            auditEntries.take(15).forEach { entry ->
                                val badgeColor = when (entry.action) {
                                    PaymentAuditAction.ADDED -> c.paidGreen
                                    PaymentAuditAction.EDITED -> c.orangePrimary
                                    PaymentAuditAction.DELETED -> c.dangerRed
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(c.surfaceSoft, RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${entry.action.label} • ${entry.category}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = badgeColor
                                        )
                                        Text(
                                            text = entry.timestampKolkata,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.inkMuted
                                        )
                                    }
                                    val detail = when (entry.action) {
                                        PaymentAuditAction.ADDED ->
                                            "Amount: ${FormatUtils.formatMaskedCurrency(entry.newAmount ?: 0.0, amountsUnlocked)} (${FormatUtils.formatDateDisplay(entry.newDate)})"
                                        PaymentAuditAction.EDITED ->
                                            "Changed ${FormatUtils.formatMaskedCurrency(entry.oldAmount ?: 0.0, amountsUnlocked)} -> ${FormatUtils.formatMaskedCurrency(entry.newAmount ?: 0.0, amountsUnlocked)}"
                                        PaymentAuditAction.DELETED ->
                                            "Deleted ${FormatUtils.formatMaskedCurrency(entry.oldAmount ?: 0.0, amountsUnlocked)} (${FormatUtils.formatDateDisplay(entry.oldDate)})"
                                    }
                                    Text(text = detail, style = MaterialTheme.typography.bodySmall, color = c.inkPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Complete Project & Editing History Screen:
 * Searchable, filterable by Exact Date, Month, Year, Work Type, Status, Completed Only,
 * sortable (Newest, Oldest, Highest Amount, Lowest Amount), with collapsible status history
 * and direct WhatsApp Delivery support.
 */
@Composable
fun SulokProjectHistoryScreen(
    projects: List<TrackerProject>,
    paymentBadges: Map<String, PaymentBadgeStatus>,
    amountsUnlocked: Boolean,
    onAmountTap: () -> Unit,
    onOpenWhatsApp: (TrackerProject) -> Unit,
    onEditProject: (TrackerProject) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    var filter by remember { mutableStateOf(ProjectHistoryFilter()) }
    var filtersExpanded by remember { mutableStateOf(false) }
    var visibleLimit by remember(filter) { mutableIntStateOf(HISTORY_PAGE_SIZE) }
    val expandedTimelineIds = remember { mutableStateMapOf<String, Boolean>() }

    val availableTypes = remember(projects) { SulokEditingAccountsEngine.availableWorkTypes(projects) }
    val availableYears = remember(projects) {
        val currentYear = YearMonthFilter.currentMonth(KolkataTime.todayIso()).year
        val yrs = projects.mapNotNull { YearMonthFilter.fromIsoDate(ProjectFilterAndInvoice.effectiveDashboardDateIso(it))?.year }
        (yrs + currentYear).distinct().sortedDescending()
    }
    val filteredProjects = remember(projects, filter) {
        SulokEditingAccountsEngine.filterAndSortProjectHistory(projects, filter)
    }
    val visibleProjects = remember(filteredProjects, visibleLimit) {
        filteredProjects.take(visibleLimit)
    }
    val totalFilteredAmount = remember(filteredProjects) {
        FormatUtils.roundMoney(filteredProjects.sumOf { it.amount.coerceAtLeast(0.0) })
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("sulok_history_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Header + Search + Sort + Collapsible Advanced Filters
        item(key = "history_header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "COMPLETE PROJECT & EDITING HISTORY",
                            style = MaterialTheme.typography.labelMedium.copy(
                                letterSpacing = 1.1.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = c.orangePrimary
                        )
                        Text(
                            text = "${filteredProjects.size} Projects • ${FormatUtils.formatMaskedCurrency(totalFilteredAmount, amountsUnlocked)}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = c.inkPrimary,
                            modifier = Modifier.clickable { onAmountTap() }
                        )
                    }
                    if (filter.hasActiveFilters) {
                        TextButton(
                            onClick = { filter = ProjectHistoryFilter(sort = filter.sort) },
                            modifier = Modifier.testTag("history_clear_filters_button")
                        ) {
                            Text("Clear All", color = c.dangerRed, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                TrackerSearchBar(
                    query = filter.searchQuery,
                    onQueryChange = { filter = filter.copy(searchQuery = it) },
                    placeholder = "Search client, project, work type, drive, status..."
                )

                // Sort Chips Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProjectHistorySort.entries.forEach { sortOpt ->
                        val isSel = filter.sort == sortOpt
                        FilterChip(
                            selected = isSel,
                            onClick = { filter = filter.copy(sort = sortOpt) },
                            label = {
                                Text(
                                    text = sortOpt.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.orangePrimary,
                                selectedLabelColor = Color.White,
                                containerColor = c.cardSurface,
                                labelColor = c.inkSecondary
                            ),
                            modifier = Modifier.testTag("history_sort_${sortOpt.name.lowercase()}")
                        )
                    }
                }

                // Collapsible Advanced Filter Panel
                TrackerCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { filtersExpanded = !filtersExpanded }
                            .testTag("history_filters_toggle"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.FilterList, contentDescription = null, tint = c.orangePrimary, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (filter.hasActiveFilters) "Advanced Filters (Active)" else "Advanced Filters",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = if (filter.hasActiveFilters) c.orangePrimary else c.inkPrimary
                            )
                        }
                        Icon(
                            imageVector = if (filtersExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Filters",
                            tint = c.inkSecondary
                        )
                    }

                    AnimatedVisibility(
                        visible = filtersExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(color = c.cardBorder)

                            // Exact Date picker
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StudioDatePickerField(
                                    label = "Exact Date (Optional)",
                                    value = filter.exactDateIso,
                                    onValueChange = { filter = filter.copy(exactDateIso = it) },
                                    modifier = Modifier.weight(1f)
                                )
                                if (filter.exactDateIso.isNotBlank()) {
                                    IconButton(onClick = { filter = filter.copy(exactDateIso = "") }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear exact date", tint = c.inkSecondary)
                                    }
                                }
                            }

                            // Year Chips
                            Text("Year", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = filter.year == null,
                                    onClick = { filter = filter.copy(year = null) },
                                    label = { Text("All Years") }
                                )
                                availableYears.forEach { yr ->
                                    FilterChip(
                                        selected = filter.year == yr,
                                        onClick = { filter = filter.copy(year = if (filter.year == yr) null else yr) },
                                        label = { Text(yr.toString()) }
                                    )
                                }
                            }

                            // Month Chips
                            val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
                            Text("Month", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = filter.month == null,
                                    onClick = { filter = filter.copy(month = null) },
                                    label = { Text("All") }
                                )
                                months.forEachIndexed { idx, name ->
                                    val mNum = idx + 1
                                    FilterChip(
                                        selected = filter.month == mNum,
                                        onClick = { filter = filter.copy(month = if (filter.month == mNum) null else mNum) },
                                        label = { Text(name) }
                                    )
                                }
                            }

                            // Work Type Chips
                            if (availableTypes.isNotEmpty()) {
                                Text("Work Type", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = filter.workType == null,
                                        onClick = { filter = filter.copy(workType = null) },
                                        label = { Text("All Types") }
                                    )
                                    availableTypes.forEach { wt ->
                                        FilterChip(
                                            selected = filter.workType == wt,
                                            onClick = { filter = filter.copy(workType = if (filter.workType == wt) null else wt) },
                                            label = { Text(wt) }
                                        )
                                    }
                                }
                            }

                            // Status Chips
                            Text("Project Status", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = filter.stage == null,
                                    onClick = { filter = filter.copy(stage = null) },
                                    label = { Text("All Status") }
                                )
                                ProjectStage.entries.forEach { st ->
                                    FilterChip(
                                        selected = filter.stage == st,
                                        onClick = { filter = filter.copy(stage = if (filter.stage == st) null else st) },
                                        label = { Text(st.label) }
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Checkbox(
                                    checked = filter.completedOnly,
                                    onCheckedChange = { filter = filter.copy(completedOnly = it) },
                                    colors = CheckboxDefaults.colors(checkedColor = c.orangePrimary)
                                )
                                Text(
                                    text = "Show completed editing work only",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Project History Cards
        if (visibleProjects.isEmpty()) {
            item(key = "history_empty") {
                TrackerCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Is filter ya search mein koi project history nahi mili.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkSecondary
                    )
                }
            }
        } else {
            items(items = visibleProjects, key = { "hist_proj_${it.id}" }) { project ->
                val workType = SulokEditingAccountsEngine.resolveWorkTypeLabel(project)
                val completionDate = FormatUtils.formatDateDisplay(ProjectFilterAndInvoice.effectiveDashboardDateIso(project))
                val paymentBadge = paymentBadges[project.id] ?: PaymentBadgeStatus.UNPAID
                val timelineOpen = expandedTimelineIds[project.id] == true

                TrackerCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = project.projectName.ifBlank { workType },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = c.inkPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${project.client.ifBlank { "Client" }} • $workType • $completionDate",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StageBadge(stage = project.stageEnum())
                                PaymentBadge(status = paymentBadge)
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = FormatUtils.formatMaskedCurrency(project.amount, amountsUnlocked),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                color = c.inkPrimary,
                                modifier = Modifier.clickable { onAmountTap() }
                            )
                            if (project.quantity > 1) {
                                Text(
                                    text = "Qty ${project.quantity}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.inkMuted
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { expandedTimelineIds[project.id] = !timelineOpen },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (timelineOpen) Icons.Default.ExpandLess else Icons.Default.History,
                                contentDescription = null,
                                tint = c.inkSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (timelineOpen) "Hide Timeline" else "Status History",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.inkSecondary
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SmallOutlinedButton(
                                text = "WhatsApp",
                                icon = Icons.Default.Send,
                                textColor = c.paidGreen,
                                borderColor = c.paidGreenBorder,
                                onClick = { onOpenWhatsApp(project) }
                            )
                            SmallOutlinedButton(
                                text = "Edit",
                                icon = Icons.Default.Edit,
                                onClick = { onEditProject(project) }
                            )
                        }
                    }

                    AnimatedVisibility(visible = timelineOpen) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .background(c.surfaceSoft, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TimelineRow("Edit Date", FormatUtils.formatDateDisplay(project.editDate))
                            if (project.editedAt.isNotBlank()) TimelineRow("Edited", FormatUtils.formatDateTimeDisplay(project.editedAt))
                            if (project.sentToClientAt.isNotBlank()) TimelineRow("Client Ko Bheja", FormatUtils.formatDateTimeDisplay(project.sentToClientAt))
                            if (project.changesRequestedAt.isNotBlank()) TimelineRow("Changes Given", FormatUtils.formatDateTimeDisplay(project.changesRequestedAt))
                            if (project.changesDoneAt.isNotBlank()) TimelineRow("Changes Done", FormatUtils.formatDateTimeDisplay(project.changesDoneAt))
                            if (project.closedAt.isNotBlank()) TimelineRow("Project Closed", FormatUtils.formatDateTimeDisplay(project.closedAt))
                            if (project.history.isNotEmpty()) {
                                Text(
                                    text = "History Events: ${project.history.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = c.orangePrimary
                                )
                            }
                            if (project.driveNumber.isNotBlank()) TimelineRow("Drive", project.driveNumber)
                            if (project.notes.isNotBlank()) TimelineRow("Notes", project.notes)
                        }
                    }
                }
            }

            if (visibleProjects.size < filteredProjects.size) {
                item(key = "history_load_more") {
                    OutlinedButton(
                        onClick = { visibleLimit += HISTORY_PAGE_SIZE },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Load More (${filteredProjects.size - visibleProjects.size} remaining)")
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineRow(label: String, value: String) {
    val c = TrackerColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = c.inkPrimary
        )
    }
}
