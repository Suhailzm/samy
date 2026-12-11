package com.example

import com.example.data.*
import org.junit.Assert.*
import org.junit.Test

class MonthlyDashboardTest {

    private val octProjectClosed = TrackerProject(
        id = "p_oct_1",
        client = "Mehta Studio",
        projectName = "Wedding Film",
        amount = 8000.0,
        editDate = "2026-10-05",
        editedAt = "2026-10-12T18:00",
        closedAt = "2026-10-20T11:30",
        status = ProjectStage.PROJECT_CLOSE.name
    )

    private val novProjectEdited = TrackerProject(
        id = "p_nov_1",
        client = "Sharma Weddings",
        projectName = "Traditional Teaser",
        amount = 4000.0,
        editDate = "2026-11-04",
        editedAt = "2026-11-10T15:00",
        status = ProjectStage.EDITED.name
    )

    private val novProjectPending = TrackerProject(
        id = "p_nov_2",
        client = "Verma Films",
        projectName = "Sangeet Reels",
        amount = 1500.0,
        editDate = "2026-11-18",
        status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
    )

    // Started in November, but completed in December -> MUST appear ONLY in December dashboard!
    private val crossMonthCompletedInDec = TrackerProject(
        id = "p_cross_dec",
        client = "Kapoor Studio",
        projectName = "Cinematic Film",
        amount = 6000.0,
        editDate = "2026-11-28",
        editedDate = "2026-12-03",
        editedAt = "2026-12-03T16:45",
        status = ProjectStage.CLIENT_KO_BHEJA.name,
        sentToClientAt = "2026-12-04T10:15",
        history = listOf(
            ProjectLogEntry(
                timestamp = "03 Dec 2026, 04:45 PM",
                action = "Edited",
                eventAt = "2026-12-03T16:45",
                fromStage = ProjectStage.EDITING_CHAL_RAHI_HAI.name,
                toStage = ProjectStage.EDITED.name
            ),
            ProjectLogEntry(
                timestamp = "04 Dec 2026, 10:15 AM",
                action = "Client ko bheja",
                eventAt = "2026-12-04T10:15",
                fromStage = ProjectStage.EDITED.name,
                toStage = ProjectStage.CLIENT_KO_BHEJA.name
            )
        )
    )

    private val decProjectPending = TrackerProject(
        id = "p_dec_pending",
        client = "Roy Events",
        projectName = "Pre-Wedding Teaser",
        amount = 2500.0,
        editDate = "2026-12-09",
        status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
    )

    private val shoots = listOf(
        TrackerShoot(
            id = "s_nov_1",
            functionName = "Mehendi Shoot",
            client = "Sharma Weddings",
            shootDate = "2026-11-14",
            amount = 5000.0
        ),
        TrackerShoot(
            id = "s_dec_1",
            functionName = "Reception Shoot",
            client = "Kapoor Studio",
            shootDate = "2026-12-06",
            amount = 9000.0
        )
    )

    private val payments = listOf(
        TrackerPayment(
            id = "pay_oct_edit",
            amount = 8000.0,
            date = "2026-10-22",
            note = "Oct settlement",
            category = PaymentCategory.EDITING.name
        ),
        TrackerPayment(
            id = "pay_nov_edit",
            amount = 5500.0,
            date = "2026-11-20",
            note = "Nov editing payment + advance",
            category = PaymentCategory.EDITING.name
        ),
        TrackerPayment(
            id = "pay_nov_shoot",
            amount = 3000.0,
            date = "2026-11-16",
            note = "Nov shoot part payment",
            category = PaymentCategory.SHOOT.name
        ),
        TrackerPayment(
            id = "pay_dec_edit",
            amount = 4000.0,
            date = "2026-12-07",
            note = "Dec editing received",
            category = PaymentCategory.EDITING.name
        ),
        TrackerPayment(
            id = "pay_dec_shoot",
            amount = 10000.0,
            date = "2026-12-08",
            note = "Dec shoot full + advance",
            category = PaymentCategory.SHOOT.name
        )
    )

