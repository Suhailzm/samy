package com.example.accounts

import android.content.Context
import androidx.compose.runtime.Immutable
import com.example.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Consistent Asia/Kolkata date helpers used across Sulok Editing Accounts,
 * quick date filters, custom range reporting, PDF timestamps, and audit logs.
 */
object KolkataTime {
    val ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
        timeZone = ZONE
    }
    private val displayDateTimeFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH).apply {
        timeZone = ZONE
    }

    fun todayIso(): String = synchronized(isoFormat) { isoFormat.format(Date()) }

    fun nowDisplayTimestamp(): String = synchronized(displayDateTimeFormat) {
        displayDateTimeFormat.format(Date())
    }

    fun addDays(isoDate: String, deltaDays: Int): String {
        val parsed = parseIsoToCalendar(isoDate) ?: return isoDate
        parsed.add(Calendar.DAY_OF_MONTH, deltaDays)
        return formatCalendarIso(parsed)
    }

    fun startOfYearIso(year: Int): String = String.format(Locale.US, "%04d-01-01", year)

    fun endOfYearIso(year: Int): String = String.format(Locale.US, "%04d-12-31", year)

    private fun parseIsoToCalendar(iso: String): Calendar? {
        if (!FormatUtils.isValidIsoDate(iso)) return null
        val parts = iso.trim().split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return Calendar.getInstance(ZONE, Locale.US).apply {
            clear()
            set(y, m - 1, d, 0, 0, 0)
        }
    }

    private fun formatCalendarIso(cal: Calendar): String = String.format(
        Locale.US,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )
}

enum class SulokQuickDateFilter(val label: String) {
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    TODAY("Today"),
    LAST_7_DAYS("Last 7 Days"),
    LAST_30_DAYS("Last 30 Days"),
    THIS_YEAR("This Year"),
    ALL_TIME("All Time"),
    CUSTOM_RANGE("Custom Range")
}

@Immutable
sealed class SulokPeriodSelection {
    data class Quick(val filter: SulokQuickDateFilter) : SulokPeriodSelection()
    data class MonthYear(val yearMonth: YearMonthFilter) : SulokPeriodSelection()
    data class CustomRange(val startDateIso: String, val endDateIso: String) : SulokPeriodSelection()
    data object AllTime : SulokPeriodSelection()
}

@Immutable
data class ResolvedSulokPeriod(
    val isAllTime: Boolean,
    val isValid: Boolean,
    val startDateIso: String,
    val endDateIso: String,
    val label: String,
    val subtitle: String,
    val errorMessage: String? = null
)

@Immutable
data class SulokAccountDashboardData(
    val period: ResolvedSulokPeriod,
    val openingAdvanceBalance: Double = 0.0,
    val openingPaymentDue: Double = 0.0,
    val openingNetBalance: Double = 0.0,
    val paiseMile: Double = 0.0,
    val editingKaamHua: Double = 0.0,
    val advanceBachaHai: Double = 0.0,
    val paymentLenaHai: Double = 0.0,
    val closingNetBalance: Double = 0.0,
    val cumulativePaymentsReceived: Double = 0.0,
    val cumulativeWorkCompleted: Double = 0.0,
    val completedProjectsCount: Int = 0,
    val editingPaymentsCount: Int = 0,
    val completedProjects: List<TrackerProject> = emptyList(),
    val editingPayments: List<TrackerPayment> = emptyList(),
    val audit: EditingAccountingAudit = EditingAccountingAudit()
) {
    val hasAdvanceBalance: Boolean get() = advanceBachaHai > 0.005
    val hasPaymentDue: Boolean get() = paymentLenaHai > 0.005
}

enum class AnalyticsGranularity(val label: String) {
    MONTHLY("Monthly"),
    YEARLY("Yearly")
}

@Immutable
data class SulokTrendBucket(
    val key: String,
    val label: String,
    val editingWork: Double,
    val paymentsReceived: Double,
    val closingAdvance: Double,
    val closingDue: Double,
    val closingNet: Double,
    val completedProjectCount: Int
)

@Immutable
data class WorkTypeBreakdownItem(
    val workType: String,
    val projectCount: Int,
    val totalAmount: Double,
    val sharePercent: Int
)

@Immutable
data class SulokAnalyticsData(
    val granularity: AnalyticsGranularity,
    val buckets: List<SulokTrendBucket>,
    val workTypeBreakdown: List<WorkTypeBreakdownItem>,
    val totalCompletedCount: Int,
    val totalCompletedAmount: Double
)

