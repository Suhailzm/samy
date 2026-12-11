package com.example.ui.web

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import com.example.data.*
import com.example.viewmodel.TrackerViewModel
import org.json.JSONObject
import kotlin.math.max

/**
 * Strictly allowlisted native bridge exposed to the verified local WebView UI as `window.SamygrapherNative`.
 *
 * Security boundaries:
 * - Never exposes PIN hashes, Firebase tokens, or direct Firestore write access.
 * - Privacy Unlock, Lock Settings, and Wipe All Data always delegate to native Compose security dialogs
 *   (Android BiometricPrompt + SHA-256 PIN verification + two-step explicit confirmation).
 * - All business logic, workflow timestamps, undo history, and earnings remain computed by native Kotlin.
 */
class SamygrapherWebBridge(
    private val viewModel: TrackerViewModel,
    private val onAppReadyCallback: () -> Unit,
    private val onOpenUnlockDialog: () -> Unit,
    private val onOpenLockSettingsDialog: () -> Unit,
    private val onOpenWipeAllDataDialog: () -> Unit,
    private val onOpenInvoiceDialog: () -> Unit = {},
    private val onOpenQuickUpdate: () -> Unit = {},
    private val onOpenWhatsAppSettings: () -> Unit = {},
    private val onOpenProjectWhatsApp: (String) -> Unit = {},
    private val onSendProjectToClientWhatsApp: (String) -> Unit = {},
    private val onQuickChangesDone: (String) -> Unit = {},
    private val onCopyToClipboard: (String) -> Unit,
    private val onSignOutClick: () -> Unit,
    private val onActionCompleted: (String) -> Unit,
    private val onModalOpenChanged: (Boolean) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    @JavascriptInterface
    fun onAppReady() {
        onMain { onAppReadyCallback() }
    }

    @JavascriptInterface
    fun setModalOpen(isOpen: Boolean) {
        onMain { onModalOpenChanged(isOpen) }
    }

    @JavascriptInterface
    fun recordUserActivity() {
        onMain { viewModel.recordUserActivity() }
    }

    @JavascriptInterface
    fun updateSearchQuery(query: String?) {
        onMain { viewModel.updateSearchQuery(query.orEmpty()) }
    }

    @JavascriptInterface
    fun selectStageFilter(stageName: String?) {
        onMain {
            val raw = stageName?.trim().orEmpty()
            val stage = if (raw.isEmpty() || raw.equals("ALL", ignoreCase = true)) {
                null
            } else {
                ProjectStage.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            }
            viewModel.selectStageFilter(stage)
        }
    }

    @JavascriptInterface
    fun selectMonthFilter(year: Int, month: Int) {
        onMain {
            if (year <= 0 || month <= 0) {
                viewModel.selectMonthFilter(null)
            } else if (year in 1970..2200 && month in 1..12) {
                viewModel.selectMonthFilter(YearMonthFilter(year = year, month = month))
            }
        }
    }

    @JavascriptInterface
    fun stepDashboardMonth(deltaMonths: Int) {
        onMain {
            viewModel.stepDashboardMonth(deltaMonths.coerceIn(-12, 12))
        }
    }

    @JavascriptInterface
    fun selectCurrentMonth() {
        onMain {
            viewModel.selectCurrentMonth()
        }
    }

    @JavascriptInterface
    fun updateDateRange(startIso: String?, endIso: String?) {
        onMain {
            viewModel.updateDateRange(startIso.orEmpty(), endIso.orEmpty())
        }
    }

    @JavascriptInterface
    fun clearDateRange() {
        onMain {
            viewModel.clearDateRange()
        }
    }

    @JavascriptInterface
    fun openInvoiceDialog() {
        onMain {
            viewModel.recordUserActivity()
            onOpenInvoiceDialog()
        }
    }

    @JavascriptInterface
    fun openQuickUpdate() {
        onMain {
            viewModel.recordUserActivity()
            onOpenQuickUpdate()
        }
    }

    @JavascriptInterface
    fun openWhatsAppSettings() {
        onMain {
            viewModel.recordUserActivity()
            onOpenWhatsAppSettings()
        }
    }

    @JavascriptInterface
    fun openProjectWhatsApp(projectId: String?) {
        val cleanId = projectId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            viewModel.recordUserActivity()
            onOpenProjectWhatsApp(cleanId)
        }
    }

    @JavascriptInterface
    fun sendProjectToClientWhatsApp(projectId: String?) {
        val cleanId = projectId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            viewModel.recordUserActivity()
            onSendProjectToClientWhatsApp(cleanId)
        }
    }

    @JavascriptInterface
    fun quickMarkChangesDone(projectId: String?) {
        val cleanId = projectId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            viewModel.recordUserActivity()
            onQuickChangesDone(cleanId)
        }
    }

    @JavascriptInterface
    fun toggleAmountLock() {
        onMain {
            if (viewModel.uiState.value.amountsUnlocked) {
                viewModel.lockAmounts()
                viewModel.showMessage("Amounts hide ho gaye")
            } else {
                onOpenUnlockDialog()
            }
        }
    }

    @JavascriptInterface
    fun requestUnlock() {
        onMain {
            if (!viewModel.uiState.value.amountsUnlocked) {
                onOpenUnlockDialog()
            } else {
                viewModel.recordUserActivity()
            }
        }
    }

    @JavascriptInterface
    fun openLockSettings() {
        onMain { onOpenLockSettingsDialog() }
    }

    @JavascriptInterface
    fun openWipeAllData() {
        onMain {
            viewModel.recordUserActivity()
            onOpenWipeAllDataDialog()
        }
    }

    @JavascriptInterface
    fun saveProject(jsonPayload: String?) {
        if (jsonPayload.isNullOrBlank()) return
        onMain {
            runCatching {
                val obj = JSONObject(jsonPayload)
                val id = obj.optString("id", "").trim()
                val existing = if (id.isNotBlank()) {
                    viewModel.uiState.value.projects.firstOrNull { it.id == id }
                } else {
                    null
                }
                val client = obj.optString("client", "").trim()
                val projectName = obj.optString("projectName", "").trim()
                if (client.isEmpty() || projectName.isEmpty()) {
                    viewModel.showMessage("Client aur Video Name zaroori hai.")
                    return@onMain
                }
                val quantity = obj.optInt("quantity", 1).coerceIn(1, 10000)
                val parsedAmount = obj.optDouble("amount", Double.NaN)
                val amount = if (parsedAmount.isFinite() && parsedAmount >= 0.0) {
                    FormatUtils.roundMoney(parsedAmount)
                } else {
                    existing?.amount ?: 0.0
                }
                val editDate = obj.optString("editDate", "").trim().ifBlank { FormatUtils.todayIso() }
                val driveNumber = obj.optString("driveNumber", "").trim()
                val notes = obj.optString("notes", "").trim()

                val project = if (existing != null) {
                    existing.copy(
                        client = client,
                        projectName = projectName,
                        quantity = quantity,
                        amount = max(0.0, amount),
                        editDate = editDate,
                        driveNumber = driveNumber,
                        notes = notes
                    )
                } else {
                    TrackerProject(
                        client = client,
                        projectName = projectName,
                        quantity = quantity,
                        amount = max(0.0, amount),
                        editDate = editDate,
                        driveNumber = driveNumber,
                        notes = notes,
                        status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
                    )
                }

                viewModel.saveProject(project) {
                    onActionCompleted("project_saved")
                }
            }.onFailure {
                viewModel.showMessage("Project save karne mein error aayi.")
            }
        }
    }

    @JavascriptInterface
    fun deleteProject(projectId: String?) {
        val cleanId = projectId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            viewModel.deleteProject(cleanId)
            onActionCompleted("project_deleted")
        }
    }

    @JavascriptInterface
    fun confirmWorkflowTransition(
        projectId: String?,
        targetStageName: String?,
        selectedDateIso: String?,
        selectedTime24: String?,
        isDirectClose: Boolean
    ) {
        val cleanId = projectId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            val project = viewModel.uiState.value.projects.firstOrNull { it.id == cleanId } ?: return@onMain
            val targetStage = ProjectStage.entries.firstOrNull {
                it.name.equals(targetStageName?.trim(), ignoreCase = true)
            } ?: return@onMain

            val request = WorkflowTransitionRequest(
                project = project,
                targetStage = targetStage,
                isDirectClose = isDirectClose
            )
            viewModel.confirmWorkflowTransition(
                request = request,
                selectedDateIso = selectedDateIso?.trim().orEmpty().ifBlank { FormatUtils.todayIso() },
                selectedTime24 = selectedTime24?.trim().orEmpty().ifBlank { FormatUtils.nowTime24() }
            ) {
                onActionCompleted("workflow_updated")
            }
        }
    }

    @JavascriptInterface
    fun revertProjectStage(projectId: String?) {
        val cleanId = projectId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            val project = viewModel.uiState.value.projects.firstOrNull { it.id == cleanId } ?: return@onMain
            viewModel.revertProjectStage(project)
        }
    }

    @JavascriptInterface
    fun saveShoot(jsonPayload: String?) {
        if (jsonPayload.isNullOrBlank()) return
        onMain {
            runCatching {
                val obj = JSONObject(jsonPayload)
                val id = obj.optString("id", "").trim()
                val existing = if (id.isNotBlank()) {
                    viewModel.uiState.value.shoots.firstOrNull { it.id == id }
                } else {
                    null
                }
                val client = obj.optString("client", "").trim()
                val functionName = obj.optString("functionName", "").trim()
                if (client.isEmpty() || functionName.isEmpty()) {
                    viewModel.showMessage("Client aur Function name zaroori hai.")
                    return@onMain
                }
                val shootDate = obj.optString("shootDate", "").trim().ifBlank { FormatUtils.todayIso() }
                val parsedAmount = obj.optDouble("amount", Double.NaN)
                val amount = if (parsedAmount.isFinite() && parsedAmount >= 0.0) {
                    FormatUtils.roundMoney(parsedAmount)
                } else {
                    existing?.amount ?: 0.0
                }
                val duration = ShootDuration.fromRaw(obj.optString("duration", "")).name
                val style = ShootStyle.fromRaw(obj.optString("style", "")).name
                val venue = obj.optString("venue", "").trim()
                val notes = obj.optString("notes", "").trim()

                val shoot = if (existing != null) {
                    existing.copy(
                        client = client,
                        functionName = functionName,
                        shootDate = shootDate,
                        amount = max(0.0, amount),
                        duration = duration,
                        style = style,
                        venue = venue,
                        notes = notes
                    )
                } else {
                    TrackerShoot(
                        client = client,
                        functionName = functionName,
                        shootDate = shootDate,
                        amount = max(0.0, amount),
                        duration = duration,
                        style = style,
                        venue = venue,
                        notes = notes
                    )
                }

                viewModel.saveShoot(shoot) {
                    onActionCompleted("shoot_saved")
                }
            }.onFailure {
                viewModel.showMessage("Shoot save karne mein error aayi.")
            }
        }
    }

    @JavascriptInterface
    fun deleteShoot(shootId: String?) {
        val cleanId = shootId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            viewModel.deleteShoot(cleanId)
            onActionCompleted("shoot_deleted")
        }
    }

    @JavascriptInterface
    fun savePayment(jsonPayload: String?) {
        if (jsonPayload.isNullOrBlank()) return
        onMain {
            runCatching {
                val obj = JSONObject(jsonPayload)
                val id = obj.optString("id", "").trim()
                val existing = if (id.isNotBlank()) {
                    viewModel.uiState.value.payments.firstOrNull { it.id == id }
                } else {
                    null
                }
                val parsedAmount = obj.optDouble("amount", Double.NaN)
                if (!parsedAmount.isFinite() || parsedAmount <= 0.0) {
                    viewModel.showMessage("Valid payment amount dalein.")
                    return@onMain
                }
                val date = obj.optString("date", "").trim().ifBlank { FormatUtils.todayIso() }
                val note = obj.optString("note", "").trim()
                val category = PaymentCategory.fromRaw(obj.optString("category", "")).name

                val payment = if (existing != null) {
                    existing.copy(
                        amount = FormatUtils.roundMoney(parsedAmount),
                        date = date,
                        note = note,
                        category = category
                    )
                } else {
                    TrackerPayment(
                        amount = FormatUtils.roundMoney(parsedAmount),
                        date = date,
                        note = note,
                        category = category
                    )
                }

                viewModel.savePayment(payment) {
                    onActionCompleted("payment_saved")
                }
            }.onFailure {
                viewModel.showMessage("Payment save karne mein error aayi.")
            }
        }
    }

    @JavascriptInterface
    fun deletePayment(paymentId: String?) {
        val cleanId = paymentId?.trim().orEmpty()
        if (cleanId.isEmpty()) return
        onMain {
            viewModel.deletePayment(cleanId)
            onActionCompleted("payment_deleted")
        }
    }

    @JavascriptInterface
    fun copyBackupJson() {
        onMain {
            viewModel.recordUserActivity()
            viewModel.exportBackupJsonAsync { backupJson ->
                onCopyToClipboard(backupJson)
                viewModel.showMessage("Backup clipboard par copy ho gaya")
            }
        }
    }

    @JavascriptInterface
    fun restoreBackupJson(rawJson: String?, replaceExisting: Boolean) {
        val text = rawJson?.trim().orEmpty()
        if (text.isEmpty()) {
            onMain { viewModel.showMessage("Backup JSON paste karein.") }
            return
        }
        onMain {
            viewModel.restoreBackupJson(text, replaceExisting) {
                onActionCompleted("backup_restored")
            }
        }
    }

    @JavascriptInterface
    fun signOut() {
        onMain { onSignOutClick() }
    }

    @JavascriptInterface
    fun showMessage(message: String?) {
        val clean = message?.trim().orEmpty()
        if (clean.isNotEmpty()) {
            onMain { viewModel.showMessage(clean) }
        }
    }
}
