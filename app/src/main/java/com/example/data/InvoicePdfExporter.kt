package com.example.data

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
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Generates clean, employer-ready A4 PDF Payment Statements / Invoices using Android's native
 * [PdfDocument] and provides zero-permission Save (SAF) and Share (FileProvider / WhatsApp) helpers.
 */
object InvoicePdfExporter {

    private const val PAGE_WIDTH = 595 // Standard A4 width in PostScript points (72 dpi)
    private const val PAGE_HEIGHT = 842 // Standard A4 height in PostScript points (72 dpi)
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2f)
    private const val FOOTER_RESERVED = 44f
    private const val EXPORTS_DIR = "exports"
    private const val WHATSAPP_PACKAGE = "com.whatsapp"
    private const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"

    // Clean, professional statement palette matching SAMYGRAPHER
    private val colorPrimaryOrange = Color.parseColor("#E85D04")
    private val colorOrangeSoft = Color.parseColor("#FFF4EC")
    private val colorOrangeBorder = Color.parseColor("#F7C5A8")
    private val colorDarkInk = Color.parseColor("#1A1715")
    private val colorSecondaryInk = Color.parseColor("#57534E")
    private val colorMutedInk = Color.parseColor("#78716C")
    private val colorBorder = Color.parseColor("#E5DED5")
    private val colorSoftRow = Color.parseColor("#FAF8F5")
    private val colorCardWhite = Color.parseColor("#FFFFFF")
    private val colorGreen = Color.parseColor("#15803D")
    private val colorGreenSoft = Color.parseColor("#ECFDF3")
    private val colorGreenBorder = Color.parseColor("#BBF7D0")
    private val colorTeal = Color.parseColor("#0F766E")
    private val colorTealSoft = Color.parseColor("#F0FDFA")

    fun suggestedFileName(invoice: InvoiceData): String {
        val safeInv = invoice.invoiceNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return "${safeInv}.pdf"
    }

    /**
     * Generates a client-ready multi-page A4 PDF statement inside `cacheDir/exports/`
     * (configured in `res/xml/file_paths.xml` for secure FileProvider sharing).
     */
    fun generatePdfFile(context: Context, invoice: InvoiceData): File {
        val exportDir = File(context.cacheDir, EXPORTS_DIR).apply { mkdirs() }
        val outputFile = File(exportDir, suggestedFileName(invoice))

        val document = PdfDocument()
        try {
            var activePage: PdfDocument.Page? = null
            renderInvoiceToPages(
                invoice = invoice,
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

    /**
     * Renders the payment statement across one or more A4 pages:
     * 1. Statement Header (Studio name, Invoice #, Invoice Date, Selected Date Range, Client)
     * 2. Payment Summary (ONLY the 4 exact financial figures)
     * 3. Completed Projects Table below the summary (Project name, Client name, Date, Work description, Status, Amount)
     */
    internal fun renderInvoiceToPages(
        invoice: InvoiceData,
        startPage: (pageNumber: Int, width: Int, height: Int) -> Canvas,
        finishPage: (pageNumber: Int) -> Unit
    ): Int {
        var pageNumber = 1
        var canvas = startPage(pageNumber, PAGE_WIDTH, PAGE_HEIGHT)

        // 1. Header & Metadata
        var y = drawFirstPageHeader(canvas, invoice)

        // 2. Single Financial Total: Total Completed Work (Edited + Closed)
        y = drawSingleCompletedWorkTotal(canvas, invoice, y)

        // 3. Completed Projects Section below the total
        y = drawProjectsSectionHeading(canvas, invoice, y)
        y = drawTableHeader(canvas, y)

        val rowNumPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowBoldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 9.6f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val rowClientPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 8.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowDetailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 8.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowDatePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 8.6f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowFillPaint = Paint().apply {
            style = Paint.Style.FILL
            color = colorSoftRow
        }
        val borderPaint = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.75f
            color = colorBorder
        }
        val statusBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val statusTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 7.4f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        // Column layout across CONTENT_WIDTH = 523pt
        val colNoX = MARGIN + 8f
        val colProjectX = MARGIN + 26f
        val colProjectMaxW = 216f
        val colDateX = MARGIN + 250f
        val colStatusX = MARGIN + 324f
        val colStatusMaxW = 114f
        val colAmountRightX = PAGE_WIDTH - MARGIN - 10f

        if (invoice.items.isEmpty()) {
            val emptyH = 42f
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + emptyH, borderPaint)
            canvas.drawText(
                "No completed editing projects found in the selected date range.",
                MARGIN + 12f,
                y + 25f,
                rowDetailPaint
            )
            y += emptyH
        } else {
            for ((idx, item) in invoice.items.withIndex()) {
                val titleLines = wrapText(item.projectName, rowBoldPaint, colProjectMaxW)
                val clientText = ellipsizeText("Client: ${item.clientName}", rowClientPaint, colProjectMaxW)
                val detailLines = wrapText(item.workDetails, rowDetailPaint, colProjectMaxW)

                val textBlockHeight =
                    (titleLines.size * 12.2f) +
                        11.5f + // client line
                        (detailLines.size * 10.8f) +
                        14f
                val rowHeight = maxOf(42f, textBlockHeight)

                if (y + rowHeight > PAGE_HEIGHT - FOOTER_RESERVED) {
                    drawFooter(canvas, invoice, pageNumber)
                    finishPage(pageNumber)
                    pageNumber++
                    canvas = startPage(pageNumber, PAGE_WIDTH, PAGE_HEIGHT)
                    y = drawContinuationHeader(canvas, invoice, pageNumber)
                    y = drawTableHeader(canvas, y)
                }

                if (idx % 2 == 1) {
                    canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + rowHeight, rowFillPaint)
                }
                canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + rowHeight, borderPaint)

                // Serial number
                canvas.drawText(item.index.toString(), colNoX, y + 16f, rowNumPaint)

                // Project name + Client name + Work description
                var textY = y + 15f
                for (line in titleLines) {
                    canvas.drawText(line, colProjectX, textY, rowBoldPaint)
                    textY += 12.2f
                }
                canvas.drawText(clientText, colProjectX, textY, rowClientPaint)
                textY += 11.5f
                for (line in detailLines) {
                    canvas.drawText(line, colProjectX, textY, rowDetailPaint)
                    textY += 10.8f
                }

                // Project date
                canvas.drawText(item.projectDateDisplay, colDateX, y + 16f, rowDatePaint)

                // Project status pill across all five completed workflow sections
                val (pillBgColor, pillFgColor) = when (item.projectStatus) {
                    "Closed" -> colorGreenSoft to colorGreen
                    "Edited" -> colorTealSoft to colorTeal
                    "Client Ko Bheja" -> Color.parseColor("#DBEAFE") to Color.parseColor("#1D4ED8")
                    "Client Changes Given" -> Color.parseColor("#FEE2E2") to Color.parseColor("#B91C1C")
                    "Changes Ho Gaye" -> Color.parseColor("#EDE9FE") to Color.parseColor("#6D28D9")
                    else -> colorTealSoft to colorTeal
                }
                statusBgPaint.color = pillBgColor
                statusTextPaint.color = pillFgColor
                val pillLabel = ellipsizeText(item.projectStatus, statusTextPaint, colStatusMaxW - 12f)
                val pillW = minOf(colStatusMaxW, maxOf(46f, statusTextPaint.measureText(pillLabel) + 12f))
                val pillRect = RectF(colStatusX, y + 6f, colStatusX + pillW, y + 21f)
                canvas.drawRoundRect(pillRect, 7.5f, 7.5f, statusBgPaint)
                val pillTextX = colStatusX + (pillW - statusTextPaint.measureText(pillLabel)) / 2f
                canvas.drawText(pillLabel, pillTextX, y + 15.8f, statusTextPaint)

                // Project amount (right-aligned)
                val amtText = FormatUtils.formatCurrency(item.amount)
                val amtWidth = rowBoldPaint.measureText(amtText)
                canvas.drawText(amtText, colAmountRightX - amtWidth, y + 16f, rowBoldPaint)

                y += rowHeight
            }
        }

        drawFooter(canvas, invoice, pageNumber)
        finishPage(pageNumber)
        return pageNumber
    }

    /**
     * Copies a generated PDF into a user-selected SAF [targetUri] (zero storage permissions needed).
     */
    fun writePdfToUri(context: Context, pdfFile: File, targetUri: Uri): Result<Unit> = runCatching {
        require(pdfFile.exists() && pdfFile.length() > 0L) { "Invoice PDF file is missing or empty." }
        val outputStream = context.contentResolver.openOutputStream(targetUri)
            ?: throw IllegalStateException("Selected destination could not be opened.")
        outputStream.use { out ->
            pdfFile.inputStream().use { input ->
                input.copyTo(out)
            }
            out.flush()
        }
    }

    /**
     * Builds a secure [Intent.ACTION_SEND] for sharing the PDF statement via WhatsApp or any share target
     * using the app's configured [FileProvider] authority.
     */
    fun buildSharePdfIntent(
        context: Context,
        pdfFile: File,
        invoice: InvoiceData,
        preferWhatsApp: Boolean = false
    ): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val summaryText = buildString {
            append("${invoice.studioName} – Invoice\n")
            append("Invoice #: ${invoice.invoiceNumber}\n")
            append("Invoice Date: ${invoice.invoiceDateDisplay}\n")
            append("Period: ${invoice.startDateDisplay} – ${invoice.endDateDisplay}\n")
            append("Completed Projects: ${invoice.totalProjectsCount}\n\n")
            append("Total Completed Editing Work: ${FormatUtils.formatCurrency(invoice.totalCompletedWork)}")
        }

        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${invoice.studioName} Payment Statement ${invoice.invoiceNumber}")
            putExtra(Intent.EXTRA_TEXT, summaryText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        if (preferWhatsApp) {
            val pm = context.packageManager
            val waPkg = listOf(WHATSAPP_PACKAGE, WHATSAPP_BUSINESS_PACKAGE).firstOrNull { pkg ->
                val testIntent = Intent(baseIntent).setPackage(pkg)
                testIntent.resolveActivity(pm) != null
            }
            if (waPkg != null) {
                baseIntent.setPackage(waPkg)
                return baseIntent
            }
        }

        return Intent.createChooser(baseIntent, "Share SAMYGRAPHER Invoice PDF").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun drawFirstPageHeader(canvas: Canvas, invoice: InvoiceData): Float {
        var y = MARGIN

        // Top brand accent bar
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colorPrimaryOrange
        }
        canvas.drawRoundRect(
            RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 5f),
            2.5f,
            2.5f,
            accentPaint
        )
        y += 24f

        val studioPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 21f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tagPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimaryOrange
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 9.2f
        }
        val boldSmallPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 9.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        // Studio Title (Left) & PAYMENT STATEMENT (Right)
        canvas.drawText(invoice.studioName, MARGIN, y, studioPaint)
        val invWord = "PAYMENT STATEMENT"
        canvas.drawText(invWord, PAGE_WIDTH - MARGIN - tagPaint.measureText(invWord), y - 2f, tagPaint)

        y += 14f
        canvas.drawText("Work & Payment Invoice", MARGIN, y, subPaint)
        val invNoText = "Invoice #: ${invoice.invoiceNumber}"
        canvas.drawText(invNoText, PAGE_WIDTH - MARGIN - boldSmallPaint.measureText(invNoText), y, boldSmallPaint)

        y += 13f
        val invDateText = "Invoice Date: ${invoice.invoiceDateDisplay}"
        canvas.drawText(invDateText, PAGE_WIDTH - MARGIN - subPaint.measureText(invDateText), y, subPaint)

        y += 16f

        // Statement Metadata Strip
        val stripH = 48f
        val boxBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colorSoftRow
        }
        val boxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
            color = colorBorder
        }
        val stripRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + stripH)
        canvas.drawRoundRect(stripRect, 8f, 8f, boxBg)
        canvas.drawRoundRect(stripRect, 8f, 8f, boxBorder)

        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorMutedInk
            textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val valPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val col1X = MARGIN + 12f
        val col2X = MARGIN + 206f
        val col3X = MARGIN + 412f

        canvas.drawText("SELECTED DATE RANGE", col1X, y + 17f, labelPaint)
        canvas.drawText("${invoice.startDateDisplay} – ${invoice.endDateDisplay}", col1X, y + 34f, valPaint)

        canvas.drawText("CLIENT / EMPLOYER", col2X, y + 17f, labelPaint)
        val clippedClient = ellipsizeText(invoice.clientName, valPaint, 192f)
        canvas.drawText(clippedClient, col2X, y + 34f, valPaint)

        canvas.drawText("COMPLETED PROJECTS", col3X, y + 17f, labelPaint)
        canvas.drawText("${invoice.totalProjectsCount} Projects", col3X, y + 34f, valPaint)

        return y + stripH + 18f
    }

    private fun drawSingleCompletedWorkTotal(canvas: Canvas, invoice: InvoiceData, startY: Float): Float {
        val leftX = MARGIN
        val rightX = PAGE_WIDTH - MARGIN
        val boxH = 54f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colorOrangeSoft
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = colorOrangeBorder
        }
        val rect = RectF(leftX, startY, rightX, startY + boxH)
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(rect, 8f, 8f, borderPaint)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 11.2f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 8.4f
        }
        val amountPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimaryOrange
            textSize = 16.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val completedSub = "${invoice.totalProjectsCount} completed project${if (invoice.totalProjectsCount == 1) "" else "s"}"
        canvas.drawText("Total Completed Editing Work", leftX + 14f, startY + 22f, titlePaint)
        canvas.drawText(completedSub, leftX + 14f, startY + 37f, subPaint)

        val amtText = FormatUtils.formatCurrency(invoice.totalCompletedWork)
        val amtBaseline = startY + (boxH / 2f) + (amountPaint.textSize * 0.35f)
        canvas.drawText(amtText, rightX - 14f - amountPaint.measureText(amtText), amtBaseline, amountPaint)

        return startY + boxH + 20f
    }

    private fun drawProjectsSectionHeading(canvas: Canvas, invoice: InvoiceData, startY: Float): Float {
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val countPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText("COMPLETED EDITING PROJECTS", MARGIN, startY, headingPaint)
        val countText = "${invoice.totalProjectsCount} Project${if (invoice.totalProjectsCount == 1) "" else "s"}"
        canvas.drawText(countText, PAGE_WIDTH - MARGIN - countPaint.measureText(countText), startY, countPaint)
        return startY + 10f
    }

    private fun drawContinuationHeader(canvas: Canvas, invoice: InvoiceData, pageNumber: Int): Float {
        val y = MARGIN + 12f
        val boldPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorSecondaryInk
            textSize = 9f
        }
        canvas.drawText("${invoice.studioName} — Invoice (${invoice.invoiceNumber})", MARGIN, y, boldPaint)
        val pgText = "Page $pageNumber"
        canvas.drawText(pgText, PAGE_WIDTH - MARGIN - subPaint.measureText(pgText), y, subPaint)
        return y + 14f
    }

    private fun drawTableHeader(canvas: Canvas, topY: Float): Float {
        val headerH = 26f
        val bgPaint = Paint().apply {
            style = Paint.Style.FILL
            color = colorOrangeSoft
        }
        val borderPaint = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
            color = colorOrangeBorder
        }
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorDarkInk
            textSize = 8.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        canvas.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + headerH, bgPaint)
        canvas.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + headerH, borderPaint)

        val baseline = topY + 16.5f
        canvas.drawText("#", MARGIN + 8f, baseline, textPaint)
        canvas.drawText("Project, Client & Work Description", MARGIN + 26f, baseline, textPaint)
        canvas.drawText("Date", MARGIN + 250f, baseline, textPaint)
        canvas.drawText("Status", MARGIN + 324f, baseline, textPaint)
        val amtHdr = "Amount"
        canvas.drawText(amtHdr, PAGE_WIDTH - MARGIN - 10f - textPaint.measureText(amtHdr), baseline, textPaint)

        return topY + headerH
    }

    private fun drawFooter(canvas: Canvas, invoice: InvoiceData, pageNumber: Int) {
        val footerY = PAGE_HEIGHT - 20f
        val linePaint = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
            color = colorBorder
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorMutedInk
            textSize = 8f
        }
        canvas.drawLine(MARGIN, footerY - 12f, PAGE_WIDTH - MARGIN, footerY - 12f, linePaint)
        canvas.drawText(
            "${invoice.studioName} • ${invoice.invoiceNumber} • Invoice Date: ${invoice.invoiceDateDisplay}",
            MARGIN,
            footerY,
            footerPaint
        )
        val pg = "Page $pageNumber"
        canvas.drawText(pg, PAGE_WIDTH - MARGIN - footerPaint.measureText(pg), footerY, footerPaint)
    }

    private fun wrapText(text: String, paint: TextPaint, maxWidth: Float): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return listOf(ProjectFilterAndInvoice.NOT_AVAILABLE)
        val words = clean.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = StringBuilder()

        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) {
                    lines.add(current.toString())
                }
                if (paint.measureText(word) <= maxWidth) {
                    current = StringBuilder(word)
                } else {
                    lines.add(ellipsizeText(word, paint, maxWidth))
                    current = StringBuilder()
                }
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return if (lines.isEmpty()) listOf(ProjectFilterAndInvoice.NOT_AVAILABLE) else lines.take(4)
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