enum class ProjectHistorySort(val label: String) {
    NEWEST_FIRST("Newest First"),
    OLDEST_FIRST("Oldest First"),
    HIGHEST_AMOUNT("Highest Amount"),
    LOWEST_AMOUNT("Lowest Amount")
}

@Immutable
data class ProjectHistoryFilter(
    val searchQuery: String = "",
    val exactDateIso: String = "",
    val month: Int? = null, // 1..12
    val year: Int? = null,
    val workType: String? = null,
    val stage: ProjectStage? = null,
    val completedOnly: Boolean = false,
    val sort: ProjectHistorySort = ProjectHistorySort.NEWEST_FIRST
) {
    val hasActiveFilters: Boolean
        get() = searchQuery.isNotBlank() ||
            exactDateIso.isNotBlank() ||
            month != null ||
            year != null ||
            !workType.isNullOrBlank() ||
            stage != null ||
            completedOnly
}

enum class PaymentMethod(val label: String) {
    UPI("UPI"),
    BANK_TRANSFER("Bank Transfer"),
    CASH("Cash"),
    CHEQUE("Cheque"),
    OTHER("Other"),
    UNSPECIFIED("Not Specified");

    companion object {
        val selectableEntries: List<PaymentMethod> = listOf(UPI, BANK_TRANSFER, CASH, CHEQUE, OTHER)

        fun fromLabel(raw: String?): PaymentMethod =
            entries.firstOrNull {
                it.label.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: UNSPECIFIED
    }
}

enum class EditingPaymentPurpose(val label: String) {
    ADVANCE("Editing Advance"),
    MONTHLY_SETTLEMENT("Monthly Settlement"),
    PROJECT_PAYMENT("Project Payment"),
    ADDITIONAL_PAYMENT("Additional Payment"),
    GENERAL("Editing Payment");

    companion object {
        val selectableEntries: List<EditingPaymentPurpose> = listOf(
            ADVANCE,
            MONTHLY_SETTLEMENT,
            PROJECT_PAYMENT,
            ADDITIONAL_PAYMENT
        )

        fun fromLabel(raw: String?): EditingPaymentPurpose =
            entries.firstOrNull {
                it.label.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: GENERAL
    }
}

@Immutable
data class ParsedPaymentMeta(
    val method: PaymentMethod,
    val purpose: EditingPaymentPurpose,
    val cleanNote: String
)

/**
 * Encodes and parses Payment Method and Editing Payment Purpose cleanly inside the existing
 * Firestore `note` field (`[UPI • Editing Advance] user note`) so deployed Firestore security rules
 * (`hasOnly(['userId', 'amount', 'date', 'note', 'category', 'createdAt', 'updatedAt'])`)
 * and all legacy payment documents remain 100% preserved and compatible.
 */
object PaymentMetadataHelper {
    private val META_PREFIX_REGEX = Regex("""^\[([^\]•]+?)(?:\s*•\s*([^\]]+))?\]\s*(.*)$""")

    fun composeNote(
        method: PaymentMethod,
        purpose: EditingPaymentPurpose,
        userNote: String,
        category: PaymentCategory
    ): String {
        val clean = userNote.trim()
        if (category != PaymentCategory.EDITING) {
            return if (method != PaymentMethod.UNSPECIFIED) {
                if (clean.isNotEmpty()) "[${method.label}] $clean" else "[${method.label}]"
            } else {
                clean
            }
        }
        val tags = mutableListOf<String>()
        if (method != PaymentMethod.UNSPECIFIED) tags.add(method.label)
        if (purpose != EditingPaymentPurpose.GENERAL) tags.add(purpose.label)
        return when {
            tags.isEmpty() -> clean
            clean.isEmpty() -> "[${tags.joinToString(" • ")}]"
            else -> "[${tags.joinToString(" • ")}] $clean"
        }
    }

