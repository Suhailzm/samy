package com.example

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjectFilterAndInvoiceTest {

    private val sampleProjects = listOf(
        TrackerProject(
            id = "p1",
            client = "Sharma Weddings",
            projectName = "Full Video – Wedding",
            quantity = 1,
            amount = 1200.0,
            editDate = "2026-10-05",
            driveNumber = "D-01",
            notes = "Master color graded",
            status = ProjectStage.PROJECT_CLOSE.name
        ),
        TrackerProject(
            id = "p2",
            client = "Sharma Weddings",
            projectName = "Traditional Teaser",
            quantity = 2,
            amount = 4000.0,
            editDate = "2026-11-12",
            driveNumber = "D-04",
            notes = "Two camera highlights",
            status = ProjectStage.EDITED.name
        ),
        TrackerProject(
            id = "p3",
            client = "Verma Films",
            projectName = "Cinematic Film",
            quantity = 1,
            amount = 1500.0,
            editDate = "2026-11-01",
            driveNumber = "",
            notes = "",
            status = ProjectStage.CLIENT_KO_BHEJA.name
        ),
        TrackerProject(
            id = "p4",
            client = "Sharma Weddings",
            projectName = "Reels",
            quantity = 3,
            amount = 1500.0,
            editDate = "2026-11-28",
            driveNumber = "D-09",
            notes = "Instagram reels pack",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
        ),
        TrackerProject(
            id = "p5",
            client = "Kapoor Studio",
            projectName = "Full Teaser All Functions, Cine & Tradition",
            quantity = 1,
            amount = 2500.0,
            editDate = "2026-12-03",
            status = ProjectStage.EDITED.name
        )
    )

    private val samplePayments = listOf(
        TrackerPayment(
            id = "pay1",
            amount = 2000.0,
            date = "2026-11-10",
            note = "Sharma Weddings advance",
            category = PaymentCategory.EDITING.name
        ),
        TrackerPayment(
            id = "pay2",
            amount = 1500.0,
            date = "2026-11-20",
            note = "Verma Films full settlement",
            category = PaymentCategory.EDITING.name
        ),
        // Shoot payment in the same range MUST NEVER mix into Editing / Project invoice totals!
        TrackerPayment(
            id = "pay_shoot",
            amount = 9000.0,
            date = "2026-11-15",
            note = "Wedding Shoot Payment",
            category = PaymentCategory.SHOOT.name
        ),
        TrackerPayment(
            id = "pay_dec",
            amount = 3000.0,
            date = "2026-12-05",
            note = "Kapoor Studio payment",
            category = PaymentCategory.EDITING.name
        )
    )

    @Test
    fun monthWiseFilter_filtersAndSortsByExistingProjectDate_andRestoresAllMonths() {
        val originalSnapshot = sampleProjects.map { it.copy() }

        val novFilter = YearMonthFilter(year = 2026, month = 11)
        val novProjects = ProjectFilterAndInvoice.filterAndSortProjectsByMonth(sampleProjects, novFilter)

        assertEquals(listOf("p4", "p2", "p3"), novProjects.map { it.id })
        assertEquals(listOf("2026-11-28", "2026-11-12", "2026-11-01"), novProjects.map { it.editDate })

        val allProjects = ProjectFilterAndInvoice.filterAndSortProjectsByMonth(sampleProjects, null)
        assertEquals(5, allProjects.size)

        // Verify read-only guarantee: original project records are completely untouched
        assertEquals(originalSnapshot, sampleProjects)
    }

    @Test
    fun availableProjectMonths_returnsDistinctMonthsNewestFirst() {
        val months = ProjectFilterAndInvoice.availableProjectMonths(sampleProjects)
        assertEquals(
            listOf(
                YearMonthFilter(2026, 12),
                YearMonthFilter(2026, 11),
                YearMonthFilter(2026, 10)
            ),
            months
        )
    }

    @Test
    fun dateRangeFilter_respectsInclusiveBounds_andMatchesAllFiveCompletedEditingStages() {
        val dashboard = DashboardMetrics(
            editing = EditingEarningsMetrics(editingAdvanceReceived = 1500.0),
            shoot = ShootEarningsMetrics(shootAdvanceReceived = 9000.0)
        )
        val summary = ProjectFilterAndInvoice.computeDateRangeSummary(
            projects = sampleProjects,
            payments = samplePayments,
            startDateIso = "2026-11-01",
            endDateIso = "2026-11-28",
            dashboard = dashboard
        )

        assertTrue(summary.isValidRange)
        assertNull(summary.errorMessage)
        // All 3 range projects remain available for list filtering: p3 (Nov 01), p2 (Nov 12), p4 (Nov 28)
        assertEquals(listOf("p3", "p2", "p4"), summary.projects.map { it.id })
        assertEquals(3, summary.projectCount)
        // Both p3 (CLIENT_KO_BHEJA, ₹1,500) and p2 (EDITED, ₹4,000) count as completed editing work; p4 (EDITING_CHAL_RAHI_HAI) excluded
        assertEquals(2, summary.completedProjectCount)
        assertEquals(5500.0, summary.totalWorkAmount, 0.01)
        assertEquals(1500.0, summary.paymentReceived, 0.01)
        assertEquals(0.0, summary.advanceAmount, 0.01)
        assertEquals(4000.0, summary.remainingBalance, 0.01)
        assertEquals("Partial", summary.paymentStatus)
    }

    @Test
    fun dateRangeFilter_rejectsReversedDateRangeSafely() {
        val summary = ProjectFilterAndInvoice.computeDateRangeSummary(
            projects = sampleProjects,
            payments = samplePayments,
            startDateIso = "2026-11-28",
            endDateIso = "2026-11-01"
        )

        assertFalse(summary.isValidRange)
        assertNotNull(summary.errorMessage)
        assertEquals(0, summary.projectCount)
        assertTrue(summary.projects.isEmpty())
    }

    @Test
    fun invoiceData_includesAllFiveCompletedEditingStagesOnce_andExcludesInProgressEditing() {
        val multiStageHistory = listOf(
            ProjectLogEntry(timestamp = "01 Nov 2026, 10:00 AM", action = "Edited", toStage = ProjectStage.EDITED.name),
            ProjectLogEntry(timestamp = "02 Nov 2026, 12:00 PM", action = "Client ko bheja", toStage = ProjectStage.CLIENT_KO_BHEJA.name),
            ProjectLogEntry(timestamp = "03 Nov 2026, 03:00 PM", action = "Client ne changes diye", toStage = ProjectStage.CLIENT_NE_CHANGES_DIYE.name),
            ProjectLogEntry(timestamp = "04 Nov 2026, 05:00 PM", action = "Changes ho gaye", toStage = ProjectStage.CHANGES_HO_GAYE.name),
            ProjectLogEntry(timestamp = "05 Nov 2026, 06:00 PM", action = "Project close", toStage = ProjectStage.PROJECT_CLOSE.name)
        )

        val projects = listOf(
            // 1. Edited
            TrackerProject(
                id = "st_edited",
                client = "Roy Events",
                projectName = "Full Teaser",
                quantity = 1,
                amount = 2500.0,
                editDate = "2026-11-02",
                driveNumber = "D-11",
                notes = "Master cut",
                status = ProjectStage.EDITED.name
            ),
            // 2. Client Ko Bheja
            TrackerProject(
                id = "st_sent",
                client = "Roy Events",
                projectName = "Cinematic Film",
                quantity = 1,
                amount = 3000.0,
                editDate = "2026-11-06",
                status = ProjectStage.CLIENT_KO_BHEJA.name,
                history = multiStageHistory.take(2)
            ),
            // 3. Client Changes Given (CLIENT_NE_CHANGES_DIYE)
            TrackerProject(
                id = "st_changes",
                client = "Roy Events",
                projectName = "Traditional Teaser",
                quantity = 1,
                amount = 4000.0,
                editDate = "2026-11-10",
                status = ProjectStage.CLIENT_NE_CHANGES_DIYE.name,
                history = multiStageHistory.take(3)
            ),
            // 4. Changes Ho Gaye
            TrackerProject(
                id = "st_done",
                client = "Roy Events",
                projectName = "Engagement Highlight",
                quantity = 1,
                amount = 3500.0,
                editDate = "2026-11-15",
                status = ProjectStage.CHANGES_HO_GAYE.name,
                history = multiStageHistory.take(4)
            ),
            // 5. Closed (PROJECT_CLOSE) — with full multi-stage history
            TrackerProject(
                id = "st_closed",
                client = "Roy Events",
                projectName = "Wedding Film",
                quantity = 1,
                amount = 7000.0,
                editDate = "2026-11-19",
                driveNumber = "D-12",
                notes = "Final delivered",
                status = ProjectStage.PROJECT_CLOSE.name,
                history = multiStageHistory
            ),
            // Duplicate copy of an existing project ID MUST be counted strictly ONCE
            TrackerProject(
                id = "st_closed",
                client = "Roy Events",
                projectName = "Wedding Film",
                quantity = 1,
                amount = 7000.0,
                editDate = "2026-11-19",
                status = ProjectStage.EDITED.name
            ),
            // Project still in Editing Chal Rahi Hai MUST be excluded
            TrackerProject(
                id = "st_in_progress",
                client = "Roy Events",
                projectName = "Pending Reels",
                amount = 5000.0,
                editDate = "2026-11-22",
                status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
            ),
            // Project outside selected date range MUST be excluded
            TrackerProject(
                id = "st_outside_range",
                client = "Roy Events",
                projectName = "December Teaser",
                amount = 6000.0,
                editDate = "2026-12-03",
                status = ProjectStage.EDITED.name
            )
        )
        val originalSnapshot = projects.map { it.copy() }

        val invoice = ProjectFilterAndInvoice.buildInvoiceData(
            projects = projects,
            payments = samplePayments,
            startDateIso = "2026-11-01",
            endDateIso = "2026-11-30",
            invoiceDateIso = "2026-12-07"
        )!!

        // Verify ALL FIVE stages included once each: 2500 + 3000 + 4000 + 3500 + 7000 = ₹20,000
        assertEquals("SAMYGRAPHER", invoice.studioName)
        assertEquals(5, invoice.totalProjectsCount)
        assertEquals(
            listOf("st_edited", "st_sent", "st_changes", "st_done", "st_closed"),
            invoice.items.map { it.projectId }
        )
        assertEquals(
            listOf("Edited", "Client Ko Bheja", "Client Changes Given", "Changes Ho Gaye", "Closed"),
            invoice.items.map { it.projectStatus }
        )
        assertEquals(20000.0, invoice.totalCompletedWork, 0.01)

        // Verify original records were never modified
        assertEquals(originalSnapshot, projects)
    }

    @Test
    fun invoiceData_clientFilterSubsetsCompletedProjectsAcrossAllFiveStages() {
        val extraClosedVerma = sampleProjects + TrackerProject(
            id = "p3_closed",
            client = "Verma Films",
            projectName = "Reception Film",
            quantity = 1,
            amount = 1500.0,
            editDate = "2026-11-16",
            status = ProjectStage.PROJECT_CLOSE.name
        )

        val invoice = ProjectFilterAndInvoice.buildInvoiceData(
            projects = extraClosedVerma,
            payments = samplePayments,
            startDateIso = "2026-11-01",
            endDateIso = "2026-11-28",
            clientFilter = "Verma Films",
            invoiceDateIso = "2026-12-07"
        )!!

        assertEquals("Verma Films", invoice.clientName)
        // Both p3 (CLIENT_KO_BHEJA, ₹1,500) and p3_closed (PROJECT_CLOSE, ₹1,500) are included
        assertEquals(2, invoice.totalProjectsCount)
        assertEquals(listOf("Client Ko Bheja", "Closed"), invoice.items.map { it.projectStatus })
        assertEquals(3000.0, invoice.totalCompletedWork, 0.01)
    }

    @Test
    fun pdfExporter_generatesValidMultiPageStatementAndSingleTotalShareIntent() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fiveStages = listOf(
            ProjectStage.EDITED,
            ProjectStage.CLIENT_KO_BHEJA,
            ProjectStage.CLIENT_NE_CHANGES_DIYE,
            ProjectStage.CHANGES_HO_GAYE,
            ProjectStage.PROJECT_CLOSE
        )
        val manyProjects = (1..28).map { i ->
            TrackerProject(
                id = "mp_$i",
                client = "Mega Studio Client",
                projectName = "Wedding Project Deliverable #$i",
                quantity = 1,
                amount = 1000.0,
                editDate = "2026-11-%02d".format(i),
                driveNumber = "D-$i",
                notes = "Edited & delivered item #$i",
                status = fiveStages[(i - 1) % fiveStages.size].name
            )
        }
        val invoice = ProjectFilterAndInvoice.buildInvoiceData(
            projects = manyProjects,
            payments = emptyList(),
            startDateIso = "2026-11-01",
            endDateIso = "2026-11-28",
            invoiceDateIso = "2026-12-07"
        )!!

        // Exercise full Canvas rendering & multi-page pagination (28 projects spans >= 2 A4 pages)
        val renderedBitmaps = mutableListOf<Bitmap>()
        var finishedPages = 0
        val pageCount = InvoicePdfExporter.renderInvoiceToPages(
            invoice = invoice,
            startPage = { _, width, height ->
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                renderedBitmaps.add(bmp)
                Canvas(bmp)
            },
            finishPage = { finishedPages++ }
        )
        assertTrue("28 projects should paginate across at least 2 A4 pages", pageCount >= 2)
        assertEquals(pageCount, finishedPages)
        assertEquals(pageCount, renderedBitmaps.size)
        renderedBitmaps.forEach { it.recycle() }

        // Verify FileProvider allowlisted exports/ path and Share PDF intent content
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val suggestedName = InvoicePdfExporter.suggestedFileName(invoice)
        assertTrue(suggestedName.startsWith("SAMY-INV-20261207-"))
        assertTrue(suggestedName.endsWith(".pdf"))

        val pdfFile = File(exportsDir, suggestedName)
        pdfFile.writeBytes("%PDF-1.4\n%SAMYGRAPHER test\n".toByteArray(Charsets.US_ASCII))
        assertTrue(pdfFile.exists())

        val shareIntent = InvoicePdfExporter.buildSharePdfIntent(
            context = context,
            pdfFile = pdfFile,
            invoice = invoice,
            preferWhatsApp = false
        )
        assertEquals(Intent.ACTION_CHOOSER, shareIntent.action)
        val innerIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shareIntent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            shareIntent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        assertNotNull(innerIntent)
        assertEquals(Intent.ACTION_SEND, innerIntent!!.action)
        assertEquals("application/pdf", innerIntent.type)
        assertTrue((innerIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val shareText = innerIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue(shareText.contains("Total Completed Editing Work: ₹28,000"))
        assertFalse("Received/advance/remaining lines must not appear in invoice share summary", shareText.contains("Received", ignoreCase = true))
        assertFalse("Remaining balance must not appear in invoice share summary", shareText.contains("Remaining", ignoreCase = true))
        assertFalse("Shoot Advance must never appear in invoice share summary", shareText.contains("Shoot", ignoreCase = true))

        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            innerIntent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            innerIntent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        assertNotNull(streamUri)
        assertTrue(streamUri.toString().contains(".fileprovider"))
    }
}
