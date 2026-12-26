package com.claha.grillme

import android.app.Application
import android.content.Context
import com.claha.grillme.inference.InferenceEngine
import com.claha.grillme.inference.OpenAiCompatibleEngine
import com.claha.grillme.inference.Tool
import com.claha.grillme.interview.InterviewController
import com.claha.grillme.interview.InterviewPrompts
import com.claha.grillme.session.JsonSessionStore
import com.claha.grillme.session.SessionRepository
import com.claha.grillme.settings.EncryptedSettingsStore
import com.claha.grillme.settings.SettingsStore
import com.claha.grillme.speech.Dictation
import com.claha.grillme.speech.MicDictation
import com.claha.grillme.speech.SpeechModel
import com.claha.grillme.speech.WhisperSpeechModel
import com.claha.grillme.web.ExaClient
import com.claha.grillme.web.webTools
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class GrillMeApplication : Application() {
    /** Lives as long as the process, so closing the screen neither unloads the model nor loses an answer. */
    val services: AppServices by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val log = EventLog()
        val speechModel = WhisperSpeechModel(this, scope, log)
        AppServices(
            context = this,
            scope = scope,
            log = log,
            speechModel = speechModel,
            dictation = MicDictation(speechModel, scope, log),
            settings = EncryptedSettingsStore(this),
        )
    }
}

/** Everything the screens need, connected. */
class AppServices(
    private val context: Context,
    scope: CoroutineScope,
    private val log: EventLog,
    private val speechModel: SpeechModel,
    private val dictation: Dictation,
    private val settings: SettingsStore,
    private val exaUrl: String = ExaClient.URL,
) {
    private val sessions = SessionRepository(JsonSessionStore(File(context.filesDir, "sessions")))

    private val interview = InterviewController(
        scope = scope,
        engine = ::engine,
        prompts = InterviewPrompts(context.assets.open("interviewer.md").bufferedReader().use { it.readText() }),
        save = sessions::save,
        log = log,
        tools = ::tools,
    )

    private fun tools(said: List<String>): List<Tool> {
        val settings = settings.settings.value
        return if (settings.webSearch) webTools(ExaClient(settings.exaApiKey, exaUrl), said, log) else emptyList()
    }

    /** Made for each request, so changed settings apply at once. */
    private fun engine(): InferenceEngine = settings.settings.value.let {
        OpenAiCompatibleEngine(it.endpoint, it.apiKey, it.model, it.openCodeSessionId, log = log)
    }

    fun viewModel() =
        AppViewModel(interview, speechModel, dictation, sessions, settings, ::engine, log, context::getString)
}
