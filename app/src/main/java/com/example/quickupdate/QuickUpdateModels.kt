package com.example.quickupdate

import androidx.compose.runtime.Immutable
import com.example.data.FormatUtils
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import java.util.UUID

enum class QuickUpdateSource {
    VOICE,
    BATCH
}

/**
 * Represents a single pending update inside a Quick Update session (either parsed from Hindi/Hinglish
 * speech or tapped in Quick Batch mode).
 *
 * Safety rules:
 * - Never auto-applies an uncertain match (`needsConfirmation == true` forces explicit selection/confirmation).
 * - Preserves unlimited change rounds (`allowAdditionalChangeRound = true`).
 */
@Immutable
data class QuickUpdateEntry(
    val id: String = UUID.randomUUID().toString().take(10),
    val source: QuickUpdateSource,
    val rawUtterance: String = "",
    val selectedProjectId: String = "",
    val candidateProjects: List<TrackerProject> = emptyList(),
    val targetStage: ProjectStage? = null,
    val isDirectClose: Boolean = false,
    val needsConfirmation: Boolean = false,
    val uncertaintyReason: String = "",
    val dateIso: String = FormatUtils.todayIso(),
    val time24: String = FormatUtils.nowTime24(),
    val confirmedByUser: Boolean = false
) {
    val isReadyToApply: Boolean
        get() = selectedProjectId.isNotBlank() &&
            targetStage != null &&
            (!needsConfirmation || confirmedByUser)
}
