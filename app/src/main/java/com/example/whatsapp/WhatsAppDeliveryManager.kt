package com.example.whatsapp

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.TrackerProject
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * Two supported client delivery workflows:
 * - [GOOGLE_DRIVE_LINK]: For Teasers, Full Wedding Videos, Cinematic Films, and long videos.
 * - [DIRECT_VIDEO]: For Reels shared directly from phone storage via Android's content sharing.
 */
enum class WhatsAppDeliveryType(val label: String) {
    GOOGLE_DRIVE_LINK("Google Drive Link"),
    DIRECT_VIDEO("Direct Video")
}

/**
 * Built-in reusable professional client delivery templates.
 *
 * Strictly adheres to SAMYGRAPHER's final-approval workflow:
 * - Never mentions watermarks or watermark removal.
 * - Never encourages change/revision requests.
 * - All templates remain freely editable before sharing.
 */
enum class WhatsAppMessageTemplate(
    val label: String,
    val templateText: String
) {
    TEASER_READY(
        label = "Teaser Ready",
        templateText = "Hello {client_name},\n\n" +
            "Your teaser is ready! \uD83C\uDFAC\n\n" +
            "Please download and watch it using the Google Drive link below.\n\n" +
            "{drive_link}\n\n" +
            "Thank you!"
    ),
    FULL_VIDEO_READY(
        label = "Full Video Ready",
        templateText = "Hello {client_name},\n\n" +
            "Your full wedding video is ready! \uD83C\uDFA5\n\n" +
            "You can download it using the Google Drive link below.\n\n" +
            "{drive_link}\n\n" +
            "Thank you for choosing us!"
    ),
    REEL_READY(
        label = "Reel Ready",
        templateText = "Hello {client_name},\n\n" +
            "Your reel is ready! \uD83C\uDFAC\n\n" +
            "Please find your video attached.\n\n" +
            "Thank you!"
    ),
    VIDEO_DELIVERY(
        label = "Video Delivery",
        templateText = "Hello {client_name},\n\n" +
            "Your video is ready!\n\n" +
            "You can access and download it using the link below.\n\n" +
            "{drive_link}\n\n" +
            "Thank you!"
    ),
    FINAL_APPROVAL(
        label = "Final Approval",
        templateText = "Hello {client_name},\n\n" +
            "Your video is ready! \uD83C\uDFAC\n\n" +
            "Please watch it carefully and confirm once you are happy with the final edit.\n\n" +
            "Once we receive your confirmation, we will proceed with the final delivery.\n\n" +
            "Thank you!"
    ),
    CUSTOM_MESSAGE(
        label = "Custom Message",
        templateText = "Hello {client_name},\n\n"
    );

    // Compatibility alias for callers inspecting template body
    val body: String get() = templateText
}

data class CustomWhatsAppTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val body: String
)

enum class WhatsAppLaunchMode {
    DIRECT_CHAT,
    WHATSAPP_PICKER,
    DIRECT_VIDEO_SHARE,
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
    private val EXTRA_BLANK_LINES_REGEX = Regex("""\n{3,}""")

    /**
     * Suggests the best initial delivery type for a project:
     * Reels default to Direct Video; Teasers, Full Videos, and Films default to Google Drive Link.
     */
    fun suggestDeliveryTypeForProject(project: TrackerProject): WhatsAppDeliveryType {
        val title = project.projectName.lowercase(Locale.ROOT)
        return if (title.contains("reel")) {
            WhatsAppDeliveryType.DIRECT_VIDEO
        } else {
            WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
        }
    }

