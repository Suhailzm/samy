package com.example.data

import androidx.compose.runtime.Immutable
import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.max

private val MONTH_NAMES_SHORT = arrayOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
)

private val MONTH_NAMES_FULL = arrayOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
)

@Immutable
data class YearMonthFilter(
    val year: Int,
    val month: Int // 1..12
) : Comparable<YearMonthFilter> {
    init {
        require(month in 1..12) { "Month must be between 1 and 12, got $month" }
        require(year in 1970..2200) { "Year must be between 1970 and 2200, got $year" }
    }

    fun shortLabel(): String = "${MONTH_NAMES_SHORT[month - 1]} $year"

    fun fullLabel(): String = "${MONTH_NAMES_FULL[month - 1]} $year"

    fun isoPrefix(): String = String.format(Locale.US, "%04d-%02d", year, month)

    fun daysInMonth(): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
        else -> 30
    }

    fun startDateIso(): String = String.format(Locale.US, "%04d-%02d-01", year, month)

    fun endDateIso(): String = String.format(Locale.US, "%04d-%02d-%02d", year, month, daysInMonth())

    fun previousMonth(): YearMonthFilter {
        return if (month == 1) {
            YearMonthFilter(year = (year - 1).coerceAtLeast(1970), month = 12)
        } else {
            YearMonthFilter(year = year, month = month - 1)
        }
    }

    fun nextMonth(): YearMonthFilter {
        return if (month == 12) {
            YearMonthFilter(year = (year + 1).coerceAtMost(2200), month = 1)
        } else {
            YearMonthFilter(year = year, month = month + 1)
        }
    }

    fun plusMonths(delta: Int): YearMonthFilter {
        if (delta == 0) return this
        val totalMonths = (year * 12 + (month - 1)) + delta
        val targetYear = Math.floorDiv(totalMonths, 12).coerceIn(1970, 2200)
        val targetMonth = Math.floorMod(totalMonths, 12) + 1
        return YearMonthFilter(year = targetYear, month = targetMonth)
    }

    override fun compareTo(other: YearMonthFilter): Int {
        val yearCmp = year.compareTo(other.year)
        return if (yearCmp != 0) yearCmp else month.compareTo(other.month)
    }

    companion object {
        fun monthShortName(month: Int): String =
            if (month in 1..12) MONTH_NAMES_SHORT[month - 1] else ""

        fun monthFullName(month: Int): String =
            if (month in 1..12) MONTH_NAMES_FULL[month - 1] else ""

        fun currentMonth(todayIso: String = FormatUtils.todayIso()): YearMonthFilter {
            return fromIsoDate(todayIso) ?: YearMonthFilter(year = 2026, month = 1)
        }

        fun fromIsoDate(isoDate: String): YearMonthFilter? {
            val trimmed = isoDate.trim()
            if (!FormatUtils.isValidIsoDate(trimmed)) return null
            val year = trimmed.substring(0, 4).toIntOrNull() ?: return null
            val month = trimmed.substring(5, 7).toIntOrNull() ?: return null
            if (year !in 1970..2200 || month !in 1..12) return null
            return YearMonthFilter(year = year, month = month)
        }
    }
}

@Immutable
data class MonthlyDashboardData(
    val selectedMonth: YearMonthFilter?,
    val projects: List<TrackerProject>,
    val shoots: List<TrackerShoot>,
    val payments: List<TrackerPayment>,
    val dashboard: DashboardMetrics,
    val paymentBadges: Map<String, PaymentBadgeStatus>,
    val editingPeriodReport: EditingPeriodLedgerReport? = null,
    val editingAccountSummary: EditingAccountSummary = EditingAccountSummary(),
    val editingAudit: EditingAccountingAudit = EditingAccountingAudit()
)

@Immutable
data class DateRangeSummary(
    val startDateIso: String,
    val endDateIso: String,
    val isValidRange: Boolean,
    val errorMessage: String? = null,
    val projectCount: Int = 0,
    val completedProjectCount: Int = 0,
    val openingAdvanceBalance: Double = 0.0,
    val openingPaymentDue: Double = 0.0,
    val totalWorkAmount: Double = 0.0,
    val paymentReceived: Double = 0.0,
    val paymentsAdjusted: Double = 0.0,
    val advanceAmount: Double = 0.0,
    val remainingBalance: Double = 0.0,
    val paymentStatus: String = "No Projects",
    val projects: List<TrackerProject> = emptyList(),
    val editingPaymentsInRange: List<TrackerPayment> = emptyList(),
    val periodReport: EditingPeriodLedgerReport? = null
)

@Immutable
data class InvoiceLineItem(
    val index: Int,
    val projectId: String,
    val projectName: String,
    val clientName: String,
    val workDetails: String,
    val projectDateIso: String,
    val projectDateDisplay: String,
    val projectStatus: String,
    val quantity: Int,
    val amount: Double
)

