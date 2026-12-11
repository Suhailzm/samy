package com.example.data

import androidx.compose.runtime.Immutable
import kotlin.math.max
import kotlin.math.min

/**
 * Core Editing Account Summary enforcing strict advance-adjustment accounting:
 *
 * Net Editing Balance = Total Editing Payments Received - Total Editing Work Completed.
 * - If Net >= 0: Editing Advance Balance Remaining = Net, Editing Payment Due = ₹0.
 * - If Net < 0:  Editing Advance Balance Remaining = ₹0,  Editing Payment Due = |Net|.
 *
 * Strictly separates Editing from Shoot payments (Shoot records are NEVER included).
 */
@Immutable
data class EditingAccountSummary(
    val totalEditingAdvanceReceived: Double = 0.0,
    val totalEditingWorkCompleted: Double = 0.0,
    val editingAdvanceBalanceRemaining: Double = 0.0,
    val editingPaymentDue: Double = 0.0,
    val additionalEditingPaymentsReceived: Double = 0.0,
    val paymentsAdjusted: Double = 0.0,
    val netEditingBalance: Double = 0.0
)

/**
 * Historically accurate Opening -> Period -> Closing Editing Accounting Report
 * for any selected calendar month or custom date range [startDateIso, endDateIso].
 *
 * Equation:
 *   Opening Net Editing Balance (prior payments - prior completed editing work, strictly < startDateIso)
 * + Editing Payments Received During Period ([startDateIso, endDateIso])
 * - Editing Work Completed During Period ([startDateIso, endDateIso])
 * = Closing Net Editing Balance (at endDateIso).
 *
 * Never uses today's live balance as a historical opening balance.
 */
@Immutable
data class EditingPeriodLedgerReport(
    val startDateIso: String,
    val endDateIso: String,
    val openingAdvanceBalance: Double = 0.0,
    val openingPaymentDue: Double = 0.0,
    val openingNetBalance: Double = 0.0,
    val advanceReceivedDuringPeriod: Double = 0.0,
    val editingWorkCompletedDuringPeriod: Double = 0.0,
    val paymentsAdjusted: Double = 0.0,
    val closingAdvanceBalance: Double = 0.0,
    val closingPaymentDue: Double = 0.0,
    val closingNetBalance: Double = 0.0,
    val cumulativeEditingPaymentsReceived: Double = 0.0,
    val cumulativeEditingWorkCompleted: Double = 0.0,
    val completedProjectCountInPeriod: Int = 0,
    val editingPaymentCountInPeriod: Int = 0,
    val editingPaymentsInPeriod: List<TrackerPayment> = emptyList(),
    val completedProjectsInPeriod: List<TrackerProject> = emptyList()
)

@Immutable
data class DuplicatePaymentFlag(
    val dateIso: String,
    val amount: Double,
    val note: String,
    val count: Int,
    val paymentIds: List<String>
)

/**
 * Non-destructive, read-only Firebase data audit for Editing payments and completed projects.
 * Flags duplicate IDs, potential duplicate payment entries, or missing/invalid dates for review
 * without modifying, fabricating, or deleting any Firestore document.
 */