    fun parseNote(rawNote: String): ParsedPaymentMeta {
        val trimmed = rawNote.trim()
        val match = META_PREFIX_REGEX.matchEntire(trimmed)
        if (match != null) {
            val part1 = match.groupValues[1].trim()
            val part2 = match.groupValues[2].trim()
            val remainder = match.groupValues[3].trim()
            val method1 = PaymentMethod.fromLabel(part1)
            val purpose1 = EditingPaymentPurpose.fromLabel(part1)
            val method = when {
                method1 != PaymentMethod.UNSPECIFIED -> method1
                part2.isNotEmpty() -> PaymentMethod.fromLabel(part2)
                else -> PaymentMethod.UNSPECIFIED
            }
            val purpose = when {
                part2.isNotEmpty() && EditingPaymentPurpose.fromLabel(part2) != EditingPaymentPurpose.GENERAL ->
                    EditingPaymentPurpose.fromLabel(part2)
                purpose1 != EditingPaymentPurpose.GENERAL -> purpose1
                else -> inferPurposeFromPlainText(remainder)
            }
            return ParsedPaymentMeta(method = method, purpose = purpose, cleanNote = remainder)
        }

        // Non-destructive inference for legacy plain notes
        val inferredMethod = inferMethodFromPlainText(trimmed)
        val inferredPurpose = inferPurposeFromPlainText(trimmed)
        return ParsedPaymentMeta(
            method = inferredMethod,
            purpose = inferredPurpose,
            cleanNote = trimmed
        )
    }

    private fun inferMethodFromPlainText(text: String): PaymentMethod {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("upi") || lower.contains("gpay") || lower.contains("phonepe") || lower.contains("paytm") ->
                PaymentMethod.UPI
            lower.contains("bank") || lower.contains("neft") || lower.contains("imps") || lower.contains("rtgs") ->
                PaymentMethod.BANK_TRANSFER
            lower.contains("cash") -> PaymentMethod.CASH
            lower.contains("cheque") || lower.contains("check") -> PaymentMethod.CHEQUE
            else -> PaymentMethod.UNSPECIFIED
        }
    }

    private fun inferPurposeFromPlainText(text: String): EditingPaymentPurpose {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("advance") -> EditingPaymentPurpose.ADVANCE
            lower.contains("month") || lower.contains("settlement") || lower.contains("hisab") ->
                EditingPaymentPurpose.MONTHLY_SETTLEMENT
            lower.contains("additional") || lower.contains("extra") -> EditingPaymentPurpose.ADDITIONAL_PAYMENT
            else -> EditingPaymentPurpose.GENERAL
        }
    }
}

enum class PaymentAuditAction(val label: String) {
    ADDED("Added"),
    EDITED("Edited"),
    DELETED("Deleted")
}

@Immutable
data class PaymentAuditEntry(
    val id: String,
    val paymentId: String,
    val action: PaymentAuditAction,
    val timestampKolkata: String,
    val category: String,
    val oldAmount: Double? = null,
    val newAmount: Double? = null,
    val oldDate: String = "",
    val newDate: String = "",
    val oldNote: String = "",
    val newNote: String = ""
)

/**
 * Local persistent audit trail for payment additions, edits, and deletions.
 * Guarantees historical financial records are never silently altered or deleted without an audit record.
 */
class PaymentAuditLogStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getEntries(): List<PaymentAuditEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val action = PaymentAuditAction.entries.firstOrNull {
                        it.name == o.optString("action")
                    } ?: PaymentAuditAction.EDITED
                    add(
                        PaymentAuditEntry(
                            id = o.optString("id"),
                            paymentId = o.optString("paymentId"),
                            action = action,
                            timestampKolkata = o.optString("timestampKolkata"),
                            category = o.optString("category", PaymentCategory.EDITING.name),
                            oldAmount = if (o.has("oldAmount") && !o.isNull("oldAmount")) o.optDouble("oldAmount") else null,
                            newAmount = if (o.has("newAmount") && !o.isNull("newAmount")) o.optDouble("newAmount") else null,
                            oldDate = o.optString("oldDate"),
                            newDate = o.optString("newDate"),
                            oldNote = o.optString("oldNote"),
                            newNote = o.optString("newNote")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun recordAdded(payment: TrackerPayment): List<PaymentAuditEntry> {
        val entry = PaymentAuditEntry(
            id = "aud_${System.currentTimeMillis()}_${payment.amount.toLong()}",
            paymentId = payment.id,
            action = PaymentAuditAction.ADDED,
            timestampKolkata = KolkataTime.nowDisplayTimestamp(),
            category = payment.categoryEnum().name,
            newAmount = FormatUtils.roundMoney(payment.amount),
            newDate = payment.date,
            newNote = payment.note
        )
        return append(entry)
    }

    fun recordEdited(before: TrackerPayment, after: TrackerPayment): List<PaymentAuditEntry> {
        val entry = PaymentAuditEntry(
            id = "aud_${System.currentTimeMillis()}_${after.id.take(8)}",
            paymentId = after.id,
            action = PaymentAuditAction.EDITED,
            timestampKolkata = KolkataTime.nowDisplayTimestamp(),
            category = after.categoryEnum().name,
            oldAmount = FormatUtils.roundMoney(before.amount),
            newAmount = FormatUtils.roundMoney(after.amount),
            oldDate = before.date,
            newDate = after.date,
            oldNote = before.note,
            newNote = after.note
        )
        return append(entry)
    }

    fun recordDeleted(deleted: TrackerPayment): List<PaymentAuditEntry> {
        val entry = PaymentAuditEntry(
            id = "aud_${System.currentTimeMillis()}_${deleted.id.take(8)}",
            paymentId = deleted.id,
            action = PaymentAuditAction.DELETED,
            timestampKolkata = KolkataTime.nowDisplayTimestamp(),
            category = deleted.categoryEnum().name,
            oldAmount = FormatUtils.roundMoney(deleted.amount),
            oldDate = deleted.date,
            oldNote = deleted.note
        )
        return append(entry)
    }

    private fun append(entry: PaymentAuditEntry): List<PaymentAuditEntry> {
        val updated = (listOf(entry) + getEntries()).take(MAX_AUDIT_ENTRIES)
        val arr = JSONArray()
        updated.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("paymentId", e.paymentId)
                    put("action", e.action.name)
                    put("timestampKolkata", e.timestampKolkata)
                    put("category", e.category)
                    if (e.oldAmount != null) put("oldAmount", e.oldAmount)
                    if (e.newAmount != null) put("newAmount", e.newAmount)
                    put("oldDate", e.oldDate)
                    put("newDate", e.newDate)
                    put("oldNote", e.oldNote)
                    put("newNote", e.newNote)
                }
            )
        }
        prefs.edit().putString(KEY_ENTRIES, arr.toString()).apply()
        return updated
    }

    companion object {
        private const val PREFS_NAME = "samygrapher_payment_audit_v1"
        private const val KEY_ENTRIES = "audit_entries"
        private const val MAX_AUDIT_ENTRIES = 200
    }
}

/**
 * Pure, read-only Sulok Editing Accounts, Period Reporting, Analytics, and Project History Engine.
 *
 * Strictly delegates core financial math to [EditingAccountingEngine] so dashboard totals,
 * period reports, PDF statements, and historical opening/closing balances are 100% consistent
 * and NEVER mix Shoot payments or fabricate records.
 */
object SulokEditingAccountsEngine {

