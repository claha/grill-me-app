package com.claha.grillme.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.claha.grillme.speech.DictationState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The system setting "Remove animations" reaches Compose as a duration scale of zero. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class ReducedMotionTest {
    private val noMotion = object : MotionDurationScale {
        override val scaleFactor = 0f
    }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>(noMotion)

    @Test
    fun theWaveStandsStillWhileRecording() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            GrillMeTheme { InterviewScreen(interview(inRound).copy(dictation = DictationState.Recording(0.6f)), recordCalls(mutableListOf())) }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Listening…").assertIsDisplayed()
        compose.screenshot("recording-without-animations")
    }

    @Test
    fun aTextReplacesTheSpinner() {
        compose.setContent {
            GrillMeTheme { InterviewScreen(interview(session()).copy(dictation = DictationState.Transcribing), recordCalls(mutableListOf())) }
        }
        compose.onNodeWithText("Turning your words into text…").assertIsDisplayed()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertDoesNotExist()
    }
}