    /**
     * Picks the most helpful initial template based on the project title and delivery type.
     */
    fun suggestTemplateForProject(
        project: TrackerProject,
        deliveryType: WhatsAppDeliveryType = suggestDeliveryTypeForProject(project)
    ): WhatsAppMessageTemplate {
        val title = project.projectName.lowercase(Locale.ROOT)
        if (deliveryType == WhatsAppDeliveryType.DIRECT_VIDEO) {
            return WhatsAppMessageTemplate.REEL_READY
        }
        return when {
            title.contains("teaser") || title.contains("highlight") -> WhatsAppMessageTemplate.TEASER_READY
            title.contains("full") || title.contains("wedding") || title.contains("film") -> WhatsAppMessageTemplate.FULL_VIDEO_READY
            title.contains("reel") -> WhatsAppMessageTemplate.REEL_READY
            else -> WhatsAppMessageTemplate.VIDEO_DELIVERY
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
     * Blank links are allowed until the user pastes/enters one (or when using Direct Video).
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
     * Composes a ready-to-share delivery message from a built-in template.
     * - Automatically fills `{client_name}` and project name when available.
     * - Inserts the Google Drive link ONLY when [deliveryType] is [WhatsAppDeliveryType.GOOGLE_DRIVE_LINK].
     * - Never inserts a Drive link for [WhatsAppDeliveryType.DIRECT_VIDEO].
     */
    fun composeDeliveryMessage(
        clientName: String,
        projectName: String,
        template: WhatsAppMessageTemplate,
        driveLink: String = "",
        deliveryType: WhatsAppDeliveryType = WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
    ): String {
        return composeFromRawTemplate(
            rawTemplate = template.templateText,
            clientName = clientName,
            projectName = projectName,
            driveLink = driveLink,
            deliveryType = deliveryType,
            includeProjectLineIfMissing = template != WhatsAppMessageTemplate.CUSTOM_MESSAGE
        )
    }

    /**
     * Composes a ready-to-share delivery message from any reusable custom template body.
     * Supports `{client_name}`, `{project_name}`, and `{drive_link}` placeholders.
     */
    fun composeCustomTemplateMessage(
        rawTemplate: String,
        clientName: String,
        projectName: String,
        driveLink: String = "",
        deliveryType: WhatsAppDeliveryType = WhatsAppDeliveryType.GOOGLE_DRIVE_LINK
    ): String {
        return composeFromRawTemplate(
            rawTemplate = rawTemplate,
            clientName = clientName,
            projectName = projectName,
            driveLink = driveLink,
            deliveryType = deliveryType,
            includeProjectLineIfMissing = false
        )
    }

    private fun composeFromRawTemplate(
        rawTemplate: String,
        clientName: String,
        projectName: String,
        driveLink: String,
        deliveryType: WhatsAppDeliveryType,
        includeProjectLineIfMissing: Boolean
    ): String {
        val cleanClient = clientName.trim()
        val cleanProject = projectName.trim()
        val effectiveLink = if (deliveryType == WhatsAppDeliveryType.GOOGLE_DRIVE_LINK) {
            driveLink.trim()
        } else {
            ""
        }

        val hadDrivePlaceholder = rawTemplate.contains("{drive_link}")
        val hadProjectPlaceholder = rawTemplate.contains("{project_name}")

        var result = rawTemplate
        result = if (cleanClient.isNotEmpty()) {
            result.replace("{client_name}", cleanClient)
        } else {
            result
                .replace("Hello {client_name},", "Hello,")
                .replace("Hi {client_name},", "Hi,")
                .replace("{client_name}", "")
        }

        if (hadProjectPlaceholder) {
            result = result.replace("{project_name}", cleanProject)
        } else if (includeProjectLineIfMissing && cleanProject.isNotEmpty()) {
            val firstBreak = result.indexOf("\n\n")
            result = if (firstBreak > 0) {
                result.substring(0, firstBreak) + "\n\nProject: $cleanProject" + result.substring(firstBreak)
            } else {
                "Project: $cleanProject\n\n$result"
            }
        }

        if (hadDrivePlaceholder) {
            result = result.replace("{drive_link}", effectiveLink)
        } else if (deliveryType == WhatsAppDeliveryType.GOOGLE_DRIVE_LINK && effectiveLink.isNotEmpty()) {
            val trimmed = result.trimEnd()
            result = if (trimmed.isEmpty()) effectiveLink else "$trimmed\n\n$effectiveLink"
        }

        return EXTRA_BLANK_LINES_REGEX.replace(result, "\n\n").trim()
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
     * Standard Android text share sheet fallback if no handler accepts the wa.me URL.
     */
    fun buildShareFallbackIntent(message: String, chooserTitle: String = "Share via WhatsApp"): Intent {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }
        return Intent.createChooser(shareIntent, chooserTitle)
    }

    /**
     * Builds a standard Android ACTION_SEND video sharing intent for Direct Video (Reel) delivery.
     * - Grants temporary read permission for the user-selected content:// video URI.
     * - Attaches the prepared caption/message in EXTRA_TEXT.
     * - Includes optional JID hint when a valid client phone number is available.
     * - Always wraps in Android's chooser so the user can pick WhatsApp or WhatsApp Business
     *   and manually press Send.
     */
    fun buildDirectVideoShareIntent(
        videoUri: Uri,
        message: String,
        phoneDigits: String? = null,
        chooserTitle: String = "Share video on WhatsApp"
    ): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_STREAM, videoUri)
            if (message.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, message)
            }
            if (!phoneDigits.isNullOrBlank()) {
                putExtra("jid", "$phoneDigits@s.whatsapp.net")
            }
            clipData = ClipData.newRawUri("Selected Video", videoUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Opens WhatsApp / WhatsApp Business pre-filled with the client chat and Google Drive message.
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

    /**
     * Opens Android's standard video share sheet so the user can share the selected Reel video
     * directly to WhatsApp or WhatsApp Business without uploading to Google Drive.
     * Never claims the video has been sent; the user presses Send manually in WhatsApp.
     */
    fun launchDirectVideoDelivery(
        context: Context,
        videoUri: Uri,
        message: String,
        phoneDigits: String? = null
    ): Result<WhatsAppLaunchMode> {
        val shareChooser = buildDirectVideoShareIntent(
            videoUri = videoUri,
            message = message.trim(),
            phoneDigits = phoneDigits
        ).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        return try {
            context.startActivity(shareChooser)
            Result.success(WhatsAppLaunchMode.DIRECT_VIDEO_SHARE)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Resolves a human-readable display name for a user-picked video URI (e.g., "haldi_reel.mp4").
     */
    fun resolveDisplayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
        if (!queried.isNullOrBlank()) return queried
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Selected Video"
    }
}

/**
 * Local-only SharedPreferences store for:
 * - Client WhatsApp phone numbers (keyed by normalized client name)
 * - Per-project last-used Google Drive links
 * - Reusable user-saved Custom WhatsApp Message Templates
 * - Last-selected template preference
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

    fun getCustomTemplates(): List<CustomWhatsAppTemplate> {
        val raw = prefs.getString(KEY_CUSTOM_TEMPLATES, null)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val name = obj.optString("name", "").trim()
                    val body = obj.optString("body", "")
                    if (id.isNotEmpty() && name.isNotEmpty() && body.isNotBlank()) {
                        add(CustomWhatsAppTemplate(id = id, name = name, body = body))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomTemplate(template: CustomWhatsAppTemplate): List<CustomWhatsAppTemplate> {
        val cleanName = template.name.trim()
        val cleanBody = template.body.trim()
        if (cleanName.isEmpty() || cleanBody.isEmpty()) return getCustomTemplates()

        val existing = getCustomTemplates().toMutableList()
        val normalized = template.copy(name = cleanName, body = cleanBody)
        val idx = existing.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) {
            existing[idx] = normalized
        } else {
            existing.add(normalized)
        }
        persistCustomTemplates(existing)
        return existing
    }

    fun deleteCustomTemplate(templateId: String): List<CustomWhatsAppTemplate> {
        val updated = getCustomTemplates().filterNot { it.id == templateId }
        persistCustomTemplates(updated)
        return updated
    }

    private fun persistCustomTemplates(templates: List<CustomWhatsAppTemplate>) {
        val arr = JSONArray()
        templates.forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("name", t.name)
                    put("body", t.body)
                }
            )
        }
        prefs.edit().putString(KEY_CUSTOM_TEMPLATES, arr.toString()).apply()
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
        private const val KEY_CUSTOM_TEMPLATES = "custom_whatsapp_templates_v1"
    }
}