    /**
     * Resolves any quick filter, selected Month+Year, Custom Range, or All Time into an inclusive
     * date span in Asia/Kolkata timezone.
     */
    fun resolvePeriod(
        selection: SulokPeriodSelection,
        todayIso: String = KolkataTime.todayIso()
    ): ResolvedSulokPeriod {
        val safeToday = if (FormatUtils.isValidIsoDate(todayIso)) todayIso.trim() else KolkataTime.todayIso()
        val currentMonth = YearMonthFilter.currentMonth(safeToday)

        return when (selection) {
            is SulokPeriodSelection.AllTime -> ResolvedSulokPeriod(
                isAllTime = true,
                isValid = true,
                startDateIso = "",
                endDateIso = "",
                label = "All Time",
                subtitle = "Complete historical account"
            )

            is SulokPeriodSelection.MonthYear -> {
                val ym = selection.yearMonth
                ResolvedSulokPeriod(
                    isAllTime = false,
                    isValid = true,
                    startDateIso = ym.startDateIso(),
                    endDateIso = ym.endDateIso(),
                    label = ym.fullLabel(),
                    subtitle = "${FormatUtils.formatDateDisplay(ym.startDateIso())} – ${FormatUtils.formatDateDisplay(ym.endDateIso())}"
                )
            }

            is SulokPeriodSelection.CustomRange -> {
                val start = selection.startDateIso.trim()
                val end = selection.endDateIso.trim()
                when {
                    !FormatUtils.isValidIsoDate(start) || !FormatUtils.isValidIsoDate(end) -> ResolvedSulokPeriod(
                        isAllTime = false,
                        isValid = false,
                        startDateIso = start,
                        endDateIso = end,
                        label = "Custom Range",
                        subtitle = "Select valid start & end date",
                        errorMessage = "Please select a valid Start Date and End Date."
                    )
                    start > end -> ResolvedSulokPeriod(
                        isAllTime = false,
                        isValid = false,
                        startDateIso = start,
                        endDateIso = end,
                        label = "Custom Range",
                        subtitle = "Invalid range",
                        errorMessage = "Start Date must be on or before End Date."
                    )
                    else -> ResolvedSulokPeriod(
                        isAllTime = false,
                        isValid = true,
                        startDateIso = start,
                        endDateIso = end,
                        label = "Custom Range",
                        subtitle = "${FormatUtils.formatDateDisplay(start)} – ${FormatUtils.formatDateDisplay(end)}"
                    )
                }
            }

            is SulokPeriodSelection.Quick -> when (selection.filter) {
                SulokQuickDateFilter.TODAY -> ResolvedSulokPeriod(
                    isAllTime = false,
                    isValid = true,
                    startDateIso = safeToday,
                    endDateIso = safeToday,
                    label = "Today",
                    subtitle = FormatUtils.formatDateDisplay(safeToday)
                )
                SulokQuickDateFilter.LAST_7_DAYS -> {
                    val start = KolkataTime.addDays(safeToday, -6)
                    ResolvedSulokPeriod(
                        isAllTime = false,
                        isValid = true,
                        startDateIso = start,
                        endDateIso = safeToday,
                        label = "Last 7 Days",
                        subtitle = "${FormatUtils.formatDateDisplay(start)} – ${FormatUtils.formatDateDisplay(safeToday)}"
                    )
                }
                SulokQuickDateFilter.LAST_30_DAYS -> {
                    val start = KolkataTime.addDays(safeToday, -29)
                    ResolvedSulokPeriod(
                        isAllTime = false,
                        isValid = true,
                        startDateIso = start,
                        endDateIso = safeToday,
                        label = "Last 30 Days",
                        subtitle = "${FormatUtils.formatDateDisplay(start)} – ${FormatUtils.formatDateDisplay(safeToday)}"
                    )
                }
                SulokQuickDateFilter.THIS_MONTH -> ResolvedSulokPeriod(
                    isAllTime = false,
                    isValid = true,
                    startDateIso = currentMonth.startDateIso(),
                    endDateIso = currentMonth.endDateIso(),
                    label = currentMonth.fullLabel(),
                    subtitle = "Current Month (${FormatUtils.formatDateDisplay(currentMonth.startDateIso())} – ${FormatUtils.formatDateDisplay(currentMonth.endDateIso())})"
                )
                SulokQuickDateFilter.LAST_MONTH -> {
                    val prev = currentMonth.previousMonth()
                    ResolvedSulokPeriod(
                        isAllTime = false,
                        isValid = true,
                        startDateIso = prev.startDateIso(),
                        endDateIso = prev.endDateIso(),
                        label = prev.fullLabel(),
                        subtitle = "Previous Month (${FormatUtils.formatDateDisplay(prev.startDateIso())} – ${FormatUtils.formatDateDisplay(prev.endDateIso())})"
                    )
                }
                SulokQuickDateFilter.THIS_YEAR -> {
                    val start = KolkataTime.startOfYearIso(currentMonth.year)
                    val end = KolkataTime.endOfYearIso(currentMonth.year)
                    ResolvedSulokPeriod(
                        isAllTime = false,
                        isValid = true,
                        startDateIso = start,
                        endDateIso = end,
                        label = "Year ${currentMonth.year}",
                        subtitle = "${FormatUtils.formatDateDisplay(start)} – ${FormatUtils.formatDateDisplay(end)}"
                    )
                }
                SulokQuickDateFilter.ALL_TIME -> ResolvedSulokPeriod(
                    isAllTime = true,
                    isValid = true,
                    startDateIso = "",
                    endDateIso = "",
                    label = "All Time",
                    subtitle = "Complete historical account"
                )
                SulokQuickDateFilter.CUSTOM_RANGE -> ResolvedSulokPeriod(
                    isAllTime = false,
                    isValid = true,
                    startDateIso = currentMonth.startDateIso(),
                    endDateIso = safeToday,
                    label = "Custom Range",
                    subtitle = "${FormatUtils.formatDateDisplay(currentMonth.startDateIso())} – ${FormatUtils.formatDateDisplay(safeToday)}"
                )
            }
        }
    }

