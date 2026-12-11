package com.example.ui.whatsapp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.ui.theme.TrackerColors

private val W4BGreen = Color(0xFF16A34A)
private val W4BGreenSoft = Color(0x1A16A34A)

/**
 * Native Compose per-project WhatsApp Business Hub dialog:
 * 1. Save / edit client's WhatsApp number locally.
 * 2. Open WhatsApp Business chat directly (never auto-sends).
 * 3. "Send to Client" (opens W4B chat and triggers return confirmation "Did you send the project?").
 * 4. Share teaser/video via Android's supported Photo Picker + Share Sheet.
 * 5. Quick "Changes Ho Gaye" action (auto-records date/time & keeps all previous change rounds).
 * 6. Quick "Close Project" confirmation action.
 */
@Composable
fun ProjectWhatsAppDialog(
    project: TrackerProject,
    savedPhone: String,
    isSubmitting: Boolean,
    onSaveClientPhone: (clientName: String, phone: String) -> Unit,
    onOpenChatOnly: (phone: String) -> Unit,
    onSendToClientWhatsApp: (project: TrackerProject, phone: String) -> Unit,
    onShareVideoTeaser: (project: TrackerProject) -> Unit,
    onQuickMarkChangesDone: (project: TrackerProject) -> Unit,
    onRequestCloseProject: (project: TrackerProject) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    var phoneInput by remember(project.id, savedPhone) { mutableStateOf(savedPhone) }
    val stage = project.stageEnum()
    val changeRoundsCount = remember(project.history) {
        project.history.count {
            it.toStage.equals(ProjectStage.CLIENT_NE_CHANGES_DIYE.name, ignoreCase = true) &&
                !it.action.startsWith("Pichhla step", ignoreCase = true)
        }
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 500.dp)
                .testTag("project_whatsapp_dialog"),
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
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(W4BGreenSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "WhatsApp Business",
                                tint = W4BGreen
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = project.client,
                                style = MaterialTheme.typography.titleMedium,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${project.projectName} • ${stage.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("project_whatsapp_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = c.inkMuted
                        )
                    }
                }

                // Client WhatsApp number editor
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        label = { Text("Client WhatsApp Number") },
                        placeholder = { Text("+91 9876543210") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("project_whatsapp_phone_input")
                    )
                    Button(
                        onClick = { onSaveClientPhone(project.client, phoneInput) },
                        modifier = Modifier
                            .heightIn(min = 52.dp)
                            .testTag("project_whatsapp_save_phone_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.inkPrimary,
                            contentColor = c.cardSurface
                        )
                    ) {
                        Text("Save", fontWeight = FontWeight.SemiBold)
                    }
                }

                HorizontalDivider(color = c.cardBorder)

                // 1. Open WhatsApp Business Chat directly
                OutlinedButton(
                    onClick = {
                        if (phoneInput.isNotBlank() && phoneInput != savedPhone) {
                            onSaveClientPhone(project.client, phoneInput)
                        }
                        onOpenChatOnly(phoneInput)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("whatsapp_open_chat_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, W4BGreen.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        tint = W4BGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Open WhatsApp Business Chat", color = c.inkPrimary, fontWeight = FontWeight.SemiBold)
                }

                // 2. Send to Client (opens W4B + asks confirmation on return)
                Button(
                    onClick = {
                        if (phoneInput.isNotBlank() && phoneInput != savedPhone) {
                            onSaveClientPhone(project.client, phoneInput)
                        }
                        onSendToClientWhatsApp(project, phoneInput)
                    },
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("whatsapp_send_to_client_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = W4BGreen,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Send to Client (WhatsApp Business)", fontWeight = FontWeight.SemiBold)
                }

                // 3. Share Teaser / Video via Android Share Sheet (zero storage permissions)
                OutlinedButton(
                    onClick = { onShareVideoTeaser(project) },
                    enabled = !isSubmitting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("whatsapp_share_video_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = null,
                        tint = c.orangePrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Share Teaser / Video (Share Sheet)", color = c.inkPrimary, fontWeight = FontWeight.Medium)
                }

                HorizontalDivider(color = c.cardBorder)

                Text(
                    text = "Quick Workflow Actions" +
                        if (changeRoundsCount > 0) " • $changeRoundsCount change round(s) logged" else "",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.inkSecondary,
                    fontWeight = FontWeight.SemiBold
                )

                // 4. Quick Action: Changes Ho Gaye (records date/time automatically & preserves all rounds)
                if (stage == ProjectStage.CLIENT_NE_CHANGES_DIYE) {
                    Button(
                        onClick = { onQuickMarkChangesDone(project) },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("whatsapp_quick_changes_done_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Quick Mark: Changes Ho Gaye (Now)", fontWeight = FontWeight.SemiBold)
                    }
                }

                // 5. Quick Confirmation: Close Project (never automatic)
                if (stage != ProjectStage.PROJECT_CLOSE) {
                    OutlinedButton(
                        onClick = { onRequestCloseProject(project) },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("whatsapp_quick_close_project_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.orangePrimary.copy(alpha = 0.55f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircleOutline,
                            contentDescription = null,
                            tint = c.orangePrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Close Project (Confirm)", color = c.orangePrimary, fontWeight = FontWeight.SemiBold)
                    }
                }

                Text(
                    text = "SAMYGRAPHER kabhi bhi bina aapke approval ke WhatsApp message send nahi karta aur na hi private chats upload karta hai.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                    fontSize = 11.sp
                )
            }
        }
    }
}

