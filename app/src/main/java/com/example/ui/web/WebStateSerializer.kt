package com.example.ui.web

import com.example.apkupdate.ApkUpdateManifest
import com.example.data.*
import com.example.viewmodel.TrackerUiState
import com.google.firebase.auth.FirebaseUser
import org.json.JSONArray
import org.json.JSONObject

/**
 * Serializes TrackerUiState into an immutable JSON snapshot for the WebView UI.
 *
 * Security invariants:
 * - NEVER includes pinHash, Firebase ID tokens, or raw auth credentials.
 * - When amountsUnlocked == false, ALL financial figures are sent pre-masked ("••••")
 *   with numeric amounts omitted so hidden values never enter WebView JS memory.
 */
object WebStateSerializer {

    fun buildStateJson(
        state: TrackerUiState,
        user: FirebaseUser,
        isDarkTheme: Boolean,
        isSubmitting: Boolean,
        bundleVersion: String,
        bundleSource: String,
        pendingApkUpdate: ApkUpdateManifest? = null
    ): String {
        val unlocked = state.amountsUnlocked
        val root = JSONObject()
        root.put("isDarkTheme", isDarkTheme)
        root.put("isSubmitting", isSubmitting)
        root.put("amountsUnlocked", unlocked)
        root.put("searchQuery", state.searchQuery)
        root.put("selectedStageFilter", state.selectedStageFilter?.name ?: "")
        root.put("showCommonEditedSection", state.showCommonEditedSection)
        root.put("showGeneralProjectsSection", state.showGeneralProjectsSection)
        root.put("todayIso", FormatUtils.todayIso())
        root.put("nowTime24", FormatUtils.nowTime24())
        root.put("bundleVersion", bundleVersion)
        root.put("bundleSource", bundleSource)
        root.put(
            "pendingApkUpdate",
            pendingApkUpdate?.let { pending ->
                JSONObject().apply {
                    put("versionName", pending.versionName)
                    put("versionCode", pending.versionCode)
                    put("releaseNotes", pending.releaseNotes)
                }
            } ?: JSONObject.NULL
        )

        val userObj = JSONObject().apply {
            put("displayName", user.displayName?.takeIf { it.isNotBlank() } ?: "Studio Owner")
            put("email", user.email.orEmpty())
            put("photoUrl", user.photoUrl?.toString().orEmpty())
        }
        root.put("user", userObj)

        val e = state.dashboard.editing
        val editingObj = JSONObject().apply {
            put("totalProjects", e.totalProjects)
            put("editedProjectsCount", e.editedProjectsCount)
            put("totalEditingEarnings", FormatUtils.formatMaskedCurrency(e.totalEditingEarnings, unlocked))
            put("editPending", FormatUtils.formatMaskedCurrency(e.editPending, unlocked))
            put("editingPaisaReceived", FormatUtils.formatMaskedCurrency(e.editingPaisaReceived, unlocked))
            put("editingAdvanceReceived", FormatUtils.formatMaskedCurrency(e.editingAdvanceReceived, unlocked))
            put("editingRemaining", FormatUtils.formatMaskedCurrency(e.editingRemaining, unlocked))
            put("additionalEditingPaymentsReceived", FormatUtils.formatMaskedCurrency(e.additionalEditingPaymentsReceived, unlocked))
            put("periodEditingWorkCompleted", FormatUtils.formatMaskedCurrency(e.periodEditingWorkCompleted, unlocked))
            put("periodEditingPaymentsReceived", FormatUtils.formatMaskedCurrency(e.periodEditingPaymentsReceived, unlocked))
            put("openingAdvanceBalance", FormatUtils.formatMaskedCurrency(e.openingAdvanceBalance, unlocked))
            put("openingPaymentDue", FormatUtils.formatMaskedCurrency(e.openingPaymentDue, unlocked))
            put("paymentsAdjusted", FormatUtils.formatMaskedCurrency(e.paymentsAdjusted, unlocked))
            put("hasAdvanceBalance", e.editingAdvanceReceived > 0.005)
            put("hasPaymentDue", e.editingRemaining > 0.005)
        }

        val s = state.dashboard.shoot
        val shootObj = JSONObject().apply {
            put("totalShoots", s.totalShoots)
            put("shootTotalEarned", FormatUtils.formatMaskedCurrency(s.shootTotalEarned, unlocked))
            put("shootPaisaReceived", FormatUtils.formatMaskedCurrency(s.shootPaisaReceived, unlocked))
            put("shootAdvanceReceived", FormatUtils.formatMaskedCurrency(s.shootAdvanceReceived, unlocked))
            put("shootRemaining", FormatUtils.formatMaskedCurrency(s.shootRemaining, unlocked))
        }

        root.put("dashboard", JSONObject().apply {
            put("editing", editingObj)
            put("shoot", shootObj)
        })

        val monthlyReportObj = state.monthlyEditingReport?.let { rep ->
            JSONObject().apply {
                put("startDateIso", rep.startDateIso)
                put("endDateIso", rep.endDateIso)
                put("openingAdvanceBalance", FormatUtils.formatMaskedCurrency(rep.openingAdvanceBalance, unlocked))
                put("openingPaymentDue", FormatUtils.formatMaskedCurrency(rep.openingPaymentDue, unlocked))
                put("hasOpeningDue", rep.openingPaymentDue > 0.005)
                put("advanceReceivedDuringPeriod", FormatUtils.formatMaskedCurrency(rep.advanceReceivedDuringPeriod, unlocked))
                put("editingWorkCompletedDuringPeriod", FormatUtils.formatMaskedCurrency(rep.editingWorkCompletedDuringPeriod, unlocked))
                put("paymentsAdjusted", FormatUtils.formatMaskedCurrency(rep.paymentsAdjusted, unlocked))
                put("closingAdvanceBalance", FormatUtils.formatMaskedCurrency(rep.closingAdvanceBalance, unlocked))
                put("closingPaymentDue", FormatUtils.formatMaskedCurrency(rep.closingPaymentDue, unlocked))
                put("hasClosingAdvance", rep.closingAdvanceBalance > 0.005)
                put("hasClosingDue", rep.closingPaymentDue > 0.005)
            }
        }
        root.put("monthlyEditingReport", monthlyReportObj ?: JSONObject.NULL)

        val auditObj = JSONObject().apply {
            put("hasIssues", state.editingAudit.hasIssues)
            put("summaryMessage", state.editingAudit.summaryMessage())
        }
        root.put("editingAudit", auditObj)

        val stageCountsObj = JSONObject().apply {
            put("ALL", state.stageCounts[null] ?: 0)
            ProjectStage.entries.forEach { stage ->
                put(stage.name, state.stageCounts[stage] ?: 0)
            }
        }
        root.put("stageCounts", stageCountsObj)

        root.put("commonEditedProjects", serializeProjects(state.commonEditedProjects, state.paymentBadges, unlocked))
        root.put("generalProjects", serializeProjects(state.generalProjects, state.paymentBadges, unlocked))
        root.put("filteredShoots", serializeShoots(state.filteredShoots, unlocked))
        root.put("filteredPayments", serializePayments(state.filteredPayments, unlocked))

        // Month-wise & Custom Date Range Filter state
        val currentCalMonth = state.currentCalendarMonth
        root.put("currentCalendarMonth", JSONObject().apply {
            put("year", currentCalMonth.year)
            put("month", currentCalMonth.month)
            put("label", currentCalMonth.shortLabel())
            put("fullLabel", currentCalMonth.fullLabel())
        })
        root.put("isViewingCurrentMonth", state.isViewingCurrentMonth)

        val selectedMonthObj = state.selectedMonthFilter?.let { ym ->
            JSONObject().apply {
                put("year", ym.year)
                put("month", ym.month)
                put("label", ym.shortLabel())
                put("fullLabel", ym.fullLabel())
            }
        }
        root.put("selectedMonthFilter", selectedMonthObj ?: JSONObject.NULL)

        val monthsArr = JSONArray()
        state.availableMonths.forEach { ym ->
            monthsArr.put(JSONObject().apply {
                put("year", ym.year)
                put("month", ym.month)
                put("label", ym.shortLabel())
                put("fullLabel", ym.fullLabel())
            })
        }
        root.put("availableMonths", monthsArr)

        val yearsArr = JSONArray()
        state.availableYears.forEach { y -> yearsArr.put(y) }
        root.put("availableYears", yearsArr)

        root.put("dateRangeStart", state.dateRangeStart)
        root.put("dateRangeEnd", state.dateRangeEnd)
        root.put("isDateRangeActive", state.isDateRangeActive)

        val summaryObj = state.dateRangeSummary?.let { summary ->
            JSONObject().apply {
                put("startDateIso", summary.startDateIso)
                put("endDateIso", summary.endDateIso)
                put("startDateDisplay", if (summary.startDateIso.isNotBlank()) FormatUtils.formatDateDisplay(summary.startDateIso) else "")
                put("endDateDisplay", if (summary.endDateIso.isNotBlank()) FormatUtils.formatDateDisplay(summary.endDateIso) else "")
                put("isValidRange", summary.isValidRange)
                put("errorMessage", summary.errorMessage.orEmpty())
                put("projectCount", summary.projectCount)
                put("completedProjectCount", summary.completedProjectCount)
                put("openingAdvanceBalance", FormatUtils.formatMaskedCurrency(summary.openingAdvanceBalance, unlocked))
                put("openingPaymentDue", FormatUtils.formatMaskedCurrency(summary.openingPaymentDue, unlocked))
                put("hasOpeningDue", summary.openingPaymentDue > 0.005)
                put("totalWorkAmount", FormatUtils.formatMaskedCurrency(summary.totalWorkAmount, unlocked))
                put("paymentReceived", FormatUtils.formatMaskedCurrency(summary.paymentReceived, unlocked))
                put("paymentsAdjusted", FormatUtils.formatMaskedCurrency(summary.paymentsAdjusted, unlocked))
                put("advanceAmount", FormatUtils.formatMaskedCurrency(summary.advanceAmount, unlocked))
                put("hasExtraAdvance", summary.advanceAmount > 0.005)
                put("remainingBalance", FormatUtils.formatMaskedCurrency(summary.remainingBalance, unlocked))
                put("hasRemainingBalance", summary.remainingBalance > 0.005)
                put("paymentStatus", summary.paymentStatus)
            }
        }
        root.put("dateRangeSummary", summaryObj ?: JSONObject.NULL)

        val catalogArr = JSONArray()
        VideoPricingCatalog.items.forEach { item ->
            catalogArr.put(JSONObject().apply {
                put("number", item.number)
                put("name", item.name)
                put("price", item.price)
                put("formattedPrice", FormatUtils.formatCurrency(item.price))
            })
        }
        root.put("videoPricingCatalog", catalogArr)

        return root.toString()
    }