    /**
     * Computes the complete Sulok Editing Accounts dashboard state for ANY selected period.
     *
     * Formula for bounded periods:
     *   Opening Net Editing Balance (< startDateIso)
     * + Paise Mile during [startDateIso, endDateIso]
     * - Editing Kaam Hua during [startDateIso, endDateIso]
     * = Closing Net Editing Balance.
     *
     * Positive Closing Net -> Advance Bacha Hai (Payment Lena Hai = ₹0).
     * Negative Closing Net -> Payment Lena Hai (Advance Bacha Hai = ₹0).
     */
    fun computeDashboard(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        selection: SulokPeriodSelection,
        todayIso: String = KolkataTime.todayIso()
    ): SulokAccountDashboardData {
        val period = resolvePeriod(selection, todayIso)
        val audit = EditingAccountingEngine.auditRecords(projects, payments)

        if (!period.isValid) {
            return SulokAccountDashboardData(period = period, audit = audit)
        }

        if (period.isAllTime) {
            val allTime = EditingAccountingEngine.computeAccountSummary(projects, payments)
            val completedProjects = deduplicateProjects(projects)
                .filter { it.isEditingEarned() }
                .sortedWith(
                    compareByDescending<TrackerProject> { ProjectFilterAndInvoice.effectiveDashboardDateIso(it) }
                        .thenByDescending { it.editedSortKey() }
                        .thenByDescending { it.createdAt?.seconds ?: 0L }
                )
            val editingPayments = deduplicateEditingPayments(payments)
                .sortedWith(
                    compareByDescending<TrackerPayment> { ProjectFilterAndInvoice.effectivePaymentDateIso(it) }
                        .thenByDescending { it.createdAt?.seconds ?: 0L }
                )

            return SulokAccountDashboardData(
                period = period,
                openingAdvanceBalance = 0.0,
                openingPaymentDue = 0.0,
                openingNetBalance = 0.0,
                paiseMile = allTime.totalEditingAdvanceReceived,
                editingKaamHua = allTime.totalEditingWorkCompleted,
                advanceBachaHai = allTime.editingAdvanceBalanceRemaining,
                paymentLenaHai = allTime.editingPaymentDue,
                closingNetBalance = allTime.netEditingBalance,
                cumulativePaymentsReceived = allTime.totalEditingAdvanceReceived,
                cumulativeWorkCompleted = allTime.totalEditingWorkCompleted,
                completedProjectsCount = completedProjects.size,
                editingPaymentsCount = editingPayments.size,
                completedProjects = completedProjects,
                editingPayments = editingPayments,
                audit = audit
            )
        }

        val report = EditingAccountingEngine.computePeriodReport(
            projects = projects,
            payments = payments,
            startDateIso = period.startDateIso,
            endDateIso = period.endDateIso
        )

        return SulokAccountDashboardData(
            period = period,
            openingAdvanceBalance = report.openingAdvanceBalance,
            openingPaymentDue = report.openingPaymentDue,
            openingNetBalance = report.openingNetBalance,
            paiseMile = report.advanceReceivedDuringPeriod,
            editingKaamHua = report.editingWorkCompletedDuringPeriod,
            advanceBachaHai = report.closingAdvanceBalance,
            paymentLenaHai = report.closingPaymentDue,
            closingNetBalance = report.closingNetBalance,
            cumulativePaymentsReceived = report.cumulativeEditingPaymentsReceived,
            cumulativeWorkCompleted = report.cumulativeEditingWorkCompleted,
            completedProjectsCount = report.completedProjectCountInPeriod,
            editingPaymentsCount = report.editingPaymentCountInPeriod,
            completedProjects = report.completedProjectsInPeriod.asReversed(),
            editingPayments = report.editingPaymentsInPeriod.asReversed(),
            audit = audit
        )
    }

