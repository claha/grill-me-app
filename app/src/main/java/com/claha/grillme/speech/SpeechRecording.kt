package com.claha.grillme.speech

import kotlin.math.log10
import kotlin.math.sqrt

private const val CHUNK_SAMPLES = SAMPLE_RATE * 10
private const val MIN_RECORDED_SAMPLES = SAMPLE_RATE / 4

/** Whisper needs a little more than one second of audio. */
private const val MIN_DECODED_SAMPLES = SAMPLE_RATE * 11 / 10

/** One recording in memory. Kept in chunks, so a long one is never copied while it grows. */
internal class SpeechRecording {
    private val chunks = mutableListOf<ShortArray>()
    private val edges = SpeechEdges()

    var samples = 0
        private set
    val isTooShort get() = samples < MIN_RECORDED_SAMPLES
    val hasSpeech get() = edges.found

    /** Adds one block and returns its loudness (RMS, 0 to 1). */
    fun add(block: ShortArray, count: Int): Double {
        if (count <= 0) return 0.0
        val rms = rms(block, count)
        edges.block(samples, count, isVoiced = rms > VOICED_RMS)
        var copied = 0
        while (copied < count) {
            val at = samples % CHUNK_SAMPLES
            if (at == 0) chunks += ShortArray(CHUNK_SAMPLES)
            val n = minOf(count - copied, CHUNK_SAMPLES - at)
            block.copyInto(chunks[samples / CHUNK_SAMPLES], at, copied, copied + n)
            copied += n
            samples += n
        }
        return rms
    }

    /** The audio to decode: trimmed to the speech, or everything if no speech was found, and padded with silence. */
    fun trimmed(): ShortArray {
        val span = speechSpan(edges, samples)
        val pcm = ShortArray(maxOf(span.last + 1 - span.first, MIN_DECODED_SAMPLES))
        var from = span.first
        while (from <= span.last) {
            val at = from % CHUNK_SAMPLES
            val n = minOf(span.last + 1 - from, CHUNK_SAMPLES - at)
            chunks[from / CHUNK_SAMPLES].copyInto(pcm, from - span.first, at, at + n)
            from += n
        }
        return pcm
    }
}

private fun rms(block: ShortArray, count: Int): Double {
    var energy = 0L
    for (i in 0 until count) energy += block[i].toLong() * block[i]
    return sqrt(energy.toDouble() / count) / 32768
}

/** Loudness as shown to the user: -50 dBFS and below is 0, full scale is 1. */
internal fun inputLevel(rms: Double): Float =
    ((20 * log10(rms.coerceAtLeast(1e-5)) + 50) / 50).toFloat().coerceIn(0f, 1f)
