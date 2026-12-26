package com.claha.grillme.ui

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.claha.grillme.session.Awaiting
import com.claha.grillme.session.SessionSummary
import com.claha.grillme.speech.DictationState
import com.claha.grillme.speech.SpeechModelState
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35], qualifiers = "w400dp-h800dp-xhdpi")
class InterviewScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val actions = recordCalls<InterviewActions>(calls)
    private var state by mutableStateOf(InterviewUiState())

    @Before
    fun allowMicrophone() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    private fun show(shown: InterviewUiState) {
        state = shown
        compose.setContent { GrillMeTheme { InterviewScreen(state, actions) } }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun tapIcon(label: String) = compose.onNodeWithContentDescription(label).performClick()

    @Test
    fun welcomeStartsAnInterview() {
        show(interview(null))
        compose.onNodeWithText("Talk it through.").assertIsDisplayed()
        compose.screenshot("welcome")
        tap("Start interview")
        tapIcon("Saved interviews")
        tapIcon("Settings")
        assertEquals(listOf("startInterview()", "openSessions()", "openSettings()"), calls)
    }

    @Test
    fun welcomeContinuesTheUnfinishedInterview() {
        show(interview(null).copy(resumable = SessionSummary("garage", "", 0, false, 3)))
        compose.onNodeWithText("Untitled interview", substring = true).performClick()
        assertEquals(listOf("openSession(garage)"), calls)
    }

    @Test
    fun welcomeMentionsWebSearch() {
        show(interview(null).copy(webSearchHint = true))
        compose.onNodeWithText("Turn on").performScrollTo().performClick()
        compose.onNodeWithText("Dismiss").performScrollTo().performClick()
        assertEquals(listOf("openWebSearchSettings()", "dismissWebSearchHint()"), calls)

        val hint = "The interviewer can also look things up on the web."
        // Setup comes first.
        state = state.copy(configured = false)
        compose.onNodeWithText(hint).assertDoesNotExist()
        state = state.copy(configured = true)
        compose.onNodeWithText(hint).assertExists()
        state = state.copy(webSearchHint = false)
        compose.onNodeWithText(hint).assertDoesNotExist()
    }

    @Test
    fun saysWhenItLooksSomethingUp() {
        show(interview(session(opening, awaiting = Awaiting.Round)) { copy(busy = true) })
        compose.onNodeWithText("The interviewer is thinking…").assertIsDisplayed()
        state = state.copy(interview = state.interview.copy(lookingUp = true))
        compose.onNodeWithText("Looking something up…").assertIsDisplayed()
        compose.onNodeWithText("The interviewer is thinking…").assertDoesNotExist()
    }

    @Test
    fun welcomeOffersWhatIsMissingInsteadOfStart() {
        show(InterviewUiState())
        compose.onNodeWithText("Start interview").assertDoesNotExist()
        tap("Download (190 MB)")
        tap("Open settings")
        assertEquals(listOf("downloadSpeechModel()", "openSettings()"), calls)

        state = state.copy(speechModel = SpeechModelState.Downloading(73_000_000, 190_000_000))
        compose.onNodeWithText("73 of 190 MB").assertIsDisplayed()

        state = state.copy(speechModel = SpeechModelState.Failed("The phone is full."), configured = true)
        compose.onNodeWithText("The phone is full.").assertIsDisplayed()
        compose.onNodeWithText("Open settings").assertDoesNotExist()
        tap("Try again")
        assertEquals("downloadSpeechModel()", calls.last())

        state = state.copy(speechModel = SpeechModelState.Loading)
        compose.onNodeWithText("Getting speech recognition ready…").assertIsDisplayed()
        compose.onNodeWithText("Start interview").assertDoesNotExist()
    }

    @Test
    fun talkAndStop() {
        show(interview(session()))
        compose.onNodeWithText("What’s on your mind?").assertIsDisplayed()
        compose.onNodeWithText("Finish").assertDoesNotExist()
        tap("Talk")
        state = state.copy(dictation = DictationState.Recording(0.5f))
        compose.onNodeWithText("Listening…").assertIsDisplayed()
        tap("Stop")
        state = state.copy(dictation = DictationState.Transcribing)
        compose.onNodeWithText("Turning your words into text…").assertIsDisplayed()
        compose.onNodeWithText("Talk").assertIsNotEnabled()
        assertEquals(listOf("startRecording()", "stopRecording()"), calls)
    }

    @Test
    fun asksOneQuestionAtATime() {
        show(interview(inRound))
        compose.onNodeWithText("Question 2 of 3").assertIsDisplayed()
        compose.onNodeWithText("Is there a socket at the back, or does the light need new wiring?").assertIsDisplayed()
        compose.onNodeWithText("A battery light with a motion sensor needs no electrician.").assertIsDisplayed()
        compose.onAllNodesWithText("Recommended").onLast().assertIsDisplayed()
        compose.onNodeWithText("Where do the tyres go while you paint?").assertDoesNotExist()
        tap("Skip")
        assertEquals(listOf("skipQuestion()"), calls)
    }

    @Test
    fun sendingUnansweredQuestionsNeedsConfirmation() {
        show(interview(inRound))
        tap("Send answers")
        compose.onNodeWithText("2 questions have no answer and will be skipped.").assertIsDisplayed()
        tap("Cancel")
        assertEquals(emptyList<String>(), calls)

        tap("Send answers")
        compose.onAllNodesWithText("Send answers").onLast().performClick()
        assertEquals(listOf("sendRound()"), calls)
    }

    @Test
    fun finishingWithUnansweredQuestionsNeedsConfirmation() {
        show(interview(inRound))
        tap("Finish")
        compose.onNodeWithText("Finish the interview?").assertIsDisplayed()
        tap("Cancel")
        assertEquals(emptyList<String>(), calls)

        tap("Finish")
        compose.onAllNodesWithText("Finish").onLast().performClick()
        assertEquals(listOf("finish()"), calls)
    }

    @Test
    fun controlsAreOffWhileTheInterviewerThinks() {
        show(interview(session(*firstRoundSent, awaiting = Awaiting.Round)) { copy(busy = true) })
        compose.onNodeWithText("The interviewer is thinking…").assertIsDisplayed()
        compose.onNodeWithText("Talk").assertIsNotEnabled()
        compose.onNodeWithText("Finish").assertIsNotEnabled()

        state = interview(session(*firstRoundSent, awaiting = Awaiting.Summary)) { copy(busy = true) }
        compose.onNodeWithText("Writing your summary…").assertIsDisplayed()
    }

    @Test
    fun aFailedRequestCanBeRetried() {
        show(interview(session(opening, awaiting = Awaiting.Round)) { copy(failure = "No connection.") })
        compose.onNodeWithText("No questions came back").assertIsDisplayed()
        compose.onNodeWithText("No connection.").assertIsDisplayed()
        tap("Try again")
        assertEquals(listOf("retry()"), calls)
    }

    @Test
    fun withNoMoreQuestionsTheUserCanAddOrFinish() {
        show(interview(session(*firstRoundSent)) { copy(noMoreQuestions = true) })
        compose.onNodeWithText("That covers it.").assertIsDisplayed()
        tap("Talk")
        tap("Finish")
        assertEquals(listOf("startRecording()", "finish()"), calls)
    }

    @Test
    fun anOpenInterviewSaysWhatIsMissing() {
        show(interview(inRound).copy(speechModel = SpeechModelState.Missing))
        tap("Download (190 MB)")
        state = interview(inRound).copy(configured = false)
        tap("Open settings")
        assertEquals(listOf("downloadSpeechModel()", "openSettings()"), calls)
    }

    @Test
    fun noticesAndSaveProblemsAreVisible() {
        show(interview(inRound) { copy(saveFailed = true) }.copy(notice = "No speech recognised."))
        compose.onNodeWithText("No speech recognised.").assertIsDisplayed()
        compose.onNodeWithText("Not saved.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Talk").assertIsEnabled()
    }

    @Test
    fun finishedInterviewShowsTheSummaryFirst() {
        show(interview(finished))
        compose.onNodeWithText("Your summary").assertIsDisplayed()
        compose.onNodeWithText("Decisions").assertIsDisplayed()
        compose.onNodeWithText("Talk").assertDoesNotExist()
        compose.onNodeWithText("Finish").assertDoesNotExist()
        tap("Share")
        tap("Start new interview")
        assertEquals(listOf("shareSession(garage)", "startInterview()"), calls)

        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Repair and paint, as you say."))
        compose.onNodeWithText("Repair and paint, as you say.").assertIsDisplayed()
    }

    @Test
    fun aNewInterviewWithoutSetupGoesToTheWelcomeScreen() {
        show(interview(finished).copy(configured = false))
        tap("Start new interview")
        assertEquals(listOf("closeInterview()"), calls)
    }

    @Test
    fun switchesBetweenCleanedAndOriginalWording() {
        show(interview(session(opening)))
        compose.onNodeWithText(OPENING).assertIsDisplayed()
        tapIcon("More options")
        tap("Show original wording")
        state = state.copy(showCleaned = false)
        compose.onNodeWithText("um $OPENING").assertIsDisplayed()
        tapIcon("More options")
        tap("Show cleaned-up wording")
        assertEquals(listOf("setShowCleaned(false)", "setShowCleaned(true)"), calls)
    }

    @Test
    fun closingWhileRecordingNeedsConfirmation() {
        show(interview(inRound).copy(dictation = DictationState.Recording(0.5f)))
        tapIcon("Close interview")
        tap("Stay")
        assertEquals(emptyList<String>(), calls)
        tapIcon("Close interview")
        tap("Close")
        assertEquals(listOf("closeInterview()"), calls)

        state = interview(inRound)
        tapIcon("Close interview")
        assertEquals(listOf("closeInterview()", "closeInterview()"), calls)
    }

    @Test
    fun systemBackAlsoAsksWhileRecording() {
        show(interview(inRound).copy(dictation = DictationState.Transcribing))
        pressBack()
        tap("Close")
        assertEquals(listOf("closeInterview()"), calls)

        state = interview(inRound)
        compose.waitForIdle()
        pressBack()
        assertEquals(listOf("closeInterview()", "closeInterview()"), calls)
    }

    private fun pressBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun scrollsToTheNewestQuestion() {
        show(interview(session(*firstRoundSent, awaiting = Awaiting.Round)) { copy(busy = true) })
        state = interview(inRound)
        compose.onNodeWithText("Question 2 of 3").assertIsDisplayed()
        state = interview(session(*firstRoundSent, round = inRound.activeRound!!.copy(currentIndex = 2)))
        compose.onNodeWithText("Question 3 of 3").assertIsDisplayed()
    }
}
