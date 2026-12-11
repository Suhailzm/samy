package com.example.ui.whatsapp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.FormatUtils
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.ui.theme.TrackerColors
import com.example.whatsapp.PendingOutgoingSend
import com.example.whatsapp.WhatsAppChangeSuggestion
import com.example.whatsapp.WhatsAppSuggestionConfidence

private val WhatsAppGreen = Color(0xFF16A34A)
private val WhatsAppGreenBg = Color(0x1A16A34A)

/**
 * Non-intrusive native Compose banner notifying the editor when an incoming WhatsApp Business
 * notification matches a known client/project. Never changes status automatically.
 */
@Composable
fun WhatsAppSuggestionBanner(
    suggestions: List<WhatsAppChangeSuggestion>,
    onReviewSuggestion: (WhatsAppChangeSuggestion) -> Unit,
    onDismissSuggestion: (WhatsAppChangeSuggestion) -> Unit,
    modifier: Modifier = Modifier
) {
    val first = suggestions.firstOrNull() ?: return
    val c = TrackerColors

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("whatsapp_suggestion_banner"),
        shape = RoundedCornerShape(16.dp),
        color = c.cardSurface,
        border = BorderStroke(1.2.dp, WhatsAppGreen.copy(alpha = 0.45f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(WhatsAppGreenBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = "WhatsApp Business notification",
                    tint = WhatsAppGreen,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = first.confidence.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = WhatsAppGreen,
                        fontWeight = FontWeight.Bold
                    )
                    if (suggestions.size > 1) {
                        Text(
                            text = "+${suggestions.size - 1} more",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.inkMuted
                        )
                    }
                }
                Text(
                    text = first.matchedClientName,
                    style = MaterialTheme.typography.titleSmall,
                    color = c.inkPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = first.summaryReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Button(
                    onClick = { onReviewSuggestion(first) },
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .testTag("whatsapp_banner_review_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WhatsAppGreen,
                        contentColor = Color.White
                    )
                ) {
                    Text("Review", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = { onDismissSuggestion(first) },
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .testTag("whatsapp_banner_dismiss_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Dismiss", fontSize = 11.sp, color = c.inkMuted)
                }
            }
        }
    }
}

/**
 * Shown automatically when returning to SAMYGRAPHER after launching WhatsApp Business "Send to Client".
 * Asks "Did you send the project?" and updates status to CLIENT_KO_BHEJA with actual date & time only on confirmation.
 */
