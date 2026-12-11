package com.example.whatsapp

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Strictly in-memory signal bus for ephemeral WhatsApp Business notification events.
 * Nothing here is uploaded to Firestore or written to disk.
 */
object WhatsAppSignalBus {
    private const val MAX_EPHEMERAL_SIGNALS = 15
    private const val DEDUPE_WINDOW_MS = 30_000L

    private val _signals = MutableStateFlow<List<RawWhatsAppNotification>>(emptyList())
    val signals: StateFlow<List<RawWhatsAppNotification>> = _signals.asStateFlow()

    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    fun publish(signal: RawWhatsAppNotification) {
        val now = signal.receivedAtMs
        val fingerprint = "${signal.senderTitle.trim().lowercase()}|${signal.messagePreview.trim().lowercase()}"
        val lastSeen = recentFingerprints[fingerprint]
        if (lastSeen != null && (now - lastSeen) < DEDUPE_WINDOW_MS) {
            return
        }
        recentFingerprints[fingerprint] = now
        if (recentFingerprints.size > 64) {
            recentFingerprints.entries.removeIf { (now - it.value) > DEDUPE_WINDOW_MS * 2 }
        }

        _signals.update { current ->
            (listOf(signal) + current).take(MAX_EPHEMERAL_SIGNALS)
        }
    }

    fun dismiss(signalId: String) {
        _signals.update { current -> current.filterNot { it.id == signalId } }
    }

    fun clearAll() {
        _signals.value = emptyList()
        recentFingerprints.clear()
    }
}

/**
 * Optional Android NotificationListenerService that listens ONLY to WhatsApp Business (`com.whatsapp.w4b`)
 * when BOTH Android Notification Access permission AND the user's in-app toggle are enabled.
 *
 * Privacy & Security Guarantees:
 * - Immediately ignores all non-WhatsApp Business notifications.
 * - Immediately ignores all notifications when the user has disabled WhatsApp automation inside SAMYGRAPHER.
 * - Ignores group summary / ongoing / call / backup notifications.
 * - Never accesses private WhatsApp databases, never auto-replies, and never uploads private message content.
 */
class WhatsAppBusinessNotificationService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (!sbn.packageName.equals(WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS, ignoreCase = true)) {
            return
        }
        if (!WhatsAppAutomationStore.isListenerEnabledByUser(applicationContext)) {
            return
        }

        val notification = sbn.notification ?: return
        val flags = notification.flags
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val preview = (bigText.ifBlank { shortText }).take(240)

        if (title.isBlank() && conversationTitle.isBlank()) return

        WhatsAppSignalBus.publish(
            RawWhatsAppNotification(
                id = "${sbn.postTime}_${UUID.randomUUID().toString().take(8)}",
                packageName = sbn.packageName,
                senderTitle = title,
                conversationTitle = conversationTitle,
                messagePreview = preview,
                isGroupChat = isGroup,
                receivedAtMs = if (sbn.postTime > 0L) sbn.postTime else System.currentTimeMillis()
            )
        )
    }
}
