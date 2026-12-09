package com.example.data

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class ProjectStage(
    val label: String,
    val nextActionLabel: String?
) {
    EDITING_CHAL_RAHI_HAI(
        label = "Editing chal rahi hai",
        nextActionLabel = "Edited"
    ),
    EDITED(
        label = "Edited",
        nextActionLabel = "Client ko bheja"
    ),
    CLIENT_KO_BHEJA(
        label = "Client ko bheja",
        nextActionLabel = "Client ne changes diye"
    ),
    CLIENT_NE_CHANGES_DIYE(
        label = "Client ne changes diye",
        nextActionLabel = "Changes ho gaye"
    ),
    CHANGES_HO_GAYE(
        label = "Changes ho gaye",
        nextActionLabel = "Project close"
    ),
    PROJECT_CLOSE(
        label = "Project close",
        nextActionLabel = null
    );

    fun nextStage(): ProjectStage? = when (this) {
        EDITING_CHAL_RAHI_HAI -> EDITED
        EDITED -> CLIENT_KO_BHEJA
        CLIENT_KO_BHEJA -> CLIENT_NE_CHANGES_DIYE
        CLIENT_NE_CHANGES_DIYE -> CHANGES_HO_GAYE
        CHANGES_HO_GAYE -> PROJECT_CLOSE
        PROJECT_CLOSE -> null
    }

    fun previousStage(): ProjectStage? = when (this) {
        EDITING_CHAL_RAHI_HAI -> null
        EDITED -> EDITING_CHAL_RAHI_HAI
        CLIENT_KO_BHEJA -> EDITED
        CLIENT_NE_CHANGES_DIYE -> CLIENT_KO_BHEJA
        CHANGES_HO_GAYE -> CLIENT_NE_CHANGES_DIYE
        PROJECT_CLOSE -> CHANGES_HO_GAYE
    }

    fun canDirectClose(): Boolean =
        this == EDITING_CHAL_RAHI_HAI || this == EDITED || this == CLIENT_KO_BHEJA

    companion object {
        fun fromRaw(raw: String?): ProjectStage =
            entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) ||
                    it.label.equals(raw, ignoreCase = true)
            } ?: EDITING_CHAL_RAHI_HAI
    }
}

enum class ShootDuration(val label: String) {
    HALF_DAY("Half Day"),
    FULL_DAY("Full Day");

    companion object {
        fun fromRaw(raw: String?): ShootDuration =
            entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) ||
                    it.label.equals(raw, ignoreCase = true)
            } ?: FULL_DAY
    }
}

enum class ShootStyle(val label: String) {
    CANDID("Candid"),
    TRADITIONAL("Traditional"),
    CANDID_TRAD("Candid + Trad");

    companion object {
        fun fromRaw(raw: String?): ShootStyle =
            entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) ||
                    it.label.equals(raw, ignoreCase = true)
            } ?: CANDID
    }
}

enum class PaymentCategory(val label: String) {
    EDITING("Editing"),
    SHOOT("Shoot");

    companion object {
        fun fromRaw(raw: String?): PaymentCategory =
            entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) ||
                    it.label.equals(raw, ignoreCase = true)
            } ?: EDITING
    }
}

enum class PaymentBadgeStatus(val label: String) {
    PAID("Paid"),
    PARTIAL("Partial"),
    UNPAID("Unpaid")
}

@Keep
@Immutable
@IgnoreExtraProperties
data class ProjectLogEntry(
    val timestamp: String = "",
    val action: String = "",
    val note: String = "",
    val eventAt: String = "",
    val fromStage: String = "",
    val toStage: String = ""
)

