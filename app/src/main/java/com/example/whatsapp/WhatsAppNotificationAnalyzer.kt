package com.example.whatsapp

import androidx.compose.runtime.Immutable
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import java.util.Locale

/**
 * Ephemeral in-memory metadata from an incoming WhatsApp Business notification.
 * NEVER stored in Firestore or written to persistent logs.
 */
@Immutable
data class RawWhatsAppNotification(
    val id: String,
    val packageName: String,
    val senderTitle: String,
    val conversationTitle: String = "",
    val messagePreview: String = "",
    val isGroupChat: Boolean = false,
    val receivedAtMs: Long = System.currentTimeMillis()
)

enum class WhatsAppSuggestionConfidence(val label: String) {
    HIGH_CHANGE_SIGNAL("Change Request Detected"),
    POSSIBLE_REVIEW_ONLY("Client Message — Review"),
    PREVIEW_HIDDEN("Preview Hidden — Check Chat"),
    AMBIGUOUS_MATCH("Multiple Matches — Select")
}

@Immutable
data class WhatsAppChangeSuggestion(
    val id: String,
    val senderLabel: String,
    val matchedClientName: String,
    val matchedClients: List<String>,
    val candidateProjects: List<TrackerProject>,
    val suggestedStage: ProjectStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
    val confidence: WhatsAppSuggestionConfidence,
    val previewHidden: Boolean,
    val isAmbiguousClient: Boolean,
    val requiresProjectSelection: Boolean,
    val detectedKeywords: List<String>,
    val summaryReason: String,
    val receivedAtMs: Long
)

/**
 * Pure, privacy-preserving analyzer that matches incoming WhatsApp Business notifications
 * to known SAMYGRAPHER clients and active projects, suggesting `CLIENT_NE_CHANGES_DIYE`
 * strictly for human confirmation.
 *
 * Strict Safety Guarantees:
 * - Only analyzes `com.whatsapp.w4b` notifications; ignores all other apps and system summaries.
 * - NEVER auto-changes any project status (`CLIENT_NE_CHANGES_DIYE` or `PROJECT_CLOSE`).
 * - Safely handles hidden lock-screen previews, empty message bodies, and ambiguous client names.
 * - Flags `requiresProjectSelection = true` whenever multiple active projects could match.
 * - Never leaks or stores private message content in Firestore.
 */
object WhatsAppNotificationAnalyzer {

    private val IGNORED_SENDER_TITLES = setOf(
        "whatsapp",
        "whatsapp business",
        "checking for new messages",
        "backup in progress",
        "whatsapp web",
        "linked devices",
        "missed voice call",
        "missed video call",
        "incoming voice call",
        "incoming video call",
        "ongoing voice call",
        "ongoing video call"
    )

    private val HIDDEN_PREVIEW_PATTERNS = listOf(
        Regex("^\\d+\\s+new\\s+messages?$", RegexOption.IGNORE_CASE),
        Regex("^new\\s+messages?$", RegexOption.IGNORE_CASE),
        Regex("^contents?\\s+hidden$", RegexOption.IGNORE_CASE),
        Regex("^sensitive\\s+notification\\s+content\\s+hidden$", RegexOption.IGNORE_CASE),
        Regex("^message\\s+hidden$", RegexOption.IGNORE_CASE),
        Regex("^you\\s+may\\s+have\\s+new\\s+messages$", RegexOption.IGNORE_CASE),
        Regex("^\\d+\\s+messages?\\s+from\\s+\\d+\\s+chats?$", RegexOption.IGNORE_CASE)
    )

    private val CHANGE_REQUEST_KEYWORDS = listOf(
        "change", "changes", "correction", "corrections", "revision", "revisions",
        "re-edit", "reedit", "edit again", "redo", "feedback", "mistake",
        "remove", "replace", "trim", "cut", "hatado", "hata do", "nikal", "nikalo",
        "badal", "badlo", "change kar", "thoda change", "song change", "music change",
        "audio", "sound", "volume", "color", "colour", "grading", "slow", "fast",
        "clip", "scene", "photo", "title", "name spelling", "spelling", "fix"
    )

