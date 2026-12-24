package com.claha.grillme.speech

import com.claha.grillme.EventLog
import com.claha.grillme.speech.text.TranscriptCleanup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class MicDictation internal constructor(
    private val decoder: SpeechDecoder,
    private val microphone: Microphone,
    private val scope: CoroutineScope,
    private val log: EventLog,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Dictation {
    constructor(model: WhisperSpeechModel, scope: CoroutineScope, log: EventLog) :
        this(model.decoder, AndroidMicrophone, scope, log)

    /** One recording. It may only change [state] while it is [current]. */
    private class Session {
        @Volatile var isStopped = false
        var job: Job? = null
    }

    private val lock = Any()
    private var current: Session? = null
    private var lastJob: Job? = null

    private val mutableState = MutableStateFlow<DictationState>(DictationState.Idle)
    override val state: StateFlow<DictationState> = mutableState.asStateFlow()

    private val resultChannel = Channel<DictationResult>(Channel.UNLIMITED)
    override val results: Flow<DictationResult> = resultChannel.receiveAsFlow()

    override fun start() {
        synchronized(lock) {
            if (current != null) return
            val session = Session()
            current = session
            mutableState.value = DictationState.Recording(0f)
            val previous = lastJob
            val job = scope.launch(dispatcher) {
                previous?.join() // A cancelled recording may still hold the microphone.
                finish(session, run(session))
            }
            session.job = job
            lastJob = job
            // Only has an effect if the scope ended first.
            job.invokeOnCompletion { finish(session, null) }
        }
    }

    override fun stop() {
        synchronized(lock) { current?.let(::showTranscribing) }
    }

    override fun cancel() {
        val session = synchronized(lock) {
            val session = current ?: return
            current = null
            mutableState.value = DictationState.Idle
            session
        }
        log.add("Dictation: cancelled")
        session.job?.cancel()
    }

    private fun showTranscribing(session: Session) = synchronized(lock) {
        session.isStopped = true
        if (current === session) mutableState.value = DictationState.Transcribing
    }

    private fun showLevel(session: Session, level: Float) = synchronized(lock) {
        if (current === session && !session.isStopped) mutableState.value = DictationState.Recording(level)
    }

    private fun finish(session: Session, result: DictationResult?) = synchronized(lock) {
        if (current !== session) return
        current = null
        // Idle first, so whoever receives the result can start the next recording.
        mutableState.value = DictationState.Idle
        if (result != null) {
            log.add("Dictation: ${result.javaClass.simpleName}")
            resultChannel.trySend(result)
        }
    }

    private suspend fun run(session: Session): DictationResult = try {
        if (!decoder.isLoaded) {
            DictationResult.Failed("The speech model is not ready yet.")
        } else {
            val pcm = record(session)
            showTranscribing(session)
            if (pcm == null) DictationResult.TooShort else transcribe(pcm)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: MicrophoneException) {
        DictationResult.Failed(e.message)
    } catch (e: Throwable) { // Also too little memory for a long recording.
        log.add("Dictation: ${e.javaClass.simpleName}")
        DictationResult.Failed("Something went wrong with the recording. Please try again.")
    }

    /** Records until stopped and returns the audio to decode, or null if it is too short. */
    private suspend fun record(session: Session): ShortArray? {
        val recording = SpeechRecording()
        val isComplete = microphone.open().use { capture(it, recording, session) }
        log.add("Dictation: recorded ${recording.samples * 1000L / SAMPLE_RATE} ms")
        if (!isComplete) {
            log.add("Dictation: the microphone failed")
            // What was said before the failure is worth keeping.
            if (!recording.hasSpeech) throw MicrophoneException("The microphone stopped working. Please try again.")
        }
        return if (recording.isTooShort) null else recording.trimmed()
    }

    /** Returns false if the microphone failed. */
    private suspend fun capture(input: MicrophoneStream, recording: SpeechRecording, session: Session): Boolean {
        val block = ShortArray(BLOCK_SAMPLES)
        var filled = 0
        var silentMs = 0L
        var isComplete = true
        while (recording.samples < MAX_SAMPLES) {
            currentCoroutineContext().ensureActive()
            val isStopped = session.isStopped // Before reading, so audio that is already buffered is kept.
            val read = input.read(block, filled, block.size - filled)
            if (read > 0) {
                silentMs = 0
                filled += read
                if (filled == block.size) {
                    showLevel(session, inputLevel(recording.add(block, filled)))
                    filled = 0
                }
            } else if (read < 0 || silentMs >= STALLED_MS) {
                isComplete = false
                break
            } else if (isStopped) {
                break
            } else {
                delay(POLL_MS)
                silentMs += POLL_MS
            }
        }
        recording.add(block, filled)
        return isComplete
    }

    private suspend fun transcribe(pcm: ShortArray): DictationResult {
        val raw = decoder.decode(pcm)?.trim()
            ?: return DictationResult.Failed("The recording could not be transcribed. Please try again.")
        if (raw.none(Char::isLetterOrDigit)) return DictationResult.NoSpeech
        return DictationResult.Success(Transcript(raw, TranscriptCleanup.clean(raw)))
    }

    private companion object {
        const val POLL_MS = 20L

        /** A working microphone sends audio all the time, also in a quiet room. */
        const val STALLED_MS = 3_000L

        /** 30 minutes, about 60 MB. Longer recordings are transcribed up to here instead of running out of memory. */
        const val MAX_SAMPLES = SAMPLE_RATE * 60 * 30
    }
}
