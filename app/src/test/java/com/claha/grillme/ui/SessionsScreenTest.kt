package com.claha.grillme.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.claha.grillme.session.SessionSummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35], qualifiers = "w400dp-h800dp-xhdpi")
class SessionsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()

    private fun show(state: SessionsUiState) =
        compose.setContent { GrillMeTheme { SessionsScreen(state, recordCalls(calls)) } }

    private val sessions = listOf(
        SessionSummary("a", "Garage", System.currentTimeMillis() - 300_000, finished = false, messageCount = 5),
        SessionSummary("b", "", System.currentTimeMillis() - 1_200_000, finished = true, messageCount = 1),
    )

    @Test
    fun listsInterviews() {
        show(SessionsUiState(sessions))
        compose.onNodeWithText("In progress, 5 messages", substring = true).assertIsDisplayed()
        compose.onNodeWithText("5 minutes ago", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Finished, 1 message", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Untitled interview", substring = true).performClick()
        compose.onNodeWithContentDescription("Share Garage").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("openSession(b)", "shareSession(a)", "back()"), calls)
    }

    @Test
    fun deletingNeedsConfirmation() {
        show(SessionsUiState(sessions))
        compose.onNodeWithContentDescription("Delete Garage").performClick()
        compose.onNodeWithText("“Garage” will be removed", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), calls)

        compose.onNodeWithContentDescription("Delete Garage").performClick()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf("deleteSession(a)"), calls)
    }

    @Test
    fun saysWhenThereIsNothing() {
        show(SessionsUiState())
        compose.onNodeWithText("Nothing saved yet.").assertIsDisplayed()
    }

    @Test
    fun saysWhenItIsLoading() {
        show(SessionsUiState(loading = true))
        compose.onNodeWithText("Loading saved interviews…").assertIsDisplayed()
        compose.onNodeWithText("Nothing saved yet.").assertDoesNotExist()
    }
}
