package com.example.whatsapp

import android.content.Context
import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.util.Locale

@Immutable
data class PendingOutgoingSend(
    val projectId: String,
    val clientName: String,
    val projectName: String,
    val launchedAtMs: Long
)

/**
 * Local, device-only, per-user store for WhatsApp Business Smart Automation preferences and client phone numbers.
 *
 * Privacy & Safety Guarantees:
 * - Stored strictly in app-private SharedPreferences (never uploads private WhatsApp messages to Firestore).
 * - Never alters existing Firestore document paths or security rules.
 * - Incoming notification monitoring is strictly opt-in (default OFF until user enables it explicitly).
 */
class WhatsAppAutomationStore(
    context: Context,
    private val userId: String
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val clientPhonesKey: String get() = "client_phones_$userId"
    private val pendingSendKey: String get() = "pending_send_$userId"

    fun isListenerEnabledByUser(): Boolean = isListenerEnabledByUser(appContext)

    fun setListenerEnabledByUser(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LISTENER_USER_ENABLED, enabled).apply()
    }

    fun getAllClientPhones(): Map<String, String> {
        val raw = prefs.getString(clientPhonesKey, null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val phone = obj.optString(key, "").trim()
                if (key.isNotBlank() && phone.isNotBlank()) {
                    result[key] = phone
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun getClientPhone(clientName: String): String {
        val key = normalizeClientKey(clientName)
        if (key.isEmpty()) return ""
        return getAllClientPhones()[key].orEmpty()
    }

    fun saveClientPhone(clientName: String, phoneInput: String): Map<String, String> {
        val key = normalizeClientKey(clientName)
        if (key.isEmpty()) return getAllClientPhones()
        val updated = LinkedHashMap(getAllClientPhones())
        val cleaned = sanitizeDisplayPhone(phoneInput)
        if (cleaned.isEmpty()) {
            updated.remove(key)
        } else {
            updated[key] = cleaned
        }
        val obj = JSONObject()
        updated.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(clientPhonesKey, obj.toString()).apply()
        return updated
    }

    fun savePendingOutgoingSend(pending: PendingOutgoingSend) {
        val obj = JSONObject().apply {
            put("projectId", pending.projectId)
            put("clientName", pending.clientName)
            put("projectName", pending.projectName)
            put("launchedAtMs", pending.launchedAtMs)
        }
        prefs.edit().putString(pendingSendKey, obj.toString()).apply()
    }

    fun getPendingOutgoingSend(nowMs: Long = System.currentTimeMillis()): PendingOutgoingSend? {
        val raw = prefs.getString(pendingSendKey, null).orEmpty()
        if (raw.isBlank()) return null
        val parsed = runCatching {
            val obj = JSONObject(raw)
            val projectId = obj.optString("projectId", "").trim()
            val clientName = obj.optString("clientName", "").trim()
            val projectName = obj.optString("projectName", "").trim()
            val launchedAtMs = obj.optLong("launchedAtMs", 0L)
            if (projectId.isBlank() || launchedAtMs <= 0L) null
            else PendingOutgoingSend(projectId, clientName, projectName, launchedAtMs)
        }.getOrNull() ?: return null

        // Expire stale pending prompts older than 6 hours so old abandoned intents never surprise the user later
        if (nowMs - parsed.launchedAtMs > PENDING_SEND_TTL_MS) {
            clearPendingOutgoingSend()
            return null
        }
        return parsed
    }

    fun clearPendingOutgoingSend() {
        prefs.edit().remove(pendingSendKey).apply()
    }

    companion object {
        private const val PREFS_NAME = "samygrapher_whatsapp_automation"
        private const val KEY_LISTENER_USER_ENABLED = "listener_user_enabled"
        private const val PENDING_SEND_TTL_MS = 6L * 60L * 60L * 1000L

        fun isListenerEnabledByUser(context: Context): Boolean {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_LISTENER_USER_ENABLED, false)
        }

        fun normalizeClientKey(clientName: String): String =
            clientName.trim().lowercase(Locale.ENGLISH).replace(Regex("\\s+"), " ")

        /** Keeps user-friendly phone formatting (+ and digits) while rejecting non-phone noise. */
        fun sanitizeDisplayPhone(input: String): String {
            val trimmed = input.trim()
            val hasLeadingPlus = trimmed.startsWith("+")
            val digits = trimmed.filter { it.isDigit() }
            if (digits.length < 7) return ""
            return if (hasLeadingPlus) "+$digits" else digits
        }

        /**
         * Converts a saved phone string into international digits suitable for WhatsApp `api.whatsapp.com/send?phone=`.
         * - Strips spaces, dashes, parentheses, and leading `+` / `00` / single `0`.
         * - For 10-digit local Indian numbers, prepends default country code `91`.
         * - Preserves full international numbers (11–15 digits) as entered.
         */
        fun normalizeWhatsAppDigits(input: String, defaultCountryCode: String = "91"): String {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return ""
            val hasLeadingPlus = trimmed.startsWith("+")
            var digits = trimmed.filter { it.isDigit() }
            if (digits.isEmpty()) return ""
            if (!hasLeadingPlus && digits.startsWith("00") && digits.length > 10) {
                digits = digits.drop(2)
            } else if (!hasLeadingPlus && digits.startsWith("0") && digits.length == 11) {
                digits = digits.drop(1)
            }
            if (digits.length == 10 && defaultCountryCode.isNotBlank()) {
                digits = defaultCountryCode + digits
            }
            return if (digits.length in 8..15) digits else ""
        }

        /** Extracts last 10 digits for resilient phone matching between `+91 98765 43210` and `9876543210`. */
        fun lastTenDigits(input: String): String {
            val digits = input.filter { it.isDigit() }
            return if (digits.length >= 10) digits.takeLast(10) else digits
        }
    }
}