@Immutable
data class EditingAccountingAudit(
    val duplicatePaymentIds: List<String> = emptyList(),
    val duplicateProjectIds: List<String> = emptyList(),
    val potentialDuplicatePayments: List<DuplicatePaymentFlag> = emptyList(),
    val undatedEditingPaymentsCount: Int = 0,
    val undatedCompletedProjectsCount: Int = 0,
    val nonPositiveEditingPaymentsCount: Int = 0
) {
    val hasIssues: Boolean
        get() = duplicatePaymentIds.isNotEmpty() ||
            duplicateProjectIds.isNotEmpty() ||
            potentialDuplicatePayments.isNotEmpty() ||
            undatedEditingPaymentsCount > 0 ||
            undatedCompletedProjectsCount > 0 ||
            nonPositiveEditingPaymentsCount > 0

    fun summaryMessage(): String {
        if (!hasIssues) return ""
        val parts = mutableListOf<String>()
        if (duplicatePaymentIds.isNotEmpty()) {
            parts.add("${duplicatePaymentIds.size} duplicate payment ID(s) deduplicated")
        }
        if (potentialDuplicatePayments.isNotEmpty()) {
            parts.add("${potentialDuplicatePayments.size} potential duplicate Editing payment entry(s) — please review")
        }
        if (duplicateProjectIds.isNotEmpty()) {
            parts.add("${duplicateProjectIds.size} duplicate project ID(s) deduplicated")
        }
        if (undatedEditingPaymentsCount > 0) {
            parts.add("$undatedEditingPaymentsCount Editing payment(s) missing date")
        }
        if (undatedCompletedProjectsCount > 0) {
            parts.add("$undatedCompletedProjectsCount completed project(s) missing date")
        }
        if (nonPositiveEditingPaymentsCount > 0) {
            parts.add("$nonPositiveEditingPaymentsCount Editing payment(s) with zero/negative amount")
        }
        return parts.joinToString(" • ")
    }
}

/**
 * Pure, read-only Editing Advance & Payment Accounting Engine.
 *
 * Guarantees:
 * 1. Strictly excludes Shoot payments (`PaymentCategory.SHOOT`).
 * 2. Deduplicates every project and payment document by Firestore ID so no record is counted twice.
 * 3. Automatically adjusts existing Editing Advance Balance against every completed Editing project
 *    before generating any Editing Payment Due.
 * 4. Whenever new Editing payment/advance arrives, reduces existing Editing Payment Due first
 *    and carries any remainder into Editing Advance Balance.
 * 5. Never outputs both a positive Advance Balance and a positive Payment Due for the same scope.
 * 6. Uses actual payment dates and actual editing completion dates so historical month/range
 *    reports remain permanently accurate and carry balances cleanly into subsequent periods.
 */
object EditingAccountingEngine {

    /**
     * Computes all-time Editing Account Summary across all deduplicated Editing payments
     * and all deduplicated completed Editing projects.
     */
    fun computeAccountSummary(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>
    ): EditingAccountSummary {
        val uniqueProjects = deduplicateProjects(projects)
        val uniqueEditingPayments = deduplicateEditingPayments(payments)

        val totalCompletedWork = FormatUtils.roundMoney(
            uniqueProjects
                .asSequence()
                .filter { it.isEditingEarned() }
                .sumOf { max(0.0, it.amount) }
        )

        val sortedPayments = uniqueEditingPayments.sortedWith(
            compareBy<TrackerPayment> { ProjectFilterAndInvoice.effectivePaymentDateIso(it).ifBlank { "9999-99-99" } }
                .thenBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                .thenBy { it.id }
        )
        val totalPaymentsReceived = FormatUtils.roundMoney(
            sortedPayments.sumOf { max(0.0, it.amount) }
        )
        val additionalPaymentsReceived = if (sortedPayments.size > 1) {
            FormatUtils.roundMoney(sortedPayments.drop(1).sumOf { max(0.0, it.amount) })
        } else {
            0.0
        }

        val netBalance = FormatUtils.roundMoney(totalPaymentsReceived - totalCompletedWork)
        val advanceRemaining = max(0.0, netBalance)
        val paymentDue = max(0.0, FormatUtils.roundMoney(-netBalance))
        val paymentsAdjusted = FormatUtils.roundMoney(min(totalPaymentsReceived, totalCompletedWork))

        return EditingAccountSummary(
            totalEditingAdvanceReceived = totalPaymentsReceived,
            totalEditingWorkCompleted = totalCompletedWork,
            editingAdvanceBalanceRemaining = advanceRemaining,
            editingPaymentDue = paymentDue,
            additionalEditingPaymentsReceived = additionalPaymentsReceived,
            paymentsAdjusted = paymentsAdjusted,
            netEditingBalance = netBalance
        )
    }