@Keep
@Immutable
@IgnoreExtraProperties
data class TrackerProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val client: String = "",
    val projectName: String = "",
    val workType: String = "", // Legacy optional field preserved for existing Firestore documents
    val quantity: Int = 1,
    val amount: Double = 0.0,
    val editDate: String = "",
    val editedDate: String = "",
    val editedAt: String = "",
    val sentToClientAt: String = "",
    val changesRequestedAt: String = "",
    val changesDoneAt: String = "",
    val closedAt: String = "",
    val driveNumber: String = "",
    val notes: String = "",
    val status: String = ProjectStage.EDITING_CHAL_RAHI_HAI.name,
    val history: List<ProjectLogEntry> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun stageEnum(): ProjectStage = ProjectStage.fromRaw(status)

    /** Returns the recorded actual completion date/time string for a given workflow stage. */
    fun timestampForStage(stage: ProjectStage): String = when (stage) {
        ProjectStage.EDITING_CHAL_RAHI_HAI -> editDate
        ProjectStage.EDITED -> editedAt.ifBlank { editedDate }
        ProjectStage.CLIENT_KO_BHEJA -> sentToClientAt
        ProjectStage.CLIENT_NE_CHANGES_DIYE -> changesRequestedAt
        ProjectStage.CHANGES_HO_GAYE -> changesDoneAt
        ProjectStage.PROJECT_CLOSE -> closedAt
    }

    /** Sort key for completion ordering (newest Edited date/time first, falling back to closedAt/editDate). */
    fun editedSortKey(): String = editedAt.ifBlank { editedDate.ifBlank { closedAt.ifBlank { editDate } } }

    /**
     * Business rule:
     * - EDITING_CHAL_RAHI_HAI -> NOT earned (still in Editing Pending).
     * - EDITED, CLIENT_KO_BHEJA, CLIENT_NE_CHANGES_DIYE, CHANGES_HO_GAYE, PROJECT_CLOSE -> EARNED once.
     *
     * Direct Project Close from EDITING_CHAL_RAHI_HAI counts as Editing Completed (counted once).
     * Projects already marked EDITED that later reach PROJECT_CLOSE remain counted once (no duplicates).
     * Undoing via Pichhla Step back to EDITING_CHAL_RAHI_HAI removes earnings and restores Editing Pending.
     */
    fun isEditingEarned(): Boolean = stageEnum() != ProjectStage.EDITING_CHAL_RAHI_HAI
}

@Immutable
data class WorkflowTransitionRequest(
    val project: TrackerProject,
    val targetStage: ProjectStage,
    val isDirectClose: Boolean = false
) {
    val title: String
        get() = if (isDirectClose) {
            "Seedha close — Date & Time"
        } else {
            "${targetStage.label} — Date & Time"
        }

    val promptQuestion: String
        get() = when (targetStage) {
            ProjectStage.EDITED -> "Editing kis date aur time ko complete hui?"
            ProjectStage.CLIENT_KO_BHEJA -> "Client ko video kis date aur time par bheja?"
            ProjectStage.CLIENT_NE_CHANGES_DIYE -> "Client ne changes kis date aur time par diye?"
            ProjectStage.CHANGES_HO_GAYE -> "Changes kis date aur time ko complete hue?"
            ProjectStage.PROJECT_CLOSE -> "Project kis date aur time ko close hua?"
            ProjectStage.EDITING_CHAL_RAHI_HAI -> "Editing kis date aur time ko shuru hui?"
        }
}

@Keep
@Immutable
@IgnoreExtraProperties
data class TrackerShoot(
    @DocumentId val id: String = "",
    val userId: String = "",
    val client: String = "",
    val functionName: String = "",
    val shootDate: String = "",
    val amount: Double = 0.0,
    val duration: String = ShootDuration.FULL_DAY.name,
    val style: String = ShootStyle.CANDID.name,
    val venue: String = "",
    val notes: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun durationEnum(): ShootDuration = ShootDuration.fromRaw(duration)
    fun styleEnum(): ShootStyle = ShootStyle.fromRaw(style)
}

@Keep
@Immutable
@IgnoreExtraProperties
data class TrackerPayment(
    @DocumentId val id: String = "",
    val userId: String = "",
    val amount: Double = 0.0,
    val date: String = "",
    val note: String = "",
    val category: String = PaymentCategory.EDITING.name,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun categoryEnum(): PaymentCategory = PaymentCategory.fromRaw(category)
}

@Keep
@Immutable
@IgnoreExtraProperties
data class PrivacyLockSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val pinHash: String = "",
    val biometricEnabled: Boolean = true,
    val autoLockSeconds: Int = 60,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun hasPin(): Boolean = pinHash.isNotBlank()
}

@Immutable
data class VideoPricingItem(
    val number: Int,
    val name: String,
    val price: Double
)

object VideoPricingCatalog {
    val items: List<VideoPricingItem> = listOf(
        VideoPricingItem(1, "Full Teaser All Functions, Cine & Tradition", 2500.0),
        VideoPricingItem(2, "Traditional Teaser", 2000.0),
        VideoPricingItem(3, "Engagement / Reception / Anniversary / Pre-Wedding Teaser", 1500.0),
        VideoPricingItem(4, "Cinematic Film", 1500.0),
        VideoPricingItem(5, "Full Video – Wedding", 1200.0),
        VideoPricingItem(6, "Full Video – Engagement / Reception / Anniversary", 1000.0),
        VideoPricingItem(7, "Short Function Having 2 Camera", 800.0),
        VideoPricingItem(8, "Short Functions With Single Camera", 600.0),
        VideoPricingItem(9, "Reels", 500.0)
    )

    fun findByName(name: String): VideoPricingItem? =
        items.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
}
