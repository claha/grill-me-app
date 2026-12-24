package com.claha.grillme.speech

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Raw is the source of truth. Clean is derived from it, and equals raw if cleanup fails. */
data class Transcript(val raw: String, val clean: String)

/** The on-device speech model: downloaded once, then loaded from app-private storage. */
interface SpeechModel {
    val state: StateFlow<SpeechModelState>

    /** Downloads or resumes the download, then loads the model. Does nothing while busy or ready. */
    fun download()
}

sealed interface SpeechModelState {
    data object Missing : SpeechModelState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : SpeechModelState
    data object Loading : SpeechModelState
    data object Ready : SpeechModelState

    /** [message] can be shown to the user. [SpeechModel.download] tries again. */
    data class Failed(val message: String) : SpeechModelState
}

/** Records one utterance at a time and transcribes it on the device. */
interface Dictation {
    val state: StateFlow<DictationState>

    /** Exactly one result per recording that is not cancelled. Buffered until collected. */
    val results: Flow<DictationResult>

    /** Needs the microphone permission and a ready [SpeechModel]. Ignored unless idle. */
    fun start()

    /** Stops recording and transcribes it. Ignored unless recording. */
    fun stop()

    /** Drops the current recording or transcription without a result. */
    fun cancel()
}

sealed interface DictationState {
    data object Idle : DictationState

    /** [level] is the input loudness from 0 to 1. */
    data class Recording(val level: Float) : DictationState
    data object Transcribing : DictationState
}

sealed interface DictationResult {
    data class Success(val transcript: Transcript) : DictationResult
    data object TooShort : DictationResult
    data object NoSpeech : DictationResult

    /** [message] can be shown to the user. */
    data class Failed(val message: String) : DictationResult
}
