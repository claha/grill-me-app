package com.claha.grillme.speech

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperDecoderTest {
    private val engine = BlockingEngine()
    private val decoder = WhisperDecoder(engine)
    private val pcm = ShortArray(10)

    @Test
    fun loadsOnceAndDecodes() = runBlocking {
        assertNull(decoder.decode(pcm))
        assertTrue(decoder.load(File("model")))
        assertTrue(decoder.load(File("model")))
        assertTrue(decoder.isLoaded)
        engine.release.countDown()
        assertEquals("héllo", decoder.decode(pcm))
        decoder.close()
        assertEquals(1, engine.events.count { it == "load" })
    }

    @Test
    fun cancellingAbortsTheRunningDecode() = runBlocking {
        decoder.load(File("model"))
        val decode = launch(Dispatchers.Default) { decoder.decode(pcm) }
        engine.awaitDecode()
        decode.cancelAndJoin()
        assertEquals(listOf("load", "decode", "abort", "decoded"), engine.eventsAfterClose())
    }

    @Test
    fun freesTheModelOnlyAfterTheDecode() = runBlocking {
        decoder.load(File("model"))
        val decode = async(Dispatchers.Default) { decoder.decode(pcm) }
        engine.awaitDecode()
        assertEquals(listOf("load", "decode", "abort", "decoded", "free"), engine.eventsAfterClose(close = true))
        assertNull(decode.await())
        assertFalse(decoder.isLoaded)
    }

    private fun BlockingEngine.eventsAfterClose(close: Boolean = false): List<String> {
        decoder.close()
        assertTrue(freed.await(5, TimeUnit.SECONDS))
        return if (close) events.toList() else events.filter { it != "free" }.distinct()
    }

    /** Decodes until aborted or released, like whisper.cpp. */
    private class BlockingEngine : WhisperEngine {
        val events = CopyOnWriteArrayList<String>()
        val release = CountDownLatch(1)
        val freed = CountDownLatch(1)
        private val decoding = CountDownLatch(1)
        @Volatile private var aborted = 0L

        fun awaitDecode() = assertTrue(decoding.await(5, TimeUnit.SECONDS))

        override fun load(file: File): Long {
            events += "load"
            return 1
        }

        override fun decode(handle: Long, pcm: ShortArray, job: Long): ByteArray? {
            events += "decode"
            decoding.countDown()
            while (aborted < job) {
                if (release.await(5, TimeUnit.MILLISECONDS)) return "héllo".encodeToByteArray()
            }
            events += "decoded"
            return null
        }

        override fun abort(job: Long) {
            events += "abort"
            aborted = job
        }

        override fun free(handle: Long) {
            events += "free"
            freed.countDown()
        }
    }
}
