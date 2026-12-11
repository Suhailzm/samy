package com.example.whatsapp

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import java.util.Locale

/**
 * Ready-made professional client delivery templates for WhatsApp messaging.
 * Every template preserves exact client-facing copy and lets the user freely
 * review and customize the final message before opening WhatsApp.
 */
enum class WhatsAppMessageTemplate(
    val label: String,
    val body: String
) {
    TEASER_READY(
        label = "Teaser Ready",
        body = "Your teaser is ready! \uD83C\uDFAC\n\n" +
            "Please download it from the Google Drive link below.\n\n" +
            "For the best quality, kindly download the video before watching.\n\n" +
            "Thank you!"
    ),
    FULL_VIDEO_READY(
        label = "Full Video Ready",
        body = "Your full video is ready! \uD83C\uDFA5\n\n" +
            "Please download it using the Google Drive link below.\n\n" +
            "For the best viewing experience and original quality, kindly download the video.\n\n" +
            "Thank you!"
    ),
    REELS_READY(
        label = "Reels Ready",
        body = "Your reels are ready!\n\n" +
            "Please check and download them using the Google Drive link below.\n\n" +
            "Thank you!"
    ),
    CHANGES_COMPLETED(
        label = "Changes Completed",
        body = "The requested changes have been completed.\n\n" +
            "Please check the updated video using the Google Drive link below.\n\n" +
            "Thank you!"
    ),
    PREVIEW_SENT(
        label = "Preview Sent",
        body = "Your video preview is ready.\n\n" +
            "Please check it using the link below and let me know your feedback.\n\n" +
            "Thank you!"
    )
}

enum class WhatsAppLaunchMode {
    DIRECT_CHAT,
    WHATSAPP_PICKER,
    SHARE_CHOOSER_FALLBACK
}

data class DriveLinkValidation(
    val normalizedLink: String,
    val isValid: Boolean,
    val isGoogleDriveLink: Boolean,
    val warningMessage: String? = null
)

object WhatsAppDeliveryManager {

    private val PHONE_CANDIDATE_REGEX = Regex("""(?:\+?\d[\d\s\-()]{8,16}\d)""")
    private val NON_DIGIT_REGEX = Regex("""\D""")

    /**
     * Picks the most helpful initial template based on the project's workflow stage
     * and deliverable title while keeping all 5 templates selectable with 1 tap.
     */
    fun suggestTemplateForProject(project: TrackerProject): WhatsAppMessageTemplate {
        val stage = project.stageEnum()
        if (stage == ProjectStage.CHANGES_HO_GAYE || stage == ProjectStage.CLIENT_NE_CHANGES_DIYE) {
            return WhatsAppMessageTemplate.CHANGES_COMPLETED
        }
        val title = project.projectName.lowercase(Locale.ROOT)
        return when {
            title.contains("reel") -> WhatsAppMessageTemplate.REELS_READY
            title.contains("teaser") || title.contains("highlight") -> WhatsAppMessageTemplate.TEASER_READY
            title.contains("full") || title.contains("wedding") || title.contains("film") -> WhatsAppMessageTemplate.FULL_VIDEO_READY
            stage == ProjectStage.CLIENT_KO_BHEJA -> WhatsAppMessageTemplate.PREVIEW_SENT
            else -> WhatsAppMessageTemplate.TEASER_READY
        }
    }

    /**
     * Normalizes user-entered phone numbers into international digits suitable for wa.me links.
     * - Strips spaces, dashes, parentheses, and '+'.
     * - Strips leading trunk '0' from 11-digit Indian numbers (e.g., 09876543210 -> 919876543210).
     * - Prefixes defaultCountryCode ("91") for standard 10-digit mobile numbers.
     * - Accepts full international numbers (11..15 digits) as-is.
     * - Returns null if the number is blank or outside E.164 bounds (< 10 or > 15 digits).
     */
    fun normalizeWhatsAppDigits(
        rawPhone: String,
        defaultCountryCode: String = "91"
    ): String? {
        val trimmed = rawPhone.trim()
        if (trimmed.isEmpty()) return null

        var digits = NON_DIGIT_REGEX.replace(trimmed, "")
        if (digits.startsWith("00")) {
            digits = digits.drop(2)
        }
        if (digits.length == 11 && digits.startsWith("0")) {
            digits = digits.drop(1)
        }
        if (digits.length == 10) {
            digits = defaultCountryCode + digits
        }
        if (digits.length !in 11..15) {
            return null
        }
        return digits
    }

    /**
     * Read-only helper that checks if existing project notes already contain a phone number
     * so the user doesn't have to re-type it when no number is saved locally yet.
     */
    fun extractPhoneCandidate(notes: String): String {
        if (notes.isBlank()) return ""
        for (match in PHONE_CANDIDATE_REGEX.findAll(notes)) {
            val candidate = match.value.trim()
            if (normalizeWhatsAppDigits(candidate) != null) {
                return candidate
            }
        }
        return ""
    }

    /**
     * Validates an optional Google Drive or HTTPS delivery link safely.
     * Blank links are allowed (the user may type/paste later or send without a link).
     */
    fun validateDriveLink(rawLink: String): DriveLinkValidation {
        val trimmed = rawLink.trim()
        if (trimmed.isEmpty()) {
            return DriveLinkValidation(
                normalizedLink = "",
                isValid = true,
                isGoogleDriveLink = false
            )
        }
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.ROOT)
        val host = uri?.host?.lowercase(Locale.ROOT).orEmpty()