    @Test
    fun currentAndPreviousMonths_areStrictlyIsolated_andNeverMixOrMutateData() {
        val allProjects = listOf(
            octProjectClosed,
            novProjectEdited,
            novProjectPending,
            crossMonthCompletedInDec,
            decProjectPending
        )
        val projectSnapshot = allProjects.map { it.copy() }
        val shootSnapshot = shoots.map { it.copy() }
        val paymentSnapshot = payments.map { it.copy() }

        // 1. Current month: December 2026
        // Prior Editing net through Nov = (8000 + 5500) - (8000 + 4000) = +₹1,500 Opening Advance!
        // Dec receives ₹4,000 Editing payment & completes ₹6,000 Editing work:
        // Opening ₹1,500 + Received ₹4,000 - Completed ₹6,000 = -₹500 -> Closing Advance ₹0, Closing Due ₹500
        val decData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = allProjects,
            shoots = shoots,
            payments = payments,
            monthFilter = YearMonthFilter(2026, 12)
        )
        assertEquals(YearMonthFilter(2026, 12), decData.selectedMonth)
        assertEquals(listOf("p_dec_pending", "p_cross_dec"), decData.projects.map { it.id })
        assertEquals(2, decData.dashboard.editing.totalProjects)
        assertEquals(1, decData.dashboard.editing.editedProjectsCount)
        assertEquals(18000.0, decData.dashboard.editing.totalEditingEarnings, 0.01) // cumulative through Dec
        assertEquals(6000.0, decData.dashboard.editing.periodEditingWorkCompleted, 0.01) // Dec only
        assertEquals(2500.0, decData.dashboard.editing.editPending, 0.01)
        assertEquals(17500.0, decData.dashboard.editing.editingPaisaReceived, 0.01) // cumulative through Dec
        assertEquals(4000.0, decData.dashboard.editing.periodEditingPaymentsReceived, 0.01) // Dec only
        assertEquals(1500.0, decData.dashboard.editing.openingAdvanceBalance, 0.01)
        assertEquals(5500.0, decData.dashboard.editing.paymentsAdjusted, 0.01)
        assertEquals(0.0, decData.dashboard.editing.editingAdvanceReceived, 0.01)
        assertEquals(500.0, decData.dashboard.editing.editingRemaining, 0.01)
        val decRep = decData.editingPeriodReport!!
        assertEquals(1500.0, decRep.openingAdvanceBalance, 0.01)
        assertEquals(4000.0, decRep.advanceReceivedDuringPeriod, 0.01)
        assertEquals(6000.0, decRep.editingWorkCompletedDuringPeriod, 0.01)
        assertEquals(5500.0, decRep.paymentsAdjusted, 0.01)
        assertEquals(0.0, decRep.closingAdvanceBalance, 0.01)
        assertEquals(500.0, decRep.closingPaymentDue, 0.01)

        assertEquals(1, decData.dashboard.shoot.totalShoots)
        assertEquals(9000.0, decData.dashboard.shoot.shootTotalEarned, 0.01)
        assertEquals(10000.0, decData.dashboard.shoot.shootPaisaReceived, 0.01)
        assertEquals(1000.0, decData.dashboard.shoot.shootAdvanceReceived, 0.01)
        assertEquals(0.0, decData.dashboard.shoot.shootRemaining, 0.01)
        assertEquals(PaymentBadgeStatus.PARTIAL, decData.paymentBadges["p_cross_dec"])
        assertEquals(PaymentBadgeStatus.UNPAID, decData.paymentBadges["p_dec_pending"])

