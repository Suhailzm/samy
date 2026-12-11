package com.example

import com.example.data.*
import org.junit.Assert.*
import org.junit.Test

class EditingAccountingEngineTest {

    private fun assertMutualExclusivity(advanceBalance: Double, paymentDue: Double) {
        assertFalse(
            "Advance balance ($advanceBalance) and Payment due ($paymentDue) must NEVER both be positive",
            advanceBalance > 0.005 && paymentDue > 0.005
        )
    }

    @Test
    fun exactCurrentAndFutureScenarios_A_B_C_D_matchRequiredAccountingFigures() {
        // Starting state:
        // Total Editing Advance Received: ₹41,600 (100% Editing advance, no Shoot payments)
        // Total Editing Work Completed:   ₹26,700
        // Remaining Editing Advance:      ₹14,900
        // Editing Payment Due:            ₹0
        val baseProjects = mutableListOf(
            TrackerProject(
                id = "p_base_1",
                client = "Studio Client",
                projectName = "Wedding Film 1",
                amount = 15000.0,
                editDate = "2026-10-05",
                editedAt = "2026-10-10T18:00",
                status = ProjectStage.PROJECT_CLOSE.name
            ),
            TrackerProject(
                id = "p_base_2",
                client = "Studio Client",
                projectName = "Teaser & Highlights",
                amount = 11700.0,
                editDate = "2026-10-15",
                editedAt = "2026-10-20T16:00",
                status = ProjectStage.EDITED.name
            ),
            // In-progress project MUST NOT reduce advance yet
            TrackerProject(
                id = "p_in_progress",
                client = "Studio Client",
                projectName = "Pending Reels",
                amount = 5000.0,
                editDate = "2026-10-25",
                status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
            )
        )
        val basePayments = mutableListOf(
            TrackerPayment(
                id = "pay_adv_initial",
                amount = 41600.0,
                date = "2026-10-01",
                note = "Editing Advance",
                category = PaymentCategory.EDITING.name
            ),
            // Shoot payment MUST NEVER be mixed into Editing accounting
            TrackerPayment(
                id = "pay_shoot_unrelated",
                amount = 25000.0,
                date = "2026-10-02",
                note = "Wedding Shoot Payment",
                category = PaymentCategory.SHOOT.name
            )
        )

        // 0. Starting State
        val startSummary = EditingAccountingEngine.computeAccountSummary(baseProjects, basePayments)
        assertEquals(41600.0, startSummary.totalEditingAdvanceReceived, 0.01)
        assertEquals(26700.0, startSummary.totalEditingWorkCompleted, 0.01)
        assertEquals(14900.0, startSummary.editingAdvanceBalanceRemaining, 0.01)
        assertEquals(0.0, startSummary.editingPaymentDue, 0.01)
        assertEquals(26700.0, startSummary.paymentsAdjusted, 0.01)
        assertMutualExclusivity(startSummary.editingAdvanceBalanceRemaining, startSummary.editingPaymentDue)

        // Dashboard metrics must match identically and keep Shoot completely isolated
        val startDash = FormatUtils.computeDashboardMetrics(baseProjects, emptyList(), basePayments)
        assertEquals(41600.0, startDash.editing.editingPaisaReceived, 0.01)
        assertEquals(26700.0, startDash.editing.totalEditingEarnings, 0.01)
        assertEquals(14900.0, startDash.editing.editingAdvanceReceived, 0.01)
        assertEquals(0.0, startDash.editing.editingRemaining, 0.01)
        assertEquals(25000.0, startDash.shoot.shootPaisaReceived, 0.01)

        // Example A: Complete another ₹14,900 editing work -> Advance ₹0, Due ₹0
        baseProjects.add(
            TrackerProject(
                id = "p_example_a",
                client = "Studio Client",
                projectName = "Example A Film",
                amount = 14900.0,
                editDate = "2026-11-02",
                editedAt = "2026-11-05T15:00",
                status = ProjectStage.CLIENT_KO_BHEJA.name
            )
        )
        val afterA = EditingAccountingEngine.computeAccountSummary(baseProjects, basePayments)
        assertEquals(41600.0, afterA.totalEditingAdvanceReceived, 0.01)
        assertEquals(41600.0, afterA.totalEditingWorkCompleted, 0.01)
        assertEquals(0.0, afterA.editingAdvanceBalanceRemaining, 0.01)
        assertEquals(0.0, afterA.editingPaymentDue, 0.01)
        assertMutualExclusivity(afterA.editingAdvanceBalanceRemaining, afterA.editingPaymentDue)

        // Example B: Complete another ₹2,000 editing work -> Advance ₹0, Due ₹2,000
        baseProjects.add(
            TrackerProject(
                id = "p_example_b",
                client = "Studio Client",
                projectName = "Example B Teaser",
                amount = 2000.0,
                editDate = "2026-11-08",
                editedAt = "2026-11-10T12:00",
                status = ProjectStage.EDITED.name
            )
        )
        val afterB = EditingAccountingEngine.computeAccountSummary(baseProjects, basePayments)
        assertEquals(41600.0, afterB.totalEditingAdvanceReceived, 0.01)
        assertEquals(43600.0, afterB.totalEditingWorkCompleted, 0.01)
        assertEquals(0.0, afterB.editingAdvanceBalanceRemaining, 0.01)
        assertEquals(2000.0, afterB.editingPaymentDue, 0.01)
        assertMutualExclusivity(afterB.editingAdvanceBalanceRemaining, afterB.editingPaymentDue)

        // Example C: Client pays ₹5,000 afterward -> settles ₹2,000 due first -> Advance ₹3,000, Due ₹0
        basePayments.add(
            TrackerPayment(
                id = "pay_example_c",
                amount = 5000.0,
                date = "2026-11-15",
                note = "Additional editing payment",
                category = PaymentCategory.EDITING.name
            )
        )
        val afterC = EditingAccountingEngine.computeAccountSummary(baseProjects, basePayments)
        assertEquals(46600.0, afterC.totalEditingAdvanceReceived, 0.01)
        assertEquals(5000.0, afterC.additionalEditingPaymentsReceived, 0.01)
        assertEquals(43600.0, afterC.totalEditingWorkCompleted, 0.01)
        assertEquals(3000.0, afterC.editingAdvanceBalanceRemaining, 0.01)
        assertEquals(0.0, afterC.editingPaymentDue, 0.01)
        assertMutualExclusivity(afterC.editingAdvanceBalanceRemaining, afterC.editingPaymentDue)

        // Example D: Complete another ₹1,000 editing work -> Advance ₹2,000, Due ₹0
        baseProjects.add(
            TrackerProject(
                id = "p_example_d",
                client = "Studio Client",
                projectName = "Example D Reels",
                amount = 1000.0,
                editDate = "2026-11-18",
                editedAt = "2026-11-20T18:00",
                status = ProjectStage.CHANGES_HO_GAYE.name
            )
        )
        val afterD = EditingAccountingEngine.computeAccountSummary(baseProjects, basePayments)
        assertEquals(46600.0, afterD.totalEditingAdvanceReceived, 0.01)
        assertEquals(44600.0, afterD.totalEditingWorkCompleted, 0.01)
        assertEquals(2000.0, afterD.editingAdvanceBalanceRemaining, 0.01)
        assertEquals(0.0, afterD.editingPaymentDue, 0.01)
        assertMutualExclusivity(afterD.editingAdvanceBalanceRemaining, afterD.editingPaymentDue)

        // Historical Accuracy Verification AFTER Steps A-D:
        // 1. October 2026 report MUST still reflect exact Oct figures (NOT today's ₹2,000 live balance!)
        val octReport = EditingAccountingEngine.computeMonthlyReport(
            projects = baseProjects,
            payments = basePayments,
            monthFilter = YearMonthFilter(2026, 10)
        )
        assertEquals(0.0, octReport.openingAdvanceBalance, 0.01)
        assertEquals(0.0, octReport.openingPaymentDue, 0.01)
        assertEquals(41600.0, octReport.advanceReceivedDuringPeriod, 0.01)
        assertEquals(26700.0, octReport.editingWorkCompletedDuringPeriod, 0.01)
        assertEquals(26700.0, octReport.paymentsAdjusted, 0.01)
        assertEquals(14900.0, octReport.closingAdvanceBalance, 0.01)
        assertEquals(0.0, octReport.closingPaymentDue, 0.01)

        // 2. November 2026 report MUST carry forward October's ₹14,900 closing advance as opening balance!
        val novReport = EditingAccountingEngine.computeMonthlyReport(
            projects = baseProjects,
            payments = basePayments,
            monthFilter = YearMonthFilter(2026, 11)
        )
        assertEquals(14900.0, novReport.openingAdvanceBalance, 0.01)
        assertEquals(0.0, novReport.openingPaymentDue, 0.01)
        assertEquals(5000.0, novReport.advanceReceivedDuringPeriod, 0.01)
        assertEquals(17900.0, novReport.editingWorkCompletedDuringPeriod, 0.01) // 14,900 + 2,000 + 1,000
        assertEquals(17900.0, novReport.paymentsAdjusted, 0.01)
        assertEquals(2000.0, novReport.closingAdvanceBalance, 0.01)
        assertEquals(0.0, novReport.closingPaymentDue, 0.01)
        assertMutualExclusivity(novReport.closingAdvanceBalance, novReport.closingPaymentDue)

        // 3. Custom Date Range (Nov 1 – Nov 12, BEFORE Example C's ₹5,000 payment on Nov 15)
        // MUST show Opening ₹14,900, Received ₹0, Completed ₹16,900 (A+B), Adjusted ₹14,900, Closing Advance ₹0, Closing Due ₹2,000!
        val midNovRange = ProjectFilterAndInvoice.computeDateRangeSummary(
            projects = baseProjects,
            payments = basePayments,
            startDateIso = "2026-11-01",
            endDateIso = "2026-11-12"
        )
        assertTrue(midNovRange.isValidRange)
        assertEquals(14900.0, midNovRange.openingAdvanceBalance, 0.01)
        assertEquals(0.0, midNovRange.openingPaymentDue, 0.01)
        assertEquals(0.0, midNovRange.paymentReceived, 0.01)
        assertEquals(16900.0, midNovRange.totalWorkAmount, 0.01)
        assertEquals(14900.0, midNovRange.paymentsAdjusted, 0.01)
        assertEquals(0.0, midNovRange.advanceAmount, 0.01)
        assertEquals(2000.0, midNovRange.remainingBalance, 0.01)
        assertEquals("Partial", midNovRange.paymentStatus)

        // 4. Custom Date Range (Nov 13 – Nov 30, STARTING with Nov 12's ₹2,000 Due)
        // Opening Due ₹2,000 + Period Received ₹5,000 - Period Work ₹1,000 -> Adjusted ₹3,000, Closing Advance ₹2,000, Closing Due ₹0!
        val lateNovRange = ProjectFilterAndInvoice.computeDateRangeSummary(
            projects = baseProjects,
            payments = basePayments,
            startDateIso = "2026-11-13",
            endDateIso = "2026-11-30"
        )
        assertTrue(lateNovRange.isValidRange)
        assertEquals(0.0, lateNovRange.openingAdvanceBalance, 0.01)
        assertEquals(2000.0, lateNovRange.openingPaymentDue, 0.01)
        assertEquals(5000.0, lateNovRange.paymentReceived, 0.01)
        assertEquals(1000.0, lateNovRange.totalWorkAmount, 0.01)
        assertEquals(3000.0, lateNovRange.paymentsAdjusted, 0.01)
        assertEquals(2000.0, lateNovRange.advanceAmount, 0.01)
        assertEquals(0.0, lateNovRange.remainingBalance, 0.01)
        assertEquals("Advance Paid", lateNovRange.paymentStatus)
    }

