package com.example.ui.quickupdate

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.FormatUtils
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.quickupdate.QuickUpdateEntry
import com.example.ui.theme.TrackerColors

internal val QuickUpdateStages = listOf(
    ProjectStage.EDITED to "Edited",
    ProjectStage.CLIENT_KO_BHEJA to "Sent",
    ProjectStage.CLIENT_NE_CHANGES_DIYE to "+Changes",
    ProjectStage.CHANGES_HO_GAYE to "Changes Done",
    ProjectStage.PROJECT_CLOSE to "Close"
)

@Composable
internal fun QuickUpdateQueueCard(
    entry: QuickUpdateEntry,
    allProjects: List<TrackerProject>,
    onSelectProject: (projectId: String) -> Unit,
    onSelectStage: (stage: ProjectStage) -> Unit,
    onConfirmUncertain: () -> Unit,
    onRemove: () -> Unit
) {
    val c = TrackerColors
    val selectedProject = allProjects.firstOrNull { it.id == entry.selectedProjectId }
    val showNeedsConfirm = entry.needsConfirmation && !entry.confirmedByUser
    val borderColor = if (showNeedsConfirm) c.pendingAmber else c.paidGreen.copy(alpha = 0.45f)
    val bgColor = if (showNeedsConfirm) c.pendingAmber.copy(alpha = 0.08f) else c.pageBackground

    val nextRoundHint = if (selectedProject != null && entry.targetStage != null) {
        val (req, done) = FormatUtils.countChangeRounds(selectedProject)
        when (entry.targetStage) {
            ProjectStage.CLIENT_NE_CHANGES_DIYE -> " (Round ${req + 1})"
            ProjectStage.CHANGES_HO_GAYE -> if (done >= 1 || req >= 2) " (Round ${done + 1})" else ""
            else -> ""
        }
    } else {
        ""
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("quick_update_queue_card_${entry.id}"),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.2.dp, borderColor)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (showNeedsConfirm) Icons.Default.HelpOutline else Icons.Default.CheckCircle,
                        contentDescription = if (showNeedsConfirm) "Needs confirmation" else "Ready",
                        tint = if (showNeedsConfirm) c.pendingAmber else c.paidGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (selectedProject != null) {
                            "${selectedProject.client} • ${selectedProject.projectName}"
                        } else {
                            "Project select karein"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("quick_update_remove_${entry.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Remove update",
                        tint = c.inkMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (entry.rawUtterance.isNotBlank()) {
                Text(
                    text = "\"${entry.rawUtterance}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (showNeedsConfirm && entry.uncertaintyReason.isNotBlank()) {
                Text(
                    text = entry.uncertaintyReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.pendingAmber,
                    fontWeight = FontWeight.Medium
                )
            }

            if (!showNeedsConfirm && entry.targetStage != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = c.orangePrimary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "${entry.targetStage.label}$nextRoundHint",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.orangePrimary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = "${FormatUtils.formatDateDisplay(entry.dateIso)} • ${FormatUtils.formatTime24To12Hour(entry.time24)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.inkMuted
                    )
                }
            }

            if (showNeedsConfirm) {
                // Candidate project picker (never updates wrong project on uncertainty)
                val candidates = entry.candidateProjects.ifEmpty {
                    allProjects.filter { it.stageEnum() != ProjectStage.PROJECT_CLOSE }.ifEmpty { allProjects }.take(6)
                }
                if (candidates.isNotEmpty()) {
                    Text(
                        text = "Sahi project chunein:",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.inkSecondary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        candidates.take(5).forEach { cand ->
                            val isChosen = cand.id == entry.selectedProjectId
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectProject(cand.id) }
                                    .testTag("quick_update_pick_project_${cand.id}"),
                                shape = RoundedCornerShape(10.dp),
                                color = if (isChosen) c.orangePrimary.copy(alpha = 0.14f) else c.cardSurface,
                                border = BorderStroke(
                                    width = if (isChosen) 1.4.dp else 1.dp,
                                    color = if (isChosen) c.orangePrimary else c.cardBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${cand.client} — ${cand.projectName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = c.inkPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = cand.stageEnum().label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.inkMuted
                                        )
                                    }
                                    if (isChosen) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = c.orangePrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Stage picker
                Text(
                    text = "Status chunein:",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.inkSecondary,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuickUpdateStages.forEach { (stage, shortLabel) ->
                        val active = entry.targetStage == stage
                        FilterChip(
                            selected = active,
                            onClick = { onSelectStage(stage) },
                            label = { Text(shortLabel, fontSize = 11.5.sp) }
                        )
                    }
                }

                Button(
                    onClick = onConfirmUncertain,
                    enabled = entry.selectedProjectId.isNotBlank() && entry.targetStage != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .testTag("quick_update_confirm_item_${entry.id}"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.paidGreen,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Confirm This Update", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
internal fun QuickBatchProjectRow(
    project: TrackerProject,
    queuedStage: ProjectStage?,
    onSelectBatchStage: (ProjectStage) -> Unit
) {
    val c = TrackerColors
    val currentStage = project.stageEnum()
    val (reqRounds, doneRounds) = FormatUtils.countChangeRounds(project)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("quick_batch_row_${project.id}"),
        shape = RoundedCornerShape(14.dp),
        color = if (queuedStage != null) c.orangePrimary.copy(alpha = 0.08f) else c.pageBackground,
        border = BorderStroke(
            width = if (queuedStage != null) 1.3.dp else 1.dp,
            color = if (queuedStage != null) c.orangePrimary else c.cardBorder
        )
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
                        text = project.client,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${project.projectName} • ${currentStage.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (reqRounds > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.orangePrimary.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "R$reqRounds ($doneRounds done)",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.orangePrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QuickUpdateStages.forEach { (stage, label) ->
                    val isSelected = queuedStage == stage
                    val chipText = if (stage == ProjectStage.CLIENT_NE_CHANGES_DIYE && reqRounds > 0) {
                        "+Changes (R${reqRounds + 1})"
                    } else {
                        label
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectBatchStage(stage) },
                        label = {
                            Text(
                                text = chipText,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("batch_chip_${project.id}_${stage.name}")
                    )
                }
            }
        }
    }
}
