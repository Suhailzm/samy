package com.example

import com.example.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatUtilsTest {

    @Test
    fun formatCurrency_formatsIndianGroupingCorrectly() {
        assertEquals("₹0", FormatUtils.formatCurrency(0.0))
        assertEquals("₹500", FormatUtils.formatCurrency(500.0))
        assertEquals("₹12,500", FormatUtils.formatCurrency(12500.0))
        assertEquals("₹1,25,000", FormatUtils.formatCurrency(125000.0))
        assertEquals("₹12,34,567.50", FormatUtils.formatCurrency(1234567.5))
    }

    @Test
    fun formatMaskedCurrency_hidesWhenLocked() {
        assertEquals("••••", FormatUtils.formatMaskedCurrency(25000.0, unlocked = false))
        assertEquals("₹25,000", FormatUtils.formatMaskedCurrency(25000.0, unlocked = true))
    }

    @Test
    fun computeDashboardMetrics_neverMixesEditingAndShootEarnings() {
        val projects = listOf(
            TrackerProject(id = "p1", amount = 10000.0, status = ProjectStage.PROJECT_CLOSE.name, editDate = "2026-10-01"),
            TrackerProject(id = "p2", amount = 6000.0, status = ProjectStage.EDITED.name, editDate = "2026-10-05", editedDate = "2026-10-07"),
            TrackerProject(id = "p3", amount = 4000.0, status = ProjectStage.EDITING_CHAL_RAHI_HAI.name, editDate = "2026-10-06")
        )
        val shoots = listOf(
            TrackerShoot(id = "s1", amount = 8000.0, shootDate = "2026-10-02"),
            TrackerShoot(id = "s2", amount = 4000.0, shootDate = "2026-10-03")
        )
        val payments = listOf(
            TrackerPayment(id = "pay1", amount = 12000.0, date = "2026-10-03", category = PaymentCategory.EDITING.name),
            TrackerPayment(id = "pay2", amount = 15000.0, date = "2026-10-04", category = PaymentCategory.SHOOT.name)
        )

        val metrics = FormatUtils.computeDashboardMetrics(projects, shoots, payments)

        // Editing earnings strictly isolated: EDITED & later = earned; EDITING_CHAL_RAHI_HAI = pending (₹0 earned)
        assertEquals(3, metrics.editing.totalProjects)
        assertEquals(2, metrics.editing.editedProjectsCount) // p1 (closed) + p2 (edited)
        assertEquals(16000.0, metrics.editing.totalEditingEarnings, 0.001) // p1 (10000) + p2 (6000), NOT p3 (4000 pending)
        assertEquals(4000.0, metrics.editing.editPending, 0.001) // ONLY p3 (EDITING_CHAL_RAHI_HAI), NOT p2 (EDITED)
        assertEquals(12000.0, metrics.editing.editingPaisaReceived, 0.001)
        assertEquals(0.0, metrics.editing.editingAdvanceReceived, 0.001) // 12000 received <= 16000 earned
        assertEquals(4000.0, metrics.editing.editingRemaining, 0.001) // 16000 earned - 12000 received

        // Shoot earnings strictly isolated
        assertEquals(2, metrics.shoot.totalShoots)
        assertEquals(12000.0, metrics.shoot.shootTotalEarned, 0.001)
        assertEquals(15000.0, metrics.shoot.shootPaisaReceived, 0.001)
        assertEquals(3000.0, metrics.shoot.shootAdvanceReceived, 0.001) // 15000 - 12000
        assertEquals(0.0, metrics.shoot.shootRemaining, 0.001)
    }

    @Test
    fun computeProjectPaymentBadges_usesOnlyEditingPayments() {
        val projects = listOf(
            TrackerProject(id = "p1", amount = 10000.0, status = ProjectStage.PROJECT_CLOSE.name, editDate = "2026-10-01"),
            TrackerProject(id = "p2", amount = 6000.0, status = ProjectStage.EDITED.name, editDate = "2026-10-05")
        )
        // Huge shoot payment must NOT mark editing projects as paid
        val payments = listOf(
            TrackerPayment(id = "pay_shoot", amount = 50000.0, date = "2026-10-04", category = PaymentCategory.SHOOT.name),
            TrackerPayment(id = "pay_edit", amount = 12000.0, date = "2026-10-05", category = PaymentCategory.EDITING.name)
        )

        val badges = FormatUtils.computeProjectPaymentBadges(projects, payments)
        assertEquals(PaymentBadgeStatus.PAID, badges["p1"])
        assertEquals(PaymentBadgeStatus.PARTIAL, badges["p2"])
    }

    @Test
    fun projectStage_editedSitsBeforeClientKoBheja() {
        assertEquals(ProjectStage.EDITED, ProjectStage.EDITING_CHAL_RAHI_HAI.nextStage())
        assertEquals(ProjectStage.CLIENT_KO_BHEJA, ProjectStage.EDITED.nextStage())
        assertEquals(ProjectStage.EDITED, ProjectStage.CLIENT_KO_BHEJA.previousStage())
        assertEquals(ProjectStage.EDITING_CHAL_RAHI_HAI, ProjectStage.EDITED.previousStage())
        assertEquals("Edited", ProjectStage.EDITING_CHAL_RAHI_HAI.nextActionLabel)
        assertEquals("Client ko bheja", ProjectStage.EDITED.nextActionLabel)
    }

    @Test
    fun privacyLockHelper_hashesAndVerifiesPin() {
        val hash = PrivacyLockHelper.hashPin("2468")
        assertTrue(hash.length == 64)
        assertTrue(PrivacyLockHelper.verifyPin("2468", hash))
        assertFalse(PrivacyLockHelper.verifyPin("1234", hash))
    }

    @Test
    fun videoPricingCatalog_containsExact9ItemsAndPrices() {
        val expected = listOf(
            "Full Teaser All Functions, Cine & Tradition" to 2500.0,
            "Traditional Teaser" to 2000.0,
            "Engagement / Reception / Anniversary / Pre-Wedding Teaser" to 1500.0,
            "Cinematic Film" to 1500.0,
            "Full Video – Wedding" to 1200.0,
            "Full Video – Engagement / Reception / Anniversary" to 1000.0,
            "Short Function Having 2 Camera" to 800.0,
            "Short Functions With Single Camera" to 600.0,
            "Reels" to 500.0
        )
        assertEquals(9, VideoPricingCatalog.items.size)
        expected.forEachIndexed { idx, (name, price) ->
            val item = VideoPricingCatalog.items[idx]
            assertEquals(idx + 1, item.number)
            assertEquals(name, item.name)
            assertEquals(price, item.price, 0.001)
            assertFalse(item.name.contains("₹"))
        }
    }

    @Test
    fun commonEditedSection_sortsNewestFirstAndPreventsDuplicates() {
        val olderEdited = TrackerProject(
            id = "p_old",
            client = "Client A",
            projectName = "Traditional Teaser",
            status = ProjectStage.EDITED.name,
            editDate = "2026-10-01",
            editedDate = "2026-10-10"
        )
        val newestEdited = TrackerProject(
            id = "p_new",
            client = "Client B",
            projectName = "Cinematic Film",
            status = ProjectStage.EDITED.name,
            editDate = "2026-10-02",
            editedDate = "2026-10-15"
        )
        val duplicateNewest = newestEdited.copy()
        val ongoingProject = TrackerProject(
            id = "p_active",
            client = "Client C",
            projectName = "Reels",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name,
            editDate = "2026-10-16"
        )

        val sorted = FormatUtils.sortEditedProjectsNewestFirst(
            listOf(olderEdited, newestEdited, duplicateNewest, ongoingProject)
        )

        assertEquals(2, sorted.size)
        assertEquals("p_new", sorted[0].id)
        assertEquals("p_old", sorted[1].id)

        val state = com.example.viewmodel.TrackerUiState(
            isLoading = false,
            projects = listOf(olderEdited, newestEdited, duplicateNewest, ongoingProject),
            selectedStageFilter = null
        )
        // Edited projects appear ONLY in commonEditedProjects, never duplicated in generalProjects
        assertEquals(listOf("p_new", "p_old"), state.commonEditedProjects.map { it.id })
        assertEquals(listOf("p_active"), state.generalProjects.map { it.id })
        assertEquals(4, state.stageCounts[null])
        assertEquals(3, state.stageCounts[ProjectStage.EDITED])
        assertEquals(1, state.stageCounts[ProjectStage.EDITING_CHAL_RAHI_HAI])
        assertTrue(state.showCommonEditedSection)
        assertTrue(state.showGeneralProjectsSection)
    }

    @Test
    fun formatDateHelpers_cacheAndFormatUtcMillisAccurately() {
        // 2026-10-15T00:00:00Z = 1792022400000L
        assertEquals("2026-10-15", FormatUtils.formatUtcMillisToIso(1792022400000L))
        assertEquals(1792022400000L, FormatUtils.parseIsoDateToUtcMillis("2026-10-15"))
        val first = FormatUtils.formatDateDisplay("2026-10-15")
        val second = FormatUtils.formatDateDisplay("2026-10-15")
        assertEquals("15 Oct 2026", first)
        assertEquals(first, second)
        assertEquals("18 Nov 2026, 02:30 PM", FormatUtils.formatDateTimeDisplay("2026-11-18T14:30"))
        assertEquals("18 Nov 2026", FormatUtils.formatDateTimeDisplay("2026-11-18"))
        assertEquals("Not set", FormatUtils.formatDateDisplay(""))
    }

    @Test
    fun workflowTransitions_saveExactHistoricalDateAndTimePerStepAndPreserveAllPreviousTimestamps() {
        var project = TrackerProject(
            id = "proj_hist_1",
            client = "Aarav Wedding",
            projectName = "Cinematic Film",
            editDate = "2026-11-17",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name,
            history = listOf(
                ProjectLogEntry(timestamp = "17 Nov 2026, 10:00 AM", action = "Project banaya gaya")
            )
        )

        // 1. Edited — yesterday at 09:15 AM
        project = FormatUtils.applyWorkflowTransition(
            project = project,
            targetStage = ProjectStage.EDITED,
            selectedDateIso = "2026-11-18",
            selectedTime24 = "09:15"
        )!!
        assertEquals(ProjectStage.EDITED, project.stageEnum())
        assertEquals("2026-11-18", project.editedDate)
        assertEquals("2026-11-18T09:15", project.editedAt)
        assertEquals("18 Nov 2026, 09:15 AM", project.history.last().timestamp)

        // Duplicate transition to EDITED must be prevented
        assertEquals(
            null,
            FormatUtils.applyWorkflowTransition(project, ProjectStage.EDITED, "2026-11-19", "10:00")
        )

        // 2. Client ko bheja — yesterday at 02:45 PM
        project = FormatUtils.applyWorkflowTransition(
            project = project,
            targetStage = ProjectStage.CLIENT_KO_BHEJA,
            selectedDateIso = "2026-11-18",
            selectedTime24 = "14:45"
        )!!
        assertEquals(ProjectStage.CLIENT_KO_BHEJA, project.stageEnum())
        assertEquals("2026-11-18T09:15", project.editedAt) // previous step never overwritten
        assertEquals("2026-11-18T14:45", project.sentToClientAt)
        assertEquals("18 Nov 2026, 02:45 PM", project.history.last().timestamp)

        // 3. Client ne changes diye — yesterday at 07:20 PM
        project = FormatUtils.applyWorkflowTransition(
            project = project,
            targetStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            selectedDateIso = "2026-11-18",
            selectedTime24 = "19:20"
        )!!
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE, project.stageEnum())
        assertEquals("2026-11-18T14:45", project.sentToClientAt)
        assertEquals("2026-11-18T19:20", project.changesRequestedAt)
        assertEquals("18 Nov 2026, 07:20 PM", project.history.last().timestamp)

        // 4. Changes ho gaye — today morning at 10:05 AM
        project = FormatUtils.applyWorkflowTransition(
            project = project,
            targetStage = ProjectStage.CHANGES_HO_GAYE,
            selectedDateIso = "2026-11-19",
            selectedTime24 = "10:05"
        )!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE, project.stageEnum())
        assertEquals("2026-11-18T19:20", project.changesRequestedAt)
        assertEquals("2026-11-19T10:05", project.changesDoneAt)
        assertEquals("19 Nov 2026, 10:05 AM", project.history.last().timestamp)

        // 5. Project close — today at 11:30 AM
        project = FormatUtils.applyWorkflowTransition(
            project = project,
            targetStage = ProjectStage.PROJECT_CLOSE,
            selectedDateIso = "2026-11-19",
            selectedTime24 = "11:30"
        )!!
        assertEquals(ProjectStage.PROJECT_CLOSE, project.stageEnum())
        assertEquals("2026-11-19T10:05", project.changesDoneAt)
        assertEquals("2026-11-19T11:30", project.closedAt)
        assertEquals("19 Nov 2026, 11:30 AM", project.history.last().timestamp)
        assertEquals(6, project.history.size)

        // Complete Undo chain: must restore each immediate previous status and its original timestamp without deleting history
        val (u1, s1) = FormatUtils.applyWorkflowUndo(project)!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE, s1)
        assertEquals("2026-11-19T10:05", u1.timestampForStage(ProjectStage.CHANGES_HO_GAYE))
        assertEquals(7, u1.history.size)

        val (u2, s2) = FormatUtils.applyWorkflowUndo(u1)!!
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE, s2)
        assertEquals("2026-11-18T19:20", u2.timestampForStage(ProjectStage.CLIENT_NE_CHANGES_DIYE))
        assertEquals(8, u2.history.size)

        val (u3, s3) = FormatUtils.applyWorkflowUndo(u2)!!
        assertEquals(ProjectStage.CLIENT_KO_BHEJA, s3)
        assertEquals("2026-11-18T14:45", u3.timestampForStage(ProjectStage.CLIENT_KO_BHEJA))
        assertEquals(9, u3.history.size)

        val (u4, s4) = FormatUtils.applyWorkflowUndo(u3)!!
        assertEquals(ProjectStage.EDITED, s4)
        assertEquals("2026-11-18T09:15", u4.timestampForStage(ProjectStage.EDITED))
        assertEquals(10, u4.history.size)

        val (u5, s5) = FormatUtils.applyWorkflowUndo(u4)!!
        assertEquals(ProjectStage.EDITING_CHAL_RAHI_HAI, s5)
        assertEquals("2026-11-17", u5.timestampForStage(ProjectStage.EDITING_CHAL_RAHI_HAI))
        assertEquals(11, u5.history.size)
        assertEquals(null, FormatUtils.applyWorkflowUndo(u5))
    }

    @Test
    fun directCloseAndUndo_restoresExactPreviousStageAndOriginalTimestamp() {
        val initial = TrackerProject(
            id = "proj_direct_1",
            client = "Meera Wedding",
            projectName = "Traditional Teaser",
            editDate = "2026-11-17",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
        )
        val edited = FormatUtils.applyWorkflowTransition(
            project = initial,
            targetStage = ProjectStage.EDITED,
            selectedDateIso = "2026-11-18",
            selectedTime24 = "13:10"
        )!!
        val directClosed = FormatUtils.applyWorkflowTransition(
            project = edited,
            targetStage = ProjectStage.PROJECT_CLOSE,
            selectedDateIso = "2026-11-18",
            selectedTime24 = "16:40",
            isDirectClose = true
        )!!
        assertEquals(ProjectStage.PROJECT_CLOSE, directClosed.stageEnum())
        assertEquals("2026-11-18T16:40", directClosed.closedAt)
        assertEquals("2026-11-18T13:10", directClosed.editedAt)

        // Undo from Seedha Close must return directly to EDITED with its original timestamp
        val (undone, restoredStage) = FormatUtils.applyWorkflowUndo(directClosed)!!
        assertEquals(ProjectStage.EDITED, restoredStage)
        assertEquals("2026-11-18T13:10", undone.timestampForStage(ProjectStage.EDITED))
        assertEquals(3, undone.history.size)
    }

    @Test
    fun workflowTransitionRequest_promptsMatchExactRequiredQuestions() {
        val dummy = TrackerProject(id = "p", client = "C", projectName = "P")
        assertEquals(
            "Editing kis date aur time ko complete hui?",
            WorkflowTransitionRequest(dummy, ProjectStage.EDITED).promptQuestion
        )
        assertEquals(
            "Client ko video kis date aur time par bheja?",
            WorkflowTransitionRequest(dummy, ProjectStage.CLIENT_KO_BHEJA).promptQuestion
        )
        assertEquals(
            "Client ne changes kis date aur time par diye?",
            WorkflowTransitionRequest(dummy, ProjectStage.CLIENT_NE_CHANGES_DIYE).promptQuestion
        )
        assertEquals(
            "Changes kis date aur time ko complete hue?",
            WorkflowTransitionRequest(dummy, ProjectStage.CHANGES_HO_GAYE).promptQuestion
        )
        assertEquals(
            "Project kis date aur time ko close hua?",
            WorkflowTransitionRequest(dummy, ProjectStage.PROJECT_CLOSE).promptQuestion
        )
    }

    @Test
    fun editingPending_removesProjectOnEdited_keepsTotalAndPayments_andRestoresOnUndo() {
        val p1 = TrackerProject(
            id = "edit_p1",
            client = "Client 1",
            projectName = "Cinematic Film",
            amount = 1500.0,
            editDate = "2026-11-18",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
        )
        val p2 = TrackerProject(
            id = "edit_p2",
            client = "Client 2",
            projectName = "Traditional Teaser",
            amount = 2000.0,
            editDate = "2026-11-18",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
        )
        val payments = listOf(
            TrackerPayment(id = "pay1", amount = 1000.0, date = "2026-11-18", category = PaymentCategory.EDITING.name)
        )

        // Before Edited: both p1 and p2 are in Editing Pending (₹3,500); completed Editing earnings = ₹0
        val before = FormatUtils.computeDashboardMetrics(listOf(p1, p2), emptyList(), payments)
        assertEquals(3500.0, before.editing.editPending, 0.001)
        assertEquals(0.0, before.editing.totalEditingEarnings, 0.001)
        assertEquals(0, before.editing.editedProjectsCount)
        assertEquals(1000.0, before.editing.editingPaisaReceived, 0.001)
        assertEquals(1000.0, before.editing.editingAdvanceReceived, 0.001)
        assertEquals(0.0, before.editing.editingRemaining, 0.001)

        // Mark p1 as Edited with confirmed date & time -> immediately earned (₹1,500) and removed from pending
        val p1Edited = FormatUtils.applyWorkflowTransition(
            project = p1,
            targetStage = ProjectStage.EDITED,
            selectedDateIso = "2026-11-19",
            selectedTime24 = "11:00"
        )!!

        // Even if duplicate p1Edited were passed, never double-counted
        val afterEdited = FormatUtils.computeDashboardMetrics(listOf(p1Edited, p1Edited, p2), emptyList(), payments)
        assertEquals(2, afterEdited.editing.totalProjects)
        assertEquals(1, afterEdited.editing.editedProjectsCount)
        assertEquals(2000.0, afterEdited.editing.editPending, 0.001) // p1 removed immediately!
        assertEquals(1500.0, afterEdited.editing.totalEditingEarnings, 0.001) // p1 earned immediately on Edited!
        assertEquals(1000.0, afterEdited.editing.editingPaisaReceived, 0.001) // payments untouched
        assertEquals(0.0, afterEdited.editing.editingAdvanceReceived, 0.001) // advance applied to earned work
        assertEquals(500.0, afterEdited.editing.editingRemaining, 0.001) // 1500 earned - 1000 received

        // Verify p1 moved to common Edited section
        val uiState = com.example.viewmodel.TrackerUiState(
            isLoading = false,
            projects = listOf(p1Edited, p2),
            selectedStageFilter = null
        )
        assertEquals(listOf("edit_p1"), uiState.commonEditedProjects.map { it.id })
        assertEquals(listOf("edit_p2"), uiState.generalProjects.map { it.id })

        // Undo p1 back to Editing chal rahi hai -> removed from completed Editing earnings & added back to Editing Pending
        val (p1Reverted, restoredStage) = FormatUtils.applyWorkflowUndo(p1Edited)!!
        assertEquals(ProjectStage.EDITING_CHAL_RAHI_HAI, restoredStage)
        val afterUndo = FormatUtils.computeDashboardMetrics(listOf(p1Reverted, p2), emptyList(), payments)
        assertEquals(3500.0, afterUndo.editing.editPending, 0.001)
        assertEquals(0.0, afterUndo.editing.totalEditingEarnings, 0.001)
        assertEquals(0, afterUndo.editing.editedProjectsCount)
        assertEquals(1000.0, afterUndo.editing.editingPaisaReceived, 0.001)
        assertEquals(1000.0, afterUndo.editing.editingAdvanceReceived, 0.001)
        assertEquals(0.0, afterUndo.editing.editingRemaining, 0.001)
    }

    @Test
    fun outstandingBalances_separateEditingAndShoot_includeAdvances_deduplicatePayments_andFloorAtZero() {
        val projects = listOf(
            TrackerProject(id = "e1", amount = 2500.0, status = ProjectStage.EDITING_CHAL_RAHI_HAI.name),
            TrackerProject(id = "e2", amount = 3500.0, status = ProjectStage.EDITED.name, editedDate = "2026-11-18"),
            TrackerProject(id = "e3", amount = 1700.0, status = ProjectStage.PROJECT_CLOSE.name, editedDate = "2026-11-18")
        )
        // Completed Editing Earnings = e2 (3500) + e3 (1700) = 5200.0 (e1 is still pending, NOT earned!)
        val shoots = listOf(
            TrackerShoot(id = "s1", amount = 8000.0, shootDate = "2026-11-18"),
            TrackerShoot(id = "s2", amount = 4500.0, shootDate = "2026-11-19")
        )
        // Total Shoot Amount = 12500.0

        val editAdvance = TrackerPayment(id = "pe1", amount = 2000.0, date = "2026-11-18", note = "Advance", category = PaymentCategory.EDITING.name)
        val editPartPay = TrackerPayment(id = "pe2", amount = 1000.0, date = "2026-11-19", note = "Part payment", category = PaymentCategory.EDITING.name)
        val shootAdvance = TrackerPayment(id = "ps1", amount = 5000.0, date = "2026-11-18", note = "Shoot advance", category = PaymentCategory.SHOOT.name)

        // Pass duplicate payment & shoot IDs to verify no record is ever counted twice
        val initialMetrics = FormatUtils.computeDashboardMetrics(
            projects = projects,
            shoots = shoots + shoots.first(),
            payments = listOf(editAdvance, editAdvance, editPartPay, shootAdvance, shootAdvance)
        )
        assertEquals(2, initialMetrics.shoot.totalShoots)
        // Editing ka itna paisa lena hai = 5200 earned - (2000 + 1000) = 2200 (unaffected by shoot payment)
        assertEquals(2200.0, initialMetrics.editing.editingRemaining, 0.001)
        // Shoot ka itna paisa lena hai = 12500 - 5000 = 7500 (unaffected by editing payments)
        assertEquals(7500.0, initialMetrics.shoot.shootRemaining, 0.001)

        // Adding a payment updates ONLY its category
        val editAdded = TrackerPayment(id = "pe3", amount = 700.0, date = "2026-11-19", category = PaymentCategory.EDITING.name)
        val afterAdd = FormatUtils.computeDashboardMetrics(projects, shoots, listOf(editAdvance, editPartPay, editAdded, shootAdvance))
        assertEquals(1500.0, afterAdd.editing.editingRemaining, 0.001)
        assertEquals(7500.0, afterAdd.shoot.shootRemaining, 0.001)

        // Editing a payment updates ONLY its category
        val shootEdited = shootAdvance.copy(amount = 9000.0)
        val afterEdit = FormatUtils.computeDashboardMetrics(projects, shoots, listOf(editAdvance, editPartPay, editAdded, shootEdited))
        assertEquals(1500.0, afterEdit.editing.editingRemaining, 0.001)
        assertEquals(3500.0, afterEdit.shoot.shootRemaining, 0.001)

        // Deleting a payment updates ONLY its category
        val afterDelete = FormatUtils.computeDashboardMetrics(projects, shoots, listOf(editAdvance, shootEdited))
        assertEquals(3200.0, afterDelete.editing.editingRemaining, 0.001)
        assertEquals(3500.0, afterDelete.shoot.shootRemaining, 0.001)

        // Overpayment / full settlement displays ₹0 (never negative)
        val overpaidMetrics = FormatUtils.computeDashboardMetrics(
            projects = projects,
            shoots = shoots,
            payments = listOf(
                TrackerPayment(id = "pe_full", amount = 6000.0, date = "2026-11-19", category = PaymentCategory.EDITING.name),
                TrackerPayment(id = "ps_full", amount = 12500.0, date = "2026-11-19", category = PaymentCategory.SHOOT.name)
            )
        )
        assertEquals(0.0, overpaidMetrics.editing.editingRemaining, 0.001)
        assertEquals(0.0, overpaidMetrics.shoot.shootRemaining, 0.001)
        assertEquals("₹0", FormatUtils.formatCurrency(overpaidMetrics.editing.editingRemaining))
        assertEquals("₹0", FormatUtils.formatCurrency(overpaidMetrics.shoot.shootRemaining))
    }

    @Test
    fun editingEarnings_triggeredOnEdited_neverChangedByLaterStepsOrProjectClose_andRevertedOnUndoToInProgress() {
        val payment = listOf(
            TrackerPayment(id = "p_adv", amount = 500.0, date = "2026-11-18", category = PaymentCategory.EDITING.name)
        )

        // 1. New Project / Editing in progress (₹2,500) -> ₹0 Editing earnings, ₹2,500 Editing Pending
        val inProgress = TrackerProject(
            id = "proj_2500",
            client = "Rohan Wedding",
            projectName = "Full Teaser All Functions, Cine & Tradition",
            amount = 2500.0,
            editDate = "2026-11-18",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
        )
        val mInProgress = FormatUtils.computeDashboardMetrics(listOf(inProgress), emptyList(), payment)
        assertEquals(0.0, mInProgress.editing.totalEditingEarnings, 0.001)
        assertEquals(2500.0, mInProgress.editing.editPending, 0.001)
        assertEquals(500.0, mInProgress.editing.editingPaisaReceived, 0.001)
        assertEquals(500.0, mInProgress.editing.editingAdvanceReceived, 0.001)
        assertEquals(0.0, mInProgress.editing.editingRemaining, 0.001)

        // 2. Edited confirmed -> immediately ₹2,500 Editing earnings, ₹0 Pending, ₹2,000 Outstanding
        val edited = FormatUtils.applyWorkflowTransition(inProgress, ProjectStage.EDITED, "2026-11-19", "10:00")!!
        val mEdited = FormatUtils.computeDashboardMetrics(listOf(edited), emptyList(), payment)
        assertEquals(2500.0, mEdited.editing.totalEditingEarnings, 0.001)
        assertEquals(0.0, mEdited.editing.editPending, 0.001)
        assertEquals(500.0, mEdited.editing.editingPaisaReceived, 0.001)
        assertEquals(0.0, mEdited.editing.editingAdvanceReceived, 0.001)
        assertEquals(2000.0, mEdited.editing.editingRemaining, 0.001)

        // 3. Client ko bheja -> Still ₹2,500
        val sent = FormatUtils.applyWorkflowTransition(edited, ProjectStage.CLIENT_KO_BHEJA, "2026-11-19", "11:00")!!
        val mSent = FormatUtils.computeDashboardMetrics(listOf(sent), emptyList(), payment)
        assertEquals(2500.0, mSent.editing.totalEditingEarnings, 0.001)
        assertEquals(2000.0, mSent.editing.editingRemaining, 0.001)

        // 4. Client ne changes diye -> Still ₹2,500 (never removed when client requests changes)
        val changesReq = FormatUtils.applyWorkflowTransition(sent, ProjectStage.CLIENT_NE_CHANGES_DIYE, "2026-11-19", "13:00")!!
        val mChangesReq = FormatUtils.computeDashboardMetrics(listOf(changesReq), emptyList(), payment)
        assertEquals(2500.0, mChangesReq.editing.totalEditingEarnings, 0.001)
        assertEquals(2000.0, mChangesReq.editing.editingRemaining, 0.001)

        // 5. Changes ho gaye -> Still ₹2,500
        val changesDone = FormatUtils.applyWorkflowTransition(changesReq, ProjectStage.CHANGES_HO_GAYE, "2026-11-19", "15:00")!!
        val mChangesDone = FormatUtils.computeDashboardMetrics(listOf(changesDone), emptyList(), payment)
        assertEquals(2500.0, mChangesDone.editing.totalEditingEarnings, 0.001)
        assertEquals(2000.0, mChangesDone.editing.editingRemaining, 0.001)

        // 6. Project Close -> Still ₹2,500 (NOT an earning trigger, NO duplicate income, NO payment change)
        val closed = FormatUtils.applyWorkflowTransition(changesDone, ProjectStage.PROJECT_CLOSE, "2026-11-19", "16:00")!!
        val mClosed = FormatUtils.computeDashboardMetrics(listOf(closed), emptyList(), payment)
        assertEquals(mChangesDone.editing, mClosed.editing)
        assertEquals(
            FormatUtils.computeProjectPaymentBadges(listOf(changesDone), payment),
            FormatUtils.computeProjectPaymentBadges(listOf(closed), payment)
        )

        // 7. Direct Project Close from EDITING_CHAL_RAHI_HAI counts as Editing Completed (once),
        //    removes from Editing Pending, includes in Editing Outstanding, and reverts cleanly on Undo
        val directClosed = FormatUtils.applyWorkflowTransition(
            inProgress, ProjectStage.PROJECT_CLOSE, "2026-11-18", "16:30", isDirectClose = true
        )!!
        assertEquals("2026-11-18T16:30", directClosed.closedAt)
        val mDirectClosed = FormatUtils.computeDashboardMetrics(listOf(directClosed, directClosed), emptyList(), payment)
        assertEquals(1, mDirectClosed.editing.totalProjects)
        assertEquals(1, mDirectClosed.editing.editedProjectsCount)
        assertEquals(2500.0, mDirectClosed.editing.totalEditingEarnings, 0.001)
        assertEquals(0.0, mDirectClosed.editing.editPending, 0.001)
        assertEquals(500.0, mDirectClosed.editing.editingPaisaReceived, 0.001)
        assertEquals(0.0, mDirectClosed.editing.editingAdvanceReceived, 0.001)
        assertEquals(2000.0, mDirectClosed.editing.editingRemaining, 0.001)

        // Undo direct Project Close -> restores EDITING_CHAL_RAHI_HAI, original editDate, removes earnings, restores pending
        val (undoneDirect, undoneDirectStage) = FormatUtils.applyWorkflowUndo(directClosed)!!
        assertEquals(ProjectStage.EDITING_CHAL_RAHI_HAI, undoneDirectStage)
        assertEquals("2026-11-18", undoneDirect.editDate)
        val mUndoneDirect = FormatUtils.computeDashboardMetrics(listOf(undoneDirect), emptyList(), payment)
        assertEquals(0.0, mUndoneDirect.editing.totalEditingEarnings, 0.001)
        assertEquals(2500.0, mUndoneDirect.editing.editPending, 0.001)
        assertEquals(500.0, mUndoneDirect.editing.editingPaisaReceived, 0.001)
        assertEquals(500.0, mUndoneDirect.editing.editingAdvanceReceived, 0.001)
        assertEquals(0.0, mUndoneDirect.editing.editingRemaining, 0.001)

        // 8. Undo across later workflow stages keeps Editing earnings unchanged (₹2,500)
        val (uChangesDone, _) = FormatUtils.applyWorkflowUndo(closed)!!
        val (uChangesReq, _) = FormatUtils.applyWorkflowUndo(uChangesDone)!!
        val (uSent, _) = FormatUtils.applyWorkflowUndo(uChangesReq)!!
        val (uEdited, _) = FormatUtils.applyWorkflowUndo(uSent)!!
        listOf(uChangesDone, uChangesReq, uSent, uEdited).forEach { stepProject ->
            val metrics = FormatUtils.computeDashboardMetrics(listOf(stepProject), emptyList(), payment)
            assertEquals(2500.0, metrics.editing.totalEditingEarnings, 0.001)
            assertEquals(0.0, metrics.editing.editPending, 0.001)
        }

        // 9. Undo from EDITED -> EDITING_CHAL_RAHI_HAI removes ₹2,500 from Editing earnings and restores ₹2,500 to Pending
        val (uInProgress, stage) = FormatUtils.applyWorkflowUndo(uEdited)!!
        assertEquals(ProjectStage.EDITING_CHAL_RAHI_HAI, stage)
        val mReverted = FormatUtils.computeDashboardMetrics(listOf(uInProgress), emptyList(), payment)
        assertEquals(0.0, mReverted.editing.totalEditingEarnings, 0.001)
        assertEquals(2500.0, mReverted.editing.editPending, 0.001)
        assertEquals(500.0, mReverted.editing.editingAdvanceReceived, 0.001)
        assertEquals(0.0, mReverted.editing.editingRemaining, 0.001)
        assertTrue(uInProgress.history.size > closed.history.size) // History preserved
    }

    @Test
    fun wipeAllData_securityGateAndPostWipeZeroMetrics() {
        // Confirmation gate must require BOTH checkbox AND exact DELETE keyword
        assertFalse(com.example.ui.screens.WipeAllDataSecurity.isFinalConfirmValid("", false))
        assertFalse(com.example.ui.screens.WipeAllDataSecurity.isFinalConfirmValid("DELETE", false))
        assertFalse(com.example.ui.screens.WipeAllDataSecurity.isFinalConfirmValid("DEL", true))
        assertFalse(com.example.ui.screens.WipeAllDataSecurity.isFinalConfirmValid("   ", true))
        assertTrue(com.example.ui.screens.WipeAllDataSecurity.isFinalConfirmValid("DELETE", true))
        assertTrue(com.example.ui.screens.WipeAllDataSecurity.isFinalConfirmValid("  delete ", true))

        // Warning & success strings match exact specification
        assertEquals(
            "WARNING: This action will permanently delete all your SAMYGRAPHER work records. This action cannot be undone.",
            com.example.ui.screens.WipeAllDataSecurity.WARNING_MESSAGE
        )
        assertEquals(
            "All application data has been successfully deleted.",
            com.example.ui.screens.WipeAllDataSecurity.SUCCESS_MESSAGE
        )

        // Post-wipe empty collections must yield 0 counts and ₹0 across every dashboard metric
        val wiped = FormatUtils.computeDashboardMetrics(emptyList(), emptyList(), emptyList())
        assertEquals(0, wiped.editing.totalProjects)
        assertEquals(0, wiped.editing.editedProjectsCount)
        assertEquals(0.0, wiped.editing.totalEditingEarnings, 0.001)
        assertEquals(0.0, wiped.editing.editPending, 0.001)
        assertEquals(0.0, wiped.editing.editingPaisaReceived, 0.001)
        assertEquals(0.0, wiped.editing.editingAdvanceReceived, 0.001)
        assertEquals(0.0, wiped.editing.editingRemaining, 0.001)
        assertEquals(0, wiped.shoot.totalShoots)
        assertEquals(0.0, wiped.shoot.shootTotalEarned, 0.001)
        assertEquals(0.0, wiped.shoot.shootPaisaReceived, 0.001)
        assertEquals(0.0, wiped.shoot.shootAdvanceReceived, 0.001)
        assertEquals(0.0, wiped.shoot.shootRemaining, 0.001)
        assertEquals("₹0", FormatUtils.formatCurrency(wiped.editing.totalEditingEarnings))
        assertEquals("₹0", FormatUtils.formatCurrency(wiped.editing.editingRemaining))
        assertEquals("₹0", FormatUtils.formatCurrency(wiped.shoot.shootTotalEarned))
        assertEquals("₹0", FormatUtils.formatCurrency(wiped.shoot.shootRemaining))
    }
}