    /**
     * Computes real Firebase-backed Monthly or Yearly trend charts and Work-Type breakdown.
     * Never fabricates placeholder data points when no Firebase data exists.
     */
    fun computeAnalytics(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        granularity: AnalyticsGranularity,
        selectedYear: Int? = null,
        todayIso: String = KolkataTime.todayIso()
    ): SulokAnalyticsData {
        val uniqueCompleted = deduplicateProjects(projects).filter { it.isEditingEarned() }
        val uniqueEditingPayments = deduplicateEditingPayments(payments)

        val buckets: List<SulokTrendBucket> = when (granularity) {
            AnalyticsGranularity.MONTHLY -> {
                val monthSet = LinkedHashSet<YearMonthFilter>()
                uniqueCompleted.forEach { p ->
                    YearMonthFilter.fromIsoDate(ProjectFilterAndInvoice.effectiveDashboardDateIso(p))
                        ?.let { if (selectedYear == null || it.year == selectedYear) monthSet.add(it) }
                }
                uniqueEditingPayments.forEach { pay ->
                    YearMonthFilter.fromIsoDate(ProjectFilterAndInvoice.effectivePaymentDateIso(pay))
                        ?.let { if (selectedYear == null || it.year == selectedYear) monthSet.add(it) }
                }
                val sortedMonths = monthSet.sorted().takeLast(12)
                sortedMonths.map { ym ->
                    val rep = EditingAccountingEngine.computeMonthlyReport(uniqueCompleted, uniqueEditingPayments, ym)
                    SulokTrendBucket(
                        key = ym.isoPrefix(),
                        label = ym.shortLabel(),
                        editingWork = rep.editingWorkCompletedDuringPeriod,
                        paymentsReceived = rep.advanceReceivedDuringPeriod,
                        closingAdvance = rep.closingAdvanceBalance,
                        closingDue = rep.closingPaymentDue,
                        closingNet = rep.closingNetBalance,
                        completedProjectCount = rep.completedProjectCountInPeriod
                    )
                }
            }

            AnalyticsGranularity.YEARLY -> {
                val yearSet = LinkedHashSet<Int>()
                uniqueCompleted.forEach { p ->
                    YearMonthFilter.fromIsoDate(ProjectFilterAndInvoice.effectiveDashboardDateIso(p))
                        ?.let { yearSet.add(it.year) }
                }
                uniqueEditingPayments.forEach { pay ->
                    YearMonthFilter.fromIsoDate(ProjectFilterAndInvoice.effectivePaymentDateIso(pay))
                        ?.let { yearSet.add(it.year) }
                }
                yearSet.sorted().map { yr ->
                    val rep = EditingAccountingEngine.computePeriodReport(
                        projects = uniqueCompleted,
                        payments = uniqueEditingPayments,
                        startDateIso = KolkataTime.startOfYearIso(yr),
                        endDateIso = KolkataTime.endOfYearIso(yr)
                    )
                    SulokTrendBucket(
                        key = yr.toString(),
                        label = yr.toString(),
                        editingWork = rep.editingWorkCompletedDuringPeriod,
                        paymentsReceived = rep.advanceReceivedDuringPeriod,
                        closingAdvance = rep.closingAdvanceBalance,
                        closingDue = rep.closingPaymentDue,
                        closingNet = rep.closingNetBalance,
                        completedProjectCount = rep.completedProjectCountInPeriod
                    )
                }
            }
        }

        val scopedForWorkTypes = if (granularity == AnalyticsGranularity.MONTHLY && selectedYear != null) {
            uniqueCompleted.filter { p ->
                YearMonthFilter.fromIsoDate(ProjectFilterAndInvoice.effectiveDashboardDateIso(p))?.year == selectedYear
            }
        } else {
            uniqueCompleted
        }

        val totalAmount = FormatUtils.roundMoney(scopedForWorkTypes.sumOf { max(0.0, it.amount) })
        val workTypeMap = LinkedHashMap<String, MutableList<TrackerProject>>()
        scopedForWorkTypes.forEach { p ->
            val category = resolveWorkTypeLabel(p)
            workTypeMap.getOrPut(category) { mutableListOf() }.add(p)
        }
        val breakdown = workTypeMap.entries
            .map { (type, list) ->
                val sum = FormatUtils.roundMoney(list.sumOf { max(0.0, it.amount) })
                val pct = if (totalAmount > 0.005) ((sum / totalAmount) * 100.0).roundToInt().coerceIn(0, 100) else 0
                WorkTypeBreakdownItem(
                    workType = type,
                    projectCount = list.size,
                    totalAmount = sum,
                    sharePercent = pct
                )
            }
            .sortedByDescending { it.totalAmount }

        return SulokAnalyticsData(
            granularity = granularity,
            buckets = buckets,
            workTypeBreakdown = breakdown,
            totalCompletedCount = scopedForWorkTypes.size,
            totalCompletedAmount = totalAmount
        )
    }

