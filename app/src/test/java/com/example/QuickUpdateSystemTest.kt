package com.example

import android.speech.RecognizerIntent
import com.example.data.*
import com.example.quickupdate.HindiHinglishVoiceParser
import com.example.quickupdate.QuickUpdateEntry
import com.example.quickupdate.QuickUpdateSource
import com.example.quickupdate.VoiceCommandRecognizer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickUpdateSystemTest {

    private fun sampleProjects(): List<TrackerProject> = listOf(
        TrackerProject(
            id = "p_niharika_teaser",
            client = "Niharika",
            projectName = "Wedding Teaser",
            amount = 5000.0,
            editDate = "2026-04-02",
            editedDate = "2026-04-03",
            editedAt = "2026-04-03T14:00",
            status = ProjectStage.EDITED.name
        ),
        TrackerProject(
            id = "p_niharika_film",
            client = "Niharika",
            projectName = "Full Wedding Film",
            amount = 15000.0,
            editDate = "2026-04-01",
            editedDate = "2026-04-02",
            editedAt = "2026-04-02T12:00",
            status = ProjectStage.EDITED.name
        ),
        TrackerProject(
            id = "p_siddharth",
            client = "Siddharth",
            projectName = "Pre Wedding Highlight",
            amount = 8000.0,
            editDate = "2026-04-04",
            editedDate = "2026-04-05",
            editedAt = "2026-04-05T16:00",
            sentToClientAt = "2026-04-06T11:00",
            status = ProjectStage.CLIENT_KO_BHEJA.name
        ),
        TrackerProject(
            id = "p_umang",
            client = "Umang",
            projectName = "Haldi Reel",
            amount = 3500.0,
            editDate = "2026-04-05",
            editedDate = "2026-04-06",
            editedAt = "2026-04-06T15:00",
            sentToClientAt = "2026-04-06T17:00",
            changesRequestedAt = "2026-04-07T10:00",
            status = ProjectStage.CLIENT_NE_CHANGES_DIYE.name
        ),
        TrackerProject(
            id = "p_amandeep",
            client = "Aman Deep",
            projectName = "Sangeet Edit",
            amount = 9000.0,
            editDate = "2026-04-01",
            editedDate = "2026-04-03",
            editedAt = "2026-04-03T13:00",
            sentToClientAt = "2026-04-04T18:00",
            changesRequestedAt = "2026-04-05T12:00",
            changesDoneAt = "2026-04-08T19:00",
            status = ProjectStage.CHANGES_HO_GAYE.name
        )
    )

    @Test
    fun parsesAllFourExactUserHinglishCommandsCorrectly() {
        val projects = sampleProjects()

        // 1. "Niharika ka teaser client ko bhej diya." -> specifically Niharika's Wedding Teaser (NOT Full Wedding Film)
        val r1 = HindiHinglishVoiceParser.parseUtterance(
            "Niharika ka teaser client ko bhej diya.",
            projects,
            dateIso = "2026-04-10",
            time24 = "11:30"
        )
        assertEquals(1, r1.size)
        assertEquals("p_niharika_teaser", r1[0].selectedProjectId)
        assertEquals(ProjectStage.CLIENT_KO_BHEJA, r1[0].targetStage)
        assertFalse("Clear teaser match should not require confirmation", r1[0].needsConfirmation)
        assertTrue(r1[0].isReadyToApply)

        // 2. "Siddharth ke changes aa gaye." -> CLIENT_NE_CHANGES_DIYE
        val r2 = HindiHinglishVoiceParser.parseUtterance(
            "Siddharth ke changes aa gaye.",
            projects,
            dateIso = "2026-04-10",
            time24 = "12:15"
        )
        assertEquals(1, r2.size)
        assertEquals("p_siddharth", r2[0].selectedProjectId)
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE, r2[0].targetStage)
        assertFalse(r2[0].needsConfirmation)
        assertTrue(r2[0].isReadyToApply)

        // 3. "Umang ke changes complete ho gaye." -> CHANGES_HO_GAYE
        val r3 = HindiHinglishVoiceParser.parseUtterance(
            "Umang ke changes complete ho gaye.",
            projects,
            dateIso = "2026-04-10",
            time24 = "15:45"
        )
        assertEquals(1, r3.size)
        assertEquals("p_umang", r3[0].selectedProjectId)
        assertEquals(ProjectStage.CHANGES_HO_GAYE, r3[0].targetStage)
        assertFalse(r3[0].needsConfirmation)
        assertTrue(r3[0].isReadyToApply)

        // 4. "Aman Deep ka project close kar do." -> PROJECT_CLOSE
        val r4 = HindiHinglishVoiceParser.parseUtterance(
            "Aman Deep ka project close kar do.",
            projects,
            dateIso = "2026-04-10",
            time24 = "18:00"
        )
        assertEquals(1, r4.size)
        assertEquals("p_amandeep", r4[0].selectedProjectId)
        assertEquals(ProjectStage.PROJECT_CLOSE, r4[0].targetStage)
        assertFalse(r4[0].needsConfirmation)
        assertTrue(r4[0].isReadyToApply)

        // Also test compact spacing "Amandeep ka project close kar do"
        val r4Compact = HindiHinglishVoiceParser.parseUtterance(
            "Amandeep ka project close kar do",
            projects,
            dateIso = "2026-04-10",
            time24 = "18:05"
        )
        assertEquals("p_amandeep", r4Compact[0].selectedProjectId)
        assertEquals(ProjectStage.PROJECT_CLOSE, r4Compact[0].targetStage)
        assertTrue(r4Compact[0].isReadyToApply)
    }

    @Test
    fun parsesDevanagariHindiVoiceCommands() {
        val projects = sampleProjects()

        val sent = HindiHinglishVoiceParser.parseUtterance(
            "निहारिका का टीज़र क्लाइंट को भेज दिया",
            projects,
            dateIso = "2026-04-10",
            time24 = "13:00"
        )
        assertEquals(1, sent.size)
        assertEquals(ProjectStage.CLIENT_KO_BHEJA, sent[0].targetStage)
        assertTrue(
            "Niharika project should be top candidate or selected",
            sent[0].selectedProjectId.startsWith("p_niharika") ||
                sent[0].candidateProjects.any { it.id == "p_niharika_teaser" }
        )

        val close = HindiHinglishVoiceParser.parseUtterance(
            "अमन दीप का प्रोजेक्ट क्लोज कर दो",
            projects,
            dateIso = "2026-04-10",
            time24 = "19:00"
        )
        assertEquals(1, close.size)
        assertEquals(ProjectStage.PROJECT_CLOSE, close[0].targetStage)
        assertEquals("p_amandeep", close[0].selectedProjectId)
    }

    @Test
    fun parsesMultipleUpdatesInOneSessionUtterance() {
        val projects = sampleProjects()
        val multi = HindiHinglishVoiceParser.parseUtterance(
            "Niharika ka teaser client ko bhej diya aur Siddharth ke changes aa gaye aur Umang ke changes complete ho gaye",
            projects,
            dateIso = "2026-04-11",
            time24 = "16:20"
        )
        assertEquals(3, multi.size)
        assertEquals("p_niharika_teaser", multi[0].selectedProjectId)
        assertEquals(ProjectStage.CLIENT_KO_BHEJA, multi[0].targetStage)
        assertEquals("p_siddharth", multi[1].selectedProjectId)
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE, multi[1].targetStage)
        assertEquals("p_umang", multi[2].selectedProjectId)
        assertEquals(ProjectStage.CHANGES_HO_GAYE, multi[2].targetStage)
        assertTrue(multi.all { it.isReadyToApply })
    }

    @Test
    fun uncertainOrAmbiguousCommandRequiresExplicitConfirmation() {
        val projects = sampleProjects()

        // Niharika has TWO active EDITED projects — omitting "teaser"/"film" MUST ask confirmation!
        val ambiguous = HindiHinglishVoiceParser.parseUtterance(
            "Niharika ka project client ko bhej diya",
            projects
        )
        assertEquals(1, ambiguous.size)
        assertTrue("Ambiguous client with 2 equal projects must require confirmation", ambiguous[0].needsConfirmation)
        assertFalse("Uncertain entry must not be ready to apply until user confirms", ambiguous[0].isReadyToApply)
        assertEquals("", ambiguous[0].selectedProjectId)
        assertTrue(ambiguous[0].candidateProjects.any { it.id == "p_niharika_teaser" })
        assertTrue(ambiguous[0].candidateProjects.any { it.id == "p_niharika_film" })

        // Unknown client must never auto-select a random project
        val unknown = HindiHinglishVoiceParser.parseUtterance(
            "Rameshwar ka video close kar do",
            projects
        )
        assertEquals(1, unknown.size)
        assertTrue(unknown[0].needsConfirmation)
        assertFalse(unknown[0].isReadyToApply)
        assertEquals("", unknown[0].selectedProjectId)

        // Known client but missing workflow event must ask for stage confirmation
        val noStage = HindiHinglishVoiceParser.parseUtterance(
            "Siddharth ka pre wedding highlight",
            projects
        )
        assertEquals(1, noStage.size)
        assertTrue(noStage[0].needsConfirmation)
        assertNull(noStage[0].targetStage)
        assertFalse(noStage[0].isReadyToApply)
    }

    @Test
    fun supportsUnlimitedChangeRoundsWithoutDoubleCountingEarnings() {
        val initial = TrackerProject(
            id = "p_multi_round",
            client = "Siddharth",
            projectName = "Wedding Film",
            amount = 12000.0,
            editDate = "2026-04-01",
            editedDate = "2026-04-02",
            editedAt = "2026-04-02T14:00",
            sentToClientAt = "2026-04-03T15:00",
            status = ProjectStage.CLIENT_KO_BHEJA.name
        )
        val previousMonthProject = TrackerProject(
            id = "p_march",
            client = "Old Client",
            projectName = "March Teaser",
            amount = 7000.0,
            editDate = "2026-03-10",
            editedDate = "2026-03-12",
            editedAt = "2026-03-12T10:00",
            closedAt = "2026-03-20T18:00",
            status = ProjectStage.PROJECT_CLOSE.name
        )

        // Round 1: Changes requested -> Changes done
        val r1Req = FormatUtils.applyWorkflowTransition(
            project = initial,
            targetStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            selectedDateIso = "2026-04-05",
            selectedTime24 = "11:00",
            allowAdditionalChangeRound = true
        )!!
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE.name, r1Req.status)
        assertEquals("2026-04-05T11:00", r1Req.changesRequestedAt)

        val r1Done = FormatUtils.applyWorkflowTransition(
            project = r1Req,
            targetStage = ProjectStage.CHANGES_HO_GAYE,
            selectedDateIso = "2026-04-06",
            selectedTime24 = "17:00",
            allowAdditionalChangeRound = true
        )!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE.name, r1Done.status)

        // Round 2: New change request on SAME project -> Changes done
        val r2Req = FormatUtils.applyWorkflowTransition(
            project = r1Done,
            targetStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            selectedDateIso = "2026-04-08",
            selectedTime24 = "10:30",
            allowAdditionalChangeRound = true
        )!!
        assertEquals(ProjectStage.CLIENT_NE_CHANGES_DIYE.name, r2Req.status)
        assertEquals("2026-04-08T10:30", r2Req.changesRequestedAt)
        assertTrue(r2Req.history.last().action.contains("Round 2"))
        assertTrue(r2Req.history.last().note.contains("Round #2"))

        val r2Done = FormatUtils.applyWorkflowTransition(
            project = r2Req,
            targetStage = ProjectStage.CHANGES_HO_GAYE,
            selectedDateIso = "2026-04-09",
            selectedTime24 = "19:15",
            allowAdditionalChangeRound = true
        )!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE.name, r2Done.status)
        assertTrue(r2Done.history.last().action.contains("Round 2"))
        assertTrue(r2Done.history.last().note.contains("Round #2"))

        // Round 3: Third change request on SAME project -> Changes done -> Close
        val r3Req = FormatUtils.applyWorkflowTransition(
            project = r2Done,
            targetStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            selectedDateIso = "2026-04-11",
            selectedTime24 = "09:45",
            allowAdditionalChangeRound = true
        )!!
        assertTrue(r3Req.history.last().action.contains("Round 3"))
        assertTrue(r3Req.history.last().note.contains("Round #3"))

        val r3Done = FormatUtils.applyWorkflowTransition(
            project = r3Req,
            targetStage = ProjectStage.CHANGES_HO_GAYE,
            selectedDateIso = "2026-04-12",
            selectedTime24 = "20:00",
            allowAdditionalChangeRound = true
        )!!
        val closed = FormatUtils.applyWorkflowTransition(
            project = r3Done,
            targetStage = ProjectStage.PROJECT_CLOSE,
            selectedDateIso = "2026-04-13",
            selectedTime24 = "12:00",
            allowAdditionalChangeRound = true
        )!!

        val (reqRounds, doneRounds) = FormatUtils.countChangeRounds(closed)
        assertEquals("All 3 change requests must be tracked separately", 3, reqRounds)
        assertEquals("All 3 completed change rounds must be tracked separately", 3, doneRounds)
        assertEquals(ProjectStage.PROJECT_CLOSE.name, closed.status)
        assertEquals("2026-04-13T12:00", closed.closedAt)

        // Monthly Dashboard for April 2026: earnings MUST be counted ONCE (12,000.0, NOT 36,000.0!)
        val aprilData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(closed, previousMonthProject),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 4)
        )
        assertEquals(1, aprilData.projects.size)
        assertEquals(12000.0, aprilData.dashboard.editing.periodEditingWorkCompleted, 0.01)
        assertEquals(19000.0, aprilData.dashboard.editing.totalEditingEarnings, 0.01)

        // March 2026 data remains completely intact & isolated
        val marchData = ProjectFilterAndInvoice.computeMonthlyDashboardData(
            projects = listOf(closed, previousMonthProject),
            shoots = emptyList(),
            payments = emptyList(),
            monthFilter = YearMonthFilter(2026, 3)
        )
        assertEquals(1, marchData.projects.size)
        assertEquals(7000.0, marchData.dashboard.editing.totalEditingEarnings, 0.01)

        // Undo functionality still works cleanly after multi-round updates
        val (undone, prevStage) = FormatUtils.applyWorkflowUndo(closed)!!
        assertEquals(ProjectStage.CHANGES_HO_GAYE, prevStage)
        assertEquals(ProjectStage.CHANGES_HO_GAYE.name, undone.status)
    }

    @Test
    fun recognizerIntentUsesHindiIndiaLocale() {
        val intent = VoiceCommandRecognizer.buildRecognizerIntent("com.aistudio.samygrapher.kxrmvq")
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
        assertEquals("hi-IN", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertEquals(
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL)
        )
    }

    @Test
    fun batchEntryIsImmediatelyReadyWhenProjectAndStageSelected() {
        val entry = QuickUpdateEntry(
            source = QuickUpdateSource.BATCH,
            selectedProjectId = "p_siddharth",
            targetStage = ProjectStage.CLIENT_NE_CHANGES_DIYE,
            needsConfirmation = false,
            confirmedByUser = true,
            dateIso = "2026-04-15",
            time24 = "14:00"
        )
        assertTrue(entry.isReadyToApply)
    }
}
