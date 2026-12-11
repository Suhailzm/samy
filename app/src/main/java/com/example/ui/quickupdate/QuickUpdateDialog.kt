package com.example.ui.quickupdate

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.data.FormatUtils
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.quickupdate.*
import com.example.ui.theme.TrackerColors

private enum class QuickUpdateTab {
    VOICE,
    BATCH
}

/**
 * Minimal-tap native Jetpack Compose Smart Quick Project Update dialog:
 * - Voice tab: Hindi & Hinglish Android SpeechRecognizer supporting multi-project updates in one session,
 *   safe confirmation on uncertain matches, and quick typed command fallback.
 * - Quick Batch tab: 1-tap batch updates across active projects with unlimited change rounds (R1, R2, R3...).
 * - Requires NO Accessibility, SMS, or WhatsApp Notification Access permissions.
 */
@Composable
fun QuickUpdateDialog(
    projects: List<TrackerProject>,
    isSubmitting: Boolean,
    onApplyUpdates: (entries: List<QuickUpdateEntry>, onDone: () -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    val context = LocalContext.current

    var activeTab by remember { mutableStateOf(QuickUpdateTab.VOICE) }
    var isListening by remember { mutableStateOf(false) }
    var liveTranscript by remember { mutableStateOf("") }
    var voiceStatusMessage by remember { mutableStateOf<String?>(null) }
    var manualCommandText by remember { mutableStateOf("") }
    var batchSearchQuery by remember { mutableStateOf("") }
    var includeClosedInBatch by remember { mutableStateOf(false) }

    var eventDateIso by remember { mutableStateOf(FormatUtils.todayIso()) }
    var eventTime24 by remember { mutableStateOf(FormatUtils.nowTime24()) }

    val sessionQueue = remember { mutableStateListOf<QuickUpdateEntry>() }

    val handleRecognizedText: (String) -> Unit = remember(projects, eventDateIso, eventTime24) {
        { spoken ->
            val clean = spoken.trim()
            if (clean.isNotEmpty()) {
                val parsed = HindiHinglishVoiceParser.parseUtterance(
                    rawUtterance = clean,
                    projects = projects,
                    dateIso = eventDateIso.ifBlank { FormatUtils.todayIso() },
                    time24 = eventTime24.ifBlank { FormatUtils.nowTime24() }
                )
                sessionQueue.addAll(parsed)
                liveTranscript = ""
                voiceStatusMessage = if (parsed.any { it.needsConfirmation }) {
                    "Kuch updates unclear hain — niche confirm karein."
                } else {
                    "${parsed.size} update queue mein add ho gaya. Aur bol sakte hain ya Apply dabaein."
                }
            }
        }
    }

    val recognizer = remember(context) {
        VoiceCommandRecognizer(
            context = context,
            onPartialResult = { partial -> liveTranscript = partial },
            onFinalResult = { finalText -> handleRecognizedText(finalText) },
            onListeningChanged = { listening -> isListening = listening },
            onError = { err -> voiceStatusMessage = err }
        )
    }

    DisposableEffect(recognizer) {
        onDispose { recognizer.stopListening() }
    }

    // Fallback system speech prompt if direct SpeechRecognizer service isn't available
    val speechActivityFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty()
            val best = matches.firstOrNull { it.isNotBlank() }
            if (!best.isNullOrBlank()) {
                handleRecognizedText(best)
            }
        }
    }

    val startVoiceCapture: () -> Unit = {
        voiceStatusMessage = null
        liveTranscript = ""
        if (VoiceCommandRecognizer.isAvailable(context)) {
            recognizer.startListening()
        } else {
            runCatching {
                speechActivityFallbackLauncher.launch(
                    VoiceCommandRecognizer.buildRecognizerIntent(context.packageName)
                )
            }.onFailure {
                voiceStatusMessage = "Voice recognition available nahi hai — niche Hinglish command type karein."
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceCapture()
        } else {
            voiceStatusMessage = "Microphone permission deny hui — aap niche Hinglish command type ya Quick Batch use kar sakte hain."
        }
    }

    val onMicTap: () -> Unit = {
        if (isListening) {
            recognizer.stopListening()
        } else {
            val hasMicPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMicPermission) {
                startVoiceCapture()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val batchProjects = remember(projects, batchSearchQuery, includeClosedInBatch) {
        val q = batchSearchQuery.trim()
        projects
            .distinctBy { it.id }
            .filter { p ->
                val stageOk = includeClosedInBatch || p.stageEnum() != ProjectStage.PROJECT_CLOSE
                val queryOk = q.isEmpty() ||
                    p.client.contains(q, ignoreCase = true) ||
                    p.projectName.contains(q, ignoreCase = true)
                stageOk && queryOk
            }
            .sortedWith(
                compareBy<TrackerProject> { if (it.stageEnum() == ProjectStage.PROJECT_CLOSE) 1 else 0 }
                    .thenByDescending { it.editedSortKey() }
                    .thenByDescending { it.editDate }
            )
    }

    val readyCount = sessionQueue.count { it.isReadyToApply }
    val unconfirmedCount = sessionQueue.count { !it.isReadyToApply }

    Dialog(
        onDismissRequest = {
            if (!isSubmitting) {
                recognizer.stopListening()
                onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 18.dp)
                .widthIn(max = 540.dp)
                .heightIn(max = 760.dp)
                .testTag("quick_update_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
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
                                .background(c.orangePrimary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = "Quick Project Update",
                                tint = c.orangePrimary
                            )
                        }
                        Column {
                            Text(
                                text = "Quick Project Update",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Hindi/Hinglish voice ya 1-tap batch updates",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            recognizer.stopListening()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("quick_update_close_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = c.inkMuted)
                    }
                }

                // Minimal 2-Tab Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.pageBackground)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuickTabButton(
                        title = "Voice (Bolkar)",
                        icon = Icons.Default.Mic,
                        selected = activeTab == QuickUpdateTab.VOICE,
                        onClick = { activeTab = QuickUpdateTab.VOICE },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_update_tab_voice")
                    )
                    QuickTabButton(
                        title = "Quick Batch",
                        icon = Icons.Default.Checklist,
                        selected = activeTab == QuickUpdateTab.BATCH,
                        onClick = {
                            recognizer.stopListening()
                            activeTab = QuickUpdateTab.BATCH
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_update_tab_batch")
                    )
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Date & Time row (auto-filled with actual current date & time)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = eventDateIso,
                            onValueChange = { eventDateIso = it },
                            label = { Text("Date") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("quick_update_date_input")
                        )
                        OutlinedTextField(
                            value = eventTime24,
                            onValueChange = { eventTime24 = it },
                            label = { Text("Time") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.75f)
                                .testTag("quick_update_time_input")
                        )
                    }

                    if (activeTab == QuickUpdateTab.VOICE) {
                        // Big 1-Tap Hindi/Hinglish Mic Card
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = if (isListening) c.orangePrimary.copy(alpha = 0.14f) else c.pageBackground,
                            border = BorderStroke(
                                width = if (isListening) 1.5.dp else 1.dp,
                                color = if (isListening) c.orangePrimary else c.cardBorder
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onMicTap,
                                    enabled = !isSubmitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 54.dp)
                                        .testTag("quick_update_mic_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isListening) c.dangerRed else c.orangePrimary,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(
                                        imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                                        contentDescription = if (isListening) "Stop listening" else "Speak command",
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (isListening) "Sun raha hoon... (Tap to Stop)" else "Tap & Speak (Hindi / Hinglish)",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }

                                if (liveTranscript.isNotBlank()) {
                                    Text(
                                        text = "\"$liveTranscript\"",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.inkPrimary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                if (!voiceStatusMessage.isNullOrBlank()) {
                                    Text(
                                        text = voiceStatusMessage!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.inkSecondary
                                    )
                                }

                                // Quick examples row
                                Text(
                                    text = "Examples: \"Niharika ka teaser client ko bhej diya\" • \"Siddharth ke changes aa gaye\" • \"Umang ke changes complete ho gaye\" • \"Aman Deep ka project close kar do\"",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.inkMuted
                                )
                            }
                        }

                        // Quick Hinglish text command bar (great when mic is noisy or hands on keyboard)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = manualCommandText,
                                onValueChange = { manualCommandText = it },
                                placeholder = { Text("Ya Hinglish command likhein...") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("quick_update_text_command_input")
                            )
                            Button(
                                onClick = {
                                    if (manualCommandText.isNotBlank()) {
                                        handleRecognizedText(manualCommandText)
                                        manualCommandText = ""
                                    }
                                },
                                enabled = manualCommandText.isNotBlank() && !isSubmitting,
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("quick_update_parse_text_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.inkPrimary,
                                    contentColor = c.cardSurface
                                )
                            ) {
                                Text("Add", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        // Quick Batch Mode for catching up after editing
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = batchSearchQuery,
                                onValueChange = { batchSearchQuery = it },
                                placeholder = { Text("Client ya project search karein...") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("quick_batch_search_input")
                            )
                            FilterChip(
                                selected = includeClosedInBatch,
                                onClick = { includeClosedInBatch = !includeClosedInBatch },
                                label = { Text("Closed", fontSize = 11.5.sp) }
                            )
                        }

                        if (batchProjects.isEmpty()) {
                            Text(
                                text = "Koi matching project nahi mila.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkMuted
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                batchProjects.take(30).forEach { project ->
                                    val existingIdx = sessionQueue.indexOfFirst {
                                        it.source == QuickUpdateSource.BATCH && it.selectedProjectId == project.id
                                    }
                                    val queuedStage = if (existingIdx >= 0) sessionQueue[existingIdx].targetStage else null
                                    QuickBatchProjectRow(
                                        project = project,
                                        queuedStage = queuedStage,
                                        onSelectBatchStage = { stage ->
                                            if (existingIdx >= 0 && sessionQueue[existingIdx].targetStage == stage) {
                                                // Toggle off
                                                sessionQueue.removeAt(existingIdx)
                                            } else {
                                                val newEntry = QuickUpdateEntry(
                                                    source = QuickUpdateSource.BATCH,
                                                    selectedProjectId = project.id,
                                                    candidateProjects = listOf(project),
                                                    targetStage = stage,
                                                    isDirectClose = stage == ProjectStage.PROJECT_CLOSE &&
                                                        project.stageEnum().canDirectClose(),
                                                    needsConfirmation = false,
                                                    confirmedByUser = true,
                                                    dateIso = eventDateIso.ifBlank { FormatUtils.todayIso() },
                                                    time24 = eventTime24.ifBlank { FormatUtils.nowTime24() }
                                                )
                                                if (existingIdx >= 0) {
                                                    sessionQueue[existingIdx] = newEntry
                                                } else {
                                                    sessionQueue.add(newEntry)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Session Queue (multiple updates in one session)
                    if (sessionQueue.isNotEmpty()) {
                        HorizontalDivider(color = c.cardBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Session Queue (${sessionQueue.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = c.inkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(
                                onClick = { sessionQueue.clear() },
                                modifier = Modifier.heightIn(min = 36.dp)
                            ) {
                                Text("Clear All", color = c.inkMuted, fontSize = 12.sp)
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            sessionQueue.forEachIndexed { index, entry ->
                                QuickUpdateQueueCard(
                                    entry = entry,
                                    allProjects = projects,
                                    onSelectProject = { pid ->
                                        val proj = projects.firstOrNull { it.id == pid }
                                        sessionQueue[index] = entry.copy(
                                            selectedProjectId = pid,
                                            isDirectClose = entry.targetStage == ProjectStage.PROJECT_CLOSE &&
                                                proj?.stageEnum()?.canDirectClose() == true
                                        )
                                    },
                                    onSelectStage = { stage ->
                                        val proj = projects.firstOrNull { it.id == entry.selectedProjectId }
                                        sessionQueue[index] = entry.copy(
                                            targetStage = stage,
                                            isDirectClose = stage == ProjectStage.PROJECT_CLOSE &&
                                                proj?.stageEnum()?.canDirectClose() == true
                                        )
                                    },
                                    onConfirmUncertain = {
                                        sessionQueue[index] = entry.copy(
                                            confirmedByUser = true,
                                            needsConfirmation = false
                                        )
                                    },
                                    onRemove = { sessionQueue.removeAt(index) }
                                )
                            }
                        }
                    }
                }

                // Footer Apply Button
                HorizontalDivider(color = c.cardBorder)
                if (unconfirmedCount > 0) {
                    Text(
                        text = "$unconfirmedCount uncertain update(s) ko upar confirm karein ya remove karein.",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.pendingAmber,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            recognizer.stopListening()
                            onDismiss()
                        },
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .weight(0.8f)
                            .heightIn(min = 48.dp)
                            .testTag("quick_update_cancel_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Close", color = c.inkSecondary)
                    }
                    Button(
                        onClick = {
                            recognizer.stopListening()
                            val snapshot = sessionQueue.map {
                                it.copy(
                                    dateIso = eventDateIso.ifBlank { FormatUtils.todayIso() },
                                    time24 = eventTime24.ifBlank { FormatUtils.nowTime24() }
                                )
                            }
                            onApplyUpdates(snapshot) {
                                sessionQueue.clear()
                                onDismiss()
                            }
                        },
                        enabled = !isSubmitting && readyCount > 0 && unconfirmedCount == 0,
                        modifier = Modifier
                            .weight(1.5f)
                            .heightIn(min = 48.dp)
                            .testTag("quick_update_apply_all_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.paidGreen,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (readyCount <= 1) "Save Update" else "Save $readyCount Updates",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTabButton(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = TrackerColors
    Surface(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) c.cardSurface else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, c.cardBorder) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) c.orangePrimary else c.inkMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) c.inkPrimary else c.inkMuted,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
