package com.example.ui.whatsapp

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.TrackerProject
import com.example.ui.theme.TrackerColors
import com.example.whatsapp.CustomWhatsAppTemplate
import com.example.whatsapp.WhatsAppClientDirectoryStore
import com.example.whatsapp.WhatsAppDeliveryManager
import com.example.whatsapp.WhatsAppDeliveryType
import com.example.whatsapp.WhatsAppLaunchMode
import com.example.whatsapp.WhatsAppMessageTemplate

private sealed class SelectedTemplateChoice {
    data class BuiltIn(val template: WhatsAppMessageTemplate) : SelectedTemplateChoice()
    data class Custom(val template: CustomWhatsAppTemplate) : SelectedTemplateChoice()
}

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
    val initialDeliveryType = remember(project.id, project.projectName) {
        WhatsAppDeliveryManager.suggestDeliveryTypeForProject(project)
    }
    val initialBuiltInTemplate = remember(project.id, project.projectName, initialDeliveryType) {
        WhatsAppDeliveryManager.suggestTemplateForProject(project, initialDeliveryType)
    }

    var deliveryType by remember(project.id) { mutableStateOf(initialDeliveryType) }
    var phoneNumber by remember(project.id) { mutableStateOf(initialPhone) }
    var driveLink by remember(project.id) { mutableStateOf(initialDriveLink) }
    var selectedVideoUri by remember(project.id) { mutableStateOf<Uri?>(null) }
    var selectedVideoName by remember(project.id) { mutableStateOf("") }

    var customTemplates by remember(context) { mutableStateOf(directoryStore.getCustomTemplates()) }
    var selectedChoice by remember(project.id) {
        mutableStateOf<SelectedTemplateChoice>(SelectedTemplateChoice.BuiltIn(initialBuiltInTemplate))
    }
    var hasManualMessageEdit by remember(project.id) { mutableStateOf(false) }

    fun buildPreview(
        choice: SelectedTemplateChoice,
        type: WhatsAppDeliveryType,
        link: String
    ): String {
        return when (choice) {
            is SelectedTemplateChoice.BuiltIn -> WhatsAppDeliveryManager.composeDeliveryMessage(
                clientName = project.client,
                projectName = project.projectName,
                template = choice.template,
                driveLink = link,
                deliveryType = type
            )
            is SelectedTemplateChoice.Custom -> WhatsAppDeliveryManager.composeCustomTemplateMessage(
                rawTemplate = choice.template.body,
                clientName = project.client,
                projectName = project.projectName,
                driveLink = link,
                deliveryType = type
            )
        }
    }

    var messageText by remember(project.id) {
        mutableStateOf(buildPreview(selectedChoice, initialDeliveryType, initialDriveLink))
    }
    var formError by remember(project.id) { mutableStateOf<String?>(null) }

    // Sub-dialog state for saving or editing reusable custom templates
    var editingCustomTemplate by remember { mutableStateOf<CustomWhatsAppTemplate?>(null) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker for selecting a Reel video directly from storage
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedVideoUri = uri
            selectedVideoName = WhatsAppDeliveryManager.resolveDisplayName(context, uri)
            formError = null
        }
    }

    val normalizedPhoneDigits = remember(phoneNumber) {
        WhatsAppDeliveryManager.normalizeWhatsAppDigits(phoneNumber)
    }
    val isPhoneInvalid = phoneNumber.isNotBlank() && normalizedPhoneDigits == null
    val driveValidation = remember(driveLink) {
        WhatsAppDeliveryManager.validateDriveLink(driveLink)
    }

    fun applyChoice(
        choice: SelectedTemplateChoice,
        type: WhatsAppDeliveryType = deliveryType,
        link: String = driveLink
    ) {
        selectedChoice = choice
        messageText = buildPreview(choice, type, link)
        hasManualMessageEdit = false
        formError = null
    }

    fun switchDeliveryType(newType: WhatsAppDeliveryType) {
        if (deliveryType == newType) return
        deliveryType = newType
        formError = null
        val nextChoice = when (val current = selectedChoice) {
            is SelectedTemplateChoice.BuiltIn -> {
                if (newType == WhatsAppDeliveryType.DIRECT_VIDEO &&
                    current.template in setOf(
                        WhatsAppMessageTemplate.TEASER_READY,
                        WhatsAppMessageTemplate.FULL_VIDEO_READY,
                        WhatsAppMessageTemplate.VIDEO_DELIVERY
                    )
                ) {
                    SelectedTemplateChoice.BuiltIn(WhatsAppMessageTemplate.REEL_READY)
                } else if (newType == WhatsAppDeliveryType.GOOGLE_DRIVE_LINK &&
                    current.template == WhatsAppMessageTemplate.REEL_READY
                ) {
                    SelectedTemplateChoice.BuiltIn(
                        WhatsAppDeliveryManager.suggestTemplateForProject(
                            project = project,
                            deliveryType = WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
                        )
                    )
                } else {
                    current
                }
            }
            is SelectedTemplateChoice.Custom -> current
        }
        selectedChoice = nextChoice
        if (!hasManualMessageEdit) {
            messageText = buildPreview(nextChoice, newType, driveLink)
        }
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
                            text = "WhatsApp Delivery",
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

                // 1. Delivery Type Selection (Google Drive Link vs Direct Video)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Delivery Type",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = c.inkPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WhatsAppDeliveryType.entries.forEach { type ->
                            val isSelected = deliveryType == type
                            FilterChip(
                                selected = isSelected,
                                onClick = { switchDeliveryType(type) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_delivery_type_${type.name.lowercase()}"),
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (type == WhatsAppDeliveryType.GOOGLE_DRIVE_LINK) {
                                            Icons.Rounded.Link
                                        } else {
                                            Icons.Rounded.VideoLibrary
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = type.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.paidGreenSoftBg,
                                    selectedLabelColor = c.paidGreen,
                                    selectedLeadingIconColor = c.paidGreen,
                                    containerColor = c.surfaceSoft,
                                    labelColor = c.inkSecondary,
                                    iconColor = c.inkSecondary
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

                // Saved Client WhatsApp Number (preserved across both methods)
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
                    if (isPhoneInvalid) {
                        Text(
                            text = "Valid 10-digit mobile number ya country code ke saath number dalein.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = c.dangerRed
                        )
                    } else if (normalizedPhoneDigits != null) {
                        Text(
                            text = "Saved chat number: +$normalizedPhoneDigits",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = c.paidGreen
                        )
                    }
                }

                // 2. Conditional Source Field: ONLY Google Drive Link OR Direct Video Selector
                if (deliveryType == WhatsAppDeliveryType.GOOGLE_DRIVE_LINK) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = driveLink,
                            onValueChange = { updated ->
                                driveLink = updated
                                formError = null
                                if (!hasManualMessageEdit) {
                                    messageText = buildPreview(selectedChoice, deliveryType, updated)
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
                                                messageText = buildPreview(selectedChoice, deliveryType, clipText)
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
                        }
                    }
                } else {
                    // Direct Video Selector (for Reels — no Google Drive link shown or required)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.surfaceSoft,
                        border = BorderStroke(
                            1.dp,
                            if (selectedVideoUri != null) c.paidGreenBorder else c.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("whatsapp_direct_video_selector_card")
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
                                        text = if (selectedVideoUri != null) selectedVideoName else "No Reel video selected",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (selectedVideoUri != null) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = if (selectedVideoUri != null) c.inkPrimary else c.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Phone storage se Reel video chunein (Google Drive upload nahi hoga).",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = c.inkMuted
                                    )
                                }
                                if (selectedVideoUri != null) {
                                    IconButton(
                                        onClick = {
                                            selectedVideoUri = null
                                            selectedVideoName = ""
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("whatsapp_clear_video_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear selected video",
                                            tint = c.inkMuted
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    videoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_pick_video_button"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, c.orangeBorder)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VideoLibrary,
                                    contentDescription = "Select Reel video from phone",
                                    tint = c.orangePrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (selectedVideoUri != null) "Change Video" else "Select Reel Video",
                                    color = c.orangePrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // 3. Message Template Selector (Built-in + Saved Reusable Custom Templates)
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
                        TextButton(
                            onClick = {
                                editingCustomTemplate = null
                                showSaveTemplateDialog = true
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_save_custom_template_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BookmarkAdd,
                                contentDescription = "Save current message as reusable template",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save Template")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WhatsAppMessageTemplate.entries.forEach { template ->
                            val isSelected = selectedChoice is SelectedTemplateChoice.BuiltIn &&
                                (selectedChoice as SelectedTemplateChoice.BuiltIn).template == template
                            FilterChip(
                                selected = isSelected,
                                onClick = { applyChoice(SelectedTemplateChoice.BuiltIn(template)) },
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

                        customTemplates.forEach { saved ->
                            val isSelected = selectedChoice is SelectedTemplateChoice.Custom &&
                                (selectedChoice as SelectedTemplateChoice.Custom).template.id == saved.id
                            FilterChip(
                                selected = isSelected,
                                onClick = { applyChoice(SelectedTemplateChoice.Custom(saved)) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_custom_template_${saved.id}"),
                                label = {
                                    Text(
                                        text = saved.name,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.orangeSoftBg,
                                    selectedLabelColor = c.orangePrimary,
                                    containerColor = c.surfaceSoft,
                                    labelColor = c.inkSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = c.cardBorder,
                                    selectedBorderColor = c.orangeBorder
                                )
                            )
                        }
                    }

                    // Edit / Delete row when a saved custom template is active
                    val activeCustom = (selectedChoice as? SelectedTemplateChoice.Custom)?.template
                    if (activeCustom != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    editingCustomTemplate = activeCustom
                                    showSaveTemplateDialog = true
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_edit_custom_template_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit saved template",
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit")
                            }
                            TextButton(
                                onClick = {
                                    customTemplates = directoryStore.deleteCustomTemplate(activeCustom.id)
                                    val fallback = WhatsAppDeliveryManager.suggestTemplateForProject(project, deliveryType)
                                    applyChoice(SelectedTemplateChoice.BuiltIn(fallback))
                                    onShowMessage("Custom template delete ho gaya.")
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_delete_custom_template_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete saved template",
                                    tint = c.dangerRed,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", color = c.dangerRed)
                            }
                        }
                    }
                }

                // 4. Editable Message Preview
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
                    label = { Text("Message Preview (Editable)") },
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

                // 5. Primary Action: Share on WhatsApp
                Button(
                    onClick = {
                        if (isPhoneInvalid) {
                            formError = "Valid WhatsApp number dalein ya field khali chhodein."
                            return@Button
                        }
                        val finalMessage = messageText.trim()
                        if (finalMessage.isEmpty()) {
                            formError = "Message khali nahi ho sakta."
                            return@Button
                        }

                        if (phoneNumber.isNotBlank()) {
                            directoryStore.saveClientPhone(project.client, phoneNumber.trim())
                        }

                        if (deliveryType == WhatsAppDeliveryType.GOOGLE_DRIVE_LINK) {
                            if (!driveValidation.isValid) {
                                formError = driveValidation.warningMessage ?: "Valid https:// Drive link dalein."
                                return@Button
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
                                        "WhatsApp khola gaya — message review karke khud Send dabayein."
                                    WhatsAppLaunchMode.WHATSAPP_PICKER ->
                                        "WhatsApp khola gaya — client chunein aur review karke Send dabayein."
                                    WhatsAppLaunchMode.SHARE_CHOOSER_FALLBACK ->
                                        "Share sheet kholi gayi — WhatsApp chunein aur khud Send dabayein."
                                    WhatsAppLaunchMode.DIRECT_VIDEO_SHARE ->
                                        "Share sheet kholi gayi — WhatsApp chunein aur khud Send dabayein."
                                }
                                onShowMessage(feedback)
                                onDismiss()
                            }.onFailure { err ->
                                formError = err.localizedMessage
                                    ?: "WhatsApp open nahi ho saka."
                            }
                        } else {
                            val videoUri = selectedVideoUri
                            if (videoUri == null) {
                                formError = "Share karne ke liye pehle phone se Reel video select karein."
                                return@Button
                            }
                            val launchResult = WhatsAppDeliveryManager.launchDirectVideoDelivery(
                                context = context,
                                videoUri = videoUri,
                                message = finalMessage,
                                phoneDigits = normalizedPhoneDigits
                            )
                            launchResult.onSuccess {
                                onShowMessage("Share sheet kholi gayi — WhatsApp ya WhatsApp Business chunein aur review karke khud Send dabayein.")
                                onDismiss()
                            }.onFailure { err ->
                                formError = err.localizedMessage
                                    ?: "Video share sheet open nahi ho saki."
                            }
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
                        contentDescription = "Share on WhatsApp",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Share on WhatsApp",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.End)
                        .heightIn(min = 48.dp)
                        .testTag("whatsapp_cancel_button")
                ) {
                    Text("Cancel", color = c.inkSecondary)
                }
            }
        }
    }

    if (showSaveTemplateDialog) {
        SaveCustomTemplateDialog(
            initialTemplate = editingCustomTemplate,
            initialBody = editingCustomTemplate?.body ?: messageText,
            onSave = { name, body ->
                val toSave = editingCustomTemplate?.copy(name = name, body = body)
                    ?: CustomWhatsAppTemplate(name = name, body = body)
                customTemplates = directoryStore.saveCustomTemplate(toSave)
                applyChoice(SelectedTemplateChoice.Custom(toSave))
                showSaveTemplateDialog = false
                editingCustomTemplate = null
                onShowMessage("Custom template save ho gaya.")
            },
            onDismiss = {
                showSaveTemplateDialog = false
                editingCustomTemplate = null
            }
        )
    }
}

@Composable
private fun SaveCustomTemplateDialog(
    initialTemplate: CustomWhatsAppTemplate?,
    initialBody: String,
    onSave: (name: String, body: String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    var templateName by remember(initialTemplate?.id) {
        mutableStateOf(initialTemplate?.name.orEmpty())
    }
    var templateBody by remember(initialTemplate?.id, initialBody) {
        mutableStateOf(initialBody)
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.cardSurface,
        title = {
            Text(
                text = if (initialTemplate != null) "Edit Custom Template" else "Save Custom Template",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = c.inkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = templateName,
                    onValueChange = {
                        templateName = it
                        errorText = null
                    },
                    label = { Text("Template Name") },
                    placeholder = { Text("e.g. Pre-Wedding Teaser") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_template_name_input")
                )
                OutlinedTextField(
                    value = templateBody,
                    onValueChange = {
                        templateBody = it
                        errorText = null
                    },
                    label = { Text("Template Message") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_template_body_input")
                )
                Text(
                    text = "Tip: {client_name}, {project_name}, aur {drive_link} placeholders use kar sakte hain.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = c.inkMuted
                )
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.dangerRed
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = templateName.trim()
                    val cleanBody = templateBody.trim()
                    if (cleanName.isEmpty() || cleanBody.isEmpty()) {
                        errorText = "Template name aur message dono zaroori hain."
                    } else {
                        onSave(cleanName, cleanBody)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.paidGreen,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("custom_template_save_confirm_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = c.inkSecondary)
            }
        }
    )
}
