package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import com.example.ui.components.TrackerSearchBar
import com.example.ui.theme.SamygrapherTheme
import com.example.viewmodel.computeCommonEditedProjects
import com.example.viewmodel.computeGeneralProjects
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SearchInputTypingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rapidAndSlowTypingWithSpacesNumbersSpecialCharsAndHindiPreservesExactInput() {
        var searchQuery by mutableStateOf("")
        var recompositionTick by mutableIntStateOf(0)

        composeRule.setContent {
            SamygrapherTheme(darkTheme = false) {
                Column {
                    Text("tick=$recompositionTick")
                    TrackerSearchBar(
                        query = searchQuery,
                        onQueryChange = {
                            searchQuery = it
                            recompositionTick++
                        }
                    )
                }
            }
        }

        val field = composeRule.onNodeWithTag("tracker_search_input")
        field.performClick()

        // Rapid character-by-character typing with spaces, numbers, and special chars
        val rapidInput = "Niharika #04 - WD 2TB"
        rapidInput.forEach { ch ->
            field.performTextInput(ch.toString())
        }
        composeRule.waitForIdle()
        assertEquals(rapidInput, searchQuery)
        field.assertTextEquals(rapidInput)

        // Clear via button
        composeRule.onNodeWithContentDescription("Clear search").performClick()
        composeRule.waitForIdle()
        assertEquals("", searchQuery)

        // Hindi (Devanagari) + English + spaces + numbers
        val bilingualInput = "निहारिका टीज़र 2026 & Wedding"
        field.performTextInput(bilingualInput)
        composeRule.waitForIdle()
        assertEquals(bilingualInput, searchQuery)
        field.assertTextEquals(bilingualInput)
    }

    @Test
    fun backspaceMiddleEditPasteAndExternalResetWorkWithoutCursorJump() {
        var searchQuery by mutableStateOf("")
        var unrelatedState by mutableIntStateOf(0)

        composeRule.setContent {
            SamygrapherTheme(darkTheme = false) {
                Column {
                    Text("results=$unrelatedState")
                    TrackerSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it }
                    )
                }
            }
        }

        val field = composeRule.onNodeWithTag("tracker_search_input")
        field.performClick()

        // Type initial word
        field.performTextInput("Aman Deep")
        composeRule.waitForIdle()
        assertEquals("Aman Deep", searchQuery)

        // Move cursor to middle (after "Aman") and insert text — cursor must NOT jump to end
        field.performTextInputSelection(TextRange(4))
        field.performTextInput("raj")
        composeRule.waitForIdle()
        assertEquals("Amanraj Deep", searchQuery)

        // Trigger unrelated recomposition while cursor is in the middle
        unrelatedState++
        composeRule.waitForIdle()

        // Backspace in the middle deletes 'j', 'a', 'r' right at cursor position
        field.performKeyInput {
            pressKey(Key.Backspace)
            pressKey(Key.Backspace)
            pressKey(Key.Backspace)
        }
        composeRule.waitForIdle()
        assertEquals("Aman Deep", searchQuery)

        // Paste / replace entire text
        field.performTextReplacement("Drive 09 / Siddharth 2026")
        composeRule.waitForIdle()
        assertEquals("Drive 09 / Siddharth 2026", searchQuery)

        // External state reset (e.g., Clear All / Wipe All Data) clears the field cleanly
        searchQuery = ""
        composeRule.waitForIdle()
        field.assertTextEquals("Search drive number, client, project, shoot...", "")
    }

    @Test
    fun delayedParentQueryDoesNotOverwriteActiveTyping() {
        // Simulates a caller whose `query` prop lags behind typing by multiple keystrokes
        var laggedQuery by mutableStateOf("")
        val emitted = mutableListOf<String>()

        composeRule.setContent {
            SamygrapherTheme(darkTheme = false) {
                TrackerSearchBar(
                    query = laggedQuery,
                    onQueryChange = { emitted.add(it) }
                )
            }
        }

        val field = composeRule.onNodeWithTag("tracker_search_input")
        field.performClick()
        field.performTextInput("S")
        field.performTextInput("i")
        field.performTextInput("d")
        composeRule.waitForIdle()

        assertEquals(listOf("S", "Si", "Sid"), emitted)
        field.assertTextEquals("Sid")
    }

    @Test
    fun staleAsyncParentEchoNeverScramblesOrOverwritesTypedText() {
        var parentQuery by mutableStateOf("")
        val emitted = mutableListOf<String>()

        composeRule.setContent {
            SamygrapherTheme(darkTheme = false) {
                TrackerSearchBar(
                    query = parentQuery,
                    onQueryChange = { emitted.add(it) }
                )
            }
        }

        val field = composeRule.onNodeWithTag("tracker_search_input")
        field.performClick()
        field.performTextInput("i")
        field.performTextInput("d")
        field.performTextInput("e")
        field.performTextInput("h")
        composeRule.waitForIdle()
        assertEquals(listOf("i", "id", "ide", "ideh"), emitted)
        field.assertTextEquals("ideh")

        // Simulate stale async parent emissions arriving late ("i", then "id")
        parentQuery = "i"
        composeRule.waitForIdle()
        field.assertTextEquals("ideh")

        parentQuery = "id"
        composeRule.waitForIdle()
        field.assertTextEquals("ideh")

        // Continue typing while lagged parent catches up — exact characters preserved
        field.performTextInput("a")
        composeRule.waitForIdle()
        field.assertTextEquals("ideha")
        assertEquals("ideha", emitted.last())

        // Genuine external reset (e.g. Wipe All Data / Clear All) still clears cleanly
        parentQuery = ""
        composeRule.waitForIdle()
        field.assertTextEquals("Search drive number, client, project, shoot...", "")
    }

    @Test
    fun projectFilteringSupportsSpacesNumbersHindiAndPreservesOriginalQuery() {
        val projects = listOf(
            TrackerProject(
                id = "p1",
                client = "Niharika Sharma",
                projectName = "Teaser #04",
                driveNumber = "WD 2TB",
                status = ProjectStage.EDITING_CHAL_RAHI_HAI.name
            ),
            TrackerProject(
                id = "p2",
                client = "निहारिका",
                projectName = "शादी टीज़र 2026",
                driveNumber = "Drive-07",
                status = ProjectStage.EDITED.name
            )
        )

        val queryWithSpaces = "  Niharika Sharma  "
        val generalMatches = computeGeneralProjects(projects, null, queryWithSpaces)
        assertEquals(listOf("p1"), generalMatches.map { it.id })
        // Raw query string itself is never mutated
        assertEquals("  Niharika Sharma  ", queryWithSpaces)

        val hindiMatches = computeCommonEditedProjects(projects, "शादी टीज़र 2026")
        assertEquals(listOf("p2"), hindiMatches.map { it.id })

        val driveMatches = computeGeneralProjects(projects, null, "WD 2TB")
        assertEquals(listOf("p1"), driveMatches.map { it.id })
    }
}
