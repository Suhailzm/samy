package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.FormatUtils
import com.example.data.PaymentBadgeStatus
import com.example.data.ProjectStage
import com.example.ui.theme.TrackerColors

private val DashedDividerPathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)

@Composable
fun TrackerCard(
    modifier: Modifier = Modifier,
    borderColor: Color = TrackerColors.cardBorder,
    containerColor: Color = TrackerColors.cardSurface,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.5.dp
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun DashedDivider(
    modifier: Modifier = Modifier,
    color: Color = TrackerColors.dashedLine
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
    ) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = 2f,
            pathEffect = DashedDividerPathEffect
        )
    }
}

@Composable
fun stageColors(stage: ProjectStage): Pair<Color, Color> {
    val c = TrackerColors
    return when (stage) {
        ProjectStage.EDITING_CHAL_RAHI_HAI -> c.stageEditingBg to c.stageEditingText
        ProjectStage.EDITED -> c.stageEditedBg to c.stageEditedText
        ProjectStage.CLIENT_KO_BHEJA -> c.stageSentBg to c.stageSentText
        ProjectStage.CLIENT_NE_CHANGES_DIYE -> c.stageChangesBg to c.stageChangesText
        ProjectStage.CHANGES_HO_GAYE -> c.stageChangesDoneBg to c.stageChangesDoneText
        ProjectStage.PROJECT_CLOSE -> c.stageClosedBg to c.stageClosedText
    }
}