    private fun serializeProjects(
        projects: List<TrackerProject>,
        badges: Map<String, PaymentBadgeStatus>,
        unlocked: Boolean
    ): JSONArray {
        val arr = JSONArray()
        projects.forEach { p ->
            val stage = p.stageEnum()
            val nextStage = stage.nextStage()
            val prevStage = FormatUtils.resolvePreviousStageForUndo(p)
            val badge = badges[p.id] ?: PaymentBadgeStatus.UNPAID

            val histArr = JSONArray()
            p.history.forEach { h ->
                histArr.put(JSONObject().apply {
                    put("timestamp", h.timestamp)
                    put("action", h.action)
                    put("note", h.note)
                })
            }

            val editedRaw = p.editedAt.ifBlank { p.editedDate }
            val currentStageTs = p.timestampForStage(stage)

            arr.put(JSONObject().apply {
                put("id", p.id)
                put("client", p.client)
                put("projectName", p.projectName)
                put("workType", p.workType)
                put("quantity", p.quantity)
                put("displayAmount", FormatUtils.formatMaskedCurrency(p.amount, unlocked))
                if (unlocked) put("amount", p.amount)
                put("editDate", p.editDate)
                put("editDateDisplay", FormatUtils.formatDateDisplay(p.editDate))
                put("editedDate", p.editedDate)
                put("editedAt", p.editedAt)
                put("editedDisplay", if (editedRaw.isNotBlank()) FormatUtils.formatDateTimeDisplay(editedRaw) else "")
                put("sentToClientDisplay", if (p.sentToClientAt.isNotBlank()) FormatUtils.formatDateTimeDisplay(p.sentToClientAt) else "")
                put("changesRequestedDisplay", if (p.changesRequestedAt.isNotBlank()) FormatUtils.formatDateTimeDisplay(p.changesRequestedAt) else "")
                put("changesDoneDisplay", if (p.changesDoneAt.isNotBlank()) FormatUtils.formatDateTimeDisplay(p.changesDoneAt) else "")
                put("closedDisplay", if (p.closedAt.isNotBlank()) FormatUtils.formatDateTimeDisplay(p.closedAt) else "")
                put("currentStageTimestampDisplay", if (currentStageTs.isNotBlank()) FormatUtils.formatDateTimeDisplay(currentStageTs) else "")
                put("driveNumber", p.driveNumber)
                put("notes", p.notes)
                put("status", stage.name)
                put("statusLabel", stage.label)
                put("nextStage", nextStage?.name ?: "")
                put("nextActionLabel", stage.nextActionLabel ?: "")
                put("nextPromptQuestion", nextStage?.let { WorkflowTransitionRequest(p, it).promptQuestion } ?: "")
                put("canDirectClose", stage.canDirectClose())
                put("canUndo", prevStage != null)
                put("undoLabel", prevStage?.label ?: "")
                put("paymentStatus", badge.name)
                put("paymentStatusLabel", badge.label)
                put("history", histArr)
            })
        }
        return arr
    }