@Immutable
data class InvoiceData(
    val studioName: String = "SAMYGRAPHER",
    val reportTitle: String = "Invoice & Work Report",
    val reportSubtitle: String = "Custom Date Range",
    val clientName: String,
    val invoiceNumber: String,
    val invoiceDateIso: String,
    val invoiceDateDisplay: String,
    val startDateIso: String,
    val endDateIso: String,
    val startDateDisplay: String,
    val endDateDisplay: String,
    val items: List<InvoiceLineItem>,
    val totalProjectsCount: Int,
    val totalCompletedWork: Double,
    val availableClientsInRange: List<String> = emptyList(),
    val selectedClientFilter: String? = null
)

/**
 * Pure, read-only filtering, sorting, date-range summary, and invoice calculation logic.
 *
 * Safety & Financial Accuracy Guarantees:
 * - Strictly read-only: NEVER mutates, overwrites, or deletes any project or payment record.
 * - Uses existing project dates (`editDate`, falling back to `editedAt`/`editedDate` only if `editDate` is empty).
 * - Strictly separates Editing payments (`PaymentCategory.EDITING`) from Shoot payments (`PaymentCategory.SHOOT`).
 * - Never fabricates missing client contact details or missing record metadata ("Not Available" is shown instead).
 */
object ProjectFilterAndInvoice {

    const val NOT_AVAILABLE = "Not Available"

    /**
     * Resolves a project's existing ISO date (`yyyy-MM-dd`) without modifying the record.
     */
    fun effectiveProjectDateIso(project: TrackerProject): String {
        val primary = project.editDate.trim()
        if (FormatUtils.isValidIsoDate(primary)) return primary

        val editedPart = FormatUtils.extractDatePart(project.editedAt)
        if (FormatUtils.isValidIsoDate(editedPart)) return editedPart

        val legacyEdited = project.editedDate.trim()
        if (FormatUtils.isValidIsoDate(legacyEdited)) return legacyEdited

        val closedPart = FormatUtils.extractDatePart(project.closedAt)
        if (FormatUtils.isValidIsoDate(closedPart)) return closedPart

        return ""
    }

    /**
     * Resolves a project's canonical ISO date (`yyyy-MM-dd`) for Monthly Dashboard bucketing
     * using actual project dates and existing workflow status history (never relying solely on
     * creation timestamps, and assigning every unique project to ONE month so no project or
     * earning is ever duplicated across months):
     *
     * - Completed editing projects (`EDITED`, `CLIENT_KO_BHEJA`, `CLIENT_NE_CHANGES_DIYE`,
     *   `CHANGES_HO_GAYE`, `PROJECT_CLOSE`): prefers actual editing completion date (`editedAt`,
     *   `editedDate`, or non-undo status history completion entry), then direct-close `closedAt`
     *   or workflow stage timestamps, falling back to `editDate` and lastly `createdAt`.
     * - Pending / in-progress projects (`EDITING_CHAL_RAHI_HAI`): uses actual `editDate`, falling
     *   back to non-undo status history date and lastly `createdAt`.
     */
    fun effectiveDashboardDateIso(project: TrackerProject): String {
        if (project.isEditingEarned()) {
            val editedAtDate = FormatUtils.extractDatePart(project.editedAt)
            if (FormatUtils.isValidIsoDate(editedAtDate)) return editedAtDate

            val editedDateLegacy = project.editedDate.trim()
            if (FormatUtils.isValidIsoDate(editedDateLegacy)) return editedDateLegacy

            val historyEditedDate = latestHistoryDateForStage(project.history, ProjectStage.EDITED)
            if (FormatUtils.isValidIsoDate(historyEditedDate)) return historyEditedDate

            val closedAtDate = FormatUtils.extractDatePart(project.closedAt)
            if (FormatUtils.isValidIsoDate(closedAtDate)) return closedAtDate

            val historyClosedDate = latestHistoryDateForStage(project.history, ProjectStage.PROJECT_CLOSE)
            if (FormatUtils.isValidIsoDate(historyClosedDate)) return historyClosedDate

            val stageCandidates = listOf(
                FormatUtils.extractDatePart(project.changesDoneAt),
                FormatUtils.extractDatePart(project.changesRequestedAt),
                FormatUtils.extractDatePart(project.sentToClientAt)
            )
            for (candidate in stageCandidates) {
                if (FormatUtils.isValidIsoDate(candidate)) return candidate
            }

            val editDate = project.editDate.trim()
            if (FormatUtils.isValidIsoDate(editDate)) return editDate

            return FormatUtils.timestampToIsoDate(project.createdAt)
        }

        val primaryEditDate = project.editDate.trim()
        if (FormatUtils.isValidIsoDate(primaryEditDate)) return primaryEditDate

        val latestHistoryDate = latestNonUndoHistoryDate(project.history)
        if (FormatUtils.isValidIsoDate(latestHistoryDate)) return latestHistoryDate

        return FormatUtils.timestampToIsoDate(project.createdAt)
    }

