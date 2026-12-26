package com.claha.grillme

import android.Manifest
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasSetTextAction
import com.claha.grillme.settings.Settings
import com.claha.grillme.settings.SettingsStore
import com.claha.grillme.speech.Dictation
import com.claha.grillme.speech.DictationResult
import com.claha.grillme.speech.DictationState
import com.claha.grillme.speech.SpeechModel
import com.claha.grillme.speech.SpeechModelState
import com.claha.grillme.speech.Transcript
import com.claha.grillme.ui.GrillMeTheme
import com.claha.grillme.ui.screenshot
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The whole app against a local server. Only the microphone, speech model and Keystore are replaced. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35], qualifiers = "w400dp-h800dp-xhdpi")
class GrillMeAppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val server = MockWebServer()
    private val dictation = FakeDictation()
    private val settings = FakeSettings()
    private val services by lazy { AppServices(app, scope, EventLog(), ReadyModel(), dictation, settings) }

    @Before
    fun setUp() {
        server.start()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun show() {
        val model = services.viewModel()
        compose.setContent { GrillMeTheme { GrillMeApp(model) } }
    }

    /** Runs what is queued on the main thread between checks. */
    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(10_000) {
        compose.waitForIdle()
        condition()
    }

    private fun waitFor(text: String) = waitUntil {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun tapIcon(label: String) = compose.onNodeWithContentDescription(label).performClick()
    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** Taps the big button, says [text] and taps it again. */
    private fun say(text: String) {
        if (dictation.state.value == DictationState.Idle) tap("Talk")
        dictation.next = Transcript("um $text", text)
        tap("Stop")
    }

    private fun reply(text: String) = server.enqueue(
        MockResponse().setBody(
            JSONObject().put(
                "choices",
                JSONArray().put(JSONObject().put("message", JSONObject().put("content", text)).put("finish_reason", "stop")),
            ).toString(),
        ),
    )

    private fun sent(): List<Pair<String, String>> {
        val request = checkNotNull(server.takeRequest(10, TimeUnit.SECONDS)) { "Nothing was sent" }
        assertNull(request.getHeader("Authorization"))
        val messages = JSONObject(request.body.readUtf8()).getJSONArray("messages")
        return List(messages.length()) { messages.getJSONObject(it).run { getString("role") to getString("content") } }
    }

    @Test
    fun anInterviewFromFirstWordToSharedSummary() {
        settings.set(server)
        show()
        tap("Start interview")
        reply("Title: Garage makeover\n\nQ1 — Goal: What is it for?\nRecommended: A bike workshop.\n\nQ2 — Budget: How much?\nRecommended: 500 euro.")
        say("I want to redo the garage.")

        waitFor("What is it for?")
        val opening = sent()
        assertEquals(listOf("system", "user"), opening.map { it.first })
        assertTrue(opening[0].second.contains("frontier"))
        assertEquals("I want to redo the garage.", opening[1].second)

        // Both answers go out together, once the last one is given.
        say("Fixing bikes.")
        waitFor("How much?")
        compose.screenshot("app-second-question")
        assertEquals(1, server.requestCount)
        reply("NO_MORE_QUESTIONS")
        say("As little as possible.")
        waitFor("That covers it.")
        val answers = sent().last().second
        compose.onNodeWithText("Title:", substring = true).assertDoesNotExist()
        assertTrue(answers, answers.contains("Fixing bikes.") && answers.contains("As little as possible."))

        reply("Title: Cheap bike workshop\n\nSummary: The garage becomes a bike workshop.\n\nDecisions\n- Keep it cheap")
        tap("Finish")
        waitFor("The garage becomes a bike workshop.")
        assertEquals("system", sent().first().first)
        compose.onNodeWithText("Title:", substring = true).assertDoesNotExist()
        compose.screenshot("app-summary")

        back()
        waitFor("Start interview")
        compose.onNodeWithText("Continue").assertDoesNotExist()
        tapIcon("Saved interviews")
        waitFor("Cheap bike workshop")
        compose.onNodeWithText("I want to redo the garage.", substring = true).assertDoesNotExist()
        assertEquals(3, server.requestCount)
    }

    @Test
    fun anInterruptedRequestIsRetriedAfterRestart() {
        settings.set(server)
        show()
        tap("Start interview")
        server.enqueue(MockResponse().setResponseCode(503))
        say("Dinner tonight.")
        waitFor("Try again")
        sent()

        // A second set of services sees only what was saved, like a new process.
        val restarted = AppServices(app, scope, EventLog(), ReadyModel(), dictation, settings).viewModel()
        waitUntil { restarted.interviewState.value.resumable != null }
        val id = restarted.interviewState.value.resumable!!.id
        compose.runOnUiThread { restarted.interviewActions.openSession(id) }
        waitUntil { restarted.interviewState.value.interview.failure != null }
        reply("Title: Quick weekday dinner\n\nQ1 — Mood: Quick or proper?\nRecommended: Quick.")
        compose.runOnUiThread { restarted.interviewActions.retry() }
        waitUntil { restarted.interviewState.value.interview.session?.activeRound != null }
        assertEquals("Dinner tonight.", sent().last().second)
        compose.runOnUiThread { restarted.interviewActions.closeInterview() }
        waitUntil { restarted.interviewState.value.resumable?.title == "Quick weekday dinner" }
    }

    @Test
    fun sharingOpensTheShareSheet() {
        settings.set(server)
        show()
        tap("Start interview")
        reply("NO_MORE_QUESTIONS")
        say("Short one.")
        waitFor("That covers it.")
        reply("Summary: Short.")
        tap("Finish")
        waitFor("Share")
        tap("Share")
        var intent: Intent? = null
        waitUntil { shadowOf(app).nextStartedActivity?.let { intent = it } != null }
        assertEquals(Intent.ACTION_CHOOSER, intent!!.action)
    }

    @Test
    fun settingUpAServerWithoutAKeyIsEnough() {
        show()
        waitFor("Open settings")
        tap("Open settings")
        compose.onNode(hasSetTextAction() and hasText("Endpoint")).performTextReplacement(server.url("/v1").toString())
        compose.onNode(hasSetTextAction() and hasText("Model")).performTextReplacement("local-model")
        back()
        waitFor("Start interview")
        assertEquals("local-model", settings.settings.value.model)
    }

    private class ReadyModel : SpeechModel {
        override val state = MutableStateFlow<SpeechModelState>(SpeechModelState.Ready)
        override fun download() = Unit
    }

    private class FakeDictation : Dictation {
        var next = Transcript("", "")
        private val sent = Channel<DictationResult>(Channel.UNLIMITED)
        override val state = MutableStateFlow<DictationState>(DictationState.Idle)
        override val results = sent.receiveAsFlow()
        override fun start() { state.value = DictationState.Recording(0.5f) }
        override fun cancel() { state.value = DictationState.Idle }
        override fun stop() {
            if (state.value == DictationState.Idle) return
            state.value = DictationState.Idle
            sent.trySend(DictationResult.Success(next))
        }
    }

    private class FakeSettings : SettingsStore {
        override val settings = MutableStateFlow(Settings(endpoint = ""))
        fun set(server: MockWebServer) = settings.update { Settings(server.url("/v1").toString(), "local-model") }
        override fun setEndpoint(endpoint: String) = settings.update { it.copy(endpoint = endpoint) }
        override fun setModel(model: String) = settings.update { it.copy(model = model) }
        override fun setApiKey(apiKey: String) = settings.update { it.copy(apiKey = apiKey) }
        override fun setShowCleaned(showCleaned: Boolean) = settings.update { it.copy(showCleaned = showCleaned) }
    }
}