@Composable
fun ConfirmProjectSentDialog(
    pending: PendingOutgoingSend,
    isSubmitting: Boolean,
    onConfirmSent: (dateIso: String, time24: String) -> Unit,
    onNotSent: () -> Unit
) {
    val c = TrackerColors
    var dateIso by remember(pending.projectId) { mutableStateOf(FormatUtils.todayIso()) }
    var time24 by remember(pending.projectId) { mutableStateOf(FormatUtils.nowTime24()) }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onNotSent() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 460.dp)
                .testTag("confirm_project_sent_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(WhatsAppGreenBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Confirm project sent",
                            tint = WhatsAppGreen
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Did you send the project?",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.inkPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${pending.clientName} • ${pending.projectName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = "Confirm karne par project status \"Client ko bheja\" update ho jayega aur actual date & time save hoga.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = dateIso,
                        onValueChange = { dateIso = it },
                        label = { Text("Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("confirm_sent_date_input")
                    )
                    OutlinedTextField(
                        value = time24,
                        onValueChange = { time24 = it },
                        label = { Text("Time (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.8f)
                            .testTag("confirm_sent_time_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onNotSent,
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("confirm_sent_no_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Not Yet", color = c.inkSecondary)
                    }
                    Button(
                        onClick = { onConfirmSent(dateIso.trim(), time24.trim()) },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .weight(1.3f)
                            .heightIn(min = 48.dp)
                            .testTag("confirm_sent_yes_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WhatsAppGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Yes, Mark Sent", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/**
 * Interactive confirmation dialog for incoming WhatsApp Business notifications.
 * - Handles hidden previews, ambiguous clients, and multi-project disambiguation safely.
 * - Never auto-changes status; user must pick the project (if >1) and confirm explicitly.
 */
@Composable
fun WhatsAppSuggestionReviewDialog(
    suggestion: WhatsAppChangeSuggestion,
    isSubmitting: Boolean,
    onConfirmChangesGiven: (project: TrackerProject, dateIso: String, time24: String) -> Unit,
    onOpenClientWhatsApp: (clientName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    var selectedProjectId by remember(suggestion.id) {
        mutableStateOf(
            if (suggestion.candidateProjects.size == 1 && !suggestion.isAmbiguousClient) {
                suggestion.candidateProjects.first().id
            } else {
                ""
            }
        )
    }
    var dateIso by remember(suggestion.id) { mutableStateOf(FormatUtils.todayIso()) }
    var time24 by remember(suggestion.id) { mutableStateOf(FormatUtils.nowTime24()) }

    val selectedProject = suggestion.candidateProjects.firstOrNull { it.id == selectedProjectId }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .widthIn(max = 500.dp)
                .testTag("whatsapp_suggestion_review_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(WhatsAppGreenBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = "WhatsApp Business suggestion",
                            tint = WhatsAppGreen
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = suggestion.confidence.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = c.inkPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sender: ${suggestion.senderLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )
                    }
                }

                // Safety note for hidden previews / ambiguous matches
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (suggestion.confidence == WhatsAppSuggestionConfidence.HIGH_CHANGE_SIGNAL) {
                        WhatsAppGreenBg
                    } else {
                        c.surfaceSoft
                    }
                ) {
                    Text(
                        text = suggestion.summaryReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkPrimary,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                // Project selector (required when multiple active projects match)
                Text(
                    text = if (suggestion.requiresProjectSelection) {
                        "Select the matching project:"
                    } else {
                        "Matched active project:"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = c.inkPrimary,
                    fontWeight = FontWeight.SemiBold
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestion.candidateProjects.forEach { project ->
                        val isSelected = project.id == selectedProjectId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedProjectId = project.id }
                                .testTag("suggestion_project_option_${project.id}"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) c.orangePrimary.copy(alpha = 0.12f) else c.pageBackground,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) c.orangePrimary else c.cardBorder
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedProjectId = project.id }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = project.projectName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.inkPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${project.client} • ${project.stageEnum().label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.inkSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = dateIso,
                        onValueChange = { dateIso = it },
                        label = { Text("Date") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = time24,
                        onValueChange = { time24 = it },
                        label = { Text("Time") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }

                OutlinedButton(
                    onClick = {
                        val targetClient = selectedProject?.client ?: suggestion.matchedClients.firstOrNull().orEmpty()
                        if (targetClient.isNotBlank()) onOpenClientWhatsApp(targetClient)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("suggestion_open_whatsapp_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        tint = WhatsAppGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Open WhatsApp Business to Check Chat", color = c.inkPrimary)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .weight(0.9f)
                            .heightIn(min = 48.dp)
                            .testTag("suggestion_dismiss_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Ignore", color = c.inkSecondary)
                    }
                    Button(
                        onClick = {
                            if (selectedProject != null) {
                                onConfirmChangesGiven(selectedProject, dateIso.trim(), time24.trim())
                            }
                        },
                        enabled = !isSubmitting && selectedProject != null,
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("suggestion_confirm_changes_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "Mark Changes Given",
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

/**
 * Explicit user confirmation dialog for closing a project (`PROJECT_CLOSE`).
 * Projects are NEVER closed automatically from an ordinary WhatsApp message.
 */
@Composable
fun QuickCloseProjectDialog(
    project: TrackerProject,
    isSubmitting: Boolean,
    onConfirmClose: (dateIso: String, time24: String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    var dateIso by remember(project.id) { mutableStateOf(FormatUtils.todayIso()) }
    var time24 by remember(project.id) { mutableStateOf(FormatUtils.nowTime24()) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        containerColor = c.cardSurface,
        title = {
            Text(
                text = "Close Project?",
                color = c.inkPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${project.client} — ${project.projectName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.inkPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Confirm karne par status PROJECT_CLOSE update hoga aur current month dashboard stats automatically recalculate honge (bina duplicate earnings ke).",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dateIso,
                        onValueChange = { dateIso = it },
                        label = { Text("Date") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = time24,
                        onValueChange = { time24 = it },
                        label = { Text("Time") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmClose(dateIso.trim(), time24.trim()) },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("quick_close_confirm_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.orangePrimary,
                    contentColor = Color.White
                )
            ) {
                Text("Confirm Close")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
                modifier = Modifier.testTag("quick_close_cancel_button")
            ) {
                Text("Cancel", color = c.inkSecondary)
            }
        }
    )
}