@Composable
fun StatusTag(
    label: String,
    backgroundColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StageBadge(
    stage: ProjectStage,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = stageColors(stage)
    StatusTag(label = stage.label, backgroundColor = bg, textColor = fg, modifier = modifier)
}

@Composable
fun PaymentBadge(
    status: PaymentBadgeStatus,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    val (bg, fg) = when (status) {
        PaymentBadgeStatus.PAID -> c.paymentPaidBg to c.paymentPaidText
        PaymentBadgeStatus.PARTIAL -> c.paymentPartialBg to c.paymentPartialText
        PaymentBadgeStatus.UNPAID -> c.paymentUnpaidBg to c.paymentUnpaidText
    }
    StatusTag(label = status.label, backgroundColor = bg, textColor = fg, modifier = modifier)
}

@Composable
fun TrackerSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String = "Search drive number, client, project, shoot...",
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    val keyboardController = LocalSoftwareKeyboardController.current
    var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(
            TextFieldValue(
                text = query,
                selection = TextRange(query.length)
            )
        )
    }
    val pendingEmittedTexts = remember { ArrayDeque<String>() }

    LaunchedEffect(query) {
        if (query == textFieldValue.text) {
            pendingEmittedTexts.clear()
            return@LaunchedEffect
        }
        val staleIndex = pendingEmittedTexts.indexOf(query)
        if (staleIndex >= 0) {
            repeat(staleIndex + 1) { pendingEmittedTexts.removeFirstOrNull() }
        } else {
            pendingEmittedTexts.clear()
            textFieldValue = TextFieldValue(
                text = query,
                selection = TextRange(query.length)
            )
        }
    }

    OutlinedTextField(
        value = textFieldValue,
        onValueChange = { updated ->
            val previousText = textFieldValue.text
            textFieldValue = updated
            if (updated.text != previousText) {
                if (pendingEmittedTexts.size >= 32) {
                    pendingEmittedTexts.removeFirstOrNull()
                }
                pendingEmittedTexts.addLast(updated.text)
                onQueryChange(updated.text)
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag("tracker_search_input"),
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = c.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "Search",
                tint = c.inkMuted,
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = {
            if (textFieldValue.text.isNotEmpty()) {
                IconButton(
                    onClick = {
                        pendingEmittedTexts.clear()
                        textFieldValue = TextFieldValue(text = "", selection = TextRange.Zero)
                        onQueryChange("")
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear search",
                        tint = c.inkSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Search
        ),
        keyboardActions = KeyboardActions(
            onSearch = { keyboardController?.hide() }
        ),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.orangePrimary,
            unfocusedBorderColor = c.cardBorder,
            focusedContainerColor = c.cardSurface,
            unfocusedContainerColor = c.cardSurface,
            focusedTextColor = c.inkPrimary,
            unfocusedTextColor = c.inkPrimary,
            cursorColor = c.orangePrimary
        )
    )
}

@Composable
fun SmallOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = TrackerColors.inkPrimary,
    borderColor: Color = TrackerColors.cardBorder,
    icon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 38.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = TrackerColors.cardSurface,
            contentColor = textColor
        )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun trackerTextFieldColors(): TextFieldColors {
    val c = TrackerColors
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.orangePrimary,
        unfocusedBorderColor = c.cardBorder,
        focusedLabelColor = c.orangePrimary,
        unfocusedLabelColor = c.inkSecondary,
        focusedContainerColor = c.cardSurface,
        unfocusedContainerColor = c.cardSurface,
        focusedTextColor = c.inkPrimary,
        unfocusedTextColor = c.inkPrimary,
        cursorColor = c.orangePrimary
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioDatePickerField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    var showPicker by remember { mutableStateOf(false) }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text("YYYY-MM-DD", color = c.inkMuted) },
        trailingIcon = {
            IconButton(onClick = { showPicker = true }) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = "Pick $label",
                    tint = c.orangePrimary
                )
            }
        },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = trackerTextFieldColors()
    )

    if (showPicker) {
        val initialMillis = remember(value) { FormatUtils.parseIsoDateToUtcMillis(value) }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = datePickerState.selectedDateMillis
                        if (millis != null) {
                            onValueChange(FormatUtils.formatUtcMillisToIso(millis))
                        }
                        showPicker = false
                    }
                ) {
                    Text("Select", color = c.orangePrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text("Cancel", color = c.inkSecondary)
                }
            },
            colors = DatePickerDefaults.colors(containerColor = c.cardSurface)
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioTimePickerField(
    label: String,
    value24: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    var showPicker by remember { mutableStateOf(false) }
    var useKeyboardInput by remember { mutableStateOf(false) }
    val displayTime = remember(value24) { FormatUtils.formatTime24To12Hour(value24) }

    Box(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = displayTime,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder = { Text("hh:mm AM/PM", color = c.inkMuted) },
            trailingIcon = {
                IconButton(onClick = { showPicker = true }) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = "Pick $label",
                        tint = c.orangePrimary
                    )
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = trackerTextFieldColors()
        )
        // Transparent click overlay so tapping anywhere on the field opens the time picker
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable { showPicker = true }
        )
    }

    if (showPicker) {
        val (initHour, initMinute) = remember(value24) {
            FormatUtils.parseTime24(value24) ?: (FormatUtils.parseTime24(FormatUtils.nowTime24()) ?: (12 to 0))
        }
        val timePickerState = rememberTimePickerState(
            initialHour = initHour,
            initialMinute = initMinute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showPicker = false },
            containerColor = c.cardSurface,
            titleContentColor = c.inkPrimary,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.inkPrimary
                    )
                    IconButton(onClick = { useKeyboardInput = !useKeyboardInput }) {
                        Icon(
                            imageVector = if (useKeyboardInput) Icons.Default.AccessTime else Icons.Default.Keyboard,
                            contentDescription = if (useKeyboardInput) "Switch to clock dial" else "Switch to keyboard input",
                            tint = c.orangePrimary
                        )
                    }
                }
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (useKeyboardInput) {
                        TimeInput(
                            state = timePickerState,
                            colors = TimePickerDefaults.colors(
                                containerColor = c.cardSurface,
                                periodSelectorSelectedContainerColor = c.orangeSoftBg,
                                periodSelectorSelectedContentColor = c.orangePrimary,
                                timeSelectorSelectedContainerColor = c.orangeSoftBg,
                                timeSelectorSelectedContentColor = c.orangePrimary
                            )
                        )
                    } else {
                        TimePicker(
                            state = timePickerState,
                            colors = TimePickerDefaults.colors(
                                containerColor = c.cardSurface,
                                clockDialColor = c.surfaceSoft,
                                selectorColor = c.orangePrimary,
                                periodSelectorSelectedContainerColor = c.orangeSoftBg,
                                periodSelectorSelectedContentColor = c.orangePrimary,
                                timeSelectorSelectedContainerColor = c.orangeSoftBg,
                                timeSelectorSelectedContentColor = c.orangePrimary
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onValueChange(
                            FormatUtils.formatHourMinuteTo24(
                                timePickerState.hour,
                                timePickerState.minute
                            )
                        )
                        showPicker = false
                    }
                ) {
                    Text("Select", color = c.orangePrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text("Cancel", color = c.inkSecondary)
                }
            }
        )
    }
}

@Composable
fun ConfirmDeleteDialog(
    title: String,
    message: String,
    confirmLabel: String = "Delete",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.cardSurface,
        titleContentColor = c.inkPrimary,
        textContentColor = c.inkSecondary,
        icon = {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = "Warning",
                tint = c.dangerRed
            )
        },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.dangerRed,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("confirm_delete_button")
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = c.inkSecondary)
            }
        }
    )
}
