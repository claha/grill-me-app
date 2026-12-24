package com.claha.grillme.speech

import com.claha.grillme.EventLog
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MicDictationTest {
    private val log = EventLog()
    private val microphone = FakeMicrophone()
    private val decoder = FakeDecoder()

    private inner class Fixture(private val test: TestScope) {
        val dictation =
            MicDictation(decoder, microphone, test.backgroundScope, log, StandardTestDispatcher(test.testScheduler))
        val results = mutableListOf<DictationResult>()

        init {
            microphone.now = { test.testScheduler.currentTime }
            test.backgroundScope.launch { dictation.results.toList(results) }
        }

        fun wait(ms: Int) = test.advanceTimeBy(ms.milliseconds)
        fun settle() = test.runCurrent()

        fun record(ms: Int) {
            dictation.start()
            wait(ms)
            dictation.stop()
            wait(100)
        }

        fun assertIdleWith(vararg expected: DictationResult) {
            assertEquals(DictationState.Idle, dictation.state.value)
            assertEquals(expected.toList(), results)
            assertEquals(microphone.opened, microphone.closed)
        }
    }

    private fun dictationTest(block: suspend Fixture.() -> Unit) = runTest { Fixture(this).block() }

    @Test
    fun transcribesOnceAfterStop() = dictationTest {
        decoder.text = " Um, I painted the wall. "
        dictation.start()
        assertEquals(DictationState.Recording(0f), dictation.state.value)
        wait(2000)
        assertTrue((dictation.state.value as DictationState.Recording).level > 0f)
        assertEquals(0, decoder.calls)

        dictation.stop()
        assertEquals(DictationState.Transcribing, dictation.state.value)
        wait(100)

        assertIdleWith(DictationResult.Success(Transcript("Um, I painted the wall.", "I painted the wall.")))
        assertEquals(1, decoder.calls)
        assertTrue(decoder.samples in 1900 * 16..2100 * 16)
        assertFalse(log.events.value.any { "wall" in it })
    }

    @Test
    fun rejectsTooShortRecordings() = dictationTest {
        record(100)
        assertIdleWith(DictationResult.TooShort)
        assertEquals(0, decoder.calls)
    }

    @Test
    fun stopRightAfterStartGivesOneResult() = dictationTest {
        dictation.start()
        dictation.stop()
        dictation.stop()
        wait(100)
        assertIdleWith(DictationResult.TooShort)
    }

    @Test
    fun reportsNoSpeechForEmptyText() = dictationTest {
        decoder.text = " ... "
        record(1000)
        assertIdleWith(DictationResult.NoSpeech)
    }

    @Test
    fun decodesQuietAudioInsteadOfDroppingIt() = dictationTest {
        microphone.sample = 0
        decoder.text = "Quiet"
        record(2000)
        assertEquals(listOf(DictationResult.Success(Transcript("Quiet", "Quiet."))), results)
        assertTrue(decoder.samples >= 1900 * 16)
    }

    @Test
    fun reportsFailedDecodes() = dictationTest {
        decoder.text = null
        record(1000)
        assertEquals(DictationState.Idle, dictation.state.value)
        assertTrue(results.single() is DictationResult.Failed)

        decoder.failure = OutOfMemoryError()
        record(1000)
        assertEquals(DictationState.Idle, dictation.state.value)
        assertTrue(results.last() is DictationResult.Failed)
        assertEquals(2, results.size)
    }

    @Test
    fun failsWithoutAModelOrMicrophone() = dictationTest {
        decoder.isLoaded = false
        dictation.start()
        settle()
        assertIdleWith(DictationResult.Failed("The speech model is not ready yet."))

        decoder.isLoaded = true
        microphone.openFailure = MicrophoneException("No microphone")
        dictation.start()
        settle()
        assertEquals(DictationResult.Failed("No microphone"), results.last())
        assertEquals(DictationState.Idle, dictation.state.value)
    }

    @Test
    fun keepsSpeechWhenTheMicrophoneFails() = dictationTest {
        microphone.failsAtMs = 2000
        dictation.start()
        wait(2100)
        assertIdleWith(DictationResult.Success(Transcript("Hello.", "Hello.")))
    }

    @Test
    fun failsWhenTheMicrophoneFailsBeforeSpeech() = dictationTest {
        microphone.failsAtMs = 40
        dictation.start()
        wait(200)
        assertIdleWith(DictationResult.Failed("The microphone stopped working. Please try again."))
    }

    @Test
    fun failsWhenTheMicrophoneSendsNothing() = dictationTest {
        microphone.isStalled = true
        dictation.start()
        wait(5000)
        assertIdleWith(DictationResult.Failed("The microphone stopped working. Please try again."))
    }

    @Test
    fun cancelDropsTheRecording() = dictationTest {
        dictation.start()
        wait(1000)
        dictation.cancel()
        assertEquals(DictationState.Idle, dictation.state.value)
        wait(100)
        assertIdleWith()
        assertEquals(0, decoder.calls)
    }

    @Test
    fun cancelAbortsTheDecode() = dictationTest {
        decoder.gate = CompletableDeferred()
        record(1000)
        assertEquals(DictationState.Transcribing, dictation.state.value)

        dictation.cancel()
        settle()
        assertTrue(decoder.wasCancelled)
        assertIdleWith()

        decoder.gate = null
        record(1000)
        assertIdleWith(DictationResult.Success(Transcript("Hello.", "Hello.")))
    }

    @Test
    fun restartsAfterCancelWithOneMicrophoneAtATime() = dictationTest {
        repeat(5) {
            dictation.start()
            wait(30)
            dictation.cancel()
        }
        record(1000)
        assertIdleWith(DictationResult.Success(Transcript("Hello.", "Hello.")))
        assertEquals(1, microphone.mostOpen)
    }

    @Test
    fun ignoresCallsInTheWrongState() = dictationTest {
        dictation.stop()
        dictation.cancel()
        dictation.start()
        dictation.start()
        wait(1000)
        dictation.stop()
        dictation.start()
        wait(100)
        assertEquals(1, results.size)
        assertEquals(1, microphone.opened)
    }

    @Test
    fun transcribesVeryLongRecordingsUpToTheLimit() = dictationTest {
        dictation.start()
        wait(31.minutes.inWholeMilliseconds.toInt())
        assertIdleWith(DictationResult.Success(Transcript("Hello.", "Hello.")))
        assertEquals(30 * 60 * SAMPLE_RATE, decoder.samples)
    }

    @Test
    fun returnsToIdleWhenTheScopeEnds() = runTest {
        val scope = TestScope(testScheduler)
        val dictation = MicDictation(decoder, microphone, scope, log, StandardTestDispatcher(testScheduler))
        microphone.now = { testScheduler.currentTime }
        dictation.start()
        advanceTimeBy(100.milliseconds)
        scope.cancel()
        runCurrent()
        assertEquals(DictationState.Idle, dictation.state.value)
        assertEquals(1, microphone.closed)
    }
}