    private fun latestHistoryDateForStage(history: List<ProjectLogEntry>, stage: ProjectStage): String {
        for (entry in history.asReversed()) {
            if (entry.action.startsWith("Pichhla step", ignoreCase = true)) continue
            val matchesStage = entry.toStage.equals(stage.name, ignoreCase = true) ||
                entry.action.equals(stage.label, ignoreCase = true) ||
                (stage == ProjectStage.PROJECT_CLOSE && entry.action.contains("close", ignoreCase = true))
            if (!matchesStage) continue
            val iso = FormatUtils.extractIsoDateFromLogEntry(entry)
            if (FormatUtils.isValidIsoDate(iso)) return iso
        }
        return ""
    }

    private fun latestNonUndoHistoryDate(history: List<ProjectLogEntry>): String {
        for (entry in history.asReversed()) {
            if (entry.action.startsWith("Pichhla step", ignoreCase = true)) continue
            val iso = FormatUtils.extractIsoDateFromLogEntry(entry)
            if (FormatUtils.isValidIsoDate(iso)) return iso
        }
        return ""
    }

    fun effectiveShootDateIso(shoot: TrackerShoot): String {
        val primary = shoot.shootDate.trim()
        if (FormatUtils.isValidIsoDate(primary)) return primary
        return FormatUtils.timestampToIsoDate(shoot.createdAt)
    }

    fun effectivePaymentDateIso(payment: TrackerPayment): String {
        val primary = payment.date.trim()
        if (FormatUtils.isValidIsoDate(primary)) return primary
        return FormatUtils.timestampToIsoDate(payment.createdAt)
    }

    /**
     * Extracts all distinct Year-Month buckets present in existing projects, newest first.
     */
    fun availableProjectMonths(projects: List<TrackerProject>): List<YearMonthFilter> {
        val seen = LinkedHashSet<YearMonthFilter>()
        for (p in projects) {
            val ym = YearMonthFilter.fromIsoDate(effectiveDashboardDateIso(p))
            if (ym != null) seen.add(ym)
        }
        return seen.sortedDescending()
    }

    /**
     * Extracts all distinct Year-Month buckets across projects, shoots, and payments,
     * always including [currentMonth] so a brand-new calendar month is immediately selectable.
     */
    fun availableDashboardMonths(
        projects: List<TrackerProject>,
        shoots: List<TrackerShoot>,
        payments: List<TrackerPayment>,
        currentMonth: YearMonthFilter = YearMonthFilter.currentMonth()
    ): List<YearMonthFilter> {
        val seen = LinkedHashSet<YearMonthFilter>()
        seen.add(currentMonth)
        for (p in projects) {
            YearMonthFilter.fromIsoDate(effectiveDashboardDateIso(p))?.let { seen.add(it) }
        }
        for (s in shoots) {
            YearMonthFilter.fromIsoDate(effectiveShootDateIso(s))?.let { seen.add(it) }
        }
        for (pay in payments) {
            YearMonthFilter.fromIsoDate(effectivePaymentDateIso(pay))?.let { seen.add(it) }
        }
        return seen.sortedDescending()
    }

    /**
     * Extracts selectable years from existing projects plus current year, newest first.
     */
    fun availableProjectYears(
        projects: List<TrackerProject>,
        todayIso: String = FormatUtils.todayIso(),
        shoots: List<TrackerShoot> = emptyList(),
        payments: List<TrackerPayment> = emptyList()
    ): List<Int> {
        val years = LinkedHashSet<Int>()
        YearMonthFilter.fromIsoDate(todayIso)?.let { years.add(it.year) }
        for (p in projects) {
            YearMonthFilter.fromIsoDate(effectiveDashboardDateIso(p))?.let { years.add(it.year) }
        }
        for (s in shoots) {
            YearMonthFilter.fromIsoDate(effectiveShootDateIso(s))?.let { years.add(it.year) }
        }
        for (pay in payments) {
            YearMonthFilter.fromIsoDate(effectivePaymentDateIso(pay))?.let { years.add(it.year) }
        }
        return years.sortedDescending()
    }

    /**
     * Filters projects to a selected Year+Month using actual project dates & workflow status history,
     * sorted newest first. When [monthFilter] is null ("All Months"), returns all deduplicated projects.
     */
    fun filterAndSortProjectsByMonth(
        projects: List<TrackerProject>,
        monthFilter: YearMonthFilter?
    ): List<TrackerProject> {
        val deduped = deduplicateProjects(projects)
        if (monthFilter == null) return deduped
        return deduped
            .filter { p ->
                val ym = YearMonthFilter.fromIsoDate(effectiveDashboardDateIso(p))
                ym == monthFilter
            }
            .sortedWith(
                compareByDescending<TrackerProject> { effectiveDashboardDateIso(it) }
                    .thenByDescending { it.editedSortKey() }
                    .thenByDescending { it.createdAt?.seconds ?: 0L }
            )
    }

    /**
     * Filters shoots strictly to [monthFilter] using actual `shootDate` (never mutating records).
     */
    fun filterShootsByMonth(
        shoots: List<TrackerShoot>,
        monthFilter: YearMonthFilter?
    ): List<TrackerShoot> {
        val deduped = deduplicateShoots(shoots)
        if (monthFilter == null) return deduped
        return deduped
            .filter { s ->
                val ym = YearMonthFilter.fromIsoDate(effectiveShootDateIso(s))
                ym == monthFilter
            }
            .sortedWith(
                compareByDescending<TrackerShoot> { effectiveShootDateIso(it) }
                    .thenByDescending { it.createdAt?.seconds ?: 0L }
            )
    }

