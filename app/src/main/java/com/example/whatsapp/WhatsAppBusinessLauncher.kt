package com.example.whatsapp

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

sealed interface WhatsAppLaunchResult {
    data class Opened(val usedWhatsAppBusiness: Boolean) : WhatsAppLaunchResult
    data class Failed(val reason: String) : WhatsAppLaunchResult
}

/**
 * Integrates with the normal WhatsApp Business Android app (`com.whatsapp.w4b`) strictly through
 * supported Android intents, share sheets, and system settings.
 *
 * Strict Safety Rules:
 * - NEVER sends messages automatically — only opens the chat or Android share sheet for user approval.
 * - NEVER accesses private WhatsApp databases or bypasses Android security.
 */
object WhatsAppBusinessLauncher {

    const val PACKAGE_WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val PACKAGE_WHATSAPP_STANDARD = "com.whatsapp"

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun isWhatsAppBusinessInstalled(context: Context): Boolean =
        isPackageInstalled(context, PACKAGE_WHATSAPP_BUSINESS)

    /**
     * Builds a supported Android ACTION_VIEW intent to open the client's WhatsApp Business chat directly.
     * Optional [draftMessage] only pre-fills the composer box — the user must always review and tap Send manually.
     */
    fun buildOpenChatIntent(
        context: Context,
        rawPhone: String,
        draftMessage: String = ""
    ): Pair<Intent?, Boolean> {
        val digits = WhatsAppAutomationStore.normalizeWhatsAppDigits(rawPhone)
        if (digits.isEmpty()) return null to false

        val uriBuilder = Uri.Builder()
            .scheme("https")
            .authority("api.whatsapp.com")
            .path("send")
            .appendQueryParameter("phone", digits)
        if (draftMessage.isNotBlank()) {
            uriBuilder.appendQueryParameter("text", draftMessage.trim())
        }
        val uri = uriBuilder.build()

        val w4bInstalled = isPackageInstalled(context, PACKAGE_WHATSAPP_BUSINESS)
        val waInstalled = !w4bInstalled && isPackageInstalled(context, PACKAGE_WHATSAPP_STANDARD)

        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            when {
                w4bInstalled -> setPackage(PACKAGE_WHATSAPP_BUSINESS)
                waInstalled -> setPackage(PACKAGE_WHATSAPP_STANDARD)
            }
        }
        return intent to w4bInstalled
    }

    fun openClientChat(
        context: Context,
        rawPhone: String,
        draftMessage: String = ""
    ): WhatsAppLaunchResult {
        val (intent, usedW4B) = buildOpenChatIntent(context, rawPhone, draftMessage)
        if (intent == null) {
            return WhatsAppLaunchResult.Failed("Valid client WhatsApp number save karein (e.g. +91 9876543210).")
        }
        return runCatching {
            context.startActivity(intent)
            WhatsAppLaunchResult.Opened(usedWhatsAppBusiness = usedW4B)
        }.getOrElse {
            // Fallback without explicit package if OEM restricted direct package routing
            val fallback = Intent(Intent.ACTION_VIEW, intent.data).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(fallback)
                WhatsAppLaunchResult.Opened(usedWhatsAppBusiness = false)
            }.getOrElse {
                WhatsAppLaunchResult.Failed("WhatsApp Business open nahi ho saka. App installed hai ya nahi check karein.")
            }
        }
    }

    /**
     * Shares a selected teaser/video URI through Android's supported share sheet (`ACTION_SEND` + chooser).
     * Never requests broad storage permissions — works directly with Android Photo Picker (`PickVisualMedia`) URIs.
     */
    fun buildShareVideoChooserIntent(
        videoUri: Uri,
        projectName: String,
        clientName: String,
        preferWhatsAppBusiness: Boolean = false,
        context: Context? = null
    ): Intent {
        val caption = buildString {
            if (projectName.isNotBlank()) append(projectName.trim())
            if (clientName.isNotBlank()) {
                if (isNotEmpty()) append(" — ")
                append(clientName.trim())
            }
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_STREAM, videoUri)
            if (caption.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, caption)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (preferWhatsAppBusiness && context != null && isWhatsAppBusinessInstalled(context)) {
                setPackage(PACKAGE_WHATSAPP_BUSINESS)
            }
        }
        return if (sendIntent.`package` != null) {
            sendIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent.createChooser(sendIntent, "Share Project Video / Teaser").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun launchShareVideo(
        context: Context,
        videoUri: Uri,
        projectName: String,
        clientName: String,
        preferWhatsAppBusiness: Boolean = false
    ): WhatsAppLaunchResult {
        return runCatching {
            val intent = buildShareVideoChooserIntent(
                videoUri = videoUri,
                projectName = projectName,
                clientName = clientName,
                preferWhatsAppBusiness = preferWhatsAppBusiness,
                context = context
            )
            context.startActivity(intent)
            WhatsAppLaunchResult.Opened(usedWhatsAppBusiness = preferWhatsAppBusiness && isWhatsAppBusinessInstalled(context))
        }.getOrElse {
            WhatsAppLaunchResult.Failed("Video share sheet open nahi ho saka.")
        }
    }

    /**
     * Checks whether Android's Notification Access permission is explicitly granted to
     * [WhatsAppBusinessNotificationService].
     */
    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        if (enabledListeners.isBlank()) return false
        val targetComponent = ComponentName(context, WhatsAppBusinessNotificationService::class.java)
        val flattenedShort = targetComponent.flattenToShortString()
        val flattenedFull = targetComponent.flattenToString()
        return enabledListeners.split(':').any { token ->
            val clean = token.trim()
            clean.equals(flattenedShort, ignoreCase = true) ||
                clean.equals(flattenedFull, ignoreCase = true) ||
                ComponentName.unflattenFromString(clean) == targetComponent
        }
    }

    fun buildNotificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return runCatching {
            powerManager.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    }

    fun buildBatterySettingsIntent(context: Context): Intent {
        val batteryListIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolve = runCatching {
            batteryListIntent.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
        return if (canResolve) {
            batteryListIntent
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
