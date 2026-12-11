package com.example.ui.whatsapp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.TrackerProject
import com.example.ui.theme.TrackerColors
import com.example.whatsapp.WhatsAppClientDirectoryStore
import com.example.whatsapp.WhatsAppDeliveryManager
import com.example.whatsapp.WhatsAppLaunchMode
import com.example.whatsapp.WhatsAppMessageTemplate

@Composable
fun WhatsAppDeliveryDialog(
    project: TrackerProject,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val directoryStore = remember(context) { WhatsAppClientDirectoryStore(context) }

    val initialPhone = remember(project.id, project.client, project.notes) {
        directoryStore.getClientPhone(project.client).ifBlank {
            WhatsAppDeliveryManager.extractPhoneCandidate(project.notes)
        }
    }
    val initialDriveLink = remember(project.id) {
        directoryStore.getProjectDriveLink(project.id)
    }
    val initialTemplate = remember(project.id, project.status, project.projectName) {
        WhatsAppDeliveryManager.suggestTemplateForProject(project)
    }

    var phoneNumber by remember(project.id) { mutableStateOf(initialPhone) }
    var driveLink by remember(project.id) { mutableStateOf(initialDriveLink) }
    var selectedTemplate by remember(project.id) { mutableStateOf(initialTemplate) }
    var hasManualMessageEdit by remember(project.id) { mutableStateOf(false) }
    var messageText by remember(project.id) {
        mutableStateOf(
            WhatsAppDeliveryManager.composeDeliveryMessage(
                clientName = project.client,
                projectName = project.projectName,
                template = initialTemplate,
                driveLink = initialDriveLink
            )
        )
    }
    var formError by remember(project.id) { mutableStateOf<String?>(null) }

    val normalizedPhoneDigits = remember(phoneNumber) {
        WhatsAppDeliveryManager.normalizeWhatsAppDigits(phoneNumber)
    }
    val hasPhoneInput = phoneNumber.isNotBlank()
    val isPhoneInvalid = hasPhoneInput && normalizedPhoneDigits == null
    val driveValidation = remember(driveLink) {
        WhatsAppDeliveryManager.validateDriveLink(driveLink)
    }

    fun rebuildMessage(template: WhatsAppMessageTemplate, link: String) {
        messageText = WhatsAppDeliveryManager.composeDeliveryMessage(
            clientName = project.client,
            projectName = project.projectName,
            template = template,
            driveLink = link
        )
        hasManualMessageEdit = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 560.dp)
                .testTag("whatsapp_delivery_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder),
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "WhatsApp Client Delivery",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = c.inkPrimary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${project.projectName} • ${project.client}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("whatsapp_close_icon_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close WhatsApp delivery dialog",
                            tint = c.inkSecondary
                        )
                    }
                }

                HorizontalDivider(color = c.cardBorder)

                // Client WhatsApp Phone Number
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = { updated ->
                            phoneNumber = updated
                            formError = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("whatsapp_phone_input"),
                        label = { Text("Client WhatsApp Number") },
                        placeholder = { Text("e.g. 9876543210 or +91 98765 43210") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Phone,
                                contentDescription = "Client phone number",
                                tint = c.paidGreen
                            )
                        },
                        trailingIcon = {
                            if (phoneNumber.isNotEmpty()) {
                                IconButton(
                                    onClick = { phoneNumber = "" },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear phone number",
                                        tint = c.inkMuted
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        isError = isPhoneInvalid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Text(
                        text = when {
                            isPhoneInvalid -> "Valid 10-digit mobile number ya country code ke saath number dalein."
                            normalizedPhoneDigits != null -> "WhatsApp chat khulega: +$normalizedPhoneDigits (client ke liye locally save hoga)"
                            else -> "Optional — number save nahi hai toh WhatsApp mein contact select kar sakte hain."
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = when {
                            isPhoneInvalid -> c.dangerRed
                            normalizedPhoneDigits != null -> c.paidGreen
                            else -> c.inkMuted
                        }
                    )
                }

                // Google Drive Link + 1-Tap Clipboard Paste
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = driveLink,
                        onValueChange = { updated ->
                            driveLink = updated
                            formError = null
                            if (!hasManualMessageEdit) {
                                rebuildMessage(selectedTemplate, updated)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("whatsapp_drive_link_input"),
                        label = { Text("Google Drive Link") },
                        placeholder = { Text("https://drive.google.com/...") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Link,
                                contentDescription = "Google Drive link",
                                tint = c.shootBlue
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val clipText = clipboardManager.getText()?.text?.trim().orEmpty()
                                    if (clipText.isNotEmpty()) {
                                        driveLink = clipText
                                        formError = null
                                        if (!hasManualMessageEdit) {
                                            rebuildMessage(selectedTemplate, clipText)
                                        }
                                    } else {
                                        onShowMessage("Clipboard khali hai.")
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("whatsapp_paste_drive_link_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = "Paste Google Drive link from clipboard",
                                    tint = c.orangePrimary
                                )
                            }
                        },
                        singleLine = true,
                        isError = !driveValidation.isValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        shape = RoundedCornerShape(12.dp)
                    )
                    if (!driveValidation.warningMessage.isNullOrBlank()) {
                        Text(
                            text = driveValidation.warningMessage,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = if (!driveValidation.isValid) c.dangerRed else c.pendingAmber
                        )
                    } else if (driveValidation.isGoogleDriveLink) {
                        Text(
                            text = "Google Drive link ready hai.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = c.paidGreen
                        )
                    }
                }

                // Template Selector (5 Ready-Made Professional Templates)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Message Template",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = c.inkPrimary
                        )
                        if (hasManualMessageEdit) {
                            TextButton(
                                onClick = { rebuildMessage(selectedTemplate, driveLink) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_reset_template_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Reset message to selected template",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Reset Template")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WhatsAppMessageTemplate.entries.forEach { template ->
                            val isSelected = selectedTemplate == template
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedTemplate = template
                                    rebuildMessage(template, driveLink)
                                    formError = null
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_template_${template.name.lowercase()}"),
                                label = {
                                    Text(
                                        text = template.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.paidGreenSoftBg,
                                    selectedLabelColor = c.paidGreen,
                                    containerColor = c.surfaceSoft,
                                    labelColor = c.inkSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = c.cardBorder,
                                    selectedBorderColor = c.paidGreenBorder
                                )
                            )
                        }
                    }
                }

                // Editable Message Preview
                OutlinedTextField(
                    value = messageText,
                    onValueChange = { updated ->
                        messageText = updated
                        hasManualMessageEdit = true
                        formError = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("whatsapp_message_preview_input"),
                    label = { Text("Prepared Message (Editable)") },
                    minLines = 6,
                    maxLines = 10,
                    shape = RoundedCornerShape(12.dp)
                )

                if (!formError.isNullOrBlank()) {
                    Text(
                        text = formError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = c.dangerRed,
                        modifier = Modifier.testTag("whatsapp_form_error")
                    )
                }

                // Honest safety note
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surfaceSoft,
                    border = BorderStroke(1.dp, c.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "WhatsApp mein message pre-fill hokar khulega — review karke khud Send dabayein. Auto-send nahi hota.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = c.inkSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }

                // Primary & Secondary Actions
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (isPhoneInvalid) {
                                formError = "Valid WhatsApp number dalein ya field khali chhodein."
                                return@Button
                            }
                            if (!driveValidation.isValid) {
                                formError = driveValidation.warningMessage ?: "Valid https:// Drive link dalein."
                                return@Button
                            }
                            val finalMessage = messageText.trim()
                            if (finalMessage.isEmpty()) {
                                formError = "Message khali nahi ho sakta."
                                return@Button
                            }

                            // Save client phone & project Drive link locally ONLY (never mutates Firestore)
                            if (phoneNumber.isNotBlank()) {
                                directoryStore.saveClientPhone(project.client, phoneNumber.trim())
                            }
                            directoryStore.saveProjectDriveLink(project.id, driveLink.trim())

                            val launchResult = WhatsAppDeliveryManager.launchWhatsAppDelivery(
                                context = context,
                                phoneDigits = normalizedPhoneDigits,
                                message = finalMessage
                            )
                            launchResult.onSuccess { mode ->
                                val feedback = when (mode) {
                                    WhatsAppLaunchMode.DIRECT_CHAT ->
                                        "WhatsApp khola gaya — message review karke Send dabayein."
                                    WhatsAppLaunchMode.WHATSAPP_PICKER ->
                                        "WhatsApp khola gaya — client select karke message Send karein."
                                    WhatsAppLaunchMode.SHARE_CHOOSER_FALLBACK ->
                                        "Share sheet kholi gayi — WhatsApp choose karke Send karein."
                                }
                                onShowMessage(feedback)
                                onDismiss()
                            }.onFailure { err ->
                                formError = err.localizedMessage
                                    ?: "WhatsApp open nahi ho saka. Message copy karke manually bhej sakte hain."
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("whatsapp_open_chat_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.paidGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Open WhatsApp",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (normalizedPhoneDigits != null) "Open Client WhatsApp Chat" else "Open WhatsApp",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val finalMessage = messageText.trim()
                                if (finalMessage.isEmpty()) {
                                    formError = "Copy karne ke liye message khali nahi hona chahiye."
                                } else {
                                    if (phoneNumber.isNotBlank() && normalizedPhoneDigits != null) {
                                        directoryStore.saveClientPhone(project.client, phoneNumber.trim())
                                    }
                                    if (driveValidation.isValid) {
                                        directoryStore.saveProjectDriveLink(project.id, driveLink.trim())
                                    }
                                    clipboardManager.setText(AnnotatedString(finalMessage))
                                    onShowMessage("WhatsApp message clipboard mein copy ho gaya.")
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_copy_message_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.cardBorder)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy message",
                                modifier = Modifier.size(16.dp),
                                tint = c.inkPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Message", color = c.inkPrimary)
                        }

                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_cancel_button")
                        ) {
                            Text("Cancel", color = c.inkSecondary)
                        }
                    }
                }
            }
        }
    }
}
