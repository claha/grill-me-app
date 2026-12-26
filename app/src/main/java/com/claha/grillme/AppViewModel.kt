package com.claha.grillme

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.claha.grillme.inference.InferenceEngine
import com.claha.grillme.inference.InferenceException
import com.claha.grillme.interview.Interview
import com.claha.grillme.session.Session
import com.claha.grillme.session.SessionRepository
import com.claha.grillme.session.SessionSummary
import com.claha.grillme.settings.Settings
import com.claha.grillme.settings.SettingsStore
import com.claha.grillme.speech.Dictation
import com.claha.grillme.speech.DictationResult
import com.claha.grillme.speech.SpeechModel
import com.claha.grillme.ui.InterviewActions
import com.claha.grillme.ui.InterviewUiState
import com.claha.grillme.ui.ModelListState
import com.claha.grillme.ui.SessionsActions
import com.claha.grillme.ui.SessionsUiState
import com.claha.grillme.ui.SettingsActions
import com.claha.grillme.ui.SettingsUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Screen { Interview, Sessions, Settings }

/** Joins the interview, speech, storage and settings, and turns them into screen state. */
class AppViewModel(
    private val interview: Interview,
    private val speechModel: SpeechModel,
    private val dictation: Dictation,
    private val sessions: SessionRepository,
    private val settings: SettingsStore,
    private val engine: () -> InferenceEngine,
    private val log: EventLog,
    private val text: (Int) -> String,
) : ViewModel() {
    private val mutableScreen = MutableStateFlow(Screen.Interview)
    val screen: StateFlow<Screen> = mutableScreen.asStateFlow()

    private val saved = MutableStateFlow(SessionsUiState(loading = true))
    val sessionsState: StateFlow<SessionsUiState> = saved.asStateFlow()

    private val notice = MutableStateFlow<String?>(null)
    private val models = MutableStateFlow<ModelListState>(ModelListState.NotLoaded)
    private var fetchJob: Job? = null
    /** The endpoint and key that [models] was fetched with. */
    private var listedFor: Pair<String, String>? = null

    /** Settings was opened from the hint about web search. */
    private val openedForWebSearch = MutableStateFlow(false)

    private val shareRequests = Channel<Session>(Channel.BUFFERED)
    /** Sessions to hand to the share sheet, which needs an activity. */
    val shares: Flow<Session> = shareRequests.receiveAsFlow()

    /** The settings, and whether a server can be asked with them. */
    private val connection = settings.settings.map { it to it.canConnect() }

    val interviewState: StateFlow<InterviewUiState> = combine(
        combine(interview.state, dictation.state, speechModel.state, ::Triple),
        connection,
        saved,
        notice,
    ) { (interview, dictation, model), (settings, canConnect), saved, notice ->
        InterviewUiState(
            interview = interview,
            dictation = dictation,
            speechModel = model,
            configured = canConnect && settings.model.isNotBlank(),
            showCleaned = settings.showCleaned,
            resumable = saved.sessions.firstUnfinished(),
            notice = notice,
            webSearchHint = settings.webSearchHint && !settings.webSearch,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, InterviewUiState())

    val settingsState: StateFlow<SettingsUiState> =
        combine(connection, models, log.events, openedForWebSearch) { (settings, canConnect), models, events, web ->
            SettingsUiState(settings, models, events, canFetchModels = canConnect, startAtWebSearch = web)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState(settings.settings.value))

    init {
        viewModelScope.launch { dictation.results.collect(::onDictated) }
        viewModelScope.launch {
            // The list is only visible outside an interview, so autosaves during one need no reload.
            combine(
                sessions.changes,
                interview.state.map { it.session == null }.distinctUntilChanged(),
                screen,
            ) { _, idle, screen -> idle || screen == Screen.Sessions }
                .collectLatest { visible -> if (visible) reloadSessions() }
        }
        viewModelScope.launch { fetchModelsWhenSettingsSettle() }
    }

    /** Servers on the user's own network usually have no key. */
    private fun Settings.canConnect() =
        endpoint.isNotBlank() && (apiKey.isNotBlank() || !engine().info.requiresApiKey)

    private suspend fun reloadSessions() {
        saved.value = SessionsUiState(sessions.list())
    }

    private fun onDictated(result: DictationResult) {
        when (result) {
            is DictationResult.Success -> interview.submit(result.transcript)
            DictationResult.TooShort -> show(R.string.notice_too_short)
            DictationResult.NoSpeech -> show(R.string.notice_no_speech)
            is DictationResult.Failed -> notice.value = result.message
        }
    }

    private fun show(@StringRes message: Int) {
        notice.value = text(message)
    }

    private fun openSession(id: String) {
        if (interview.state.value.session?.id != id) {
            leaveInterview()
            viewModelScope.launch {
                val session = sessions.load(id)
                if (session == null) show(R.string.notice_cannot_open) else interview.open(session)
                mutableScreen.value = Screen.Interview
            }
        } else {
            mutableScreen.value = Screen.Interview
        }
    }

    private fun showSettings(atWebSearch: Boolean) {
        openedForWebSearch.value = atWebSearch
        mutableScreen.value = Screen.Settings
    }

    private fun leaveInterview() {
        dictation.cancel()
        notice.value = null
        interview.close()
    }

    private fun shareSession(id: String) {
        viewModelScope.launch {
            // The open session can be newer than its file.
            val session = interview.state.value.session?.takeIf { it.id == id } ?: sessions.load(id)
            if (session == null) show(R.string.notice_cannot_open) else shareRequests.send(session)
        }
    }

    /** Keeps what was said when the app is left: Android silences the microphone in the background. */
    fun onAppHidden() = dictation.stop()

    /** From saved interviews or settings to where the user was. */
    fun back() {
        mutableScreen.value = Screen.Interview
    }

    val interviewActions = object : InterviewActions {
        override fun startInterview() {
            leaveInterview()
            interview.start()
            dictation.start()
        }

        override fun startRecording() {
            notice.value = null
            dictation.start()
        }

        override fun stopRecording() = dictation.stop()
        override fun skipQuestion() = interview.skipQuestion()
        override fun sendRound() = interview.sendRound()
        override fun finish() = interview.finish()
        override fun retry() = interview.retry()
        override fun closeInterview() = leaveInterview()
        override fun openSession(id: String) = this@AppViewModel.openSession(id)
        override fun shareSession(id: String) = this@AppViewModel.shareSession(id)
        override fun downloadSpeechModel() = speechModel.download()
        override fun setShowCleaned(showCleaned: Boolean) = settings.setShowCleaned(showCleaned)

        override fun dismissWebSearchHint() = settings.dismissWebSearchHint()
        override fun openSettings() = showSettings(atWebSearch = false)
        override fun openWebSearchSettings() = showSettings(atWebSearch = true)

        override fun openSessions() {
            mutableScreen.value = Screen.Sessions
        }
    }

    val sessionsActions = object : SessionsActions {
        override fun openSession(id: String) = this@AppViewModel.openSession(id)
        override fun shareSession(id: String) = this@AppViewModel.shareSession(id)

        override fun deleteSession(id: String) {
            if (interview.state.value.session?.id == id) leaveInterview()
            viewModelScope.launch {
                if (!sessions.delete(id)) log.add("Could not delete a saved interview")
            }
        }

        override fun back() = this@AppViewModel.back()
    }

    val settingsActions = object : SettingsActions {
        override fun setEndpoint(endpoint: String) = settings.setEndpoint(endpoint)
        override fun setModel(model: String) = settings.setModel(model)
        override fun setApiKey(apiKey: String) = settings.setApiKey(apiKey)
        override fun removeApiKey() = settings.setApiKey("")
        override fun fetchModels() = this@AppViewModel.fetchModels()
        override fun setWebSearch(on: Boolean) = settings.setWebSearch(on)
        override fun setExaApiKey(apiKey: String) = settings.setExaApiKey(apiKey)

        override fun back() = this@AppViewModel.back()
    }

    private suspend fun fetchModelsWhenSettingsSettle() {
        combine(
            settings.settings.map { it.endpoint to it.apiKey }.distinctUntilChanged(),
            screen.map { it == Screen.Settings }.distinctUntilChanged(),
            ::Pair,
        ).collectLatest { (address, open) ->
            // Whatever was listed belongs to the previous endpoint or key.
            if (address != listedFor) {
                fetchJob?.cancel()
                models.value = ModelListState.NotLoaded
            }
            if (open && models.value == ModelListState.NotLoaded && settings.settings.value.canConnect()) {
                delay(FETCH_DELAY_MS)
                fetchModels()
            }
        }
    }

    private fun fetchModels() {
        fetchJob?.cancel()
        listedFor = settings.settings.value.let { it.endpoint to it.apiKey }
        models.value = ModelListState.Loading
        fetchJob = viewModelScope.launch {
            models.value = try {
                ModelListState.Loaded(engine().listModels()).also { log.add("Found ${it.ids.size} models") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: InferenceException) {
                log.add("Fetching models failed: ${e.kind}")
                ModelListState.Failed(e.message)
            }
        }
    }

    private companion object {
        /** Long enough to finish typing or pasting. */
        const val FETCH_DELAY_MS = 1_000L
    }
}

private fun List<SessionSummary>.firstUnfinished() = firstOrNull { !it.finished }
