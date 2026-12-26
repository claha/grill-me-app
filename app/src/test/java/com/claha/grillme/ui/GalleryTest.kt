package com.claha.grillme.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.claha.grillme.session.Awaiting
import com.claha.grillme.session.SessionSummary
import com.claha.grillme.settings.Settings
import com.claha.grillme.speech.DictationState
import com.claha.grillme.speech.SpeechModelState
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Draws every main state on several kinds of phone and saves the pictures in app/build/screenshots. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class GalleryTest(private val phone: String, private val qualifiers: String, private val fontScale: Float) {
    // Set before the activity starts, so it sees them like on a real phone.
    @get:Rule(order = 0)
    val device = object : ExternalResource() {
        override fun before() {
            RuntimeEnvironment.setQualifiers(qualifiers)
            RuntimeEnvironment.setFontScale(fontScale)
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var shown by mutableStateOf("" to @Composable {})

    @Test
    fun drawsEveryState() {
        compose.setContent { GrillMeTheme { key(shown.first) { shown.second() } } }
        states.forEach { state ->
            shown = state
            compose.screenshot("$phone/${state.first}")
        }
    }

    @Test
    fun drawsTheWaveWhileRecording() {
        var level by mutableStateOf(0f)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            GrillMeTheme {
                InterviewScreen(interview(inRound).copy(dictation = DictationState.Recording(level)), interviewActions)
            }
        }
        repeat(60) { step ->
            level = listOf(0.2f, 0.7f, 0.9f, 0.5f, 0.8f, 0.3f, 0.1f, 0.6f)[step * 3 % 8]
            compose.mainClock.advanceTimeBy(50)
        }
        compose.screenshot("$phone/interview-recording")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun phones() = listOf(
            arrayOf<Any>("light", "w400dp-h800dp-notnight-xhdpi", 1f),
            arrayOf<Any>("dark", "w400dp-h800dp-night-xhdpi", 1f),
            arrayOf<Any>("large-text", "w400dp-h800dp-notnight-xhdpi", 2f),
            arrayOf<Any>("small", "w320dp-h480dp-night-xhdpi", 1f),
            arrayOf<Any>("small-large-text", "w320dp-h480dp-notnight-xhdpi", 2f),
            arrayOf<Any>("landscape", "w800dp-h360dp-land-notnight-xhdpi", 1f),
        )

        private val interviewActions = recordCalls<InterviewActions>(mutableListOf<String>())
        private val sessionsActions = recordCalls<SessionsActions>(mutableListOf<String>())
        private val settingsActions = recordCalls<SettingsActions>(mutableListOf<String>())

        private fun interviewState(name: String, state: InterviewUiState): Pair<String, @Composable () -> Unit> =
            name to { InterviewScreen(state, interviewActions) }

        private fun settingsState(name: String, state: SettingsUiState): Pair<String, @Composable () -> Unit> =
            name to { SettingsScreen(state, settingsActions) }

        private val now = System.currentTimeMillis()
        private val saved = listOf(
            SessionSummary("a", "So I want to redo the garage before summer. The floor is…", now - 300_000, false, 5),
            SessionSummary("b", "What should we have for dinner on Friday?", now - 90_000_000, true, 9),
            SessionSummary("c", "", now - 900_000_000, false, 1),
        )

        private val states: List<Pair<String, @Composable () -> Unit>> = listOf(
            interviewState("welcome-setup", InterviewUiState()),
            interviewState(
                "welcome-downloading",
                InterviewUiState(speechModel = SpeechModelState.Downloading(73_000_000, 190_000_000)),
            ),
            interviewState(
                "welcome-failed",
                InterviewUiState(
                    speechModel = SpeechModelState.Failed("The connection was lost. The download continues where it stopped."),
                    configured = true,
                    resumable = saved[0],
                ),
            ),
            interviewState("welcome-loading", interview(null).copy(speechModel = SpeechModelState.Loading)),
            interviewState("welcome-ready", interview(null)),
            interviewState("welcome-web-search", interview(null).copy(webSearchHint = true)),
            interviewState("welcome-continue", interview(null).copy(resumable = saved[0])),
            interviewState("interview-opening", interview(session())),
            interviewState("interview-transcribing", interview(session()).copy(dictation = DictationState.Transcribing)),
            interviewState(
                "interview-thinking",
                interview(session(opening, awaiting = Awaiting.Round)) { copy(busy = true) },
            ),
            interviewState(
                "interview-looking-up",
                interview(session(opening, awaiting = Awaiting.Round)) { copy(busy = true, lookingUp = true) },
            ),
            interviewState("interview-first-question", interview(session(opening, round = secondRound))),
            interviewState("interview-question", interview(inRound).copy(notice = "No speech recognised. Try again.")),
            interviewState(
                "interview-failure",
                interview(session(*firstRoundSent, awaiting = Awaiting.Round)) {
                    copy(failure = "The service answered with error 429: too many requests.")
                },
            ),
            interviewState(
                "interview-end",
                interview(session(*firstRoundSent)) { copy(noMoreQuestions = true, saveFailed = true) },
            ),
            interviewState("interview-needs-model", interview(inRound).copy(speechModel = SpeechModelState.Missing)),
            interviewState("interview-finished", interview(finished)),
            "sessions" to { SessionsScreen(SessionsUiState(saved), sessionsActions) },
            "sessions-empty" to { SessionsScreen(SessionsUiState(), sessionsActions) },
            settingsState("settings", SettingsUiState()),
            settingsState(
                "settings-models",
                SettingsUiState(
                    settings = Settings(apiKey = "sk-0123456789abcdef"),
                    models = ModelListState.Loaded(listOf("deepseek-v4.1-flash", "glm-5")),
                    events = listOf("14:03:12  Speech model ready", "14:05:40  Request finished in 3.2 s"),
                    canFetchModels = true,
                ),
            ),
            settingsState("settings-web-search", SettingsUiState(startAtWebSearch = true)),
            settingsState(
                "settings-web-search-on",
                SettingsUiState(Settings(webSearch = true, exaApiKey = "0123456789abcdef"), startAtWebSearch = true),
            ),
            "settings-picker" to {
                ModelPicker(listOf("deepseek-v4.1-flash", "glm-5", "kimi-k3-instruct"), "glm-5", {}, {})
            },
            "settings-licences" to { LicencesPage {} },
            "dialog" to {
                InterviewScreen(interview(inRound), interviewActions)
                ConfirmDialog(
                    title = "Finish the interview?",
                    text = "2 questions have no answer and will be skipped. You get a summary and can’t add more after that.",
                    confirm = "Finish",
                    onConfirm = {},
                    onDismiss = {},
                )
            },
        )
    }
}