    /**
     * Filters payments strictly to [monthFilter] using actual payment `date` (never mutating records).
     */
    fun filterPaymentsByMonth(
        payments: List<TrackerPayment>,
        monthFilter: YearMonthFilter?
    ): List<TrackerPayment> {
        val deduped = deduplicatePayments(payments)
        if (monthFilter == null) return deduped
        return deduped
            .filter { pay ->
                val ym = YearMonthFilter.fromIsoDate(effectivePaymentDateIso(pay))
                ym == monthFilter
            }
            .sortedWith(
                compareByDescending<TrackerPayment> { effectivePaymentDateIso(it) }
                    .thenByDescending { it.createdAt?.seconds ?: 0L }
            )
    }

    /**
     * Computes a completely consistent Monthly Dashboard snapshot (projects, shoots, payments,
     * Editing & Shoot earnings metrics, carry-forward Opening/Closing Editing ledger, and payment badges)
     * for [monthFilter] (or All Months if null).
     *
     * Key Accounting Guarantees:
     * - Strictly read-only — preserves all historical records in every other month untouched.
     * - For a specific [monthFilter], Editing Opening Balance carries forward from ALL prior months
     *   (`< monthStart`), adjusts against Editing work completed during the month, and produces the
     *   exact historically accurate Closing Advance Balance or Closing Payment Due (never both positive).
     * - Shoot accounting remains 100% separate and unchanged.
     */
    fun computeMonthlyDashboardData(
        projects: List<TrackerProject>,
        shoots: List<TrackerShoot>,
        payments: List<TrackerPayment>,
        monthFilter: YearMonthFilter?
    ): MonthlyDashboardData {
        val monthProjects = filterAndSortProjectsByMonth(projects, monthFilter)
        val monthShoots = filterShootsByMonth(shoots, monthFilter)
        val monthPayments = filterPaymentsByMonth(payments, monthFilter)
        val audit = EditingAccountingEngine.auditRecords(projects, payments)

        val rawMonthDashboard = FormatUtils.computeDashboardMetrics(
            projects = monthProjects,
            shoots = monthShoots,
            payments = monthPayments
        )

        if (monthFilter == null) {
            val allTimeSummary = EditingAccountingEngine.computeAccountSummary(projects, payments)
            val allTimeDashboard = rawMonthDashboard.copy(
                editing = rawMonthDashboard.editing.copy(
                    totalEditingEarnings = allTimeSummary.totalEditingWorkCompleted,
                    editingPaisaReceived = allTimeSummary.totalEditingAdvanceReceived,
                    editingAdvanceReceived = allTimeSummary.editingAdvanceBalanceRemaining,
                    editingRemaining = allTimeSummary.editingPaymentDue,
                    additionalEditingPaymentsReceived = allTimeSummary.additionalEditingPaymentsReceived,
                    periodEditingWorkCompleted = allTimeSummary.totalEditingWorkCompleted,
                    periodEditingPaymentsReceived = allTimeSummary.totalEditingAdvanceReceived,
                    openingAdvanceBalance = 0.0,
                    openingPaymentDue = 0.0,
                    paymentsAdjusted = allTimeSummary.paymentsAdjusted
                )
            )
            val paymentBadges = FormatUtils.computeProjectPaymentBadges(
                projects = monthProjects,
                payments = monthPayments
            )
            return MonthlyDashboardData(
                selectedMonth = null,
                projects = monthProjects,
                shoots = monthShoots,
                payments = monthPayments,
                dashboard = allTimeDashboard,
                paymentBadges = paymentBadges,
                editingPeriodReport = null,
                editingAccountSummary = allTimeSummary,
                editingAudit = audit
            )
        }

        val periodReport = EditingAccountingEngine.computeMonthlyReport(
            projects = projects,
            payments = payments,
            monthFilter = monthFilter
        )
        val accountAsOfMonthEnd = EditingAccountSummary(
            totalEditingAdvanceReceived = periodReport.cumulativeEditingPaymentsReceived,
            totalEditingWorkCompleted = periodReport.cumulativeEditingWorkCompleted,
            editingAdvanceBalanceRemaining = periodReport.closingAdvanceBalance,
            editingPaymentDue = periodReport.closingPaymentDue,
            additionalEditingPaymentsReceived = periodReport.advanceReceivedDuringPeriod,
            paymentsAdjusted = periodReport.paymentsAdjusted,
            netEditingBalance = periodReport.closingNetBalance
        )

        // Editing dashboard carries forward Opening Advance / Due accurately through the selected month,
        // while Shoot metrics stay strictly isolated & preserved exactly as before.
        val dashboardWithCarryForward = rawMonthDashboard.copy(
            editing = rawMonthDashboard.editing.copy(
                totalEditingEarnings = periodReport.cumulativeEditingWorkCompleted,
                editingPaisaReceived = periodReport.cumulativeEditingPaymentsReceived,
                editingAdvanceReceived = periodReport.closingAdvanceBalance,
                editingRemaining = periodReport.closingPaymentDue,
                additionalEditingPaymentsReceived = periodReport.advanceReceivedDuringPeriod,
                periodEditingWorkCompleted = periodReport.editingWorkCompletedDuringPeriod,
                periodEditingPaymentsReceived = periodReport.advanceReceivedDuringPeriod,
                openingAdvanceBalance = periodReport.openingAdvanceBalance,
                openingPaymentDue = periodReport.openingPaymentDue,
                paymentsAdjusted = periodReport.paymentsAdjusted
            )
        )

        // Allocate cumulative Editing funds up to month end chronologically so prior-month advances
        // accurately reflect Paid / Partial / Unpaid status on this month's projects.
        val monthEndIso = monthFilter.endDateIso()
        val projectsUpToMonthEnd = deduplicateProjects(projects).filter { p ->
            val d = effectiveDashboardDateIso(p)
            d.isNotEmpty() && d <= monthEndIso
        }
        val paymentsUpToMonthEnd = deduplicatePayments(payments).filter { pay ->
            val d = effectivePaymentDateIso(pay)
            d.isNotEmpty() && d <= monthEndIso
        }
        val cumulativeBadges = FormatUtils.computeProjectPaymentBadges(
            projects = projectsUpToMonthEnd,
            payments = paymentsUpToMonthEnd
        )
        val monthBadges = monthProjects.associate { p ->
            p.id to (cumulativeBadges[p.id] ?: PaymentBadgeStatus.UNPAID)
        }

        return MonthlyDashboardData(
            selectedMonth = monthFilter,
            projects = monthProjects,
            shoots = monthShoots,
            payments = monthPayments,
            dashboard = dashboardWithCarryForward,
            paymentBadges = monthBadges,
            editingPeriodReport = periodReport,
            editingAccountSummary = accountAsOfMonthEnd,
            editingAudit = audit
        )
    }

