package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.whatsapp.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WhatsAppAutomationTest {

    private val clientPhones = mapOf(
        WhatsAppAutomationStore.normalizeClientKey("Sharma Weddings") to "+91 98765 43210",
        WhatsAppAutomationStore.normalizeClientKey("Kapoor Studio") to "9123456789"
    )

    private val sharmaSentProject = TrackerProject(
        id = "p_sharma_1",
        client = "Sharma Weddings",
        projectName = "Traditional Teaser",
        amount = 4000.0,
        editDate = "2026-12-01",
        editedDate = "2026-12-03",
        editedAt = "2026-12-03T14:00",
        sentToClientAt = "2026-12-04T11:30",
        status = ProjectStage.CLIENT_KO_BHEJA.name
    )

    private val sharmaSecondActiveProject = TrackerProject(
        id = "p_sharma_2",
        client = "Sharma Weddings",
        projectName = "Wedding Highlight",
        amount = 6500.0,
        editDate = "2026-12-02",
        editedDate = "2026-12-05",
        editedAt = "2026-12-05T16:00",
        status = ProjectStage.EDITED.name
    )

    private val kapoorClosedProject = TrackerProject(
        id = "p_kapoor_closed",
        client = "Kapoor Studio",
        projectName = "Haldi Reel",
        amount = 2000.0,
        editDate = "2026-11-10",
        editedAt = "2026-11-12T15:00",
        closedAt = "2026-11-15T18:00",
        status = ProjectStage.PROJECT_CLOSE.name
    )

    @Test
    fun phoneNormalization_andLocalStore_workSafelyWithOptInDefaultOff() {
        assertEquals("919876543210", WhatsAppAutomationStore.normalizeWhatsAppDigits("+91 98765-43210"))
        assertEquals("919123456789", WhatsAppAutomationStore.normalizeWhatsAppDigits("9123456789"))
        assertEquals("919123456789", WhatsAppAutomationStore.normalizeWhatsAppDigits("09123456789"))
        assertEquals("447911123456", WhatsAppAutomationStore.normalizeWhatsAppDigits("+44 7911 123456"))
        assertEquals("", WhatsAppAutomationStore.normalizeWhatsAppDigits("123"))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = WhatsAppAutomationStore(context, "uid_test_1")

        // Opt-in guarantee: listener toggle defaults strictly OFF
        assertFalse(store.isListenerEnabledByUser())
        store.setListenerEnabledByUser(true)
        assertTrue(store.isListenerEnabledByUser())
        store.setListenerEnabledByUser(false)
        assertFalse(store.isListenerEnabledByUser())

        // Save and lookup client phone
        store.saveClientPhone("Sharma Weddings", "+91 98765 43210")
        assertEquals("+919876543210", store.getClientPhone("  sharma   weddings "))

        // Pending outgoing send confirmation round-trip and expiration
        val now = 1_765_000_000_000L
        store.savePendingOutgoingSend(
            PendingOutgoingSend(
                projectId = "p_sharma_1",
                clientName = "Sharma Weddings",
                projectName = "Traditional Teaser",
                launchedAtMs = now
            )
        )
        val loaded = store.getPendingOutgoingSend(nowMs = now + 10_000L)
        assertNotNull(loaded)
        assertEquals("p_sharma_1", loaded!!.projectId)

        // Expired pending send (> 6 hours) is cleared automatically
        val expired = store.getPendingOutgoingSend(nowMs = now + (7L * 60L * 60L * 1000L))
        assertNull(expired)
    }

    @Test
    fun launcherIntents_buildValidWhatsAppChat_videoShareSheet_andSystemSettingsIntents() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val (chatIntent, _) = WhatsAppBusinessLauncher.buildOpenChatIntent(
            context = context,
            rawPhone = "+91 98765 43210",
            draftMessage = "Hi Sharma Weddings, sharing teaser."
        )
        assertNotNull(chatIntent)
        assertEquals(Intent.ACTION_VIEW, chatIntent!!.action)
        val uri = chatIntent.data!!
        assertEquals("https", uri.scheme)
        assertEquals("api.whatsapp.com", uri.host)
        assertEquals("919876543210", uri.getQueryParameter("phone"))
        assertEquals("Hi Sharma Weddings, sharing teaser.", uri.getQueryParameter("text"))

        // Invalid phone returns null intent cleanly
        val (invalidIntent, _) = WhatsAppBusinessLauncher.buildOpenChatIntent(context, "abc")
        assertNull(invalidIntent)

        // Video share sheet intent includes read URI permission and video/* MIME type
        val sampleUri = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/42")
        val chooserIntent = WhatsAppBusinessLauncher.buildShareVideoChooserIntent(
            videoUri = sampleUri,
            projectName = "Traditional Teaser",
            clientName = "Sharma Weddings",
            preferWhatsAppBusiness = false
        )
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        val targetIntent = chooserIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(targetIntent)
        assertEquals(Intent.ACTION_SEND, targetIntent!!.action)
        assertEquals("video/*", targetIntent.type)
        assertTrue((targetIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertEquals(sampleUri, targetIntent.getParcelableExtra(Intent.EXTRA_STREAM))

        // Notification Access settings intent
        val listenerSettings = WhatsAppBusinessLauncher.buildNotificationListenerSettingsIntent()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, listenerSettings.action)
    }

    @Test
    fun analyzer_ignoresUnrelatedApps_andDetectsChangeRequestByPhoneOrName() {
        val allProjects = listOf(sharmaSentProject, kapoorClosedProject)
        val snapshot = allProjects.map { it.copy() }

        // 1. Unrelated app package MUST be ignored completely
        val otherApp = RawWhatsAppNotification(
            id = "n_other",
            packageName = "com.instagram.android",
            senderTitle = "Sharma Weddings",
            messagePreview = "Please change the song in teaser"
        )
        assertNull(WhatsAppNotificationAnalyzer.analyze(otherApp, allProjects, clientPhones))

        // 2. Standard WhatsApp (non-Business) ignored to keep scope strictly WhatsApp Business
        val standardWa = RawWhatsAppNotification(
            id = "n_std_wa",
            packageName = WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_STANDARD,
            senderTitle = "Sharma Weddings",
            messagePreview = "Please change song"
        )
        assertNull(WhatsAppNotificationAnalyzer.analyze(standardWa, allProjects, clientPhones))

        // 3. System / summary notifications ignored
        val summaryNotif = RawWhatsAppNotification(
            id = "n_summary",
            packageName = WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS,
            senderTitle = "WhatsApp Business",
            messagePreview = "2 messages from 2 chats"
        )
        assertNull(WhatsAppNotificationAnalyzer.analyze(summaryNotif, allProjects, clientPhones))

        // 4. Incoming WhatsApp Business notification matched reliably by saved phone number + Hinglish change cue
        val phoneMatched = RawWhatsAppNotification(
            id = "n_phone_change",
            packageName = WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS,
            senderTitle = "+91 98765 43210",
            messagePreview = "Bhai teaser mein song change kar do aur starting clip hatado"
        )
        val suggestion = WhatsAppNotificationAnalyzer.analyze(phoneMatched, allProjects, clientPhones)
        assertNotNull(suggestion)
        assertEquals("Sharma Weddings", suggestion!!.matchedClientName)
        assertEquals(WhatsAppSuggestionConfidence.HIGH_CHANGE_SIGNAL, suggestion.confidence)
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE, suggestion.suggestedStage)
        assertFalse(suggestion.previewHidden)
        assertFalse(suggestion.requiresProjectSelection)
        assertEquals(listOf("p_sharma_1"), suggestion.candidateProjects.map { it.id })
        assertTrue(suggestion.detectedKeywords.contains("change"))

        // 5. Closed projects are NOT suggested as active targets
        val closedClientMsg = RawWhatsAppNotification(
            id = "n_closed",
            packageName = WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS,
            senderTitle = "Kapoor Studio",
            messagePreview = "Please change clip"
        )
        assertNull(WhatsAppNotificationAnalyzer.analyze(closedClientMsg, allProjects, clientPhones))

        // 6. Strict safety: analyzer NEVER mutates any project automatically
        assertEquals(snapshot, allProjects)
    }

    @Test
    fun analyzer_handlesHiddenPreviews_multipleMatchingProjects_andAmbiguousClientsSafely() {
        val multiProjects = listOf(sharmaSentProject, sharmaSecondActiveProject)

        // 1. Multiple active projects for same client -> MUST require explicit user selection, prioritized CLIENT_KO_BHEJA first
        val multiMatchNotif = RawWhatsAppNotification(
            id = "n_multi",
            packageName = WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS,
            senderTitle = "Sharma Weddings",
            messagePreview = "Please fix audio and trim 2 scenes"
        )
        val multiSuggestion = WhatsAppNotificationAnalyzer.analyze(multiMatchNotif, multiProjects, clientPhones)!!
        assertTrue(multiSuggestion.requiresProjectSelection)
        assertEquals(listOf("p_sharma_1", "p_sharma_2"), multiSuggestion.candidateProjects.map { it.id })

        // 2. Hidden lock-screen preview ("New message" / blank) -> flagged PREVIEW_HIDDEN, never guesses
        val hiddenNotif = RawWhatsAppNotification(
            id = "n_hidden",
            packageName = WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS,
            senderTitle = "Sharma Weddings",
            messagePreview = "1 new message"
        )
        val hiddenSuggestion = WhatsAppNotificationAnalyzer.analyze(hiddenNotif, listOf(sharmaSentProject), clientPhones)!!
        assertTrue(hiddenSuggestion.previewHidden)
        assertEquals(WhatsAppSuggestionConfidence.PREVIEW_HIDDEN, hiddenSuggestion.confidence)
        assertTrue(hiddenSuggestion.detectedKeywords.isEmpty())

        // 3. Ambiguous client name -> flagged AMBIGUOUS_MATCH & requiresProjectSelection
        val ambiguousProjects = listOf(
            sharmaSentProject,
            TrackerProject(
                id = "p_sharma_films",
                client = "Sharma Films",
                projectName = "Reception Film",
                amount = 5000.0,
                editDate = "2026-12-03",
                status = ProjectStage.CLIENT_KO_BHEJA.name
            )
        )
        val ambiguousNotif = RawWhatsAppNotification(
            id = "n_ambiguous",
            packageName = WhatsAppBusinessLauncher.PACKAGE_WHATSAPP_BUSINESS,
            senderTitle = "Sharma",
            messagePreview = "Change the title spelling"
        )
        val ambiguousSuggestion = WhatsAppNotificationAnalyzer.analyze(ambiguousNotif, ambiguousProjects, emptyMap())!!
        assertTrue(ambiguousSuggestion.isAmbiguousClient)
        assertTrue(ambiguousSuggestion.requiresProjectSelection)
        assertEquals(WhatsAppSuggestionConfidence.AMBIGUOUS_MATCH, ambiguousSuggestion.confidence)
        assertEquals(2, ambiguousSuggestion.candidateProjects.size)
    }

    @Test
    fun fullWhatsAppWorkflowTransitions_preserveMultipleChangeRounds_andPreventDuplicateMonthlyEarnings() {
        // Start with a fresh Dec 2026 project + an older Nov 2026 closed project
        var project = TrackerProject(
            id = "p_flow_1",
            client = "Sharma Weddings",
            projectName = "Full Teaser",
            amount = 4500.0,
            editDate = "2026-12-01",
            status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
        )

        // Step 1: Edited
        project = FormatUtils.applyWorkflowTransition(project, ProjectStage.EDITED, "2026-12-02", "14:00")!!
        assertEquals(ProjectStage.EDITED.name, project.status)
        assertEquals("2026-12-02T14:00", project.editedAt)

        // Step 2: Outgoing "Send to Client" confirmed on return -> CLIENT_KO_BHEJA with actual date & time
        project = FormatUtils.applyWorkflowTransition(project, ProjectStage.CLIENT_KO_BHEJA, "2026-12-03", "11:15")!!
        assertEquals(ProjectStage.CLIENT_KO_BHEJA.name, project.status)
        assertEquals("2026-12-03T11:15", project.sentToClientAt)

        // Step 3: Round 1 client change confirmed from WhatsApp suggestion -> CLIENT_NE_CHANGES_DIYE
        project = FormatUtils.applyWorkflowTransition(project, ProjectStage.CLIENT_NE_CHANGES_DIYE, "2026-12-04", "16:20")!!
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE.name, project.status)
        assertEquals("2026-12-04T16:20", project.changesRequestedAt)

        // Step 4: Quick action "Changes Ho Gaye" -> Round 1 completed
        project = FormatUtils.applyWorkflowTransition(project, ProjectStage.CHANGES_HO_GAYE, "2026-12-05", "18:00")!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE.name, project.status)
        assertEquals("2026-12-05T18:00", project.changesDoneAt)

        // Step 5: Round 2 client change confirmed -> previous Round 1 history preserved!
        project = FormatUtils.applyWorkflowTransition(
            project = project,
            targetStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            selectedDateIso = "2026-12-06",
            selectedTime24 = "10:05",
            allowAdditionalChangeRound = true
        )!!
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE.name, project.status)

        // Step 6: Round 2 "Changes Ho Gaye"
        project = FormatUtils.applyWorkflowTransition(project, ProjectStage.CHANGES_HO_GAYE, "2026-12-06", "17:45")!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE.name, project.status)

        // Step 7: Explicit confirmation -> PROJECT_CLOSE
        project = FormatUtils.applyWorkflowTransition(project, ProjectStage.PROJECT_CLOSE, "2026-12-07", "20:00")!!
        assertEquals(ProjectStage.PROJECT_CLOSE.name, project.status)
        assertEquals("2026-12-07T20:00", project.closedAt)

        // Verify ALL 7 transitions including BOTH change rounds remain in history
        assertEquals(7, project.history.size)
        val changeReqEntries = project.history.filter { it.toStage == ProjectStage.CLIENT_NE_CHANGES_DIYE.name }
        val changeDoneEntries = project.history.filter { it.toStage == ProjectStage.CHANGES_HO_GAYE.name }
        assertEquals(2, changeReqEntries.size)
        assertEquals(2, changeDoneEntries.size)
        assertTrue(changeReqEntries[1].action.contains("Round 2"))
        assertTrue(changeDoneEntries[1].action.contains("Round 2"))

        // Verify Automatic Monthly Dashboard recalculation: ZERO duplicate earnings in Dec & Nov preserved untouched
        val decDashboard = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(project, kapoorClosedProject),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 12)
        )
        assertEquals(1, decDashboard.dashboard.editing.totalProjects)
        assertEquals(1, decDashboard.dashboard.editing.editedProjectsCount)
        assertEquals(4500.0, decDashboard.dashboard.editing.totalEditingEarnings, 0.01)
        assertEquals(0.0, decDashboard.dashboard.editing.editPending, 0.01)

        val novDashboard = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(project, kapoorClosedProject),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 11)
        )
        assertEquals(1, novDashboard.dashboard.editing.totalProjects)
        assertEquals(2000.0, novDashboard.dashboard.editing.totalEditingEarnings, 0.01)

        // Verify Undo from PROJECT_CLOSE still works cleanly
        val (undone, prevStage) = FormatUtils.applyWorkflowUndo(project)!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE, prevStage)
        assertEquals(8, undone.history.size)
    }
}
