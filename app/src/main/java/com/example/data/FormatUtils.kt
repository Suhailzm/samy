package com.example.data

import androidx.compose.runtime.Immutable
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToLong

@Immutable
data class EditingEarningsMetrics(
    val totalProjects: Int = 0,
    val editedProjectsCount: Int = 0,
    val totalEditingEarnings: Double = 0.0,
    val editPending: Double = 0.0,
    val editingPaisaReceived: Double = 0.0,
    val editingAdvanceReceived: Double = 0.0,
    val editingRemaining: Double = 0.0,
    val additionalEditingPaymentsReceived: Double = 0.0,
    val periodEditingWorkCompleted: Double = 0.0,
    val periodEditingPaymentsReceived: Double = 0.0,
    val openingAdvanceBalance: Double = 0.0,
    val openingPaymentDue: Double = 0.0,
    val paymentsAdjusted: Double = 0.0
)

@Immutable
data class ShootEarningsMetrics(
    val totalShoots: Int = 0,
    val shootTotalEarned: Double = 0.0,
    val shootPaisaReceived: Double = 0.0,
    val shootAdvanceReceived: Double = 0.0,
    val shootRemaining: Double = 0.0
)

@Immutable
data class DashboardMetrics(
    val editing: EditingEarningsMetrics = EditingEarningsMetrics(),
    val shoot: ShootEarningsMetrics = ShootEarningsMetrics()
)

