package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.accounts.EditingPaymentPurpose
import com.example.accounts.PaymentMetadataHelper
import com.example.accounts.PaymentMethod
import com.example.data.*
import com.example.ui.components.StudioDatePickerField
import com.example.ui.components.StudioTimePickerField
import com.example.ui.components.trackerTextFieldColors
import com.example.ui.theme.TrackerColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectFormDialog(
    initial: TrackerProject?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (TrackerProject) -> Unit
) {
    val c = TrackerColors
    var client by remember { mutableStateOf(initial?.client ?: "") }
    var projectName by remember { mutableStateOf(initial?.projectName ?: "") }
    var quantityText by remember { mutableStateOf((initial?.quantity ?: 1).toString()) }
    var amountText by remember {
        mutableStateOf(
            if (initial != null && initial.amount > 0.0) {
                if (initial.amount % 1.0 == 0.0) initial.amount.toLong().toString() else initial.amount.toString()
            } else {
                ""
            }
        )
    }
    var editDate by remember { mutableStateOf(initial?.editDate?.ifBlank { FormatUtils.todayIso() } ?: FormatUtils.todayIso()) }
    var driveNumber by remember { mutableStateOf(initial?.driveNumber ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var errorText by remember { mutableStateOf<String?>(null) }

    var videoNameDropdownExpanded by remember { mutableStateOf(false) }
    var showPricingReference by remember { mutableStateOf(false) }
    var selectedPricingItem by remember {
        mutableStateOf(initial?.projectName?.let { VideoPricingCatalog.findByName(it) })
    }
    var amountManuallyEdited by remember { mutableStateOf(initial != null) }

    val applyVideoSelection: (VideoPricingItem) -> Unit = { item ->
        // Populate ONLY the clean video name in the Video Name field (no price/description)
        projectName = item.name
        selectedPricingItem = item
        amountManuallyEdited = false
        val qty = quantityText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val total = FormatUtils.roundMoney(item.price * qty)
        amountText = if (total % 1.0 == 0.0) total.toLong().toString() else total.toString()
        videoNameDropdownExpanded = false
        errorText = null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (initial == null) "+ Naya Project" else "Project Edit Karo",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = client,
                        onValueChange = { client = it; errorText = null },
                        label = { Text("Client *") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("project_client_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    // Project / Video Name editable field + selectable video pricing list
                    ExposedDropdownMenuBox(
                        expanded = videoNameDropdownExpanded,
                        onExpandedChange = { videoNameDropdownExpanded = it },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = projectName,
                            onValueChange = { typed ->
                                projectName = typed
                                selectedPricingItem = VideoPricingCatalog.findByName(typed)
                                errorText = null
                            },
                            label = { Text("Project / Video ka naam *") },
                            placeholder = { Text("Select video type or type name", color = c.inkMuted) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = videoNameDropdownExpanded)
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryEditable)
                                .testTag("project_name_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = trackerTextFieldColors()
                        )

                        ExposedDropdownMenu(
                            expanded = videoNameDropdownExpanded,
                            onDismissRequest = { videoNameDropdownExpanded = false },
                            modifier = Modifier.background(c.cardSurface)
                        ) {
                            VideoPricingCatalog.items.forEach { item ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = c.inkPrimary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                            )
                                        }
                                    },
                                    onClick = { applyVideoSelection(item) },
                                    modifier = Modifier.testTag("video_pricing_option_${item.number}")
                                )
                            }
                        }
                    }

                    // Collapsible Video Pricing List reference inside the Project Form
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.surfaceSoft,
                        border = BorderStroke(1.dp, c.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showPricingReference = !showPricingReference }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("video_pricing_reference_toggle"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FormatListNumbered,
                                        contentDescription = null,
                                        tint = c.orangePrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Video Pricing List (Reference)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = c.inkPrimary
                                    )
                                }
                                Icon(
                                    imageVector = if (showPricingReference) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (showPricingReference) "Hide pricing list" else "Show pricing list",
                                    tint = c.inkSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            if (showPricingReference) {
                                HorizontalDivider(color = c.cardBorder)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(c.cardSurface)
                                        .padding(vertical = 4.dp)
                                ) {
                                    VideoPricingCatalog.items.forEachIndexed { index, item ->
                                        val isSelected = projectName.equals(item.name, ignoreCase = true)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(if (isSelected) c.orangeSoftBg else Color.Transparent)
                                                .clickable {
                                                    applyVideoSelection(item)
                                                    showPricingReference = false
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                                .testTag("video_pricing_ref_row_${item.number}"),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${item.number}. ${item.name}",
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                                ),
                                                color = if (isSelected) c.orangePrimary else c.inkPrimary,
                                                modifier = Modifier
                                                    .weight(1f)
                                            )
                                        }
                                        if (index < VideoPricingCatalog.items.lastIndex) {
                                            HorizontalDivider(
                                                color = c.cardBorder.copy(alpha = 0.6f),
                                                modifier = Modifier.padding(horizontal = 12.dp)
                                            )
                                        }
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
                            value = quantityText,
                            onValueChange = { raw ->
                                val filtered = raw.filter { ch -> ch.isDigit() }
                                quantityText = filtered
                                val activePricing = selectedPricingItem
                                val parsedQty = filtered.toIntOrNull()
                                if (activePricing != null && !amountManuallyEdited && parsedQty != null && parsedQty >= 1) {
                                    val total = FormatUtils.roundMoney(activePricing.price * parsedQty)
                                    amountText = if (total % 1.0 == 0.0) total.toLong().toString() else total.toString()
                                }
                                errorText = null
                            },
                            label = { Text("Quantity *") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("project_qty_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = trackerTextFieldColors()
                        )

                        OutlinedTextField(
                            value = amountText,
                            onValueChange = {
                                amountText = it
                                amountManuallyEdited = true
                                errorText = null
                            },
                            label = { Text("Amount (₹) *") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("project_amount_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = trackerTextFieldColors()
                        )
                    }

                    StudioDatePickerField(
                        label = "Edit ki date",
                        value = editDate,
                        onValueChange = { editDate = it }
                    )

                    OutlinedTextField(
                        value = driveNumber,
                        onValueChange = { driveNumber = it },
                        label = { Text("Drive number / naam") },
                        placeholder = { Text("e.g. Drive 04 / WD 2TB", color = c.inkMuted) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("project_drive_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("project_notes_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.dangerRed
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                        Text("Cancel", color = c.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val qty = quantityText.toIntOrNull()
                            val amt = amountText.trim().toDoubleOrNull()
                            when {
                                client.isBlank() -> errorText = "Client ka naam zaroori hai."
                                projectName.isBlank() -> errorText = "Project / Video ka naam zaroori hai."
                                qty == null || qty < 1 -> errorText = "Quantity kam se kam 1 honi chahiye."
                                amt == null || amt < 0.0 -> errorText = "Sahi amount likhein."
                                else -> {
                                    val result = (initial ?: TrackerProject()).copy(
                                        client = client.trim(),
                                        projectName = projectName.trim(),
                                        quantity = qty,
                                        amount = FormatUtils.roundMoney(amt),
                                        editDate = editDate.trim().ifBlank { FormatUtils.todayIso() },
                                        driveNumber = driveNumber.trim(),
                                        notes = notes.trim()
                                    )
                                    onSave(result)
                                }
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("project_save_button")
                    ) {
                        Text(if (isSubmitting) "Saving..." else "Save Project", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun WorkflowDateTimeDialog(
    request: WorkflowTransitionRequest,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (selectedDateIso: String, selectedTime24: String) -> Unit
) {
    val c = TrackerColors
    var selectedDate by remember(request.project.id, request.targetStage, request.isDirectClose) {
        mutableStateOf(FormatUtils.todayIso())
    }
    var selectedTime24 by remember(request.project.id, request.targetStage, request.isDirectClose) {
        mutableStateOf(FormatUtils.nowTime24())
    }
    var errorText by remember(request.project.id, request.targetStage) { mutableStateOf<String?>(null) }

    val previewText = remember(selectedDate, selectedTime24) {
        if (FormatUtils.isValidIsoDate(selectedDate) && FormatUtils.parseTime24(selectedTime24) != null) {
            FormatUtils.formatDateTimeDisplay(FormatUtils.combineDateAndTimeIso(selectedDate, selectedTime24))
        } else {
            null
        }
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EventAvailable,
                        contentDescription = null,
                        tint = c.orangePrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = request.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = c.inkPrimary
                    )
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${request.project.projectName} • ${request.project.client}",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(8.dp))
                Text(
                    text = request.promptQuestion,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Aaj ki date aur abhi ka time suggestion hai — aap actual completion date aur time select kar sakte hain.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted
                )

                Spacer(Modifier.height(14.dp))

                StudioDatePickerField(
                    label = "Date",
                    value = selectedDate,
                    onValueChange = {
                        selectedDate = it
                        errorText = null
                    },
                    modifier = Modifier.testTag("workflow_date_input")
                )

                Spacer(Modifier.height(10.dp))

                StudioTimePickerField(
                    label = "Time",
                    value24 = selectedTime24,
                    onValueChange = {
                        selectedTime24 = it
                        errorText = null
                    },
                    modifier = Modifier.testTag("workflow_time_input")
                )

                if (previewText != null) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = c.orangeSoftBg,
                        border = BorderStroke(1.dp, c.orangeBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Save hoga: $previewText",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.orangePrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                if (errorText != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.dangerRed
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isSubmitting,
                        modifier = Modifier.testTag("workflow_datetime_cancel_button")
                    ) {
                        Text("Cancel", color = c.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val trimmedDate = selectedDate.trim()
                            val parsedTime = FormatUtils.parseTime24(selectedTime24)
                            when {
                                !FormatUtils.isValidIsoDate(trimmedDate) ->
                                    errorText = "Sahi date select ya likhein (YYYY-MM-DD)."
                                parsedTime == null ->
                                    errorText = "Sahi time select karein."
                                else -> onConfirm(
                                    trimmedDate,
                                    FormatUtils.formatHourMinuteTo24(parsedTime.first, parsedTime.second)
                                )
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("workflow_datetime_confirm_button")
                    ) {
                        Text(if (isSubmitting) "Saving..." else "Confirm", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun ShootFormDialog(
    initial: TrackerShoot?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (TrackerShoot) -> Unit
) {
    val c = TrackerColors
    var client by remember { mutableStateOf(initial?.client ?: "") }
    var functionName by remember { mutableStateOf(initial?.functionName ?: "") }
    var shootDate by remember { mutableStateOf(initial?.shootDate?.ifBlank { FormatUtils.todayIso() } ?: FormatUtils.todayIso()) }
    var amountText by remember {
        mutableStateOf(
            if (initial != null && initial.amount > 0.0) {
                if (initial.amount % 1.0 == 0.0) initial.amount.toLong().toString() else initial.amount.toString()
            } else {
                ""
            }
        )
    }
    var duration by remember { mutableStateOf(initial?.durationEnum() ?: ShootDuration.FULL_DAY) }
    var style by remember { mutableStateOf(initial?.styleEnum() ?: ShootStyle.CANDID) }
    var venue by remember { mutableStateOf(initial?.venue ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (initial == null) "+ Shoot" else "Shoot Edit Karo",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = client,
                        onValueChange = { client = it; errorText = null },
                        label = { Text("Client *") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shoot_client_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    OutlinedTextField(
                        value = functionName,
                        onValueChange = { functionName = it; errorText = null },
                        label = { Text("Function *") },
                        placeholder = { Text("Haldi, Sangeet, Wedding, Reception...", color = c.inkMuted) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shoot_function_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    StudioDatePickerField(
                        label = "Shoot date",
                        value = shootDate,
                        onValueChange = { shootDate = it }
                    )

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it; errorText = null },
                        label = { Text("Amount (₹) *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shoot_amount_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    // Duration selector: Half Day / Full Day
                    Text(
                        text = "Duration",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.inkSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShootDuration.entries.forEach { option ->
                            val selected = duration == option
                            FilterChip(
                                selected = selected,
                                onClick = { duration = option },
                                label = {
                                    Text(
                                        text = option.label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("shoot_duration_${option.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.shootBlueSoftBg,
                                    selectedLabelColor = c.shootBlue,
                                    containerColor = c.surfaceSoft,
                                    labelColor = c.inkSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = c.cardBorder,
                                    selectedBorderColor = c.shootBlue
                                )
                            )
                        }
                    }

                    // Style selector: Candid / Traditional / Candid + Trad
                    Text(
                        text = "Style",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.inkSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ShootStyle.entries.forEach { option ->
                            val selected = style == option
                            FilterChip(
                                selected = selected,
                                onClick = { style = option },
                                label = {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier.testTag("shoot_style_${option.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.orangeSoftBg,
                                    selectedLabelColor = c.orangePrimary,
                                    containerColor = c.surfaceSoft,
                                    labelColor = c.inkSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = c.cardBorder,
                                    selectedBorderColor = c.orangePrimary
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = venue,
                        onValueChange = { venue = it },
                        label = { Text("Venue") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shoot_venue_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Detail / Notes") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shoot_notes_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.dangerRed
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                        Text("Cancel", color = c.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val amt = amountText.trim().toDoubleOrNull()
                            when {
                                client.isBlank() -> errorText = "Client ka naam zaroori hai."
                                functionName.isBlank() -> errorText = "Function ka naam zaroori hai."
                                amt == null || amt < 0.0 -> errorText = "Sahi amount likhein."
                                else -> {
                                    val result = (initial ?: TrackerShoot()).copy(
                                        client = client.trim(),
                                        functionName = functionName.trim(),
                                        shootDate = shootDate.trim().ifBlank { FormatUtils.todayIso() },
                                        amount = FormatUtils.roundMoney(amt),
                                        duration = duration.name,
                                        style = style.name,
                                        venue = venue.trim(),
                                        notes = notes.trim()
                                    )
                                    onSave(result)
                                }
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.shootBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("shoot_save_button")
                    ) {
                        Text(if (isSubmitting) "Saving..." else "Save Shoot", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun PaymentFormDialog(
    initial: TrackerPayment?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (TrackerPayment) -> Unit,
    defaultCategory: PaymentCategory = PaymentCategory.EDITING
) {
    val c = TrackerColors
    val initialMeta = remember(initial?.id, initial?.note) {
        PaymentMetadataHelper.parseNote(initial?.note.orEmpty())
    }
    var category by remember { mutableStateOf(initial?.categoryEnum() ?: defaultCategory) }
    var method by remember {
        mutableStateOf(
            if (initial == null) PaymentMethod.UPI else initialMeta.method
        )
    }
    var purpose by remember {
        mutableStateOf(
            if (initial == null) EditingPaymentPurpose.ADVANCE
            else if (initialMeta.purpose == EditingPaymentPurpose.GENERAL) EditingPaymentPurpose.ADVANCE
            else initialMeta.purpose
        )
    }
    var amountText by remember {
        mutableStateOf(
            if (initial != null && initial.amount > 0.0) {
                if (initial.amount % 1.0 == 0.0) initial.amount.toLong().toString() else initial.amount.toString()
            } else {
                ""
            }
        )
    }
    var date by remember { mutableStateOf(initial?.date?.ifBlank { FormatUtils.todayIso() } ?: FormatUtils.todayIso()) }
    var note by remember { mutableStateOf(initialMeta.cleanNote) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 480.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (initial == null) "+ Paisa mila" else "Payment Edit Karo",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Separate Editing vs Shoot payment attribution
                    Text(
                        text = "Kis kaam ka paisa mila?",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.inkSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PaymentCategory.entries.forEach { option ->
                            val selected = category == option
                            val accent = if (option == PaymentCategory.EDITING) c.orangePrimary else c.shootBlue
                            val softBg = if (option == PaymentCategory.EDITING) c.orangeSoftBg else c.shootBlueSoftBg
                            FilterChip(
                                selected = selected,
                                onClick = { category = option },
                                label = {
                                    Text(
                                        text = option.label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("payment_category_${option.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = softBg,
                                    selectedLabelColor = accent,
                                    containerColor = c.surfaceSoft,
                                    labelColor = c.inkSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = c.cardBorder,
                                    selectedBorderColor = accent
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it; errorText = null },
                        label = { Text("Amount (₹) *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_amount_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    StudioDatePickerField(
                        label = "Payment Date",
                        value = date,
                        onValueChange = { date = it }
                    )

                    // Payment Method selector
                    Text(
                        text = "Payment Method",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.inkSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PaymentMethod.selectableEntries.forEach { opt ->
                            val selected = method == opt
                            FilterChip(
                                selected = selected,
                                onClick = { method = opt },
                                label = {
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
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
                                    selected = selected,
                                    borderColor = c.cardBorder,
                                    selectedBorderColor = c.paidGreen
                                ),
                                modifier = Modifier.testTag("payment_method_${opt.name.lowercase()}")
                            )
                        }
                    }

                    // Editing Payment Purpose selector (shown for Editing payments)
                    if (category == PaymentCategory.EDITING) {
                        Text(
                            text = "Editing Payment Purpose",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.inkSecondary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            EditingPaymentPurpose.selectableEntries.forEach { opt ->
                                val selected = purpose == opt
                                FilterChip(
                                    selected = selected,
                                    onClick = { purpose = opt },
                                    label = {
                                        Text(
                                            text = opt.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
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
                                        selected = selected,
                                        borderColor = c.cardBorder,
                                        selectedBorderColor = c.orangePrimary
                                    ),
                                    modifier = Modifier.testTag("payment_purpose_${opt.name.lowercase()}")
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note (Optional)") },
                        placeholder = { Text("Reference ID, client detail, remarks...", color = c.inkMuted) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_note_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )

                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.dangerRed
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                        Text("Cancel", color = c.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val amt = amountText.trim().toDoubleOrNull()
                            if (amt == null || amt <= 0.0) {
                                errorText = "Amount 0 se zyada hona chahiye."
                            } else {
                                val encodedNote = PaymentMetadataHelper.composeNote(
                                    method = method,
                                    purpose = purpose,
                                    userNote = note,
                                    category = category
                                )
                                val result = (initial ?: TrackerPayment()).copy(
                                    amount = FormatUtils.roundMoney(amt),
                                    date = date.trim().ifBlank { FormatUtils.todayIso() },
                                    note = encodedNote,
                                    category = category.name
                                )
                                onSave(result)
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.paidGreen,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("payment_save_button")
                    ) {
                        Text(if (isSubmitting) "Saving..." else "Save Payment", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun BackupRestoreDialog(
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onRestore: (rawJson: String, replaceExisting: Boolean) -> Unit
) {
    val c = TrackerColors
    val clipboardManager = LocalClipboardManager.current
    var jsonText by remember { mutableStateOf("") }
    var replaceExisting by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Backup wapas lao",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Copy kiya hua JSON backup neeche paste karein.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary
                )
                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = {
                        val pasted = clipboardManager.getText()?.text.orEmpty()
                        if (pasted.isNotBlank()) {
                            jsonText = pasted
                            errorText = null
                        } else {
                            errorText = "Clipboard khali hai."
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, c.cardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = c.inkPrimary)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Clipboard se paste karo")
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it; errorText = null },
                    label = { Text("Backup JSON") },
                    placeholder = { Text("{\"projects\": [...], \"shoots\": [...], \"payments\": [...]}", color = c.inkMuted) },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_json_input"),
                    shape = RoundedCornerShape(12.dp),
                    colors = trackerTextFieldColors()
                )

                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = replaceExisting,
                        onCheckedChange = { replaceExisting = it },
                        colors = CheckboxDefaults.colors(checkedColor = c.orangePrimary)
                    )
                    Text(
                        text = "Purana data hata kar sirf backup rakho",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary
                    )
                }

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.dangerRed
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                        Text("Cancel", color = c.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (jsonText.isBlank()) {
                                errorText = "Pehle backup JSON paste karein."
                            } else {
                                onRestore(jsonText, replaceExisting)
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("backup_restore_confirm_button")
                    ) {
                        Text(if (isSubmitting) "Restoring..." else "Restore Backup", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