/**
 * Native Compose WhatsApp Business Automation Settings & Client Directory dialog:
 * - Optional user-controlled Notification Access toggle.
 * - Explicit Android Notification Access & Battery Optimization status + settings shortcuts.
 * - Client WhatsApp Number directory for all existing clients.
 */
@Composable
fun WhatsAppAutomationSettingsDialog(
    isWhatsAppBusinessInstalled: Boolean,
    isUserToggleEnabled: Boolean,
    isNotificationAccessGranted: Boolean,
    isBatteryUnrestricted: Boolean,
    knownClients: List<String>,
    clientPhones: Map<String, String>,
    pendingSuggestionsCount: Int,
    onToggleUserEnabled: (Boolean) -> Unit,
    onOpenNotificationAccessSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onSaveClientPhone: (clientName: String, phone: String) -> Unit,
    onOpenSuggestions: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    var editingClient by remember { mutableStateOf<String?>(null) }
    var editingPhone by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 520.dp)
                .testTag("whatsapp_automation_settings_dialog"),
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
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(W4BGreenSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "WhatsApp Business Automation",
                                tint = W4BGreen
                            )
                        }
                        Column {
                            Text(
                                text = "WhatsApp Business Automation",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isWhatsAppBusinessInstalled) {
                                    "WhatsApp Business detected"
                                } else {
                                    "WhatsApp Business not detected (fallback ready)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isWhatsAppBusinessInstalled) W4BGreen else c.inkMuted
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("whatsapp_settings_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = c.inkMuted
                        )
                    }
                }

                // Transparent capability & privacy explanation
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.pageBackground,
                    border = BorderStroke(1.dp, c.cardBorder)
                ) {
                    Text(
                        text = "Normal WhatsApp Business app full chat history ya database access nahi deta. SAMYGRAPHER sirf supported Android intents, share sheet, aur aapki optional Notification Access permission se client updates detect karta hai — koi message auto-send ya cloud upload nahi hota.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                if (pendingSuggestionsCount > 0) {
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenSuggestions()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("whatsapp_settings_review_pending_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = W4BGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Review $pendingSuggestionsCount Pending Notification(s)", fontWeight = FontWeight.SemiBold)
                    }
                }

                // Master opt-in switch
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.pageBackground,
                    border = BorderStroke(1.dp, c.cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Incoming Change Detection (Optional)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Detect WhatsApp Business client notifications locally & suggest changes for confirmation.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary
                            )
                        }
                        Switch(
                            checked = isUserToggleEnabled,
                            onCheckedChange = onToggleUserEnabled,
                            modifier = Modifier.testTag("whatsapp_listener_toggle")
                        )
                    }
                }

                // Android Notification Access Permission card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.pageBackground,
                    border = BorderStroke(
                        1.dp,
                        if (isNotificationAccessGranted) W4BGreen.copy(alpha = 0.45f) else c.cardBorder
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Android Notification Access",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isNotificationAccessGranted) "Granted" else "Not Granted",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isNotificationAccessGranted) W4BGreen else c.orangePrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Sirf WhatsApp Business notifications read karne ke liye optional system permission. Aap ise kabhi bhi Android Settings se band kar sakte hain.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )
                        OutlinedButton(
                            onClick = onOpenNotificationAccessSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_open_notification_access_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (isNotificationAccessGranted) "Manage Notification Access" else "Enable Notification Access"
                            )
                        }
                    }
                }

                // Battery Optimization handling card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.pageBackground,
                    border = BorderStroke(1.dp, c.cardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Battery Restriction Status",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isBatteryUnrestricted) "Unrestricted" else "Optimized",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isBatteryUnrestricted) W4BGreen else c.pendingAmber,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Agar Android background mein notification listener band kar de, to Battery settings mein SAMYGRAPHER ko 'Unrestricted' set karein.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )
                        OutlinedButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_open_battery_settings_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open Battery Optimization Settings")
                        }
                    }
                }

                // Client WhatsApp Directory
                HorizontalDivider(color = c.cardBorder)
                Text(
                    text = "Client WhatsApp Numbers (${knownClients.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.inkPrimary,
                    fontWeight = FontWeight.Bold
                )

                if (knownClients.isEmpty()) {
                    Text(
                        text = "Abhi koi client nahi hai. Project add karne ke baad yahan client ka WhatsApp number save karein.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        knownClients.forEach { clientName ->
                            val key = com.example.whatsapp.WhatsAppAutomationStore.normalizeClientKey(clientName)
                            val saved = clientPhones[key].orEmpty()
                            val isEditingThis = editingClient == clientName

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = c.pageBackground,
                                border = BorderStroke(1.dp, c.cardBorder)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = clientName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = c.inkPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = saved.ifBlank { "No WhatsApp number saved" },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (saved.isNotBlank()) W4BGreen else c.inkMuted
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                if (isEditingThis) {
                                                    editingClient = null
                                                } else {
                                                    editingClient = clientName
                                                    editingPhone = saved
                                                }
                                            },
                                            modifier = Modifier.heightIn(min = 40.dp)
                                        ) {
                                            Text(if (isEditingThis) "Cancel" else if (saved.isBlank()) "Add" else "Edit")
                                        }
                                    }

                                    if (isEditingThis) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = editingPhone,
                                                onValueChange = { editingPhone = it },
                                                placeholder = { Text("+91 9876543210") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                                modifier = Modifier.weight(1f)
                                            )
                                            Button(
                                                onClick = {
                                                    onSaveClientPhone(clientName, editingPhone)
                                                    editingClient = null
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp),
                                                shape = RoundedCornerShape(10.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = W4BGreen,
                                                    contentColor = Color.White
                                                )
                                            ) {
                                                Text("Save")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