        if (scheme != "https" || host.isBlank() || !host.contains('.')) {
            return DriveLinkValidation(
                normalizedLink = trimmed,
                isValid = false,
                isGoogleDriveLink = false,
                warningMessage = "Valid https:// Google Drive link dalein."
            )
        }
        val isDrive = host == "drive.google.com" ||
            host.endsWith(".drive.google.com") ||
            host == "docs.google.com" ||
            host == "photos.google.com"
        return DriveLinkValidation(
            normalizedLink = trimmed,
            isValid = true,
            isGoogleDriveLink = isDrive,
            warningMessage = if (isDrive) null else "Note: Yeh Google Drive domain nahi hai, par HTTPS link valid hai."
        )
    }

    /**
     * Composes a polished client delivery message combining client name, project name,
     * the chosen ready-made template, and the Google Drive link (when provided).
     */
    fun composeDeliveryMessage(
        clientName: String,
        projectName: String,
        template: WhatsAppMessageTemplate,
        driveLink: String
    ): String {
        val cleanClient = clientName.trim()
        val cleanProject = projectName.trim()
        val cleanLink = driveLink.trim()

        val sb = StringBuilder()
        if (cleanClient.isNotEmpty()) {
            sb.append("Hi ").append(cleanClient).append(",\n\n")
        }
        if (cleanProject.isNotEmpty()) {
            sb.append("Project: ").append(cleanProject).append("\n\n")
        }
        sb.append(template.body)
        if (cleanLink.isNotEmpty()) {
            sb.append("\n\nGoogle Drive Link:\n").append(cleanLink)
        }
        return sb.toString()
    }

    /**
     * Builds a standard Android ACTION_VIEW intent using official wa.me / api.whatsapp.com
     * deep links so the user's installed WhatsApp or WhatsApp Business opens directly
     * without requiring WhatsApp Business API, Notification Access, or Accessibility permissions.
     */
    fun buildWhatsAppIntent(phoneDigits: String?, message: String): Intent {
        val encodedMessage = Uri.encode(message)
        val uri = if (!phoneDigits.isNullOrBlank()) {
            Uri.parse("https://wa.me/$phoneDigits?text=$encodedMessage")
        } else {
            Uri.parse("https://api.whatsapp.com/send?text=$encodedMessage")
        }
        return Intent(Intent.ACTION_VIEW, uri)
    }

    /**
     * Standard Android share sheet fallback if no handler accepts the wa.me URL.
     */
    fun buildShareFallbackIntent(message: String, chooserTitle: String = "Share via WhatsApp"): Intent {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }
        return Intent.createChooser(shareIntent, chooserTitle)
    }

    /**
     * Opens WhatsApp / WhatsApp Business pre-filled with the client chat and message.
     * Never sends messages automatically; the user reviews and taps Send manually in WhatsApp.
     */
    fun launchWhatsAppDelivery(
        context: Context,
        phoneDigits: String?,
        message: String
    ): Result<WhatsAppLaunchMode> {
        val cleanMessage = message.trim()
        if (cleanMessage.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message khali nahi ho sakta."))
        }

        val primaryIntent = buildWhatsAppIntent(phoneDigits, cleanMessage).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val mode = if (!phoneDigits.isNullOrBlank()) {
            WhatsAppLaunchMode.DIRECT_CHAT
        } else {
            WhatsAppLaunchMode.WHATSAPP_PICKER
        }

        return try {
            context.startActivity(primaryIntent)
            Result.success(mode)
        } catch (_: ActivityNotFoundException) {
            try {
                val fallback = buildShareFallbackIntent(cleanMessage).apply {
                    if (context !is android.app.Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(fallback)
                Result.success(WhatsAppLaunchMode.SHARE_CHOOSER_FALLBACK)
            } catch (e: Exception) {
                Result.failure(e)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

/**
 * Local-only SharedPreferences store for client WhatsApp phone numbers and per-project
 * last-used Google Drive links.
 *
 * Strictly isolated from Firestore so existing Firebase records, schemas, and security rules
 * remain 100% untouched.
 */
class WhatsAppClientDirectoryStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getClientPhone(clientName: String): String {
        val key = clientPhoneKey(clientName) ?: return ""
        return prefs.getString(key, "").orEmpty()
    }

    fun saveClientPhone(clientName: String, phone: String) {
        val key = clientPhoneKey(clientName) ?: return
        val cleaned = phone.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, cleaned).apply()
        }
    }

    fun getProjectDriveLink(projectId: String): String {
        val key = projectLinkKey(projectId) ?: return ""
        return prefs.getString(key, "").orEmpty()
    }

    fun saveProjectDriveLink(projectId: String, driveLink: String) {
        val key = projectLinkKey(projectId) ?: return
        val cleaned = driveLink.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, cleaned).apply()
        }
    }

    private fun clientPhoneKey(clientName: String): String? {
        val normalized = clientName.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
        if (normalized.isEmpty()) return null
        return "phone_$normalized"
    }

    private fun projectLinkKey(projectId: String): String? {
        val normalized = projectId.trim()
        if (normalized.isEmpty()) return null
        return "drive_$normalized"
    }

    companion object {
        private const val PREFS_NAME = "samygrapher_whatsapp_delivery_prefs"
    }
}