    /**
     * Filters projects strictly within [startDateIso, endDateIso] (inclusive) and sorts chronologically
     * by existing project date ascending (earliest to latest).
     */
    fun filterProjectsByDateRange(
        projects: List<TrackerProject>,
        startDateIso: String,
        endDateIso: String
    ): List<TrackerProject> {
        val start = startDateIso.trim()
        val end = endDateIso.trim()
        if (!FormatUtils.isValidIsoDate(start) || !FormatUtils.isValidIsoDate(end) || start > end) {
            return emptyList()
        }
        return deduplicateProjects(projects)
            .filter { p ->
                val dateIso = effectiveProjectDateIso(p)
                dateIso.isNotEmpty() && dateIso >= start && dateIso <= end
            }
            .sortedWith(
                compareBy<TrackerProject> { effectiveProjectDateIso(it) }
                    .thenBy { it.createdAt?.seconds ?: 0L }
                    .thenBy { it.projectName.lowercase(Locale.ENGLISH) }
            )
    }

    /**
     * Filters ONLY Editing payments (`PaymentCategory.EDITING`) whose recorded date falls inclusively
     * within [startDateIso, endDateIso]. Shoot payments are NEVER included.
     */
    fun filterEditingPaymentsByDateRange(
        payments: List<TrackerPayment>,
        startDateIso: String,
        endDateIso: String
    ): List<TrackerPayment> {
        val start = startDateIso.trim()
        val end = endDateIso.trim()
        if (!FormatUtils.isValidIsoDate(start) || !FormatUtils.isValidIsoDate(end) || start > end) {
            return emptyList()
        }
        val seenIds = HashSet<String>(payments.size)
        return payments
            .asSequence()
            .filter { pay -> pay.id.isBlank() || seenIds.add(pay.id) }
            .filter { pay -> pay.categoryEnum() == PaymentCategory.EDITING }
            .filter { pay ->
                val payDate = pay.date.trim()
                FormatUtils.isValidIsoDate(payDate) && payDate >= start && payDate <= end
            }
            .sortedWith(compareBy<TrackerPayment> { it.date }.thenBy { it.createdAt?.seconds ?: 0L })
            .toList()
    }