    /**
     * Computes historically accurate Opening -> Period -> Closing Editing Accounting Report
     * for [startDateIso, endDateIso] (inclusive) using actual payment dates and actual editing
     * completion dates.
     */
    fun computePeriodReport(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        startDateIso: String,
        endDateIso: String
    ): EditingPeriodLedgerReport {
        val start = startDateIso.trim()
        val end = endDateIso.trim()
        if (!FormatUtils.isValidIsoDate(start) || !FormatUtils.isValidIsoDate(end) || start > end) {
            return EditingPeriodLedgerReport(startDateIso = start, endDateIso = end)
        }

        val uniqueCompletedProjects = deduplicateProjects(projects).filter { it.isEditingEarned() }
        val uniqueEditingPayments = deduplicateEditingPayments(payments)

        var rawPriorPayments = 0.0
        var rawPeriodPayments = 0.0
        val periodPayments = mutableListOf<TrackerPayment>()

        for (pay in uniqueEditingPayments) {
            val payDate = ProjectFilterAndInvoice.effectivePaymentDateIso(pay)
            if (!FormatUtils.isValidIsoDate(payDate)) continue
            val amt = max(0.0, pay.amount)
            when {
                payDate < start -> rawPriorPayments += amt
                payDate <= end -> {
                    rawPeriodPayments += amt
                    periodPayments.add(pay)
                }
            }
        }

        var rawPriorWork = 0.0
        var rawPeriodWork = 0.0
        val periodCompletedProjects = mutableListOf<TrackerProject>()

        for (proj in uniqueCompletedProjects) {
            val completionDate = ProjectFilterAndInvoice.effectiveDashboardDateIso(proj)
            if (!FormatUtils.isValidIsoDate(completionDate)) continue
            val amt = max(0.0, proj.amount)
            when {
                completionDate < start -> rawPriorWork += amt
                completionDate <= end -> {
                    rawPeriodWork += amt
                    periodCompletedProjects.add(proj)
                }
            }
        }

        val priorPayments = FormatUtils.roundMoney(rawPriorPayments)
        val priorWork = FormatUtils.roundMoney(rawPriorWork)
        val openingNet = FormatUtils.roundMoney(priorPayments - priorWork)
        val openingAdvance = max(0.0, openingNet)
        val openingDue = max(0.0, FormatUtils.roundMoney(-openingNet))

        val periodReceived = FormatUtils.roundMoney(rawPeriodPayments)
        val periodWork = FormatUtils.roundMoney(rawPeriodWork)

        // Available advance/payments during the period settle opening due + current period completed work
        val availableFunds = FormatUtils.roundMoney(openingAdvance + periodReceived)
        val totalObligations = FormatUtils.roundMoney(openingDue + periodWork)
        val paymentsAdjusted = FormatUtils.roundMoney(min(availableFunds, totalObligations))

        val closingNet = FormatUtils.roundMoney(openingNet + periodReceived - periodWork)
        val closingAdvance = max(0.0, closingNet)
        val closingDue = max(0.0, FormatUtils.roundMoney(-closingNet))

        val cumulativePayments = FormatUtils.roundMoney(priorPayments + periodReceived)
        val cumulativeWork = FormatUtils.roundMoney(priorWork + periodWork)

        periodPayments.sortWith(
            compareBy<TrackerPayment> { ProjectFilterAndInvoice.effectivePaymentDateIso(it) }
                .thenBy { it.createdAt?.seconds ?: 0L }
                .thenBy { it.id }
        )
        periodCompletedProjects.sortWith(
            compareBy<TrackerProject> { ProjectFilterAndInvoice.effectiveDashboardDateIso(it) }
                .thenBy { it.createdAt?.seconds ?: 0L }
                .thenBy { it.projectName.lowercase() }
        )

        return EditingPeriodLedgerReport(
            startDateIso = start,
            endDateIso = end,
            openingAdvanceBalance = openingAdvance,
            openingPaymentDue = openingDue,
            openingNetBalance = openingNet,
            advanceReceivedDuringPeriod = periodReceived,
            editingWorkCompletedDuringPeriod = periodWork,
            paymentsAdjusted = paymentsAdjusted,
            closingAdvanceBalance = closingAdvance,
            closingPaymentDue = closingDue,
            closingNetBalance = closingNet,
            cumulativeEditingPaymentsReceived = cumulativePayments,
            cumulativeEditingWorkCompleted = cumulativeWork,
            completedProjectCountInPeriod = periodCompletedProjects.size,
            editingPaymentCountInPeriod = periodPayments.size,
            editingPaymentsInPeriod = periodPayments,
            completedProjectsInPeriod = periodCompletedProjects
        )
    }