/** Sends audio at the speed of the test clock. */
private class FakeMicrophone : Microphone {
    var now: () -> Long = { 0 }
    var sample: Short = 1000
    var failsAtMs = Int.MAX_VALUE
    var isStalled = false
    var openFailure: MicrophoneException? = null
    var opened = 0
    var closed = 0
    var mostOpen = 0

    override fun open(): MicrophoneStream {
        openFailure?.let { throw it }
        opened++
        mostOpen = maxOf(mostOpen, opened - closed)
        val openedAt = now()
        var sent = 0
        return object : MicrophoneStream {
            override fun read(buffer: ShortArray, offset: Int, size: Int): Int {
                val ms = now() - openedAt
                if (ms >= failsAtMs) return -1
                if (isStalled) return 0
                val count = minOf(size.toLong(), ms * SAMPLE_RATE / 1000 - sent).toInt()
                buffer.fill(sample, offset, offset + count)
                sent += count
                return count
            }

            override fun close() {
                closed++
            }
        }
    }
}

private class FakeDecoder : SpeechDecoder {
    override var isLoaded = true
    var text: String? = "Hello."
    var failure: Throwable? = null
    var gate: CompletableDeferred<Unit>? = null
    var calls = 0
    var samples = 0
    var wasCancelled = false

    override suspend fun decode(pcm: ShortArray): String? {
        calls++
        samples = pcm.size
        failure?.let { throw it }
        if (gate != null) {
            try {
                awaitCancellation()
            } finally {
                wasCancelled = true
            }
        }
        return text
    }
}
