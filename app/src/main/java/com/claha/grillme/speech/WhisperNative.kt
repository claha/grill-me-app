package com.claha.grillme.speech

import java.io.File

/** JNI surface of the vendored Hex whisper.cpp wrapper: app/src/main/cpp/whisperspeech.cpp. */
internal object WhisperNative {
    init {
        System.loadLibrary("whisperspeech")
    }

    external fun load(file: String): Long
    external fun free(handle: Long)
    external fun decode(
        handle: Long,
        small: Boolean,
        pcm: ShortArray,
        count: Int,
        threads: Int,
        language: String,
        translate: Boolean,
        prompt: String?,
        job: Long,
    ): ByteArray?

    external fun abort(job: Long)
    external fun threadPool(handle: Long, threads: Int, fastCores: Long): Boolean
}

/** whisper.cpp with the options the small English model needs. */
internal object NativeWhisperEngine : WhisperEngine {
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    override fun load(file: File): Long {
        val handle = WhisperNative.load(file.path)
        // Optional: without a pool, ggml starts new threads for every step.
        if (handle != 0L) WhisperNative.threadPool(handle, threads, fastCores())
        return handle
    }

    override fun decode(handle: Long, pcm: ShortArray, job: Long): ByteArray? = WhisperNative.decode(
        handle = handle,
        small = true,
        pcm = pcm,
        count = pcm.size,
        threads = threads,
        language = "en",
        translate = false,
        prompt = null,
        job = job,
    )

    override fun abort(job: Long) = WhisperNative.abort(job)

    override fun free(handle: Long) = WhisperNative.free(handle)

    /** A bit per core with at least half the top capacity, or 0 if all are alike or it is unknown. */
    private fun fastCores(): Long {
        val capacities = (0 until Runtime.getRuntime().availableProcessors()).map { core ->
            runCatching { File("/sys/devices/system/cpu/cpu$core/cpu_capacity").readText().trim().toInt() }
                .getOrNull() ?: return 0
        }
        val top = capacities.max()
        if (capacities.size > 64 || top <= 0 || capacities.all { it * 2 >= top }) return 0
        return capacities.foldIndexed(0L) { core, mask, it -> if (it * 2 >= top) mask or (1L shl core) else mask }
    }
}