    fun analyze(
        notification: RawWhatsAppNotification,
        projects: List<TrackerProject>,
        clientPhones: Map<String, String>
    ): WhatsAppChangeSuggestion? {
        // 1. Strictly ignore non-WhatsApp Business notifications
        if (!notification.packageName.equals(WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS, ignoreCase = true)) {
            return null
        }

        val rawSender = cleanSenderTitle(notification.senderTitle)
        val rawConversation = cleanSenderTitle(notification.conversationTitle)
        if (rawSender.isEmpty() && rawConversation.isEmpty()) return null

        val primaryTitle = rawSender.ifEmpty { rawConversation }
        val normalizedPrimary = primaryTitle.lowercase(Locale.ENGLISH)
        if (normalizedPrimary in IGNORED_SENDER_TITLES) return null
        if (isMultiChatSummaryTitle(normalizedPrimary)) return null

        val preview = notification.messagePreview.trim()
        val isPreviewHidden = isHiddenOrMissingPreview(preview)

        // 2. Match against known clients using reliable identifiers (saved phone number first, then client name)
        val knownClients = projects
            .map { it.client.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { WhatsAppAutomationStore.normalizeClientKey(it) }

        if (knownClients.isEmpty()) return null

        val matchedClients = matchKnownClients(
            senderCandidates = listOfNotNull(
                rawSender.takeIf { it.isNotEmpty() },
                rawConversation.takeIf { it.isNotEmpty() && !it.equals(rawSender, ignoreCase = true) }
            ),
            knownClients = knownClients,
            clientPhones = clientPhones
        )
        if (matchedClients.isEmpty()) return null

        val isAmbiguousClient = matchedClients.size > 1

        // 3. Identify active (non-closed) projects belonging to the matched client(s), prioritizing post-send stages
        val matchedKeys = matchedClients.map { WhatsAppAutomationStore.normalizeClientKey(it) }.toSet()
        val activeProjects = projects
            .distinctBy { it.id }
            .filter { p ->
                WhatsAppAutomationStore.normalizeClientKey(p.client) in matchedKeys &&
                    p.stageEnum() != ProjectStage.PROJECT_CLOSE
            }
            .sortedWith(
                compareBy<TrackerProject> { stagePriorityForClientReply(it.stageEnum()) }
                    .thenByDescending { it.sentToClientAt }
                    .thenByDescending { it.editedSortKey() }
                    .thenByDescending { it.editDate }
            )

        if (activeProjects.isEmpty()) return null

        // 4. Inspect preview safely for change-request cues (never storing raw private text in Firestore)
        val detectedKeywords = if (isPreviewHidden) emptyList() else detectChangeKeywords(preview)
        val hasChangeSignal = detectedKeywords.isNotEmpty()
        val requiresSelection = isAmbiguousClient || activeProjects.size > 1

        val confidence = when {
            isAmbiguousClient -> WhatsAppSuggestionConfidence.AMBIGUOUS_MATCH
            isPreviewHidden -> WhatsAppSuggestionConfidence.PREVIEW_HIDDEN
            hasChangeSignal -> WhatsAppSuggestionConfidence.HIGH_CHANGE_SIGNAL
            else -> WhatsAppSuggestionConfidence.POSSIBLE_REVIEW_ONLY
        }

        val summaryReason = when (confidence) {
            WhatsAppSuggestionConfidence.HIGH_CHANGE_SIGNAL -> {
                val kwPreview = detectedKeywords.take(3).joinToString(", ")
                if (requiresSelection) {
                    "Possible change request ($kwPreview) — multiple active projects found; please select the right project."
                } else {
                    "Possible change request detected ($kwPreview). Confirm before marking Client ne changes diye."
                }
            }
            WhatsAppSuggestionConfidence.PREVIEW_HIDDEN -> {
                "WhatsApp Business notification preview is hidden or empty. Open chat to verify before updating status."
            }
            WhatsAppSuggestionConfidence.AMBIGUOUS_MATCH -> {
                "Notification sender could match multiple clients (${matchedClients.joinToString(", ")}). Please select manually."
            }
            WhatsAppSuggestionConfidence.POSSIBLE_REVIEW_ONLY -> {
                if (requiresSelection) {
                    "Message received from ${matchedClients.first()} — review chat and pick project if changes were requested."
                } else {
                    "Message received from ${matchedClients.first()} — check WhatsApp Business if they requested changes."
                }
            }
        }

        return WhatsAppChangeSuggestion(
            id = notification.id,
            senderLabel = primaryTitle,
            matchedClientName = if (isAmbiguousClient) matchedClients.joinToString(" / ") else matchedClients.first(),
            matchedClients = matchedClients,
            candidateProjects = activeProjects,
            suggestedStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            confidence = confidence,
            previewHidden = isPreviewHidden,
            isAmbiguousClient = isAmbiguousClient,
            requiresProjectSelection = requiresSelection,
            detectedKeywords = detectedKeywords,
            summaryReason = summaryReason,
            receivedAtMs = notification.receivedAtMs
        )
    }

    internal fun isHiddenOrMissingPreview(preview: String): Boolean {
        val clean = preview.trim()
        if (clean.isEmpty()) return true
        return HIDDEN_PREVIEW_PATTERNS.any { it.matches(clean) }
    }

    internal fun detectChangeKeywords(messagePreview: String): List<String> {
        val lower = messagePreview.lowercase(Locale.ENGLISH)
        val matched = LinkedHashSet<String>()
        for (keyword in CHANGE_REQUEST_KEYWORDS) {
            val pattern = Regex("(?<![a-z0-9])${Regex.escape(keyword)}(?![a-z0-9])", RegexOption.IGNORE_CASE)
            if (pattern.containsMatchIn(lower)) {
                matched.add(keyword)
            }
        }
        return matched.toList()
    }

    private fun matchKnownClients(
        senderCandidates: List<String>,
        knownClients: List<String>,
        clientPhones: Map<String, String>
    ): List<String> {
        // Tier 1: Exact phone number match (most reliable identifier)
        val phoneMatches = LinkedHashSet<String>()
        for (sender in senderCandidates) {
            val senderLast10 = WhatsAppAutomationStore.lastTenDigits(sender)
            if (senderLast10.length == 10) {
                for (client in knownClients) {
                    val savedPhone = clientPhones[WhatsAppAutomationStore.normalizeClientKey(client)].orEmpty()
                    if (savedPhone.isNotBlank() && WhatsAppAutomationStore.lastTenDigits(savedPhone) == senderLast10) {
                        phoneMatches.add(client)
                    }
                }
            }
        }
        if (phoneMatches.isNotEmpty()) return phoneMatches.toList()

        // Tier 2: Exact normalized client name match
        val exactNameMatches = LinkedHashSet<String>()
        for (sender in senderCandidates) {
            val senderKey = WhatsAppAutomationStore.normalizeClientKey(sender)
            if (senderKey.length < 2) continue
            for (client in knownClients) {
                if (WhatsAppAutomationStore.normalizeClientKey(client) == senderKey) {
                    exactNameMatches.add(client)
                }
            }
        }
        if (exactNameMatches.isNotEmpty()) return exactNameMatches.toList()

        // Tier 3: Token/substring match (e.g. contact saved as "Sharma Weddings - Rahul" or "Sharma Weddings (2 messages)")
        // Only matches meaningful tokens (>= 4 chars) to prevent false positives; returns ALL matches so ambiguity is flagged!
        val partialMatches = LinkedHashSet<String>()
        for (sender in senderCandidates) {
            val senderKey = WhatsAppAutomationStore.normalizeClientKey(sender)
            if (senderKey.length < 4) continue
            for (client in knownClients) {
                val clientKey = WhatsAppAutomationStore.normalizeClientKey(client)
                if (clientKey.length < 4) continue
                if (senderKey.contains(clientKey) || clientKey.contains(senderKey)) {
                    partialMatches.add(client)
                }
            }
        }
        return partialMatches.toList()
    }

    private fun stagePriorityForClientReply(stage: ProjectStage): Int = when (stage) {
        ProjectStage.CLIENT_KO_BHEJA -> 0
        ProjectStage.CHANGES_HO_GAYE -> 1
        ProjectStage.CLIENT_NE_CHANGES_DIYE -> 2
        ProjectStage.EDITED -> 3
        ProjectStage.EDITING_CHAL_RAHI_HAI -> 4
        ProjectStage.PROJECT_CLOSE -> 5
    }

    private fun cleanSenderTitle(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        // Strip WhatsApp notification unread suffix like "Sharma Weddings (3 messages)"
        val withoutCount = trimmed.replace(Regex("\\s*\\(\\d+\\s+messages?\\)$", RegexOption.IGNORE_CASE), "").trim()
        // For group format "Group Name: Sender Name", keep before colon if needed, or full clean string
        return withoutCount
    }

    private fun isMultiChatSummaryTitle(normalized: String): Boolean {
        return normalized.matches(Regex("^\\d+\\s+messages?\\s+from\\s+\\d+\\s+chats?$")) ||
            normalized.matches(Regex("^\\d+\\s+new\\s+messages?$"))
    }
}
