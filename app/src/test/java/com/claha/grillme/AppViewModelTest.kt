package com.claha.grillme

import com.claha.grillme.inference.EngineInfo
import com.claha.grillme.inference.InferenceEngine
import com.claha.grillme.inference.InferenceException
import com.claha.grillme.inference.InferenceRequest
import com.claha.grillme.interview.Interview
import com.claha.grillme.interview.InterviewState
import com.claha.grillme.session.Message
import com.claha.grillme.session.Role
import com.claha.grillme.session.Session
import com.claha.grillme.session.SessionRepository
import com.claha.grillme.session.SessionStore
import com.claha.grillme.session.SessionSummary
import com.claha.grillme.settings.Settings
import com.claha.grillme.settings.SettingsStore
import com.claha.grillme.speech.Dictation
import com.claha.grillme.speech.DictationResult
import com.claha.grillme.speech.DictationState
import com.claha.grillme.speech.SpeechModel
import com.claha.grillme.speech.SpeechModelState
import com.claha.grillme.speech.Transcript
import com.claha.grillme.ui.ModelListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val calls = mutableListOf<String>()
    private val interview = FakeInterview()
    private val dictation = FakeDictation()
    private val store = FakeStore()
    private val repository = SessionRepository(store, dispatcher)
    private val settings = FakeSettings()
    private val engine = FakeEngine()

    private fun viewModel() = AppViewModel(
        interview, FakeModel(), dictation, repository, settings, { engine }, EventLog(), { "text $it" },
    )

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun startingAnInterviewStartsRecording() = runTest(dispatcher) {
        viewModel().interviewActions.startInterview()
        assertEquals(listOf("cancel", "close", "start", "record"), calls)
    }

    @Test
    fun transcriptsGoToTheInterview() = runTest(dispatcher) {
        viewModel()
        dictation.sent.send(DictationResult.Success(Transcript("um hello", "Hello.")))
        runCurrent()
        assertEquals(listOf("submit Hello."), calls)
    }

    @Test
    fun aFailedRecordingShowsANoticeUntilTheNextOne() = runTest(dispatcher) {
        val model = viewModel()
        dictation.sent.send(DictationResult.NoSpeech)
        runCurrent()
        assertEquals("text ${R.string.notice_no_speech}", model.interviewState.value.notice)
        assertTrue(calls.isEmpty())
        model.interviewActions.startRecording()
        runCurrent()
        assertNull(model.interviewState.value.notice)
    }

    @Test
    fun offersTheNewestUnfinishedInterview() = runTest(dispatcher) {
        store.sessions += listOf(session("old", 1), session("new", 2), session("done", 3, finished = true))
        val model = viewModel()
        runCurrent()
        assertEquals("new", model.interviewState.value.resumable?.id)
    }

    @Test
    fun opensASavedInterviewFromTheList() = runTest(dispatcher) {
        store.sessions += session("a", 1)
        val model = viewModel()
        model.interviewActions.openSessions()
        model.sessionsActions.openSession("a")
        runCurrent()
        assertEquals(listOf("cancel", "close", "open a"), calls)
        assertEquals(Screen.Interview, model.screen.value)
    }

    @Test
    fun reopeningTheCurrentInterviewDoesNotReloadIt() = runTest(dispatcher) {
        interview.state.value = InterviewState(session("a", 1))
        val model = viewModel()
        model.sessionsActions.openSession("a")
        runCurrent()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun deletingTheCurrentInterviewClosesItAndALateSaveDoesNotRestoreIt() = runTest(dispatcher) {
        val current = session("a", 1)
        store.sessions += current
        interview.state.value = InterviewState(current)
        val model = viewModel()
        model.interviewActions.openSessions()
        model.sessionsActions.deleteSession("a")
        runCurrent()
        repository.save(current)
        runCurrent()
        assertNull(interview.state.value.session)
        assertTrue(store.sessions.isEmpty())
        assertTrue(model.sessionsState.value.sessions.isEmpty())
    }

    @Test
    fun sharesTheOpenSessionRatherThanItsFile() = runTest(dispatcher) {
        val current = session("a", 5)
        store.sessions += session("a", 1)
        interview.state.value = InterviewState(current)
        val model = viewModel()
        model.interviewActions.shareSession("a")
        assertEquals(current, model.shares.first())
    }

    @Test
    fun backFromSettingsKeepsTheInterviewOpen() = runTest(dispatcher) {
        interview.state.value = InterviewState(session("a", 1))
        val model = viewModel()
        model.interviewActions.openSettings()
        model.back()
        assertEquals(Screen.Interview, model.screen.value)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun needsAKeyOnlyWhereTheServerDoes() = runTest(dispatcher) {
        val model = viewModel()
        settings.setModel("m1")
        runCurrent()
        assertFalse(model.interviewState.value.configured)
        assertFalse(model.settingsState.value.canFetchModels)

        engine.needsKey = false
        settings.setEndpoint("http://192.168.1.5/v1")
        runCurrent()
        assertTrue(model.interviewState.value.configured)
        assertTrue(model.settingsState.value.canFetchModels)

        settings.setModel("")
        runCurrent()
        assertFalse(model.interviewState.value.configured)
    }

    @Test
    fun theWebSearchHintLeadsToItsSettingsAndEndsWhenTurnedOn() = runTest(dispatcher) {
        val model = viewModel()
        runCurrent()
        assertTrue(model.interviewState.value.webSearchHint)
        model.interviewActions.openWebSearchSettings()
        runCurrent()
        assertEquals(Screen.Settings, model.screen.value)
        assertTrue(model.settingsState.value.startAtWebSearch)

        model.settingsActions.setWebSearch(true)
        model.settingsActions.setWebSearch(false)
        model.interviewActions.openSettings()
        runCurrent()
        assertFalse(model.interviewState.value.webSearchHint)
        assertFalse(model.settingsState.value.startAtWebSearch)
    }

    @Test
    fun hidingTheAppKeepsWhatWasSaid() = runTest(dispatcher) {
        viewModel().onAppHidden()
        assertEquals(listOf("stop"), calls)
    }

    @Test
    fun fetchesModelsOnceTypingStops() = runTest(dispatcher) {
        val model = viewModel()
        model.interviewActions.openSettings()
        model.settingsActions.setApiKey("k")
        advanceTimeBy(500)
        model.settingsActions.setApiKey("key")
        advanceTimeBy(900)
        assertEquals(0, engine.listed)
        advanceTimeBy(200)
        assertEquals(1, engine.listed)
        assertEquals(ModelListState.Loaded(listOf("m1")), model.settingsState.value.models)

        model.settingsActions.removeApiKey()
        runCurrent()
        assertEquals(ModelListState.NotLoaded, model.settingsState.value.models)
    }

    @Test
    fun doesNotContactTheEndpointOutsideSettings() = runTest(dispatcher) {
        settings.setApiKey("key")
        viewModel()
        advanceTimeBy(10_000)
        assertEquals(0, engine.listed)
    }

    @Test
    fun showsWhyModelsCouldNotBeFetched() = runTest(dispatcher) {
        engine.failure = InferenceException(InferenceException.Kind.Unauthorized, "Key rejected")
        val model = viewModel()
        model.settingsActions.fetchModels()
        runCurrent()
        assertEquals(ModelListState.Failed("Key rejected"), model.settingsState.value.models)
    }

    private fun session(id: String, updated: Long, finished: Boolean = false) = Session(
        id = id, createdAt = 0, updatedAt = updated,
        messages = listOf(Message(if (finished) Role.Summary else Role.User, "text", at = 0)),
    )

    private inner class FakeInterview : Interview {
        override val state = MutableStateFlow(InterviewState())
        override fun start() { calls += "start" }
        override fun open(session: Session) { calls += "open ${session.id}"; state.value = InterviewState(session) }
        override fun close() { calls += "close"; state.value = InterviewState() }
        override fun submit(transcript: Transcript) { calls += "submit ${transcript.clean}" }
        override fun skipQuestion() { calls += "skip" }
        override fun sendRound() { calls += "send" }
        override fun finish() { calls += "finish" }
        override fun retry() { calls += "retry" }
    }

    private inner class FakeDictation : Dictation {
        val sent = Channel<DictationResult>(Channel.UNLIMITED)
        override val state = MutableStateFlow<DictationState>(DictationState.Idle)
        override val results = sent.receiveAsFlow()
        override fun start() { calls += "record" }
        override fun stop() { calls += "stop" }
        override fun cancel() { calls += "cancel" }
    }

    private class FakeModel : SpeechModel {
        override val state = MutableStateFlow<SpeechModelState>(SpeechModelState.Ready)
        override fun download() = Unit
    }

    private class FakeStore : SessionStore {
        val sessions = mutableListOf<Session>()
        override fun save(session: Session) { delete(session.id); sessions += session }
        override fun load(id: String) = sessions.find { it.id == id }
        override fun delete(id: String) = sessions.removeAll { it.id == id }
        override fun list() = sessions.sortedByDescending { it.updatedAt }
            .map { SessionSummary(it.id, it.title, it.updatedAt, it.finished, it.messages.size) }
    }

    private class FakeSettings : SettingsStore {
        override val settings = MutableStateFlow(Settings())
        override fun setEndpoint(endpoint: String) = settings.update { it.copy(endpoint = endpoint) }
        override fun setModel(model: String) = settings.update { it.copy(model = model) }
        override fun setApiKey(apiKey: String) = settings.update { it.copy(apiKey = apiKey) }
        override fun setShowCleaned(showCleaned: Boolean) = settings.update { it.copy(showCleaned = showCleaned) }
        override fun setWebSearch(on: Boolean) =
            settings.update { it.copy(webSearch = on, webSearchHint = it.webSearchHint && !on) }
        override fun setExaApiKey(apiKey: String) = settings.update { it.copy(exaApiKey = apiKey) }
        override fun dismissWebSearchHint() = settings.update { it.copy(webSearchHint = false) }
    }

    private class FakeEngine : InferenceEngine {
        var listed = 0
        var failure: InferenceException? = null
        var needsKey = true
        override val info get() = EngineInfo("Fake", local = !needsKey, requiresApiKey = needsKey, listsModels = true)
        override suspend fun reply(request: InferenceRequest) = "reply"
        override suspend fun listModels(): List<String> {
            listed++
            failure?.let { throw it }
            return listOf("m1")
        }
    }
}
