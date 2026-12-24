// Adapted from anomalyco/hex (MIT): android/app/src/main/java/ly/anoma/hex/speech/MicCapture.kt
// Only the SpeechEdges / speechSpan silence-trimming rules.
package com.claha.grillme.speech

internal const val SAMPLE_RATE = 16_000

/** Voicing is judged per block of 40 ms. */
internal const val BLOCK_SAMPLES = SAMPLE_RATE * 40 / 1000

/** About -54 dBFS. Hex uses 0.004; this is lower for quiet phone microphones. */
internal const val VOICED_RMS = 0.002

private const val LEAD_SAMPLES = SAMPLE_RATE * 300 / 1000
private const val TAIL_SAMPLES = SAMPLE_RATE * 500 / 1000
private const val GAP_SAMPLES = SAMPLE_RATE * 300 / 1000
private const val MIN_VOICED_SAMPLES = SAMPLE_RATE * 100 / 1000

/** The samples to decode: a word's soft edges can be under the voiced test, so some audio around speech is kept. */
internal fun speechSpan(edges: SpeechEdges, count: Int): IntRange =
    if (!edges.found) 0 until count
    else maxOf(0, edges.first - LEAD_SAMPLES) until minOf(count, edges.last + TAIL_SAMPLES)

/** Finds where speech starts and ends in a recording, fed blocks in order. */
internal class SpeechEdges {
    var first = -1
        private set
    var last = 0
        private set
    val found get() = first >= 0

    // The current stretch: voiced blocks with only short gaps between them.
    private var start = -1
    private var end = 0
    private var voiced = 0

    fun block(at: Int, count: Int, isVoiced: Boolean) {
        if (!isVoiced) return
        if (start < 0 || at - end > GAP_SAMPLES) {
            start = at
            voiced = 0
        }
        voiced += count
        end = at + count
        if (voiced >= MIN_VOICED_SAMPLES) {
            if (first < 0) first = start
            last = end
        }
    }
}
