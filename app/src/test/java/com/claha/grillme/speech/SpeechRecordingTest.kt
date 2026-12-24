package com.claha.grillme.speech

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MS = SAMPLE_RATE / 1000

class SpeechRecordingTest {
    private val silence = ShortArray(BLOCK_SAMPLES)
    private val voice = ShortArray(BLOCK_SAMPLES) { 1000 }

    /** Each pair is a block and how many ms of it to add. */
    private fun record(vararg parts: Pair<ShortArray, Int>) = SpeechRecording().apply {
        for ((block, ms) in parts) repeat(ms / 40) { add(block, block.size) }
    }

    @Test
    fun keepsAudioAroundSpeech() {
        val pcm = record(silence to 2000, voice to 1000, silence to 2000).trimmed()

        assertEquals((300 + 1000 + 500) * MS, pcm.size)
        assertEquals(300 * MS, pcm.indexOfFirst { it != 0.toShort() })
        assertEquals(1300 * MS - 1, pcm.indexOfLast { it != 0.toShort() })
    }

    @Test
    fun keepsPausesInsideSpeech() {
        val pcm = record(voice to 400, silence to 4000, voice to 400).trimmed()

        assertEquals(4800 * MS, pcm.size)
    }

    @Test
    fun ignoresShortClicksAroundSpeech() {
        val pcm = record(voice to 40, silence to 2000, voice to 1000, silence to 2000, voice to 80).trimmed()

        assertEquals((300 + 1000 + 500) * MS, pcm.size)
    }

    @Test
    fun padsShortSpeechWithSilence() {
        val pcm = record(voice to 400).trimmed()

        assertEquals(1100 * MS, pcm.size)
        assertTrue(pcm.take(400 * MS).all { it == 1000.toShort() })
        assertTrue(pcm.drop(400 * MS).all { it == 0.toShort() })
    }

    @Test
    fun keepsEverythingWhenNothingIsVoiced() {
        val quiet = ShortArray(BLOCK_SAMPLES) { 30 }
        val recording = record(quiet to 3000)

        assertFalse(recording.hasSpeech)
        assertEquals(3000 * MS, recording.trimmed().size)
    }

    @Test
    fun needsAtLeast250Ms() {
        assertTrue(record(voice to 240).isTooShort)
        assertFalse(record(voice to 280).isTooShort)
        assertTrue(SpeechRecording().isTooShort)
    }

    @Test
    fun keepsLongRecordingsIntact() {
        val recording = SpeechRecording()
        val expected = ShortArray(25 * SAMPLE_RATE + 123) { (it % 20_000 + 1000).toShort() }
        // An odd block size, so blocks cross the chunk borders.
        for (from in expected.indices step 601) {
            val block = expected.copyOfRange(from, minOf(from + 601, expected.size))
            recording.add(block, block.size)
        }

        assertArrayEquals(expected, recording.trimmed())
    }

    @Test
    fun levelIsAlwaysBetweenZeroAndOne() {
        val recording = SpeechRecording()

        assertEquals(0f, inputLevel(recording.add(silence, silence.size)))
        assertEquals(0f, inputLevel(recording.add(silence, 0)))
        assertEquals(1f, inputLevel(recording.add(ShortArray(640) { Short.MIN_VALUE }, 640)))
        assertTrue(inputLevel(recording.add(voice, voice.size)) in 0.3f..0.5f)
    }
}
