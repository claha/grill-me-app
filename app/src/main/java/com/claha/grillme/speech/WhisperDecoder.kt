package com.claha.grillme.speech

import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** The native calls. All but [abort] are made from one thread. */
internal interface WhisperEngine {
    /** Returns a handle, or 0 on failure. */
    fun load(file: File): Long

    /** Returns UTF-8 text, or null if the decode failed or was aborted. */
    fun decode(handle: Long, pcm: ShortArray, job: Long): ByteArray?

    /** Ends the decode of [job] and of all jobs with a lower number. */
    fun abort(job: Long)
    fun free(handle: Long)
}

internal interface SpeechDecoder {
    val isLoaded: Boolean

    /** Returns the text, which may be blank, or null on failure. Cancelling aborts the native decode. */
    suspend fun decode(pcm: ShortArray): String?
}

/** Owns the native model. Its single thread keeps loading, decoding and freeing from ever overlapping. */
internal class WhisperDecoder(
    private val engine: WhisperEngine,
    private val thread: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "whisper").apply { isDaemon = true }
    },
) : SpeechDecoder {
    @Volatile private var handle = 0L
    @Volatile private var lastJob = 0L

    override val isLoaded get() = handle != 0L

    suspend fun load(file: File): Boolean = onThread {
        if (handle == 0L) handle = engine.load(file)
        handle != 0L
    }

    override suspend fun decode(pcm: ShortArray): String? {
        val job = jobs.incrementAndGet()
        lastJob = job
        return onThread(onCancel = { engine.abort(job) }) {
            if (handle == 0L) null else engine.decode(handle, pcm, job)?.decodeToString()
        }
    }

    /** Aborts a running decode and frees the model after it has ended. */
    fun close() {
        if (thread.isShutdown) return
        thread.execute {
            val model = handle
            // Cleared first, so that [isLoaded] is never true for a model that is gone.
            handle = 0L
            if (model != 0L) engine.free(model)
        }
        thread.shutdown()
        if (lastJob != 0L) engine.abort(lastJob)
    }

    /** On cancellation this returns at once, while [block] finishes on its thread. */
    private suspend fun <T> onThread(onCancel: () -> Unit = {}, block: () -> T): T =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { onCancel() }
            try {
                thread.execute { if (continuation.isActive) continuation.resumeWith(runCatching(block)) }
            } catch (e: RejectedExecutionException) {
                continuation.resumeWithException(e)
            }
        }

    private companion object {
        /** Shared, because the native abort mark is one per process. */
        val jobs = AtomicLong()
    }
}