object FormatUtils {
    private val isoDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
    }
    private val utcIsoDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val time24Format = SimpleDateFormat("HH:mm", Locale.US).apply {
        isLenient = false
    }
    private val time12DisplayFormat = SimpleDateFormat("hh:mm a", Locale.ENGLISH)
    private val isoDateTimeFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply {
        isLenient = false
    }
    private val displayDateFormat = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH)
    private val displayDateTimeFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
    private val logTimestampFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
    private val dateDisplayCache = ConcurrentHashMap<String, String>()
    private val dateTimeDisplayCache = ConcurrentHashMap<String, String>()

    const val MASKED_AMOUNT = "••••"

    fun todayIso(): String = synchronized(isoDateFormat) {
        isoDateFormat.format(Date())
    }

    fun nowTime24(): String = synchronized(time24Format) {
        time24Format.format(Date())
    }

    fun formatUtcMillisToIso(millis: Long): String = synchronized(utcIsoDateFormat) {
        utcIsoDateFormat.format(Date(millis))
    }

    fun parseIsoDateToUtcMillis(iso: String): Long? {
        val trimmed = iso.trim()
        if (trimmed.isBlank()) return null
        return try {
            synchronized(utcIsoDateFormat) { utcIsoDateFormat.parse(trimmed)?.time }
        } catch (_: Exception) {
            null
        }
    }

    fun isValidIsoDate(iso: String): Boolean {
        val trimmed = iso.trim()
        if (trimmed.length != 10) return false
        return try {
            synchronized(isoDateFormat) { isoDateFormat.parse(trimmed) != null }
        } catch (_: Exception) {
            false
        }
    }

    fun parseTime24(time24: String): Pair<Int, Int>? {
        val parts = time24.trim().split(":")
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    fun formatHourMinuteTo24(hour: Int, minute: Int): String =
        String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    fun formatTime24To12Hour(time24: String): String {
        val parsed = parseTime24(time24) ?: return time24
        val normalized = formatHourMinuteTo24(parsed.first, parsed.second)
        return try {
            val date = synchronized(time24Format) { time24Format.parse(normalized) }
            if (date != null) synchronized(time12DisplayFormat) { time12DisplayFormat.format(date) } else normalized
        } catch (_: Exception) {
            normalized
        }
    }

    fun combineDateAndTimeIso(dateIso: String, time24: String): String {
        val cleanDate = dateIso.trim().take(10)
        val parsedTime = parseTime24(time24)
        val cleanTime = if (parsedTime != null) {
            formatHourMinuteTo24(parsedTime.first, parsedTime.second)
        } else {
            nowTime24()
        }
        return "${cleanDate}T${cleanTime}"
    }

    fun extractDatePart(dateTimeIso: String): String {
        val trimmed = dateTimeIso.trim()
        val idx = trimmed.indexOf('T')
        return if (idx > 0) trimmed.substring(0, idx) else trimmed.take(10)
    }

    /**
     * Extracts a `yyyy-MM-dd` ISO date from an existing status history entry,
     * preferring `eventAt` ("yyyy-MM-dd'T'HH:mm") and falling back to legacy display `timestamp`
     * ("dd MMM yyyy, hh:mm a" or "dd MMM yyyy").
     */
    fun extractIsoDateFromLogEntry(entry: ProjectLogEntry): String {
        val fromEvent = extractDatePart(entry.eventAt)
        if (isValidIsoDate(fromEvent)) return fromEvent

        val rawTs = entry.timestamp.trim()
        if (rawTs.isBlank()) return ""
        val parsed = try {
            synchronized(displayDateTimeFormat) { displayDateTimeFormat.parse(rawTs) }
        } catch (_: Exception) {
            try {
                synchronized(displayDateFormat) { displayDateFormat.parse(rawTs.substringBefore(",").trim()) }
            } catch (_: Exception) {
                null
            }
        } ?: return ""
        return synchronized(isoDateFormat) { isoDateFormat.format(parsed) }
    }

    /**
     * Converts a Firestore Timestamp to local `yyyy-MM-dd` ISO date (last-resort fallback only
     * when explicit project/shoot/payment dates are blank).
     */
    fun timestampToIsoDate(timestamp: com.google.firebase.Timestamp?): String {
        val date = timestamp?.toDate() ?: return ""
        return synchronized(isoDateFormat) { isoDateFormat.format(date) }
    }

    fun nowLogTimestamp(): String = synchronized(logTimestampFormat) {
        logTimestampFormat.format(Date())
    }

    fun formatDateDisplay(iso: String): String {
        if (iso.isBlank()) return "Not set"
        dateDisplayCache[iso]?.let { return it }
        val formatted = try {
            val parsed = synchronized(isoDateFormat) { isoDateFormat.parse(iso) }
            if (parsed != null) synchronized(displayDateFormat) { displayDateFormat.format(parsed) } else iso
        } catch (_: Exception) {
            iso
        }
        if (dateDisplayCache.size < 512) {
            dateDisplayCache[iso] = formatted
        }
        return formatted
    }

    /**
     * Formats a local ISO date-time ("yyyy-MM-dd'T'HH:mm") to "18 Nov 2026, 02:30 PM",
     * gracefully falling back to date-only formatting for legacy date strings ("yyyy-MM-dd").
     */
    fun formatDateTimeDisplay(isoOrDate: String): String {
        val trimmed = isoOrDate.trim()
        if (trimmed.isBlank()) return "Not set"
        if (!trimmed.contains('T')) return formatDateDisplay(trimmed)
        dateTimeDisplayCache[trimmed]?.let { return it }
        val formatted = try {
            val parsed = synchronized(isoDateTimeFormat) { isoDateTimeFormat.parse(trimmed) }
            if (parsed != null) {
                synchronized(displayDateTimeFormat) { displayDateTimeFormat.format(parsed) }
            } else {
                trimmed
            }
        } catch (_: Exception) {
            trimmed
        }
        if (dateTimeDisplayCache.size < 512) {
            dateTimeDisplayCache[trimmed] = formatted
        }
        return formatted
    }

    /**
     * Formats numeric values into Indian numbering system (e.g. ₹1,25,000).
     * Always formats from numeric Double; never parses formatted strings back for calculations.
     */
    fun formatCurrency(amount: Double, symbol: String = "₹", currencyCode: String = "INR"): String {
        val safeAmount = if (amount.isFinite()) amount else 0.0
        val isNegative = safeAmount < 0.0
        val absVal = kotlin.math.abs(safeAmount)
        val rounded = (absVal * 100.0).roundToLong()
        val whole = rounded / 100L
        val decimals = rounded % 100L

        val formattedWhole = if (currencyCode.equals("INR", ignoreCase = true) || symbol == "₹") {
            formatIndianInteger(whole)
        } else {
            DecimalFormat("#,##0").format(whole)
        }

        val decimalPart = if (decimals > 0L) String.format(Locale.US, ".%02d", decimals) else ""
        val sign = if (isNegative) "-" else ""
        return "$sign$symbol$formattedWhole$decimalPart"
    }

    fun formatMaskedCurrency(amount: Double, unlocked: Boolean): String =
        if (unlocked) formatCurrency(amount) else MASKED_AMOUNT

    private fun formatIndianInteger(value: Long): String {
        val str = value.toString()
        if (str.length <= 3) return str
        val lastThree = str.takeLast(3)
        val rest = str.dropLast(3)
        val sb = StringBuilder()
        var i = rest.length
        while (i > 0) {
            val start = max(0, i - 2)
            if (sb.isNotEmpty()) sb.insert(0, ',')
            sb.insert(0, rest.substring(start, i))
            i = start
        }
        return "$sb,$lastThree"
    }

    fun roundMoney(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return (value * 100.0).roundToLong() / 100.0
    }

    /**
     * Strictly separates Editing earnings and Shoot earnings so the two income streams
     * are NEVER mixed. Uses single-pass accumulation for zero intermediate list allocations.
     *
     * Rules:
     * - Editing Pending = ONLY projects currently in EDITING_CHAL_RAHI_HAI status.
     * - Total Editing earnings = ONLY projects whose editing is completed (`isEditingEarned()`, i.e.
     *   EDITED and later stages, including direct PROJECT_CLOSE), counted strictly once per project ID
     *   (moving from EDITED to Client ko bheja / Changes / Project Close never double-counts earnings).
     * - Editing ka itna paisa lena hai (`editingRemaining`) =
     *   max(0, Total Editing Earnings - Total Payments Received Against Editing Projects, including advances).
     * - Editing advance received =
     *   max(0, Total Payments Received Against Editing Projects - Total Editing Earnings).
     * - Shoot ka itna paisa lena hai (`shootRemaining`) =
     *   max(0, Total Shoot Amount - Total Payments Received Against Shoot Records, including advances).
     * - Every project, shoot, and payment ID is deduplicated so no record is ever counted twice.
     */
    fun computeDashboardMetrics(
        projects: List<TrackerProject>,
        shoots: List<TrackerShoot>,
        payments: List<TrackerPayment>
    ): DashboardMetrics {
        val seenProjectIds = HashSet<String>(projects.size)
        var uniqueProjectCount = 0
        var editedProjectsCount = 0
        var rawTotalEditingEarned = 0.0
        var rawEditPending = 0.0

        for (p in projects) {
            if (p.id.isNotBlank() && !seenProjectIds.add(p.id)) continue
            uniqueProjectCount++
            val amt = max(0.0, p.amount)
            if (p.stageEnum() == ProjectStage.EDITING_CHAL_RAHI_HAI) {
                rawEditPending += amt
            }
            if (p.isEditingEarned()) {
                editedProjectsCount++
                rawTotalEditingEarned += amt
            }
        }
        val totalEditingEarnings = roundMoney(rawTotalEditingEarned)
        val editPending = roundMoney(rawEditPending)

        val seenPaymentIds = HashSet<String>(payments.size)
        var rawEditingReceived = 0.0
        var rawShootReceived = 0.0
        for (pay in payments) {
            if (pay.id.isNotBlank() && !seenPaymentIds.add(pay.id)) continue
            val amt = max(0.0, pay.amount)
            if (pay.categoryEnum() == PaymentCategory.EDITING) {
                rawEditingReceived += amt
            } else {
                rawShootReceived += amt
            }
        }
        val editingPaisaReceived = roundMoney(rawEditingReceived)
        val editingAdvanceReceived = max(0.0, roundMoney(editingPaisaReceived - totalEditingEarnings))
        val editingRemaining = max(0.0, roundMoney(totalEditingEarnings - editingPaisaReceived))

        val seenShootIds = HashSet<String>(shoots.size)
        var uniqueShootCount = 0
        var rawShootEarned = 0.0
        for (s in shoots) {
            if (s.id.isNotBlank() && !seenShootIds.add(s.id)) continue
            uniqueShootCount++
            rawShootEarned += max(0.0, s.amount)
        }
        val shootTotalEarned = roundMoney(rawShootEarned)
        val shootPaisaReceived = roundMoney(rawShootReceived)
        val shootAdvanceReceived = max(0.0, roundMoney(shootPaisaReceived - shootTotalEarned))
        val shootRemaining = max(0.0, roundMoney(shootTotalEarned - shootPaisaReceived))

        val editingPaymentsAdjusted = roundMoney(kotlin.math.min(editingPaisaReceived, totalEditingEarnings))
        val uniqueEditingPaymentsCount = seenPaymentIds.size

        return DashboardMetrics(
            editing = EditingEarningsMetrics(
                totalProjects = uniqueProjectCount,
                editedProjectsCount = editedProjectsCount,
                totalEditingEarnings = totalEditingEarnings,
                editPending = editPending,
                editingPaisaReceived = editingPaisaReceived,
                editingAdvanceReceived = editingAdvanceReceived,
                editingRemaining = editingRemaining,
                additionalEditingPaymentsReceived = if (uniqueEditingPaymentsCount > 1) editingPaisaReceived else 0.0,
                periodEditingWorkCompleted = totalEditingEarnings,
                periodEditingPaymentsReceived = editingPaisaReceived,
                openingAdvanceBalance = 0.0,
                openingPaymentDue = 0.0,
                paymentsAdjusted = editingPaymentsAdjusted
            ),
            shoot = ShootEarningsMetrics(
                totalShoots = uniqueShootCount,
                shootTotalEarned = shootTotalEarned,
                shootPaisaReceived = shootPaisaReceived,
                shootAdvanceReceived = shootAdvanceReceived,
                shootRemaining = shootRemaining
            )
        )
    }

    /**
     * Allocates ONLY Editing payments (never Shoot payments) chronologically across Editing projects
     * (completed/earned projects first, then pending projects) to derive each project's Paid/Partial/Unpaid badge.
     * Project Close does NOT alter payment allocation order or badge status.
     */
    fun computeProjectPaymentBadges(
        projects: List<TrackerProject>,
        payments: List<TrackerPayment>
    ): Map<String, PaymentBadgeStatus> {
        val seenPaymentIds = HashSet<String>(payments.size)
        var rawEditingPayments = 0.0
        for (pay in payments) {
            if (pay.id.isNotBlank() && !seenPaymentIds.add(pay.id)) continue
            if (pay.categoryEnum() == PaymentCategory.EDITING) {
                rawEditingPayments += max(0.0, pay.amount)
            }
        }
        var remainingEditingFunds = roundMoney(rawEditingPayments)
        val result = mutableMapOf<String, PaymentBadgeStatus>()

        val seenProjectIds = HashSet<String>(projects.size)
        val uniqueProjects = projects.filter { p -> p.id.isBlank() || seenProjectIds.add(p.id) }

        val earnedProjects = uniqueProjects
            .filter { it.isEditingEarned() }
            .sortedWith(
                compareBy<TrackerProject> { it.editedSortKey() }
                    .thenBy { it.editDate }
                    .thenBy { it.createdAt?.seconds ?: 0L }
            )

        val pendingProjects = uniqueProjects
            .filter { !it.isEditingEarned() }
            .sortedWith(compareBy<TrackerProject> { it.editDate }.thenBy { it.createdAt?.seconds ?: 0L })

        for (project in earnedProjects + pendingProjects) {
            val amount = max(0.0, project.amount)
            if (amount <= 0.0) {
                result[project.id] = PaymentBadgeStatus.PAID
                continue
            }
            when {
                remainingEditingFunds >= amount - 0.005 -> {
                    remainingEditingFunds = max(0.0, roundMoney(remainingEditingFunds - amount))
                    result[project.id] = PaymentBadgeStatus.PAID
                }
                remainingEditingFunds > 0.005 -> {
                    remainingEditingFunds = 0.0
                    result[project.id] = PaymentBadgeStatus.PARTIAL
                }
                else -> {
                    result[project.id] = PaymentBadgeStatus.UNPAID
                }
            }
        }

        return result
    }

    /**
     * Returns all projects in EDITED status deduplicated by ID and ordered newest Edited date & time first
     * (falling back to updatedAt / createdAt timestamps for exact ties).
     */
    fun sortEditedProjectsNewestFirst(projects: List<TrackerProject>): List<TrackerProject> {
        return projects
            .asSequence()
            .filter { it.stageEnum() == ProjectStage.EDITED }
            .distinctBy { it.id.ifBlank { "${it.client}|${it.projectName}|${it.editDate}|${it.editedSortKey()}" } }
            .sortedWith(
                compareByDescending<TrackerProject> { it.editedSortKey() }
                    .thenByDescending { it.updatedAt?.seconds ?: 0L }
                    .thenByDescending { it.updatedAt?.nanoseconds ?: 0 }
                    .thenByDescending { it.createdAt?.seconds ?: 0L }
            )
            .toList()
    }

    /**
     * Returns (requestedChangeRounds, completedChangeRounds) recorded in a project's history,
     * excluding Undo entries so unlimited change rounds remain accurately tracked.
     */
    fun countChangeRounds(project: TrackerProject): Pair<Int, Int> {
        var requested = 0
        var completed = 0
        for (entry in project.history) {
            if (entry.action.startsWith("Pichhla step", ignoreCase = true)) continue
            if (entry.toStage.equals(ProjectStage.CLIENT_NE_CHANGES_DIYE.name, ignoreCase = true)) {
                requested++
            } else if (entry.toStage.equals(ProjectStage.CHANGES_HO_GAYE.name, ignoreCase = true)) {
                completed++
            }
        }
        return requested to completed
    }

    /**
     * Applies a confirmed workflow transition using the EXACT user-selected date and time.
     * - Never overwrites any previous workflow step's saved timestamp.
     * - Never substitutes the current click time when another date/time was selected.
     * - Supports unlimited numbered change rounds when [allowAdditionalChangeRound] is true
     *   (or when looping CHANGES_HO_GAYE -> CLIENT_NE_CHANGES_DIYE -> CHANGES_HO_GAYE).
     */
    fun applyWorkflowTransition(
        project: TrackerProject,
        targetStage: ProjectStage,
        selectedDateIso: String,
        selectedTime24: String,
        isDirectClose: Boolean = false,
        allowAdditionalChangeRound: Boolean = false
    ): TrackerProject? {
        val current = project.stageEnum()
        val isExtraChangeRound = allowAdditionalChangeRound && (
            (current == ProjectStage.CLIENT_NE_CHANGES_DIYE && targetStage == ProjectStage.CLIENT_NE_CHANGES_DIYE) ||
                (current == ProjectStage.CHANGES_HO_GAYE && targetStage == ProjectStage.CHANGES_HO_GAYE) ||
                (current == ProjectStage.CLIENT_KO_BHEJA && targetStage == ProjectStage.CLIENT_KO_BHEJA)
            )
        if (current == targetStage && !isExtraChangeRound) return null

        val cleanDate = selectedDateIso.trim().takeIf { isValidIsoDate(it) } ?: todayIso()
        val parsedTime = parseTime24(selectedTime24)
        val cleanTime = if (parsedTime != null) {
            formatHourMinuteTo24(parsedTime.first, parsedTime.second)
        } else {
            nowTime24()
        }
        val eventAt = combineDateAndTimeIso(cleanDate, cleanTime)
        val displayTimestamp = formatDateTimeDisplay(eventAt)

        val (prevReqRounds, prevDoneRounds) = countChangeRounds(project)
        val changeRoundNumber = when (targetStage) {
            ProjectStage.CLIENT_NE_CHANGES_DIYE -> prevReqRounds + 1
            ProjectStage.CHANGES_HO_GAYE -> prevDoneRounds + 1
            else -> 0
        }

        val actionLabel = when {
            isDirectClose -> "Seedha close (no changes)"
            targetStage == ProjectStage.CLIENT_NE_CHANGES_DIYE && changeRoundNumber > 1 ->
                "${targetStage.label} (Round $changeRoundNumber)"
            targetStage == ProjectStage.CHANGES_HO_GAYE && changeRoundNumber > 1 ->
                "${targetStage.label} (Round $changeRoundNumber)"
            isExtraChangeRound && targetStage == ProjectStage.CLIENT_KO_BHEJA ->
                "${targetStage.label} (Updated Cut)"
            else -> targetStage.label
        }
        val noteText = when {
            isDirectClose -> "${current.label} → Project close"
            targetStage == ProjectStage.EDITED -> "Editing complete"
            isExtraChangeRound && targetStage == ProjectStage.CLIENT_NE_CHANGES_DIYE ->
                "Change Round #$changeRoundNumber"
            isExtraChangeRound && targetStage == ProjectStage.CHANGES_HO_GAYE ->
                "Change Round #$changeRoundNumber completed"
            isExtraChangeRound && targetStage == ProjectStage.CLIENT_KO_BHEJA ->
                "Updated version sent to client"
            changeRoundNumber > 1 -> "Round #$changeRoundNumber • ${current.label} → ${targetStage.label}"
            else -> "${current.label} → ${targetStage.label}"
        }

        val logEntry = ProjectLogEntry(
            timestamp = displayTimestamp,
            action = actionLabel,
            note = noteText,
            eventAt = eventAt,
            fromStage = current.name,
            toStage = targetStage.name
        )

        val updatedHistory = (project.history + logEntry).takeLast(100)

        return when (targetStage) {
            ProjectStage.EDITED -> project.copy(
                status = targetStage.name,
                editedDate = cleanDate,
                editedAt = eventAt,
                history = updatedHistory
            )
            ProjectStage.CLIENT_KO_BHEJA -> project.copy(
                status = targetStage.name,
                sentToClientAt = eventAt,
                history = updatedHistory
            )
            ProjectStage.CLIENT_NE_CHANGES_DIYE -> project.copy(
                status = targetStage.name,
                changesRequestedAt = eventAt,
                history = updatedHistory
            )
            ProjectStage.CHANGES_HO_GAYE -> project.copy(
                status = targetStage.name,
                changesDoneAt = eventAt,
                history = updatedHistory
            )
            ProjectStage.PROJECT_CLOSE -> project.copy(
                status = targetStage.name,
                closedAt = eventAt,
                history = updatedHistory
            )
            ProjectStage.EDITING_CHAL_RAHI_HAI -> project.copy(
                status = targetStage.name,
                editDate = cleanDate,
                history = updatedHistory
            )
        }
    }

    /**
     * Resolves the exact immediately previous stage for Undo ("Pichhla step").
     * Handles both standard sequential progression and Seedha Close (direct close).
     */
    fun resolvePreviousStageForUndo(project: TrackerProject): ProjectStage? {
        val current = project.stageEnum()
        if (current == ProjectStage.EDITING_CHAL_RAHI_HAI) return null

        if (current == ProjectStage.PROJECT_CLOSE) {
            val closeEntry = project.history.asReversed().firstOrNull { entry ->
                entry.toStage == ProjectStage.PROJECT_CLOSE.name &&
                    entry.fromStage.isNotBlank() &&
                    !entry.action.startsWith("Pichhla step")
            }
            if (closeEntry != null) {
                return ProjectStage.fromRaw(closeEntry.fromStage)
            }
        }
        return current.previousStage()
    }

    /**
     * Undoes the current workflow stage back to the immediately previous stage while:
     * - Restoring the previous stage's original saved timestamp intact.
     * - Preserving ALL historical records without deleting any past history entries.
     */
    fun applyWorkflowUndo(project: TrackerProject): Pair<TrackerProject, ProjectStage>? {
        val current = project.stageEnum()
        val prev = resolvePreviousStageForUndo(project) ?: return null
        val restoredRaw = project.timestampForStage(prev)
        val restoredDisplay = if (restoredRaw.isNotBlank()) formatDateTimeDisplay(restoredRaw) else ""

        val undoEntry = ProjectLogEntry(
            timestamp = restoredDisplay.ifBlank { nowLogTimestamp() },
            action = "Pichhla step: ${prev.label}",
            note = if (restoredDisplay.isNotBlank()) {
                "${current.label} se wapas • Original: $restoredDisplay"
            } else {
                "${current.label} se wapas"
            },
            eventAt = restoredRaw,
            fromStage = current.name,
            toStage = prev.name
        )

        val updated = project.copy(
            status = prev.name,
            history = (project.history + undoEntry).takeLast(100)
        )
        return updated to prev
    }
}
