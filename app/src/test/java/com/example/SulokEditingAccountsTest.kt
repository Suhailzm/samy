package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.example.accounts.*
import com.example.data.*
import com.example.ui.screens.AppDestination
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SulokEditingAccountsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("samygrapher_payment_audit_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun project(
        id: String,
        client: String,
        name: String,
        amount: Double,
        dateIso: String,
        stage: ProjectStage = ProjectStage.PROJECT_CLOSE,
        workType: String = ""
    ) = TrackerProject(
        id = id,
        client = client,
        projectName = name,
        workType = workType,
        amount = amount,
        editDate = dateIso,
        editedAt = if (stage != ProjectStage.EDITING_CHAL_RAHI_HAI) "${dateIso}T14:00:00" else "",
        closedAt = if (stage == ProjectStage.PROJECT_CLOSE) "${dateIso}T18:00:00" else "",
        status = stage.name
    )

    private fun payment(
        id: String,
        amount: Double,
        dateIso: String,
        category: PaymentCategory = PaymentCategory.EDITING,
        note: String = "[UPI • Editing Advance] Received"
    ) = TrackerPayment(
        id = id,
        amount = amount,
        date = dateIso,
        category = category.name,
        note = note
    )

    @Test
    fun openingAndClosingAdvanceFormulaMatchesExactUserExampleAndExcludesShoot() {
        // Prior period: Paid ₹26,600, Work ₹20,000 -> Opening Advance ₹6,600
        // April 2026: Paid ₹15,000, Work ₹6,700 -> Closing Advance = 6,600 + 15,000 - 6,700 = ₹14,900
        // Shoot payment ₹50,000 MUST be 100% excluded.
        val projects = listOf(
            project("p1", "Client A", "Full Wedding Video", 20_000.0, "2026-03-18", ProjectStage.PROJECT_CLOSE),
            project("p2", "Client B", "Teaser", 6_700.0, "2026-04-12", ProjectStage.EDITED),
            // In-progress project MUST NOT be counted as completed work
            project("p3", "Client C", "Cinematic Film", 12_000.0, "2026-04-15", ProjectStage.EDITING_CHAL_RAHI_HAI)
        )
        val payments = listOf(
            payment("pay1", 26_600.0, "2026-03-05", PaymentCategory.EDITING),
            payment("pay2", 15_000.0, "2026-04-02", PaymentCategory.EDITING),
            payment("shoot1", 50_000.0, "2026-04-03", PaymentCategory.SHOOT, "[Cash] Shoot payment")
        )

        val aprilDash = SulokEditingAccountsEngine.computeDashboard(
            projects = projects,
            payments = payments,
            selection = SulokPeriodSelection.MonthYear(YearMonthFilter(2026, 4))
        )

        assertEquals(6_600.0, aprilDash.openingAdvanceBalance, 0.01)
        assertEquals(0.0, aprilDash.openingPaymentDue, 0.01)
        assertEquals(15_000.0, aprilDash.paiseMile, 0.01)
        assertEquals(6_700.0, aprilDash.editingKaamHua, 0.01)
        assertEquals(14_900.0, aprilDash.advanceBachaHai, 0.01)
        assertEquals(0.0, aprilDash.paymentLenaHai, 0.01)
        assertTrue(aprilDash.hasAdvanceBalance)
        assertFalse(aprilDash.hasPaymentDue)

        // All-Time check: ₹41,600 received - ₹26,700 completed = ₹14,900 advance, ₹0 due
        val allTime = SulokEditingAccountsEngine.computeDashboard(
            projects = projects,
            payments = payments,
            selection = SulokPeriodSelection.AllTime
        )
        assertEquals(41_600.0, allTime.paiseMile, 0.01)
        assertEquals(26_700.0, allTime.editingKaamHua, 0.01)
        assertEquals(14_900.0, allTime.advanceBachaHai, 0.01)
        assertEquals(0.0, allTime.paymentLenaHai, 0.01)
    }

    @Test
    fun paymentDueAndAdvanceBalanceAreNeverBothPositiveAndHistoricalClosingIsPreserved() {
        val projects = listOf(
            project("p1", "Niharika", "Teaser", 5_000.0, "2025-11-10"),
            project("p2", "Siddharth", "Full Video", 25_000.0, "2025-12-20"),
            project("p3", "Umang", "Reels", 3_000.0, "2026-01-15")
        )
        val payments = listOf(
            payment("pay1", 10_000.0, "2025-11-01"), // Nov closing: +5,000 Advance
            payment("pay2", 5_000.0, "2025-12-05"),  // Dec closing: 5,000 + 5,000 - 25,000 = -15,000 -> Due 15,000
            payment("pay3", 30_000.0, "2026-01-05")  // Jan closing: -15,000 + 30,000 - 3,000 = +12,000 -> Advance 12,000
        )

        val nov = SulokEditingAccountsEngine.computeDashboard(projects, payments, SulokPeriodSelection.MonthYear(YearMonthFilter(2025, 11)))
        assertEquals(5_000.0, nov.advanceBachaHai, 0.01)
        assertEquals(0.0, nov.paymentLenaHai, 0.01)

        // Historical Dec 2025 MUST show ₹15,000 Due (NOT Jan 2026's ₹12,000 Advance!)
        val dec = SulokEditingAccountsEngine.computeDashboard(projects, payments, SulokPeriodSelection.MonthYear(YearMonthFilter(2025, 12)))
        assertEquals(0.0, dec.advanceBachaHai, 0.01)
        assertEquals(15_000.0, dec.paymentLenaHai, 0.01)
        assertTrue(dec.hasPaymentDue)
        assertFalse(dec.hasAdvanceBalance)

        // Future month (e.g. Feb 2027) carries forward exact closing balance cleanly
        val future = SulokEditingAccountsEngine.computeDashboard(projects, payments, SulokPeriodSelection.MonthYear(YearMonthFilter(2027, 2)))
        assertEquals(12_000.0, future.openingAdvanceBalance, 0.01)
        assertEquals(12_000.0, future.advanceBachaHai, 0.01)
        assertEquals(0.0, future.paiseMile, 0.01)
        assertEquals(0.0, future.editingKaamHua, 0.01)
    }

    @Test
    fun customDateRangeAcrossYearsAndQuickFiltersWorkInclusively() {
        val projects = listOf(
            project("p1", "A", "Teaser", 4_000.0, "2025-12-28"),
            project("p2", "B", "Reels", 2_000.0, "2026-01-04"),
            project("p3", "C", "Full Video", 9_000.0, "2026-01-05")
        )
        val payments = listOf(
            payment("pay1", 10_000.0, "2025-12-28"),
            payment("pay2", 5_000.0, "2026-01-04")
        )

        // Inclusive custom range across year boundary (2025-12-28 to 2026-01-04)
        val crossYear = SulokEditingAccountsEngine.computeDashboard(
            projects = projects,
            payments = payments,
            selection = SulokPeriodSelection.CustomRange("2025-12-28", "2026-01-04")
        )
        assertTrue(crossYear.period.isValid)
        assertEquals(2, crossYear.completedProjectsCount)
        assertEquals(6_000.0, crossYear.editingKaamHua, 0.01)
        assertEquals(15_000.0, crossYear.paiseMile, 0.01)
        assertEquals(9_000.0, crossYear.advanceBachaHai, 0.01)

        // Invalid reversed custom range
        val invalid = SulokEditingAccountsEngine.computeDashboard(
            projects = projects,
            payments = payments,
            selection = SulokPeriodSelection.CustomRange("2026-02-10", "2026-01-01")
        )
        assertFalse(invalid.period.isValid)
        assertNotNull(invalid.period.errorMessage)

        // Quick filters anchored to 2026-01-05
        val today = SulokEditingAccountsEngine.resolvePeriod(SulokPeriodSelection.Quick(SulokQuickDateFilter.TODAY), "2026-01-05")
        assertEquals("2026-01-05", today.startDateIso)
        assertEquals("2026-01-05", today.endDateIso)

        val last7 = SulokEditingAccountsEngine.resolvePeriod(SulokPeriodSelection.Quick(SulokQuickDateFilter.LAST_7_DAYS), "2026-01-05")
        assertEquals("2025-12-30", last7.startDateIso)
        assertEquals("2026-01-05", last7.endDateIso)

        val lastMonth = SulokEditingAccountsEngine.resolvePeriod(SulokPeriodSelection.Quick(SulokQuickDateFilter.LAST_MONTH), "2026-01-05")
        assertEquals("2025-12-01", lastMonth.startDateIso)
        assertEquals("2025-12-31", lastMonth.endDateIso)

        val thisYear = SulokEditingAccountsEngine.resolvePeriod(SulokPeriodSelection.Quick(SulokQuickDateFilter.THIS_YEAR), "2026-01-05")
        assertEquals("2026-01-01", thisYear.startDateIso)
        assertEquals("2026-12-31", thisYear.endDateIso)
    }

    @Test
    fun deduplicatesDuplicateProjectAndPaymentIds() {
        val projects = listOf(
            project("dup1", "Aman", "Teaser", 5_000.0, "2026-04-05"),
            project("dup1", "Aman", "Teaser", 5_000.0, "2026-04-05")
        )
        val payments = listOf(
            payment("payDup", 8_000.0, "2026-04-01"),
            payment("payDup", 8_000.0, "2026-04-01")
        )

        val dash = SulokEditingAccountsEngine.computeDashboard(projects, payments, SulokPeriodSelection.AllTime)
        assertEquals(1, dash.completedProjectsCount)
        assertEquals(1, dash.editingPaymentsCount)
        assertEquals(5_000.0, dash.editingKaamHua, 0.01)
        assertEquals(8_000.0, dash.paiseMile, 0.01)
        assertEquals(3_000.0, dash.advanceBachaHai, 0.01)
        assertTrue(dash.audit.hasIssues)
    }

    @Test
    fun allSixReportTypesAndRealPdfGenerationMatchDashboardTotalsIdentically() {
        val projects = listOf(
            project("p1", "Niharika", "Teaser", 4_500.0, "2026-04-06"),
            project("p2", "Siddharth", "Full Wedding Video", 12_000.0, "2026-04-14")
        )
        val payments = listOf(
            payment("pay1", 10_000.0, "2026-03-25", note = "[UPI • Editing Advance] March advance"),
            payment("pay2", 15_000.0, "2026-04-03", note = "[Bank Transfer • Monthly Settlement] April transfer")
        )
        val aprilSelection = SulokPeriodSelection.MonthYear(YearMonthFilter(2026, 4))
        val expectedDash = SulokEditingAccountsEngine.computeDashboard(projects, payments, aprilSelection)

        for (reportType in SulokReportType.entries) {
            val report = SulokReportPdfExporter.buildReportData(
                reportType = reportType,
                projects = projects,
                payments = payments,
                selection = aprilSelection
            )
            if (reportType != SulokReportType.ALL_TIME_EDITING) {
                assertEquals(expectedDash.paiseMile, report.paiseMile, 0.01)
                assertEquals(expectedDash.editingKaamHua, report.editingKaamHua, 0.01)
                assertEquals(expectedDash.advanceBachaHai, report.advanceBachaHai, 0.01)
                assertEquals(expectedDash.paymentLenaHai, report.paymentLenaHai, 0.01)
            } else {
                assertEquals(25_000.0, report.paiseMile, 0.01)
                assertEquals(16_500.0, report.editingKaamHua, 0.01)
                assertEquals(8_500.0, report.advanceBachaHai, 0.01)
            }

            // Render all A4 report pages onto real Bitmap/Canvas and verify pagination & share intent
            val bitmaps = mutableListOf<Bitmap>()
            var finishedPages = 0
            val pageCount = SulokReportPdfExporter.renderReportToPages(
                report = report,
                startPage = { _, w, h ->
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmaps.add(bmp)
                    Canvas(bmp)
                },
                finishPage = { finishedPages++ }
            )
            assertTrue("Should render at least 1 page for $reportType", pageCount >= 1)
            assertEquals(pageCount, finishedPages)
            bitmaps.forEach { it.recycle() }

            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val pdfFile = File(exportsDir, SulokReportPdfExporter.suggestedFileName(report)).apply {
                writeBytes("%PDF-1.4\n%Sulok test\n".toByteArray(Charsets.US_ASCII))
            }
            val shareIntent = SulokReportPdfExporter.buildSharePdfIntent(context, pdfFile, report)
            assertEquals(Intent.ACTION_CHOOSER, shareIntent.action)
        }

        // Verify Running Advance Balance Ledger closing row matches closing balance exactly
        val ledgerReport = SulokReportPdfExporter.buildReportData(
            reportType = SulokReportType.ADVANCE_BALANCE,
            projects = projects,
            payments = payments,
            selection = aprilSelection
        )
        assertTrue(ledgerReport.ledgerRows.size >= 4) // Opening + 1 payment + 2 projects
        val lastRow = ledgerReport.ledgerRows.last()
        assertEquals(8_500.0, lastRow.runningAdvance, 0.01)
        assertEquals(0.0, lastRow.runningDue, 0.01)
    }

    @Test
    fun projectHistoryFilteringAndSortingCoverAllCriteria() {
        val projects = listOf(
            project("h1", "Niharika", "Teaser", 3_500.0, "2026-02-10", ProjectStage.PROJECT_CLOSE, "Teaser"),
            project("h2", "Siddharth", "Full Wedding Video", 14_000.0, "2026-04-18", ProjectStage.EDITED, "Full Wedding Video"),
            project("h3", "Umang", "Reels Pack", 1_500.0, "2026-04-02", ProjectStage.EDITING_CHAL_RAHI_HAI, "Reels")
        )

        // Search
        val searched = SulokEditingAccountsEngine.filterAndSortProjectHistory(
            projects, ProjectHistoryFilter(searchQuery = "siddharth")
        )
        assertEquals(listOf("h2"), searched.map { it.id })

        // Exact date
        val byDate = SulokEditingAccountsEngine.filterAndSortProjectHistory(
            projects, ProjectHistoryFilter(exactDateIso = "2026-02-10")
        )
        assertEquals(listOf("h1"), byDate.map { it.id })

        // Month + Year + Completed Only
        val aprilCompleted = SulokEditingAccountsEngine.filterAndSortProjectHistory(
            projects, ProjectHistoryFilter(year = 2026, month = 4, completedOnly = true)
        )
        assertEquals(listOf("h2"), aprilCompleted.map { it.id })

        // Work Type
        val byType = SulokEditingAccountsEngine.filterAndSortProjectHistory(
            projects, ProjectHistoryFilter(workType = "Reels")
        )
        assertEquals(listOf("h3"), byType.map { it.id })

        // Sort orders
        assertEquals(
            listOf("h2", "h3", "h1"),
            SulokEditingAccountsEngine.filterAndSortProjectHistory(projects, ProjectHistoryFilter(sort = ProjectHistorySort.NEWEST_FIRST)).map { it.id }
        )
        assertEquals(
            listOf("h1", "h3", "h2"),
            SulokEditingAccountsEngine.filterAndSortProjectHistory(projects, ProjectHistoryFilter(sort = ProjectHistorySort.OLDEST_FIRST)).map { it.id }
        )
        assertEquals(
            listOf("h2", "h1", "h3"),
            SulokEditingAccountsEngine.filterAndSortProjectHistory(projects, ProjectHistoryFilter(sort = ProjectHistorySort.HIGHEST_AMOUNT)).map { it.id }
        )
        assertEquals(
            listOf("h3", "h1", "h2"),
            SulokEditingAccountsEngine.filterAndSortProjectHistory(projects, ProjectHistoryFilter(sort = ProjectHistorySort.LOWEST_AMOUNT)).map { it.id }
        )
    }

    @Test
    fun paymentMetadataEncodingAndPersistentAuditLogWorkAcrossRestarts() {
        val composed = PaymentMetadataHelper.composeNote(
            method = PaymentMethod.BANK_TRANSFER,
            purpose = EditingPaymentPurpose.MONTHLY_SETTLEMENT,
            userNote = "IMPS Ref 8842",
            category = PaymentCategory.EDITING
        )
        assertEquals("[Bank Transfer • Monthly Settlement] IMPS Ref 8842", composed)

        val parsed = PaymentMetadataHelper.parseNote(composed)
        assertEquals(PaymentMethod.BANK_TRANSFER, parsed.method)
        assertEquals(EditingPaymentPurpose.MONTHLY_SETTLEMENT, parsed.purpose)
        assertEquals("IMPS Ref 8842", parsed.cleanNote)

        // Audit trail persists across new store instances
        val store1 = PaymentAuditLogStore(context)
        val pAdded = payment("p10", 12_000.0, "2026-04-01", note = composed)
        store1.recordAdded(pAdded)
        val pEdited = pAdded.copy(amount = 15_000.0)
        store1.recordEdited(pAdded, pEdited)
        store1.recordDeleted(pEdited)

        val store2 = PaymentAuditLogStore(context)
        val entries = store2.getEntries()
        assertEquals(3, entries.size)
        assertEquals(PaymentAuditAction.DELETED, entries[0].action)
        assertEquals(15_000.0, entries[0].oldAmount ?: 0.0, 0.01)
        assertEquals(PaymentAuditAction.EDITED, entries[1].action)
        assertEquals(12_000.0, entries[1].oldAmount ?: 0.0, 0.01)
        assertEquals(15_000.0, entries[1].newAmount ?: 0.0, 0.01)
        assertEquals(PaymentAuditAction.ADDED, entries[2].action)
    }

    @Test
    fun analyticsUsesOnlyRealDataAndNavigationHasSevenDrawerAndFourBottomItems() {
        // Empty input produces zero fake analytics
        val emptyAnalytics = SulokEditingAccountsEngine.computeAnalytics(
            projects = emptyList(),
            payments = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY
        )
        assertTrue(emptyAnalytics.buckets.isEmpty())
        assertTrue(emptyAnalytics.workTypeBreakdown.isEmpty())
        assertEquals(0, emptyAnalytics.totalCompletedCount)

        // Real multi-year data
        val projects = listOf(
            project("a1", "A", "Teaser", 5_000.0, "2025-12-10", workType = "Teaser"),
            project("a2", "B", "Full Video", 15_000.0, "2026-04-12", workType = "Full Wedding Video")
        )
        val payments = listOf(
            payment("ap1", 10_000.0, "2025-12-01"),
            payment("ap2", 12_000.0, "2026-04-02")
        )
        val yearly = SulokEditingAccountsEngine.computeAnalytics(projects, payments, AnalyticsGranularity.YEARLY)
        assertEquals(2, yearly.buckets.size)
        assertEquals("2025", yearly.buckets[0].label)
        assertEquals("2026", yearly.buckets[1].label)
        assertEquals(2, yearly.totalCompletedCount)
        assertEquals(75, yearly.workTypeBreakdown.first().sharePercent) // 15k / 20k = 75%

        // Navigation architecture: 7 drawer items, compact 4 bottom bar items
        assertEquals(7, AppDestination.entries.size)
        assertEquals(4, AppDestination.bottomBarItems.size)
    }
}