    /**
     * Convenience wrapper for a single calendar month [monthFilter].
     */
    fun computeMonthlyReport(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        monthFilter: YearMonthFilter
    ): EditingPeriodLedgerReport = computePeriodReport(
        projects = projects,
        payments = payments,
        startDateIso = monthFilter.startDateIso(),
        endDateIso = monthFilter.endDateIso()
    )

    /**
     * Audits existing Firestore projects and payments strictly read-only to surface any
     * duplicate IDs, suspicious identical payment records, or missing dates for review.
     */
    fun auditRecords(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>
    ): EditingAccountingAudit {
        val seenProjIds = HashSet<String>(projects.size)
        val dupProjIds = LinkedHashSet<String>()
        var undatedCompletedProjects = 0
        for (p in projects) {
            if (p.id.isNotBlank() && !seenProjIds.add(p.id)) {
                dupProjIds.add(p.id)
                continue
            }
            if (p.isEditingEarned()) {
                val dateIso = ProjectFilterAndInvoice.effectiveDashboardDateIso(p)
                if (!FormatUtils.isValidIsoDate(dateIso)) {
                    undatedCompletedProjects++
                }
            }
        }

        val seenPayIds = HashSet<String>(payments.size)
        val dupPayIds = LinkedHashSet<String>()
        var undatedEditingPayments = 0
        var nonPositiveEditingPayments = 0
        val fingerprintBuckets = LinkedHashMap<String, MutableList<TrackerPayment>>()

        for (pay in payments) {
            if (pay.id.isNotBlank() && !seenPayIds.add(pay.id)) {
                dupPayIds.add(pay.id)
                continue
            }
            if (pay.categoryEnum() != PaymentCategory.EDITING) continue
            if (pay.amount <= 0.0 || !pay.amount.isFinite()) {
                nonPositiveEditingPayments++
            }
            val dateIso = ProjectFilterAndInvoice.effectivePaymentDateIso(pay)
            if (!FormatUtils.isValidIsoDate(dateIso)) {
                undatedEditingPayments++
            } else {
                val key = "$dateIso|${FormatUtils.roundMoney(pay.amount)}|${pay.note.trim().lowercase()}"
                fingerprintBuckets.getOrPut(key) { mutableListOf() }.add(pay)
            }
        }

        val potentialDuplicates = fingerprintBuckets.values
            .filter { it.size > 1 }
            .map { group ->
                val first = group.first()
                DuplicatePaymentFlag(
                    dateIso = ProjectFilterAndInvoice.effectivePaymentDateIso(first),
                    amount = FormatUtils.roundMoney(first.amount),
                    note = first.note.trim(),
                    count = group.size,
                    paymentIds = group.map { it.id }.filter { it.isNotBlank() }
                )
            }

        return EditingAccountingAudit(
            duplicatePaymentIds = dupPayIds.toList(),
            duplicateProjectIds = dupProjIds.toList(),
            potentialDuplicatePayments = potentialDuplicates,
            undatedEditingPaymentsCount = undatedEditingPayments,
            undatedCompletedProjectsCount = undatedCompletedProjects,
            nonPositiveEditingPaymentsCount = nonPositiveEditingPayments
        )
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