    /**
     * Computes a historically accurate Custom Date Range Editing Report with full
     * Opening -> Period -> Closing carry-forward accounting:
     *
     *   Opening Editing Advance Balance (or Opening Due from records strictly < startDateIso)
     * + Editing Payments Received During Period ([startDateIso, endDateIso])
     * - Editing Work Completed During Period ([startDateIso, endDateIso])
     * = Closing Net Editing Balance (either Closing Advance Balance OR Closing Payment Due, never both).
     *
     * Strictly excludes Shoot payments and never uses today's live balance as a historical opening balance.
     */
    fun computeDateRangeSummary(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        startDateIso: String,
        endDateIso: String,
        shoots: List<TrackerShoot> = emptyList(),
        dashboard: DashboardMetrics? = null
    ): DateRangeSummary {
        val start = startDateIso.trim()
        val end = endDateIso.trim()
        if (start.isEmpty() || end.isEmpty()) {
            return DateRangeSummary(
                startDateIso = start,
                endDateIso = end,
                isValidRange = false,
                errorMessage = null
            )
        }
        if (!FormatUtils.isValidIsoDate(start) || !FormatUtils.isValidIsoDate(end)) {
            return DateRangeSummary(
                startDateIso = start,
                endDateIso = end,
                isValidRange = false,
                errorMessage = "Please select a valid Start Date and End Date."
            )
        }
        if (start > end) {
            return DateRangeSummary(
                startDateIso = start,
                endDateIso = end,
                isValidRange = false,
                errorMessage = "Start Date must be on or before End Date."
            )
        }

        val rangeProjects = filterProjectsByDateRange(projects, start, end)
        val periodReport = EditingAccountingEngine.computePeriodReport(
            projects = projects,
            payments = payments,
            startDateIso = start,
            endDateIso = end
        )

        val status = resolvePaymentStatus(
            projectCount = periodReport.completedProjectCountInPeriod,
            totalWorkAmount = periodReport.editingWorkCompletedDuringPeriod,
            totalPaidAmount = FormatUtils.roundMoney(
                periodReport.openingAdvanceBalance + periodReport.advanceReceivedDuringPeriod
            ),
            advanceAmount = periodReport.closingAdvanceBalance,
            remainingBalance = periodReport.closingPaymentDue
        )

        return DateRangeSummary(
            startDateIso = start,
            endDateIso = end,
            isValidRange = true,
            errorMessage = null,
            projectCount = rangeProjects.size,
            completedProjectCount = periodReport.completedProjectCountInPeriod,
            openingAdvanceBalance = periodReport.openingAdvanceBalance,
            openingPaymentDue = periodReport.openingPaymentDue,
            totalWorkAmount = periodReport.editingWorkCompletedDuringPeriod,
            paymentReceived = periodReport.advanceReceivedDuringPeriod,
            paymentsAdjusted = periodReport.paymentsAdjusted,
            advanceAmount = periodReport.closingAdvanceBalance,
            remainingBalance = periodReport.closingPaymentDue,
            paymentStatus = status,
            projects = rangeProjects,
            editingPaymentsInRange = periodReport.editingPaymentsInPeriod,
            periodReport = periodReport
        )
    }

    /**
     * Invoice rule: Projects that have reached ANY of the five completed editing workflow stages
     * are included in Total Completed Editing Work:
     * 1. Edited (`EDITED`)
     * 2. Closed (`PROJECT_CLOSE`)
     * 3. Client Ko Bheja (`CLIENT_KO_BHEJA`)
     * 4. Client Changes Given (`CLIENT_NE_CHANGES_DIYE`)
     * 5. Changes Ho Gaye (`CHANGES_HO_GAYE`)
     *
     * Projects still in `EDITING_CHAL_RAHI_HAI` (not yet reached any of these five stages) are excluded.
     */
    fun isCompletedForInvoice(project: TrackerProject): Boolean {
        return when (project.stageEnum()) {
            ProjectStage.EDITED,
            ProjectStage.PROJECT_CLOSE,
            ProjectStage.CLIENT_KO_BHEJA,
            ProjectStage.CLIENT_NE_CHANGES_DIYE,
            ProjectStage.CHANGES_HO_GAYE -> true
            ProjectStage.EDITING_CHAL_RAHI_HAI -> false
        }
    }

    /**
     * Builds a simplified invoice containing ONLY ONE financial total:
     * **Total Completed Editing Work** — the combined original Firestore amount of all unique
     * projects appearing in any of the five completed editing workflow sections
     * (`EDITED`, `PROJECT_CLOSE`, `CLIENT_KO_BHEJA`, `CLIENT_NE_CHANGES_DIYE`, `CHANGES_HO_GAYE`)
     * within `[startDateIso, endDateIso]`.
     *
     * Each project is counted strictly once (deduplicated by ID), projects still in
     * `EDITING_CHAL_RAHI_HAI` are excluded, and no other financial totals or payment summaries
     * are included.
     */
    fun buildInvoiceData(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        startDateIso: String,
        endDateIso: String,
        clientFilter: String? = null,
        invoiceDateIso: String = FormatUtils.todayIso(),
        shoots: List<TrackerShoot> = emptyList(),
        dashboard: DashboardMetrics? = null
    ): InvoiceData? {
        val start = startDateIso.trim()
        val end = endDateIso.trim()
        if (!FormatUtils.isValidIsoDate(start) || !FormatUtils.isValidIsoDate(end) || start > end) {
            return null
        }

        val allRangeProjects = filterProjectsByDateRange(projects, start, end)
        val completedRangeProjects = allRangeProjects.filter { isCompletedForInvoice(it) }

        val availableClients = completedRangeProjects
            .map { it.client.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ENGLISH) }
            .sortedBy { it.lowercase(Locale.ENGLISH) }

        val normalizedClientFilter = clientFilter?.trim()?.takeIf { it.isNotEmpty() }
        val selectedCompletedProjects = if (normalizedClientFilter != null) {
            completedRangeProjects.filter { it.client.trim().equals(normalizedClientFilter, ignoreCase = true) }
        } else {
            completedRangeProjects
        }

