package com.claha.grillme.ui

import com.claha.grillme.interview.InterviewState
import com.claha.grillme.session.SessionSummary
import com.claha.grillme.settings.Settings
import com.claha.grillme.speech.DictationState
import com.claha.grillme.speech.SpeechModelState

/** Everything the interview screen shows. With no session it is the welcome screen. */
data class InterviewUiState(
    val interview: InterviewState = InterviewState(),
    val dictation: DictationState = DictationState.Idle,
    val speechModel: SpeechModelState = SpeechModelState.Missing,
    /** There is an endpoint and a model, and a key if the endpoint needs one. */
    val configured: Boolean = false,
    val showCleaned: Boolean = true,
    /** The newest unfinished interview, offered on the welcome screen. */
    val resumable: SessionSummary? = null,
    /** A passing problem such as "No speech recognised". */
    val notice: String? = null,
    /** Mention web search on the welcome screen. */
    val webSearchHint: Boolean = false,
)

interface InterviewActions {
    /** Starts a new interview and begins recording. The screen has already secured the microphone permission. */
    fun startInterview()
    fun startRecording()
    fun stopRecording()
    fun skipQuestion()
    fun sendRound()
    fun finish()
    fun retry()

    /** Back to the welcome screen. The session stays saved. */
    fun closeInterview()
    fun openSession(id: String)
    fun shareSession(id: String)
    fun downloadSpeechModel()
    fun setShowCleaned(showCleaned: Boolean)
    fun openSettings()

    /** Settings, at the web search section. */
    fun openWebSearchSettings()
    fun dismissWebSearchHint()
    fun openSessions()
}

data class SessionsUiState(val sessions: List<SessionSummary> = emptyList(), val loading: Boolean = false)

interface SessionsActions {
    fun openSession(id: String)
    fun shareSession(id: String)
    fun deleteSession(id: String)
    fun back()
}

data class SettingsUiState(
    val settings: Settings = Settings(),
    val models: ModelListState = ModelListState.NotLoaded,
    val events: List<String> = emptyList(),
    /** There is an endpoint, and a key if it needs one. */
    val canFetchModels: Boolean = false,
    /** Begin at the web search section instead of at the top. */
    val startAtWebSearch: Boolean = false,
)

sealed interface ModelListState {
    data object NotLoaded : ModelListState
    data object Loading : ModelListState
    data class Loaded(val ids: List<String>) : ModelListState
    data class Failed(val message: String) : ModelListState
}

interface SettingsActions {
    fun setEndpoint(endpoint: String)
    fun setModel(model: String)
    fun setApiKey(apiKey: String)
    fun removeApiKey()
    fun fetchModels()
    fun setWebSearch(on: Boolean)

    /** Blank removes the key. */
    fun setExaApiKey(apiKey: String)
    fun back()
}
