package com.example.ui.screens

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.*
import com.example.ui.components.StatusTag
import com.example.ui.theme.TrackerColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun InvoiceDialog(
    projects: List<TrackerProject>,
    shoots: List<TrackerShoot>,
    payments: List<TrackerPayment>,
    dashboard: DashboardMetrics,
    startDateIso: String,
    endDateIso: String,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedClientFilter by remember(startDateIso, endDateIso) { mutableStateOf<String?>(null) }
    var isExporting by remember { mutableStateOf(false) }
    var pendingSaveFile by remember { mutableStateOf<File?>(null) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }

    val invoice = remember(projects, shoots, payments, dashboard, startDateIso, endDateIso, selectedClientFilter) {
        ProjectFilterAndInvoice.buildInvoiceData(
            projects = projects,
            payments = payments,
            startDateIso = startDateIso,
            endDateIso = endDateIso,
            clientFilter = selectedClientFilter,
            shoots = shoots,
            dashboard = dashboard
        )
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { targetUri ->
        val fileToCopy = pendingSaveFile
        pendingSaveFile = null
        if (targetUri == null || fileToCopy == null) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            isExporting = true
            val result = withContext(Dispatchers.IO) {
                InvoicePdfExporter.writePdfToUri(context, fileToCopy, targetUri)
            }
            isExporting = false
            result.onSuccess {
                val msg = "Invoice PDF saved successfully."
                statusFeedback = msg
                onShowMessage(msg)
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Failed to save invoice PDF."
                statusFeedback = msg
                onShowMessage(msg)
            }
        }
    }

    fun exportAndSavePdf(currentInvoice: InvoiceData) {
        if (isExporting) return
        scope.launch {
            isExporting = true
            statusFeedback = null
            val genResult = withContext(Dispatchers.IO) {
                runCatching { InvoicePdfExporter.generatePdfFile(context, currentInvoice) }
            }
            isExporting = false
            genResult.onSuccess { pdfFile ->
                pendingSaveFile = pdfFile
                createPdfLauncher.launch(InvoicePdfExporter.suggestedFileName(currentInvoice))
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Unable to generate PDF."
                statusFeedback = msg
                onShowMessage(msg)
            }
        }
    }

    fun exportAndSharePdf(currentInvoice: InvoiceData, preferWhatsApp: Boolean) {
        if (isExporting) return
        scope.launch {
            isExporting = true
            statusFeedback = null
            val genResult = withContext(Dispatchers.IO) {
                runCatching { InvoicePdfExporter.generatePdfFile(context, currentInvoice) }
            }
            isExporting = false
            genResult.onSuccess { pdfFile ->
                try {
                    val shareIntent = InvoicePdfExporter.buildSharePdfIntent(
                        context = context,
                        pdfFile = pdfFile,
                        invoice = currentInvoice,
                        preferWhatsApp = preferWhatsApp
                    )
                    context.startActivity(shareIntent)
                    statusFeedback = if (preferWhatsApp) {
                        "Opened WhatsApp / Share."
                    } else {
                        "Opened share options."
                    }
                } catch (_: ActivityNotFoundException) {
                    val msg = "No app found to share the PDF."
                    statusFeedback = msg
                    onShowMessage(msg)
                } catch (err: Exception) {
                    val msg = err.localizedMessage ?: "Unable to share PDF."
                    statusFeedback = msg
                    onShowMessage(msg)
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Unable to generate PDF."
                statusFeedback = msg
                onShowMessage(msg)
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 620.dp)
                .padding(horizontal = 12.dp, vertical = 18.dp)
                .testTag("invoice_preview_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder),
            tonalElevation = 2.dp
        ) {
            if (invoice == null) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Invalid Date Range",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.inkPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Please select a valid Start Date and End Date to generate the payment statement.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkSecondary
                    )
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.End)
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Close")
                    }
                }
                return@Surface
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 780.dp)
            ) {
                // Brand Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.orangeSoftBg)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.orangePrimary.copy(alpha = 0.14f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = "Payment Statement",
                                tint = c.orangePrimary,
                                modifier = Modifier
                                    .padding(8.dp)
                                    .size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = invoice.studioName,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.6.sp
                                ),
                                color = c.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Payment Statement / Invoice",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = c.inkSecondary
                            )
                        }
                    }

                    IconButton(
                        onClick = { if (!isExporting) onDismiss() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("invoice_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close invoice preview",
                            tint = c.inkPrimary
                        )
                    }
                }

                HorizontalDivider(color = c.cardBorder)

                // Scrollable Statement Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Optional Client Filter when multiple clients exist in range
                    if (invoice.availableClientsInRange.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Filter by Client",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.inkSecondary,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedClientFilter == null,
                                    onClick = { selectedClientFilter = null },
                                    label = { Text("All Clients (${invoice.availableClientsInRange.size})") },
                                    modifier = Modifier.testTag("invoice_client_all")
                                )
                                invoice.availableClientsInRange.forEach { clientName ->
                                    FilterChip(
                                        selected = selectedClientFilter.equals(clientName, ignoreCase = true),
                                        onClick = { selectedClientFilter = clientName },
                                        label = { Text(clientName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                            }
                        }
                    }

                    // 1. Clean Statement Metadata Card (Date Range, Invoice Date, Client, Invoice #)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = c.surfaceSoft,
                        border = BorderStroke(1.dp, c.cardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "SELECTED DATE RANGE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.inkMuted,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${invoice.startDateDisplay} – ${invoice.endDateDisplay}",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = c.inkPrimary
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "INVOICE DATE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.inkMuted,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = invoice.invoiceDateDisplay,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.inkPrimary,
                                        textAlign = TextAlign.End
                                    )
                                }
                            }

                            HorizontalDivider(color = c.cardBorder)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "CLIENT / EMPLOYER",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.inkMuted,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = invoice.clientName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.inkPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "INVOICE #",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.inkMuted,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = invoice.invoiceNumber,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = c.inkSecondary,
                                        textAlign = TextAlign.End
                                    )
                                }
                            }
                        }
                    }

                    // 2. SINGLE TOTAL AMOUNT — Total Completed Editing Work
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = c.orangeSoftBg,
                        border = BorderStroke(1.dp, c.orangePrimary.copy(alpha = 0.35f))
                    ) {
                        StatementSummaryRow(
                            label = "Total Completed Editing Work",
                            subtitle = "${invoice.totalProjectsCount} completed project${if (invoice.totalProjectsCount == 1) "" else "s"}",
                            amount = FormatUtils.formatCurrency(invoice.totalCompletedWork),
                            amountColor = c.orangePrimary,
                            containerColor = Color.Transparent,
                            emphasize = true,
                            modifier = Modifier.testTag("invoice_total_completed_work")
                        )
                    }

                    // 3. COMPLETED PROJECTS LIST (BELOW THE TOTAL)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Completed Editing Projects",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                color = c.inkPrimary
                            )
                            StatusTag(
                                label = "${invoice.totalProjectsCount} Project${if (invoice.totalProjectsCount == 1) "" else "s"}",
                                backgroundColor = c.orangeSoftBg,
                                textColor = c.orangePrimary
                            )
                        }

                        if (invoice.items.isEmpty()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = c.surfaceSoft,
                                border = BorderStroke(1.dp, c.cardBorder)
                            ) {
                                Text(
                                    text = "No completed editing projects found in the selected date range.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = c.inkSecondary,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = c.cardSurface,
                                border = BorderStroke(1.dp, c.cardBorder)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    invoice.items.forEachIndexed { idx, item ->
                                        if (idx > 0) {
                                            HorizontalDivider(color = c.cardBorder)
                                        }
                                        CompletedProjectInvoiceRow(
                                            item = item,
                                            shaded = idx % 2 == 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    statusFeedback?.let { feedback ->
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = c.paidGreen
                        )
                    }
                }

                HorizontalDivider(color = c.cardBorder)

                // Footer Export / Share Actions
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { exportAndSavePdf(invoice) },
                        enabled = !isExporting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("invoice_save_pdf_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        )
                    ) {
                        if (isExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Generating PDF...")
                        } else {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Save Invoice PDF",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { exportAndSharePdf(invoice, preferWhatsApp = true) },
                            enabled = !isExporting,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("invoice_share_whatsapp_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.paidGreen,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "WhatsApp",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = { exportAndSharePdf(invoice, preferWhatsApp = false) },
                            enabled = !isExporting,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("invoice_share_pdf_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = c.cardSurface,
                                contentColor = c.inkPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Share PDF",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatementSummaryRow(
    label: String,
    subtitle: String,
    amount: String,
    amountColor: Color,
    containerColor: Color,
    emphasize: Boolean,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(containerColor)
            .padding(horizontal = 14.dp, vertical = if (emphasize) 14.dp else 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = if (emphasize) {
                    MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold)
                } else {
                    MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                },
                color = c.inkPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = c.inkMuted
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = amount,
            style = if (emphasize) {
                MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold)
            } else {
                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
            },
            color = amountColor,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun CompletedProjectInvoiceRow(
    item: InvoiceLineItem,
    shaded: Boolean
) {
    val c = TrackerColors
    val (badgeBg, badgeFg) = when (item.projectStatus) {
        "Closed" -> c.stageClosedBg to c.stageClosedText
        "Edited" -> c.stageEditedBg to c.stageEditedText
        "Client Ko Bheja" -> c.stageSentBg to c.stageSentText
        "Client Changes Given" -> c.stageChangesBg to c.stageChangesText
        "Changes Ho Gaye" -> c.stageChangesDoneBg to c.stageChangesDoneText
        else -> c.stageEditedBg to c.stageEditedText
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (shaded) c.surfaceSoft else c.cardSurface)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = "${item.index}. ${item.projectName}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = c.inkPrimary,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = FormatUtils.formatCurrency(item.amount),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = c.inkPrimary
            )
        }

        Text(
            text = "Client: ${item.clientName}",
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = c.inkSecondary
        )

        Text(
            text = item.workDetails,
            style = MaterialTheme.typography.bodySmall,
            color = c.inkMuted
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Date: ${item.projectDateDisplay}",
                style = MaterialTheme.typography.labelSmall,
                color = c.inkSecondary
            )
            StatusTag(
                label = item.projectStatus,
                backgroundColor = badgeBg,
                textColor = badgeFg
            )
        }
    }
}