    /**
     * Resolves a clean human-readable Editing Work Type label from stored project metadata.
     */
    fun resolveWorkTypeLabel(project: TrackerProject): String {
        if (project.workType.isNotBlank()) return project.workType.trim()
        val name = project.projectName.trim()
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.contains("reel") -> "Reels"
            lower.contains("teaser") -> "Teaser"
            lower.contains("cinematic") -> "Cinematic Film"
            lower.contains("full video") || lower.contains("wedding") -> "Full Wedding Video"
            lower.contains("short function") -> "Short Function"
            name.isNotBlank() -> name
            else -> "Editing Work"
        }
    }

    /**
     * Extracts all distinct work-type labels from existing projects for history filter chips.
     */
    fun availableWorkTypes(projects: List<TrackerProject>): List<String> =
        deduplicateProjects(projects)
            .map { resolveWorkTypeLabel(it) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .sortedBy { it.lowercase(Locale.ROOT) }

    /**
     * Searchable, filterable, sortable, duplicate-free Project & Editing History.
     */
    fun filterAndSortProjectHistory(
        projects: List<TrackerProject>,
        filter: ProjectHistoryFilter
    ): List<TrackerProject> {
        val unique = deduplicateProjects(projects)
        val q = filter.searchQuery.trim()
        val exactDate = filter.exactDateIso.trim()

        val filtered = unique.filter { p ->
            if (filter.completedOnly && !p.isEditingEarned()) return@filter false
            if (filter.stage != null && p.stageEnum() != filter.stage) return@filter false

            val effectiveDate = ProjectFilterAndInvoice.effectiveDashboardDateIso(p)
            if (exactDate.isNotEmpty() && FormatUtils.isValidIsoDate(exactDate)) {
                val matchesExact = effectiveDate == exactDate ||
                    p.editDate.trim() == exactDate ||
                    FormatUtils.extractDatePart(p.editedAt) == exactDate ||
                    FormatUtils.extractDatePart(p.closedAt) == exactDate
                if (!matchesExact) return@filter false
            }

            if (filter.year != null || filter.month != null) {
                val ym = YearMonthFilter.fromIsoDate(effectiveDate)
                if (ym == null) return@filter false
                if (filter.year != null && ym.year != filter.year) return@filter false
                if (filter.month != null && ym.month != filter.month) return@filter false
            }

            if (!filter.workType.isNullOrBlank()) {
                val resolved = resolveWorkTypeLabel(p)
                if (!resolved.equals(filter.workType.trim(), ignoreCase = true)) return@filter false
            }

            if (q.isNotEmpty()) {
                val matchesText = p.projectName.contains(q, ignoreCase = true) ||
                    p.client.contains(q, ignoreCase = true) ||
                    p.workType.contains(q, ignoreCase = true) ||
                    resolveWorkTypeLabel(p).contains(q, ignoreCase = true) ||
                    p.notes.contains(q, ignoreCase = true) ||
                    p.driveNumber.contains(q, ignoreCase = true) ||
                    effectiveDate.contains(q, ignoreCase = true) ||
                    p.stageEnum().label.contains(q, ignoreCase = true)
                if (!matchesText) return@filter false
            }
            true
        }

        return when (filter.sort) {
            ProjectHistorySort.NEWEST_FIRST -> filtered.sortedWith(
                compareByDescending<TrackerProject> { ProjectFilterAndInvoice.effectiveDashboardDateIso(it) }
                    .thenByDescending { it.editedSortKey() }
                    .thenByDescending { it.createdAt?.seconds ?: 0L }
            )
            ProjectHistorySort.OLDEST_FIRST -> filtered.sortedWith(
                compareBy<TrackerProject> { ProjectFilterAndInvoice.effectiveDashboardDateIso(it).ifBlank { "9999-99-99" } }
                    .thenBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
            )
            ProjectHistorySort.HIGHEST_AMOUNT -> filtered.sortedWith(
                compareByDescending<TrackerProject> { max(0.0, it.amount) }
                    .thenByDescending { ProjectFilterAndInvoice.effectiveDashboardDateIso(it) }
            )
            ProjectHistorySort.LOWEST_AMOUNT -> filtered.sortedWith(
                compareBy<TrackerProject> { max(0.0, it.amount) }
                    .thenByDescending { ProjectFilterAndInvoice.effectiveDashboardDateIso(it) }
            )
        }
    }

    private fun deduplicateProjects(projects: List<TrackerProject>): List<TrackerProject> {
        val seenIds = HashSet<String>(projects.size)
        return projects.filter { p -> p.id.isBlank() || seenIds.add(p.id) }
    }

    private fun deduplicateEditingPayments(payments: List<TrackerPayment>): List<TrackerPayment> {
        val seenIds = HashSet<String>(payments.size)
        return payments.filter { pay ->
            pay.categoryEnum() == PaymentCategory.EDITING &&
                (pay.id.isBlank() || seenIds.add(pay.id))
        }
    }
}