    @Test
    fun auditRecords_flagsDuplicatesAndUndatedRecordsReadOnly_withoutMutatingInputs() {
        val projects = listOf(
            TrackerProject(id = "p1", projectName = "Film", amount = 4000.0, editDate = "2026-11-01", status = ProjectStage.EDITED.name),
            TrackerProject(id = "p1", projectName = "Film", amount = 4000.0, editDate = "2026-11-01", status = ProjectStage.EDITED.name),
            TrackerProject(id = "p_undated", projectName = "Old Cut", amount = 1200.0, editDate = "", status = ProjectStage.PROJECT_CLOSE.name)
        )
        val payments = listOf(
            TrackerPayment(id = "pay1", amount = 5000.0, date = "2026-11-02", note = "UPI", category = PaymentCategory.EDITING.name),
            TrackerPayment(id = "pay1", amount = 5000.0, date = "2026-11-02", note = "UPI", category = PaymentCategory.EDITING.name),
            // Different Firestore IDs with identical date + amount + note -> flagged for manual review
            TrackerPayment(id = "pay2", amount = 5000.0, date = "2026-11-02", note = "UPI", category = PaymentCategory.EDITING.name),
            TrackerPayment(id = "pay_undated", amount = 1000.0, date = "", note = "Cash", category = PaymentCategory.EDITING.name),
            // Shoot payment ignored by Editing audit
            TrackerPayment(id = "pay_shoot", amount = 9000.0, date = "", note = "Shoot", category = PaymentCategory.SHOOT.name)
        )
        val projSnap = projects.map { it.copy() }
        val paySnap = payments.map { it.copy() }

        val audit = EditingAccountingEngine.auditRecords(projects, payments)
        assertTrue(audit.hasIssues)
        assertEquals(listOf("p1"), audit.duplicateProjectIds)
        assertEquals(listOf("pay1"), audit.duplicatePaymentIds)
        assertEquals(1, audit.potentialDuplicatePayments.size)
        assertEquals(1, audit.undatedEditingPaymentsCount)
        assertEquals(1, audit.undatedCompletedProjectsCount)
        assertTrue(audit.summaryMessage().isNotBlank())

        // Duplicate project/payment IDs MUST be counted only once in summary
        val summary = EditingAccountingEngine.computeAccountSummary(projects, payments)
        assertEquals(5200.0, summary.totalEditingWorkCompleted, 0.01) // 4000 + 1200 (p1 counted once)
        assertEquals(11000.0, summary.totalEditingAdvanceReceived, 0.01) // pay1 (once) + pay2 + pay_undated; shoot excluded

        // Strictly read-only: inputs untouched
        assertEquals(projSnap, projects)
        assertEquals(paySnap, payments)
    }
}
