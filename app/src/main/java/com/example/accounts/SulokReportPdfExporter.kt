package com.example.accounts

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.TextPaint
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.example.data.*
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

enum class SulokReportType(
    val title: String,
    val shortLabel: String,
    val description: String
) {
    MONTHLY_EDITING(
        title = "Monthly Editing Report",
        shortLabel = "Monthly",
        description = "Month-wise editing work, payments, and closing advance or due"
    ),
    CUSTOM_DATE_RANGE(
        title = "Custom Date Range Report",
        shortLabel = "Custom Range",
        description = "Exact financial statement across any custom start and end dates"
    ),
    ALL_TIME_EDITING(
        title = "All-Time Editing Report",
        shortLabel = "All-Time",
        description = "Complete historical Sulok Editing Account summary, projects, and payments"
    ),
    PROJECT_WISE(
        title = "Project-Wise Report",
        shortLabel = "Project-Wise",
        description = "Detailed list of completed editing projects, work types, dates, and amounts"
    ),
    PAYMENT_HISTORY(
        title = "Payment History Report",
        shortLabel = "Payments",
        description = "Complete editing payment transactions with method, purpose, date, and notes"
    ),
    ADVANCE_BALANCE(
        title = "Advance Balance Report",
        shortLabel = "Advance Ledger",
        description = "Running advance ledger showing opening balance, credits, debits, and closing balance"
    )
}

@Immutable
data class AdvanceLedgerRow(
    val dateIso: String,
    val dateDisplay: String,
    val description: String,
    val typeLabel: String,
    val creditAmount: Double, // Editing payment received (+)
    val debitAmount: Double,  // Editing work completed (-)
    val runningAdvance: Double,
    val runningDue: Double
)

@Immutable
data class SulokReportData(
    val reportType: SulokReportType,
    val heading: String = "Sulok Editing Account",
    val studioName: String = "SAMYGRAPHER",
    val generatedTimestampDisplay: String,
    val dashboard: SulokAccountDashboardData,
    val ledgerRows: List<AdvanceLedgerRow>
) {
    val periodLabel: String get() = dashboard.period.label
    val periodSubtitle: String get() = dashboard.period.subtitle
    val paiseMile: Double get() = dashboard.paiseMile
    val editingKaamHua: Double get() = dashboard.editingKaamHua
    val advanceBachaHai: Double get() = dashboard.advanceBachaHai
    val paymentLenaHai: Double get() = dashboard.paymentLenaHai
}

/**
 * Generates clean, multi-page A4 PDF reports for all 6 Sulok Editing Account report types.
 * Uses Android's native [PdfDocument], zero-permission SAF saving, and [FileProvider] sharing.
 */
object SulokReportPdfExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val FOOTER_RESERVED = 42f
    private const val EXPORTS_DIR = "exports"

    private val colorOrange = Color.parseColor("#E85D04")
    private val colorOrangeSoft = Color.parseColor("#FFF4EC")
    private val colorOrangeBorder = Color.parseColor("#F7C5A8")
    private val colorDarkInk = Color.parseColor("#1A1715")
    private val colorSecondaryInk = Color.parseColor("#57534E")
    private val colorMutedInk = Color.parseColor("#78716C")
    private val colorBorder = Color.parseColor("#E5DED5")
    private val colorSoftRow = Color.parseColor("#FAF8F5")
    private val colorGreen = Color.parseColor("#15803D")
    private val colorGreenSoft = Color.parseColor("#ECFDF3")
    private val colorGreenBorder = Color.parseColor("#BBF7D0")
    private val colorTeal = Color.parseColor("#0F766E")
    private val colorTealSoft = Color.parseColor("#F0FDFA")
    private val colorTealBorder = Color.parseColor("#99F6E4")
    private val colorBlue = Color.parseColor("#1D4ED8")

    /**
     * Builds a unified [SulokReportData] model directly from [SulokEditingAccountsEngine]
     * so every PDF report figure matches the Sulok Editing Accounts dashboard & Firebase data identically.
     */
    fun buildReportData(
        reportType: SulokReportType,
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>,
        selection: SulokPeriodSelection,
        todayIso: String = KolkataTime.todayIso(),
        generatedTimestampDisplay: String = KolkataTime.nowDisplayTimestamp()
    ): SulokReportData {
        val effectiveSelection = if (reportType == SulokReportType.ALL_TIME_EDITING) {
            SulokPeriodSelection.AllTime
        } else {
            selection
        }
        val dashboard = SulokEditingAccountsEngine.computeDashboard(
            projects = projects,
            payments = payments,
            selection = effectiveSelection,
            todayIso = todayIso
        )
        val ledgerRows = buildRunningAdvanceLedger(dashboard)
        return SulokReportData(
            reportType = reportType,
            generatedTimestampDisplay = generatedTimestampDisplay,
            dashboard = dashboard,
            ledgerRows = ledgerRows
        )
    }

    /**
     * Builds a chronological running Advance Balance ledger starting from the exact Opening Balance
     * before the selected period, applying every payment (+) and completed editing project (-).
     */
    internal fun buildRunningAdvanceLedger(dashboard: SulokAccountDashboardData): List<AdvanceLedgerRow> {
        val rows = mutableListOf<AdvanceLedgerRow>()
        var runningNet = dashboard.openingNetBalance

        if (!dashboard.period.isAllTime && abs(runningNet) > 0.005) {
            val openAdv = if (runningNet > 0.0) FormatUtils.roundMoney(runningNet) else 0.0
            val openDue = if (runningNet < 0.0) FormatUtils.roundMoney(-runningNet) else 0.0
            rows.add(
                AdvanceLedgerRow(
                    dateIso = dashboard.period.startDateIso,
                    dateDisplay = FormatUtils.formatDateDisplay(dashboard.period.startDateIso),
                    description = "Opening Balance carried forward",
                    typeLabel = "Opening",
                    creditAmount = 0.0,
                    debitAmount = 0.0,
                    runningAdvance = openAdv,
                    runningDue = openDue
                )
            )
        }

        data class RawEvent(
            val dateIso: String,
            val orderPriority: Int, // 0 = payment credit, 1 = editing debit
            val description: String,
            val typeLabel: String,
            val credit: Double,
            val debit: Double
        )

        val events = mutableListOf<RawEvent>()
        dashboard.editingPayments.forEach { pay ->
            val meta = PaymentMetadataHelper.parseNote(pay.note)
            val desc = buildString {
                append(meta.purpose.label)
                if (meta.method != PaymentMethod.UNSPECIFIED) append(" (${meta.method.label})")
                if (meta.cleanNote.isNotBlank()) append(" — ${meta.cleanNote}")
            }
            val dateIso = ProjectFilterAndInvoice.effectivePaymentDateIso(pay)
            events.add(
                RawEvent(
                    dateIso = dateIso,
                    orderPriority = 0,
                    description = desc,
                    typeLabel = "Payment",
                    credit = FormatUtils.roundMoney(max(0.0, pay.amount)),
                    debit = 0.0
                )
            )
        }
        dashboard.completedProjects.forEach { proj ->
            val dateIso = ProjectFilterAndInvoice.effectiveDashboardDateIso(proj)
            val workType = SulokEditingAccountsEngine.resolveWorkTypeLabel(proj)
            val desc = buildString {
                append(proj.client.ifBlank { "Client" })
                append(" • ")
                append(proj.projectName.ifBlank { workType })
            }
            events.add(
                RawEvent(
                    dateIso = dateIso,
                    orderPriority = 1,
                    description = desc,
                    typeLabel = "Editing",
                    credit = 0.0,
                    debit = FormatUtils.roundMoney(max(0.0, proj.amount))
                )
            )
        }

        events.sortWith(compareBy<RawEvent> { it.dateIso }.thenBy { it.orderPriority })

        for (ev in events) {
            runningNet = FormatUtils.roundMoney(runningNet + ev.credit - ev.debit)
            val adv = if (runningNet > 0.0) runningNet else 0.0
            val due = if (runningNet < 0.0) FormatUtils.roundMoney(-runningNet) else 0.0
            rows.add(
                AdvanceLedgerRow(
                    dateIso = ev.dateIso,
                    dateDisplay = FormatUtils.formatDateDisplay(ev.dateIso),
                    description = ev.description,
                    typeLabel = ev.typeLabel,
                    creditAmount = ev.credit,
                    debitAmount = ev.debit,
                    runningAdvance = adv,
                    runningDue = due
                )
            )
        }
        return rows
    }

    fun suggestedFileName(report: SulokReportData): String {
        val typeSlug = report.reportType.name.lowercase(Locale.US)
        val periodSlug = report.periodLabel
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifBlank { "report" }
        return "Sulok_${typeSlug}_${periodSlug}.pdf"
    }

    fun generatePdfFile(context: Context, report: SulokReportData): File {
        val exportDir = File(context.cacheDir, EXPORTS_DIR).apply { mkdirs() }
        val outputFile = File(exportDir, suggestedFileName(report))

        val document = PdfDocument()
        try {
            var activePage: PdfDocument.Page? = null
            renderReportToPages(
                report = report,
                startPage = { pageNumber, width, height ->
                    val page = document.startPage(
                        PdfDocument.PageInfo.Builder(width, height, pageNumber).create()
                    )
                    activePage = page
                    page.canvas
                },
                finishPage = {
                    activePage?.let { document.finishPage(it) }
                    activePage = null
                }
            )
            FileOutputStream(outputFile).use { fos ->
                document.writeTo(fos)
                fos.flush()
            }
        } finally {
            document.close()
        }
        return outputFile
    }

    fun writePdfToUri(context: Context, pdfFile: File, targetUri: Uri): Result<Unit> = runCatching {
        require(pdfFile.exists() && pdfFile.length() > 0L) { "Generated PDF file is missing or empty." }
        val outputStream = context.contentResolver.openOutputStream(targetUri)
            ?: throw IllegalStateException("Selected destination could not be opened.")
        outputStream.use { out ->
            pdfFile.inputStream().use { input -> input.copyTo(out) }
            out.flush()
        }
    }

    fun buildSharePdfIntent(context: Context, pdfFile: File, report: SulokReportData): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val closingLine = if (report.paymentLenaHai > 0.005) {
            "Payment Lena Hai: ${FormatUtils.formatCurrency(report.paymentLenaHai)}"
        } else {
            "Advance Bacha Hai: ${FormatUtils.formatCurrency(report.advanceBachaHai)}"
        }
        val summaryText = buildString {
            append("${report.heading} – ${report.reportType.title}\n")
            append("Period: ${report.periodLabel} (${report.periodSubtitle})\n")
            append("Paise Mile: ${FormatUtils.formatCurrency(report.paiseMile)}\n")
            append("Editing Kaam Hua: ${FormatUtils.formatCurrency(report.editingKaamHua)}\n")
            append(closingLine)
        }
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${report.heading} - ${report.reportType.title} (${report.periodLabel})")
            putExtra(Intent.EXTRA_TEXT, summaryText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(baseIntent, "Share ${report.reportType.title} PDF").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    internal fun renderReportToPages(
        report: SulokReportData,
        startPage: (pageNumber: Int, width: Int, height: Int) -> Canvas,
        finishPage: (pageNumber: Int) -> Unit
    ): Int {
        var pageNumber = 1
        var canvas = startPage(pageNumber, PAGE_WIDTH, PAGE_HEIGHT)
        var y = drawHeader(canvas, report)
        y = drawSummaryPanel(canvas, report, y)

        fun ensureSpace(neededHeight: Float, onNewPage: (Canvas, Float) -> Float = { _, top -> top }): Float {
            if (y + neededHeight > PAGE_HEIGHT - FOOTER_RESERVED) {
                drawFooter(canvas, report, pageNumber)
                finishPage(pageNumber)
                pageNumber++
                canvas = startPage(pageNumber, PAGE_WIDTH, PAGE_HEIGHT)
                y = drawContinuationHeader(canvas, report, pageNumber)
                y = onNewPage(canvas, y)
            }
            return y
        }

        val includeProjects = report.reportType in setOf(
            SulokReportType.MONTHLY_EDITING,
            SulokReportType.CUSTOM_DATE_RANGE,
            SulokReportType.ALL_TIME_EDITING,
            SulokReportType.PROJECT_WISE
        )
        val includePayments = report.reportType in setOf(
            SulokReportType.MONTHLY_EDITING,
            SulokReportType.CUSTOM_DATE_RANGE,
            SulokReportType.ALL_TIME_EDITING,
            SulokReportType.PAYMENT_HISTORY
        )
        val includeLedger = report.reportType == SulokReportType.ADVANCE_BALANCE

        if (includeProjects) {
            y = ensureSpace(72f)
            y = drawSectionHeading(
                canvas,
                "COMPLETED EDITING PROJECTS",
                "${report.dashboard.completedProjectsCount} Projects",
                y
            )
            y = drawProjectsTableHeader(canvas, y)
            val projects = report.dashboard.completedProjects
            if (projects.isEmpty()) {
                y = drawEmptyTableRow(canvas, "No completed editing projects in the selected period.", y)
            } else {
                projects.forEachIndexed { idx, project ->
                    val rowH = 34f
                    y = ensureSpace(rowH) { c, topY -> drawProjectsTableHeader(c, topY) }
                    y = drawProjectRow(canvas, idx + 1, project, y, idx % 2 == 1)
                }
            }
            y += 16f
        }

        if (includePayments) {
            y = ensureSpace(72f)
            y = drawSectionHeading(
                canvas,
                "EDITING PAYMENT TRANSACTIONS",
                "${report.dashboard.editingPaymentsCount} Payments",
                y
            )
            y = drawPaymentsTableHeader(canvas, y)
            val payments = report.dashboard.editingPayments
            if (payments.isEmpty()) {
                y = drawEmptyTableRow(canvas, "No editing payments recorded in the selected period.", y)
            } else {
                payments.forEachIndexed { idx, payment ->
                    val rowH = 32f
                    y = ensureSpace(rowH) { c, topY -> drawPaymentsTableHeader(c, topY) }
                    y = drawPaymentRow(canvas, idx + 1, payment, y, idx % 2 == 1)
                }
            }
            y += 16f
        }

        if (includeLedger) {
            y = ensureSpace(72f)
            y = drawSectionHeading(
                canvas,
                "RUNNING ADVANCE BALANCE LEDGER",
                "${report.ledgerRows.size} Entries",
                y
            )
            y = drawLedgerTableHeader(canvas, y)
            if (report.ledgerRows.isEmpty()) {
                y = drawEmptyTableRow(canvas, "No ledger entries recorded in the selected period.", y)
            } else {
                report.ledgerRows.forEachIndexed { idx, row ->
                    val rowH = 32f
                    y = ensureSpace(rowH) { c, topY -> drawLedgerTableHeader(c, topY) }
                    y = drawLedgerRow(canvas, row, y, idx % 2 == 1)
                }
            }
        }

        drawFooter(canvas, report, pageNumber)
        finishPage(pageNumber)
        return pageNumber
    }

    private fun drawHeader(canvas: Canvas, report: SulokReportData): Float {
        var y = MARGIN
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colorOrange
        }
        canvas.drawRoundRect(RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 5f), 2.5f, 2.5f, accentPaint)
        y += 23f

        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tagPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorOrange
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 8.8f
        }

        canvas.drawText(report.heading, MARGIN, y, headingPaint)
        val badgeText = report.reportType.title.uppercase(Locale.ENGLISH)
        canvas.drawText(badgeText, PAGE_WIDTH - MARGIN - tagPaint.measureText(badgeText), y - 2f, tagPaint)

        y += 14f
        canvas.drawText("${report.studioName} • Editing Accounts Statement (Shoot Payments Excluded)", MARGIN, y, subPaint)
        val genText = "Generated: ${report.generatedTimestampDisplay}"
        canvas.drawText(genText, PAGE_WIDTH - MARGIN - subPaint.measureText(genText), y, subPaint)

        y += 14f
        val stripH = 44f
        val boxBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = colorSoftRow }
        val boxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.85f; color = colorBorder
        }
        val stripRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + stripH)
        canvas.drawRoundRect(stripRect, 8f, 8f, boxBg)
        canvas.drawRoundRect(stripRect, 8f, 8f, boxBorder)

        val lblPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorMutedInk
            textSize = 7.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 9.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        canvas.drawText("SELECTED PERIOD", MARGIN + 12f, y + 16f, lblPaint)
        val periodCombined = if (report.periodLabel == report.periodSubtitle) {
            report.periodLabel
        } else {
            "${report.periodLabel} (${report.periodSubtitle})"
        }
        canvas.drawText(ellipsizeText(periodCombined, valPaint, 290f), MARGIN + 12f, y + 32f, valPaint)

        canvas.drawText("COMPLETED PROJECTS", MARGIN + 322f, y + 16f, lblPaint)
        canvas.drawText("${report.dashboard.completedProjectsCount}", MARGIN + 322f, y + 32f, valPaint)

        canvas.drawText("EDITING PAYMENTS", MARGIN + 428f, y + 16f, lblPaint)
        canvas.drawText("${report.dashboard.editingPaymentsCount}", MARGIN + 428f, y + 32f, valPaint)

        return y + stripH + 14f
    }

    private fun drawSummaryPanel(canvas: Canvas, report: SulokReportData, startY: Float): Float {
        var y = startY
        val d = report.dashboard
        val gap = 10f
        val totalW = PAGE_WIDTH - (MARGIN * 2f)
        val cardW = (totalW - gap * 2f) / 3f
        val cardH = 56f

        // Tile 1: Paise Mile
        drawSummaryBox(
            canvas = canvas,
            rect = RectF(MARGIN, y, MARGIN + cardW, y + cardH),
            label = "Paise Mile (Received)",
            value = FormatUtils.formatCurrency(d.paiseMile),
            bgColor = colorGreenSoft,
            borderColor = colorGreenBorder,
            valueColor = colorGreen
        )

        // Tile 2: Editing Kaam Hua
        val x2 = MARGIN + cardW + gap
        drawSummaryBox(
            canvas = canvas,
            rect = RectF(x2, y, x2 + cardW, y + cardH),
            label = "Editing Kaam Hua",
            value = FormatUtils.formatCurrency(d.editingKaamHua),
            bgColor = colorOrangeSoft,
            borderColor = colorOrangeBorder,
            valueColor = colorOrange
        )

        // Tile 3: Closing Advance Bacha Hai OR Payment Lena Hai (never both positive)
        val x3 = x2 + cardW + gap
        val isDue = d.hasPaymentDue
        drawSummaryBox(
            canvas = canvas,
            rect = RectF(x3, y, x3 + cardW, y + cardH),
            label = if (isDue) "Payment Lena Hai (Due)" else "Advance Bacha Hai",
            value = FormatUtils.formatCurrency(if (isDue) d.paymentLenaHai else d.advanceBachaHai),
            bgColor = if (isDue) colorOrangeSoft else colorTealSoft,
            borderColor = if (isDue) colorOrangeBorder else colorTealBorder,
            valueColor = if (isDue) colorOrange else colorTeal
        )

        y += cardH + 10f

        // Opening Carry-Forward Strip for bounded periods
        if (!d.period.isAllTime && (d.openingAdvanceBalance > 0.005 || d.openingPaymentDue > 0.005)) {
            val stripH = 24f
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = colorSoftRow }
            val brd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 0.75f; color = colorBorder
            }
            val r = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + stripH)
            canvas.drawRoundRect(r, 6f, 6f, bg)
            canvas.drawRoundRect(r, 6f, 6f, brd)

            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorSecondaryInk
                textSize = 8.4f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val openingDesc = if (d.openingPaymentDue > 0.005) {
                "Opening Payment Due before ${FormatUtils.formatDateDisplay(d.period.startDateIso)}: ${FormatUtils.formatCurrency(d.openingPaymentDue)}"
            } else {
                "Opening Advance Balance before ${FormatUtils.formatDateDisplay(d.period.startDateIso)}: ${FormatUtils.formatCurrency(d.openingAdvanceBalance)}"
            }
            canvas.drawText(openingDesc, MARGIN + 10f, y + 15.5f, notePaint)
            y += stripH + 12f
        } else {
            y += 6f
        }

        return y
    }

    private fun drawSummaryBox(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        bgColor: Int,
        borderColor: Int,
        valueColor: Int
    ) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = bgColor }
        val brd = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.9f; color = borderColor
        }
        canvas.drawRoundRect(rect, 8f, 8f, bg)
        canvas.drawRoundRect(rect, 8f, 8f, brd)

        val lblPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = valueColor
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(ellipsizeText(label, lblPaint, rect.width() - 18f), rect.left + 10f, rect.top + 19f, lblPaint)
        canvas.drawText(ellipsizeText(value, valPaint, rect.width() - 18f), rect.left + 10f, rect.top + 41f, valPaint)
    }

    private fun drawSectionHeading(canvas: Canvas, title: String, rightText: String, startY: Float): Float {
        val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 8.6f
        }
        canvas.drawText(title, MARGIN, startY, hPaint)
        canvas.drawText(rightText, PAGE_WIDTH - MARGIN - rPaint.measureText(rightText), startY, rPaint)
        return startY + 9f
    }

    private fun drawProjectsTableHeader(canvas: Canvas, topY: Float): Float {
        val h = 24f
        drawTableHeaderBox(canvas, topY, h)
        val tp = tableHeaderTextPaint()
        val base = topY + 15.5f
        canvas.drawText("#", MARGIN + 7f, base, tp)
        canvas.drawText("Project & Client", MARGIN + 24f, base, tp)
        canvas.drawText("Work Type", MARGIN + 218f, base, tp)
        canvas.drawText("Date", MARGIN + 318f, base, tp)
        canvas.drawText("Status", MARGIN + 382f, base, tp)
        val amt = "Amount"
        canvas.drawText(amt, PAGE_WIDTH - MARGIN - 8f - tp.measureText(amt), base, tp)
        return topY + h
    }

    private fun drawProjectRow(canvas: Canvas, index: Int, project: TrackerProject, topY: Float, shaded: Boolean): Float {
        val h = 34f
        drawRowBox(canvas, topY, h, shaded)
        val numP = rowSubPaint()
        val boldP = rowBoldPaint()
        val subP = rowSubPaint()

        canvas.drawText(index.toString(), MARGIN + 7f, topY + 15f, numP)
        val title = ellipsizeText(project.projectName.ifBlank { "Editing Project" }, boldP, 186f)
        val client = ellipsizeText(project.client.ifBlank { "—" }, subP, 186f)
        canvas.drawText(title, MARGIN + 24f, topY + 14f, boldP)
        canvas.drawText(client, MARGIN + 24f, topY + 26.5f, subP)

        val wt = ellipsizeText(SulokEditingAccountsEngine.resolveWorkTypeLabel(project), subP, 92f)
        canvas.drawText(wt, MARGIN + 218f, topY + 19f, subP)

        val dateIso = ProjectFilterAndInvoice.effectiveDashboardDateIso(project)
        canvas.drawText(FormatUtils.formatDateDisplay(dateIso), MARGIN + 318f, topY + 19f, subP)

        val st = ellipsizeText(project.stageEnum().label, subP, 68f)
        canvas.drawText(st, MARGIN + 382f, topY + 19f, subP)

        val amt = FormatUtils.formatCurrency(project.amount)
        canvas.drawText(amt, PAGE_WIDTH - MARGIN - 8f - boldP.measureText(amt), topY + 19f, boldP)
        return topY + h
    }

    private fun drawPaymentsTableHeader(canvas: Canvas, topY: Float): Float {
        val h = 24f
        drawTableHeaderBox(canvas, topY, h)
        val tp = tableHeaderTextPaint()
        val base = topY + 15.5f
        canvas.drawText("#", MARGIN + 7f, base, tp)
        canvas.drawText("Date", MARGIN + 24f, base, tp)
        canvas.drawText("Purpose & Method", MARGIN + 98f, base, tp)
        canvas.drawText("Note", MARGIN + 272f, base, tp)
        val amt = "Amount"
        canvas.drawText(amt, PAGE_WIDTH - MARGIN - 8f - tp.measureText(amt), base, tp)
        return topY + h
    }

    private fun drawPaymentRow(canvas: Canvas, index: Int, payment: TrackerPayment, topY: Float, shaded: Boolean): Float {
        val h = 32f
        drawRowBox(canvas, topY, h, shaded)
        val boldP = rowBoldPaint()
        val subP = rowSubPaint()
        val greenP = rowBoldPaint().apply { color = colorGreen }

        val meta = PaymentMetadataHelper.parseNote(payment.note)
        val dateIso = ProjectFilterAndInvoice.effectivePaymentDateIso(payment)

        canvas.drawText(index.toString(), MARGIN + 7f, topY + 19f, subP)
        canvas.drawText(FormatUtils.formatDateDisplay(dateIso), MARGIN + 24f, topY + 19f, boldP)

        val purposeText = ellipsizeText(meta.purpose.label, boldP, 166f)
        val methodText = ellipsizeText(meta.method.label, subP, 166f)
        canvas.drawText(purposeText, MARGIN + 98f, topY + 14f, boldP)
        canvas.drawText(methodText, MARGIN + 98f, topY + 25.5f, subP)

        val noteText = ellipsizeText(meta.cleanNote.ifBlank { "—" }, subP, 168f)
        canvas.drawText(noteText, MARGIN + 272f, topY + 19f, subP)

        val amt = FormatUtils.formatCurrency(payment.amount)
        canvas.drawText(amt, PAGE_WIDTH - MARGIN - 8f - greenP.measureText(amt), topY + 19f, greenP)
        return topY + h
    }

    private fun drawLedgerTableHeader(canvas: Canvas, topY: Float): Float {
        val h = 24f
        drawTableHeaderBox(canvas, topY, h)
        val tp = tableHeaderTextPaint()
        val base = topY + 15.5f
        canvas.drawText("Date", MARGIN + 8f, base, tp)
        canvas.drawText("Particulars", MARGIN + 76f, base, tp)
        val cr = "Paise (+)"
        canvas.drawText(cr, MARGIN + 332f - tp.measureText(cr), base, tp)
        val dr = "Work (-)"
        canvas.drawText(dr, MARGIN + 412f - tp.measureText(dr), base, tp)
        val bal = "Balance"
        canvas.drawText(bal, PAGE_WIDTH - MARGIN - 8f - tp.measureText(bal), base, tp)
        return topY + h
    }

    private fun drawLedgerRow(canvas: Canvas, row: AdvanceLedgerRow, topY: Float, shaded: Boolean): Float {
        val h = 32f
        drawRowBox(canvas, topY, h, shaded)
        val boldP = rowBoldPaint()
        val subP = rowSubPaint()
        val crP = rowBoldPaint().apply { color = colorGreen }
        val drP = rowBoldPaint().apply { color = colorOrange }
        val balP = rowBoldPaint().apply {
            color = if (row.runningDue > 0.005) colorOrange else colorTeal
        }

        canvas.drawText(row.dateDisplay, MARGIN + 8f, topY + 19f, subP)
        canvas.drawText(ellipsizeText(row.description, boldP, 184f), MARGIN + 76f, topY + 14.5f, boldP)
        canvas.drawText(row.typeLabel, MARGIN + 76f, topY + 25.5f, subP)

        val crText = if (row.creditAmount > 0.005) FormatUtils.formatCurrency(row.creditAmount) else "—"
        canvas.drawText(crText, MARGIN + 332f - crP.measureText(crText), topY + 19f, if (row.creditAmount > 0.005) crP else subP)

        val drText = if (row.debitAmount > 0.005) FormatUtils.formatCurrency(row.debitAmount) else "—"
        canvas.drawText(drText, MARGIN + 412f - drP.measureText(drText), topY + 19f, if (row.debitAmount > 0.005) drP else subP)

        val balText = if (row.runningDue > 0.005) {
            "Due ${FormatUtils.formatCurrency(row.runningDue)}"
        } else {
            "Adv ${FormatUtils.formatCurrency(row.runningAdvance)}"
        }
        canvas.drawText(balText, PAGE_WIDTH - MARGIN - 8f - balP.measureText(balText), topY + 19f, balP)
        return topY + h
    }

    private fun drawEmptyTableRow(canvas: Canvas, message: String, topY: Float): Float {
        val h = 34f
        drawRowBox(canvas, topY, h, shaded = false)
        canvas.drawText(message, MARGIN + 12f, topY + 20f, rowSubPaint())
        return topY + h
    }

    private fun drawTableHeaderBox(canvas: Canvas, topY: Float, height: Float) {
        val bg = Paint().apply { style = Paint.Style.FILL; color = colorOrangeSoft }
        val brd = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.85f; color = colorOrangeBorder }
        canvas.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + height, bg)
        canvas.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + height, brd)
    }

    private fun drawRowBox(canvas: Canvas, topY: Float, height: Float, shaded: Boolean) {
        if (shaded) {
            val fill = Paint().apply { style = Paint.Style.FILL; color = colorSoftRow }
            canvas.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + height, fill)
        }
        val brd = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.65f; color = colorBorder }
        canvas.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + height, brd)
    }

    private fun drawContinuationHeader(canvas: Canvas, report: SulokReportData, pageNumber: Int): Float {
        val y = MARGIN + 12f
        val boldP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = colorSecondaryInk; textSize = 8.6f }
        canvas.drawText("${report.heading} — ${report.reportType.title} (${report.periodLabel})", MARGIN, y, boldP)
        val pg = "Page $pageNumber"
        canvas.drawText(pg, PAGE_WIDTH - MARGIN - subP.measureText(pg), y, subP)
        return y + 14f
    }

    private fun drawFooter(canvas: Canvas, report: SulokReportData, pageNumber: Int) {
        val footerY = PAGE_HEIGHT - 18f
        val lineP = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.7f; color = colorBorder }
        val textP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = colorMutedInk; textSize = 7.8f }
        canvas.drawLine(MARGIN, footerY - 11f, PAGE_WIDTH - MARGIN, footerY - 11f, lineP)
        canvas.drawText(
            "${report.studioName} • ${report.heading} • ${report.periodLabel}",
            MARGIN,
            footerY,
            textP
        )
        val pg = "Page $pageNumber"
        canvas.drawText(pg, PAGE_WIDTH - MARGIN - textP.measureText(pg), footerY, textP)
    }

    private fun tableHeaderTextPaint(): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorDarkInk
        textSize = 8.4f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private fun rowBoldPaint(): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorDarkInk
        textSize = 8.8f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private fun rowSubPaint(): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorSecondaryInk
        textSize = 8f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

    private fun ellipsizeText(text: String, paint: TextPaint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "..."
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return text.substring(0, end) + ellipsis
    }
}
