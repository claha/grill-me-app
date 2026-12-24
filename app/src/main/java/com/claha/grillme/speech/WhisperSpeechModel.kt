package com.claha.grillme.speech

import android.content.Context
import com.claha.grillme.EventLog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The whisper.cpp model. Create one per process and share it. It is loaded at once if it is already downloaded,
 * and freed when [scope] ends.
 */
class WhisperSpeechModel internal constructor(
    private val model: ModelFile,
    internal val decoder: WhisperDecoder,
    private val scope: CoroutineScope,
    private val log: EventLog,
) : SpeechModel {
    constructor(context: Context, scope: CoroutineScope, log: EventLog) : this(
        ModelFile(File(context.noBackupFilesDir, "speech")),
        WhisperDecoder(NativeWhisperEngine),
        scope,
        log,
    )

    private val mutableState = MutableStateFlow(
        if (model.file.exists()) SpeechModelState.Loading else SpeechModelState.Missing,
    )
    override val state: StateFlow<SpeechModelState> = mutableState.asStateFlow()

    init {
        scope.coroutineContext[Job]?.invokeOnCompletion { decoder.close() }
        if (state.value == SpeechModelState.Loading) launchReportingFailure { verifyAndLoad() }
    }

    override fun download() {
        val before = state.value
        if (before !is SpeechModelState.Missing && before !is SpeechModelState.Failed) return
        // A good file that failed to load is not downloaded again.
        val hasFile = model.file.exists()
        val next =
            if (hasFile) SpeechModelState.Loading
            else SpeechModelState.Downloading(model.partialBytes, model.totalBytes)
        if (!mutableState.compareAndSet(before, next)) return
        launchReportingFailure {
            if (!hasFile) {
                log.add("Speech model: downloading from byte ${model.partialBytes}")
                model.download { mutableState.value = SpeechModelState.Downloading(it, model.totalBytes) }
                mutableState.value = SpeechModelState.Loading
            }
            verifyAndLoad()
        }
    }

    private suspend fun verifyAndLoad() {
        if (!model.verify()) {
            fail("The speech model file was damaged and has been removed. Please download it again.")
            return
        }
        log.add("Speech model: verified, loading")
        val loaded = try {
            decoder.load(model.file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // Also a missing native library or too little memory.
            log.add("Speech model: ${e.javaClass.simpleName}")
            false
        }
        if (loaded) {
            log.add("Speech model: ready")
            mutableState.value = SpeechModelState.Ready
        } else {
            fail("The speech model could not be started. Close other apps and try again.")
        }
    }

    private fun launchReportingFailure(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ModelDownloadException) {
                e.cause?.let { log.add("Speech model: ${it.javaClass.simpleName}") }
                fail(e.message)
            } catch (e: Exception) {
                log.add("Speech model: ${e.javaClass.simpleName}")
                fail("Something went wrong with the speech model. Please try again.")
            }
        }
    }

    private fun fail(message: String) {
        log.add("Speech model: $message")
        mutableState.value = SpeechModelState.Failed(message)
    }
}