        val items = selectedCompletedProjects.mapIndexed { idx, p ->
            val dateIso = effectiveProjectDateIso(p)
            val dateDisplay = if (dateIso.isNotEmpty()) FormatUtils.formatDateDisplay(dateIso) else NOT_AVAILABLE
            InvoiceLineItem(
                index = idx + 1,
                projectId = p.id,
                projectName = p.projectName.trim().ifEmpty { NOT_AVAILABLE },
                clientName = p.client.trim().ifEmpty { NOT_AVAILABLE },
                workDetails = buildWorkDetails(p),
                projectDateIso = dateIso,
                projectDateDisplay = dateDisplay,
                projectStatus = invoiceStatusLabel(p),
                quantity = max(1, p.quantity),
                amount = FormatUtils.roundMoney(max(0.0, p.amount))
            )
        }

        val totalCompletedWork = FormatUtils.roundMoney(
            selectedCompletedProjects.sumOf { max(0.0, it.amount) }
        )

        val resolvedClientName = when {
            normalizedClientFilter != null -> normalizedClientFilter
            availableClients.size == 1 -> availableClients.first()
            availableClients.size in 2..3 -> availableClients.joinToString(", ")
            availableClients.size > 3 -> "${availableClients.take(2).joinToString(", ")} +${availableClients.size - 2} more"
            else -> NOT_AVAILABLE
        }

        val cleanInvoiceDate = if (FormatUtils.isValidIsoDate(invoiceDateIso)) invoiceDateIso else FormatUtils.todayIso()
        val invoiceNumber = generateInvoiceNumber(
            invoiceDateIso = cleanInvoiceDate,
            startDateIso = start,
            endDateIso = end,
            clientName = resolvedClientName,
            projectCount = items.size,
            totalWorkAmount = totalCompletedWork
        )