    private fun serializeShoots(shoots: List<TrackerShoot>, unlocked: Boolean): JSONArray {
        val arr = JSONArray()
        shoots.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("client", s.client)
                put("functionName", s.functionName)
                put("shootDate", s.shootDate)
                put("shootDateDisplay", FormatUtils.formatDateDisplay(s.shootDate))
                put("displayAmount", FormatUtils.formatMaskedCurrency(s.amount, unlocked))
                if (unlocked) put("amount", s.amount)
                put("duration", s.durationEnum().name)
                put("durationLabel", s.durationEnum().label)
                put("style", s.styleEnum().name)
                put("styleLabel", s.styleEnum().label)
                put("venue", s.venue)
                put("notes", s.notes)
            })
        }
        return arr
    }

    private fun serializePayments(payments: List<TrackerPayment>, unlocked: Boolean): JSONArray {
        val arr = JSONArray()
        payments.forEach { pay ->
            arr.put(JSONObject().apply {
                put("id", pay.id)
                put("displayAmount", FormatUtils.formatMaskedCurrency(pay.amount, unlocked))
                if (unlocked) put("amount", pay.amount)
                put("date", pay.date)
                put("dateDisplay", FormatUtils.formatDateDisplay(pay.date))
                put("note", pay.note)
                put("category", pay.categoryEnum().name)
                put("categoryLabel", pay.categoryEnum().label)
            })
        }
        return arr
    }
}