        // 2. Previous month: November 2026 (crossMonthCompletedInDec MUST NOT be duplicated here!)
        // Prior Editing net through Oct = 8000 - 8000 = ₹0; Nov received ₹5,500, completed ₹4,000 -> Closing Advance ₹1,500
        val novData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = allProjects,
            shoots = shoots,
            payments = payments,
            monthFilter = YearMonthFilter(2026, 11)
        )
        assertEquals(listOf("p_nov_2", "p_nov_1"), novData.projects.map { it.id })
        assertEquals(2, novData.dashboard.editing.totalProjects)
        assertEquals(1, novData.dashboard.editing.editedProjectsCount)
        assertEquals(12000.0, novData.dashboard.editing.totalEditingEarnings, 0.01) // cumulative through Nov
        assertEquals(4000.0, novData.dashboard.editing.periodEditingWorkCompleted, 0.01) // Nov only
        assertEquals(1500.0, novData.dashboard.editing.editPending, 0.01)
        assertEquals(13500.0, novData.dashboard.editing.editingPaisaReceived, 0.01) // cumulative through Nov
        assertEquals(5500.0, novData.dashboard.editing.periodEditingPaymentsReceived, 0.01) // Nov only
        assertEquals(1500.0, novData.dashboard.editing.editingAdvanceReceived, 0.01)
        assertEquals(0.0, novData.dashboard.editing.editingRemaining, 0.01)

        assertEquals(1, novData.dashboard.shoot.totalShoots)
        assertEquals(5000.0, novData.dashboard.shoot.shootTotalEarned, 0.01)
        assertEquals(3000.0, novData.dashboard.shoot.shootPaisaReceived, 0.01)
        assertEquals(0.0, novData.dashboard.shoot.shootAdvanceReceived, 0.01)
        assertEquals(2000.0, novData.dashboard.shoot.shootRemaining, 0.01)
        assertEquals(PaymentBadgeStatus.PAID, novData.paymentBadges["p_nov_1"])
        assertEquals(PaymentBadgeStatus.PAID, novData.paymentBadges["p_nov_2"])

        // 3. Earlier month: October 2026 remains completely intact and accessible
        val octData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = allProjects,
            shoots = shoots,
            payments = payments,
            monthFilter = YearMonthFilter(2026, 10)
        )
        assertEquals(listOf("p_oct_1"), octData.projects.map { it.id })
        assertEquals(8000.0, octData.dashboard.editing.totalEditingEarnings, 0.01)
        assertEquals(8000.0, octData.dashboard.editing.editingPaisaReceived, 0.01)
        assertEquals(0.0, octData.dashboard.editing.editingRemaining, 0.01)

        // 4. Every unique project appears in EXACTLY ONE month (zero duplicates across months)
        val combinedIds = octData.projects.map { it.id } + novData.projects.map { it.id } + decData.projects.map { it.id }
        assertEquals(allProjects.size, combinedIds.size)
        assertEquals(allProjects.map { it.id }.toSet(), combinedIds.toSet())

        // 5. Read-only safety guarantee: original lists untouched
        assertEquals(projectSnapshot, allProjects)
        assertEquals(shootSnapshot, shoots)
        assertEquals(paymentSnapshot, payments)
    }

    @Test
    fun legacyStatusHistoryAndDirectClose_resolveCorrectCompletionMonth() {
        val legacyHistoryEdited = TrackerProject(
            id = "p_legacy_hist",
            client = "Ahuja Events",
            projectName = "Haldi Highlight",
            amount = 3200.0,
            editDate = "2026-11-29",
            editedDate = "",
            editedAt = "",
            status = ProjectStage.EDITED.name,
            history = listOf(
                ProjectLogEntry(
                    timestamp = "04 Dec 2026, 02:30 PM",
                    action = "Edited",
                    eventAt = "",
                    toStage = ProjectStage.EDITED.name
                )
            )
        )

        val directClosed = TrackerProject(
            id = "p_direct_close",
            client = "Ahuja Events",
            projectName = "Fast Cut Reel",
            amount = 1800.0,
            editDate = "2026-11-30",
            editedAt = "",
            closedAt = "2026-12-05T19:00",
            status = ProjectStage.PROJECT_CLOSE.name,
            history = listOf(
                ProjectLogEntry(
                    timestamp = "05 Dec 2026, 07:00 PM",
                    action = "Seedha close (no changes)",
                    eventAt = "2026-12-05T19:00",
                    fromStage = ProjectStage.EDITING_CHAL_RAHI_HAI.name,
                    toStage = ProjectStage.PROJECT_CLOSE.name
                )
            )
        )

        assertEquals("2026-12-04", ProjectFilterAndInvoice.effectiveDashboardDateIso(legacyHistoryEdited))
        assertEquals("2026-12-05", ProjectFilterAndInvoice.effectiveDashboardDateIso(directClosed))

        val dec = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(legacyHistoryEdited, directClosed),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 12)
        )
        assertEquals(2, dec.dashboard.editing.editedProjectsCount)
        assertEquals(5000.0, dec.dashboard.editing.totalEditingEarnings, 0.01)

        val nov = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(legacyHistoryEdited, directClosed),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 11)
        )
        assertEquals(0, nov.dashboard.editing.totalProjects)
        assertEquals(0.0, nov.dashboard.editing.totalEditingEarnings, 0.01)
    }

    @Test
    fun workflowUndo_returnsProjectToEditDateMonthAsPending_withoutDuplicateEarnings() {
        val editedInDec = TrackerProject(
            id = "p_undo_test",
            client = "Kapoor Studio",
            projectName = "Teaser Cut",
            amount = 3500.0,
            editDate = "2026-11-29",
            editedDate = "2026-12-02",
            editedAt = "2026-12-02T14:00",
            status = ProjectStage.EDITED.name,
            history = listOf(
                ProjectLogEntry(
                    timestamp = "02 Dec 2026, 02:00 PM",
                    action = "Edited",
                    eventAt = "2026-12-02T14:00",
                    fromStage = ProjectStage.EDITING_CHAL_RAHI_HAI.name,
                    toStage = ProjectStage.EDITED.name
                )
            )
        )

        val (undone, prevStage) = FormatUtils.applyWorkflowUndo(editedInDec)!!
        assertEquals(ProjectStage.EDITING_CHAL_RAHI_HAI, prevStage)
        // History preserved (no entries deleted)
        assertEquals(2, undone.history.size)

        // After undo back to pending, project belongs to its editDate month (Nov 2026), not Dec
        assertEquals("2026-11-29", ProjectFilterAndInvoice.effectiveDashboardDateIso(undone))

        val nov = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(undone),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 11)
        )
        assertEquals(1, nov.dashboard.editing.totalProjects)
        assertEquals(0, nov.dashboard.editing.editedProjectsCount)
        assertEquals(0.0, nov.dashboard.editing.totalEditingEarnings, 0.01)
        assertEquals(3500.0, nov.dashboard.editing.editPending, 0.01)

        val dec = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(undone),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 12)
        )
        assertEquals(0, dec.dashboard.editing.totalProjects)
        assertEquals(0.0, dec.dashboard.editing.totalEditingEarnings, 0.01)
    }

    @Test
    fun newCalendarMonthRollover_startsFreshWithZeros_whilePreservingHistory() {
        val allProjects = listOf(octProjectClosed, novProjectEdited, crossMonthCompletedInDec)
        val jan2027 = YearMonthFilter.currentMonth("2027-01-01")
        assertEquals(YearMonthFilter(2027, 1), jan2027)

        val available = ProjectFilterAndInvoice.availableDashboardMonths(
            projects = allProjects,
            shoots = shoots,
            payments = payments,
            currentMonth = jan2027
        )
        assertEquals(
            listOf(
                YearMonthFilter(2027, 1),
                YearMonthFilter(2026, 12),
                YearMonthFilter(2026, 11),
                YearMonthFilter(2026, 10)
            ),
            available
        )

        val janData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = allProjects,
            shoots = shoots,
            payments = payments,
            monthFilter = jan2027
        )
        assertTrue(janData.projects.isEmpty())
        assertTrue(janData.shoots.isEmpty())
        assertTrue(janData.payments.isEmpty())
        assertEquals(0, janData.dashboard.editing.totalProjects)
        assertEquals(0.0, janData.dashboard.editing.periodEditingWorkCompleted, 0.01)
        assertEquals(0.0, janData.dashboard.editing.periodEditingPaymentsReceived, 0.01)
        // Dec 2026 closed with ₹500 Editing Due, which carries into Jan 2027 as Opening Due
        val janRep = janData.editingPeriodReport!!
        assertEquals(500.0, janRep.openingPaymentDue, 0.01)
        assertEquals(500.0, janRep.closingPaymentDue, 0.01)
        assertEquals(0.0, janData.dashboard.shoot.shootTotalEarned, 0.01)

        // Switching back to Dec 2026 still shows exact saved data
        val decData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = allProjects,
            shoots = shoots,
            payments = payments,
            monthFilter = jan2027.previousMonth()
        )
        assertEquals(YearMonthFilter(2026, 12), decData.selectedMonth)
        assertEquals(6000.0, decData.dashboard.editing.periodEditingWorkCompleted, 0.01)
        assertEquals(9000.0, decData.dashboard.shoot.shootTotalEarned, 0.01)
    }

    @Test
    fun yearMonthNavigation_andDuplicateRecordGuard_workAccurately() {
        val dec2026 = YearMonthFilter(2026, 12)
        assertEquals(YearMonthFilter(2027, 1), dec2026.nextMonth())
        assertEquals(YearMonthFilter(2026, 11), dec2026.previousMonth())
        assertEquals(YearMonthFilter(2026, 12), YearMonthFilter(2027, 1).previousMonth())
        assertEquals(YearMonthFilter(2027, 2), dec2026.plusMonths(2))
        assertEquals(YearMonthFilter(2025, 12), dec2026.plusMonths(-12))

        // Duplicate project, shoot, and payment IDs must NEVER double-count in monthly dashboard
        val dupData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(crossMonthCompletedInDec, crossMonthCompletedInDec.copy()),
            shoots = listOf(shoots[1], shoots[1].copy()),
            payments = listOf(payments[3], payments[3].copy()),
            monthFilter = dec2026
        )
        assertEquals(1, dupData.dashboard.editing.totalProjects)
        assertEquals(6000.0, dupData.dashboard.editing.totalEditingEarnings, 0.01)
        assertEquals(4000.0, dupData.dashboard.editing.editingPaisaReceived, 0.01)
        assertEquals(1, dupData.dashboard.shoot.totalShoots)
        assertEquals(9000.0, dupData.dashboard.shoot.shootTotalEarned, 0.01)
    }
}