        return InvoiceData(
            studioName = "SAMYGRAPHER",
            reportTitle = "Invoice & Work Report",
            reportSubtitle = "Custom Date Range",
            clientName = resolvedClientName,
            invoiceNumber = invoiceNumber,
            invoiceDateIso = cleanInvoiceDate,
            invoiceDateDisplay = FormatUtils.formatDateDisplay(cleanInvoiceDate),
            startDateIso = start,
            endDateIso = end,
            startDateDisplay = FormatUtils.formatDateDisplay(start),
            endDateDisplay = FormatUtils.formatDateDisplay(end),
            items = items,
            totalProjectsCount = items.size,
            totalCompletedWork = totalCompletedWork,
            availableClientsInRange = availableClients,
            selectedClientFilter = normalizedClientFilter
        )
    }

    /**
     * Builds a Monthly Invoice & Work Report strictly aligned with the Monthly Dashboard
     * for [monthFilter] using actual project dates & workflow status history (never duplicating
     * projects across months, including all 5 completed editing workflow stages, and excluding
     * in-progress `EDITING_CHAL_RAHI_HAI` projects).
     */
    fun buildMonthlyInvoiceData(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        monthFilter: YearMonthFilter,
        clientFilter: String? = null,
        invoiceDateIso: String = FormatUtils.todayIso(),
        shoots: List<TrackerShoot> = emptyList(),
        dashboard: DashboardMetrics? = null
    ): InvoiceData {
        val start = monthFilter.startDateIso()
        val end = monthFilter.endDateIso()

        val monthProjects = filterAndSortProjectsByMonth(projects, monthFilter)
            .sortedWith(
                compareBy<TrackerProject> { effectiveDashboardDateIso(it) }
                    .thenBy { it.createdAt?.seconds ?: 0L }
                    .thenBy { it.projectName.lowercase(Locale.ENGLISH) }
            )
        val completedMonthProjects = monthProjects.filter { isCompletedForInvoice(it) }

        val availableClients = completedMonthProjects
            .map { it.client.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ENGLISH) }
            .sortedBy { it.lowercase(Locale.ENGLISH) }

        val normalizedClientFilter = clientFilter?.trim()?.takeIf { it.isNotEmpty() }
        val selectedCompletedProjects = if (normalizedClientFilter != null) {
            completedMonthProjects.filter { it.client.trim().equals(normalizedClientFilter, ignoreCase = true) }
        } else {
            completedMonthProjects
        }

        val items = selectedCompletedProjects.mapIndexed { idx, p ->
            val dateIso = effectiveDashboardDateIso(p).ifBlank { effectiveProjectDateIso(p) }
            val dateDisplay = if (dateIso.isNotEmpty()) FormatUtils.formatDateDisplay(dateIso) else NOT_AVAILABLE
            InvoiceLineItem(
                index = idx + 1,
                projectId = p.id,
                projectName = p.projectName.trim().ifEmpty { NOT_AVAILABLE },
                clientName = p.client.trim().ifEmpty { NOT_AVAILABLE },
                workDetails = buildWorkDetails(p),
                projectDateIso = dateIso,
                projectDateDisplay = dateDisplay,
                projectStatus = invoiceStatusLabel(p),
                quantity = max(1, p.quantity),
                amount = FormatUtils.roundMoney(max(0.0, p.amount))
            )
        }

        val totalCompletedWork = FormatUtils.roundMoney(
            selectedCompletedProjects.sumOf { max(0.0, it.amount) }
        )

        val resolvedClientName = when {
            normalizedClientFilter != null -> normalizedClientFilter
            availableClients.size == 1 -> availableClients.first()
            availableClients.size in 2..3 -> availableClients.joinToString(", ")
            availableClients.size > 3 -> "${availableClients.take(2).joinToString(", ")} +${availableClients.size - 2} more"
            else -> NOT_AVAILABLE
        }

        val cleanInvoiceDate = if (FormatUtils.isValidIsoDate(invoiceDateIso)) invoiceDateIso else FormatUtils.todayIso()
        val invoiceNumber = generateInvoiceNumber(
            invoiceDateIso = cleanInvoiceDate,
            startDateIso = start,
            endDateIso = end,
            clientName = resolvedClientName,
            projectCount = items.size,
            totalWorkAmount = totalCompletedWork
        )

        return InvoiceData(
            studioName = "SAMYGRAPHER",
            reportTitle = "Monthly Invoice & Work Report",
            reportSubtitle = monthFilter.fullLabel(),
            clientName = resolvedClientName,
            invoiceNumber = invoiceNumber,
            invoiceDateIso = cleanInvoiceDate,
            invoiceDateDisplay = FormatUtils.formatDateDisplay(cleanInvoiceDate),
            startDateIso = start,
            endDateIso = end,
            startDateDisplay = FormatUtils.formatDateDisplay(start),
            endDateDisplay = FormatUtils.formatDateDisplay(end),
            items = items,
            totalProjectsCount = items.size,
            totalCompletedWork = totalCompletedWork,
            availableClientsInRange = availableClients,
            selectedClientFilter = normalizedClientFilter
        )
    }

    private fun invoiceStatusLabel(project: TrackerProject): String = when (project.stageEnum()) {
        ProjectStage.EDITED -> "Edited"
        ProjectStage.PROJECT_CLOSE -> "Closed"
        ProjectStage.CLIENT_KO_BHEJA -> "Client Ko Bheja"
        ProjectStage.CLIENT_NE_CHANGES_DIYE -> "Client Changes Given"
        ProjectStage.CHANGES_HO_GAYE -> "Changes Ho Gaye"
        ProjectStage.EDITING_CHAL_RAHI_HAI -> project.stageEnum().label
    }

    private fun buildWorkDetails(project: TrackerProject): String {
        val parts = mutableListOf<String>()
        if (project.workType.isNotBlank()) {
            parts.add(project.workType.trim())
        }
        if (project.quantity > 1) {
            parts.add("Qty: ${project.quantity}")
        }
        if (project.driveNumber.isNotBlank()) {
            parts.add("Drive: ${project.driveNumber.trim()}")
        }
        if (project.notes.isNotBlank()) {
            parts.add(project.notes.trim())
        }
        if (parts.isEmpty()) {
            parts.add("Qty: ${max(1, project.quantity)}")
        }
        return parts.joinToString(" • ")
    }

    private fun resolvePaymentStatus(
        projectCount: Int,
        totalWorkAmount: Double,
        totalPaidAmount: Double,
        advanceAmount: Double,
        remainingBalance: Double
    ): String = when {
        projectCount == 0 && totalPaidAmount <= 0.005 -> "No Projects"
        advanceAmount > 0.005 -> "Advance Paid"
        totalWorkAmount <= 0.005 && projectCount > 0 -> "Paid"
        remainingBalance <= 0.005 -> "Paid"
        totalPaidAmount > 0.005 -> "Partial"
        else -> "Unpaid"
    }

    private fun generateInvoiceNumber(
        invoiceDateIso: String,
        startDateIso: String,
        endDateIso: String,
        clientName: String,
        projectCount: Int,
        totalWorkAmount: Double
    ): String {
        val compactDate = invoiceDateIso.replace("-", "")
        val seed = "$startDateIso|$endDateIso|$clientName|$projectCount|$totalWorkAmount"
        val crc = CRC32().apply { update(seed.toByteArray(Charsets.UTF_8)) }.value
        val suffix = String.format(Locale.US, "%04X", crc and 0xFFFF)
        return "SAMY-INV-$compactDate-$suffix"
    }

    private fun deduplicateProjects(projects: List<TrackerProject>): List<TrackerProject> {
        val seenIds = HashSet<String>(projects.size)
        return projects.filter { p -> p.id.isBlank() || seenIds.add(p.id) }
    }

    private fun deduplicateShoots(shoots: List<TrackerShoot>): List<TrackerShoot> {
        val seenIds = HashSet<String>(shoots.size)
        return shoots.filter { s -> s.id.isBlank() || seenIds.add(s.id) }
    }

    private fun deduplicatePayments(payments: List<TrackerPayment>): List<TrackerPayment> {
        val seenIds = HashSet<String>(payments.size)
        return payments.filter { p -> p.id.isBlank() || seenIds.add(p.id) }
    }
}
