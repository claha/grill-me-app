package com.claha.grillme.speech

import com.claha.grillme.EventLog
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WhisperSpeechModelTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val engine = FakeEngine()
    private val content = Random(1).nextBytes(3_000_000)
    private val file get() = File(folder.root, "model.bin")
    private val part get() = File(folder.root, "model.bin.part")
    private var freeBytes = Long.MAX_VALUE

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun model(): WhisperSpeechModel {
        val sha256 = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
        val source = ModelSource(server.url("/model.bin").toString(), content.size.toLong(), sha256)
        return WhisperSpeechModel(
            ModelFile(folder.root, source, freeBytes = { freeBytes }),
            WhisperDecoder(engine),
            scope,
            EventLog(),
        )
    }

    /** Waits until the model is not busy. */
    private fun WhisperSpeechModel.settled(): SpeechModelState = runBlocking {
        withTimeout(10_000) {
            state.first { it !is SpeechModelState.Downloading && it !is SpeechModelState.Loading }
        }
    }

    private fun WhisperSpeechModel.assertFails(vararg words: String) {
        val message = (settled() as SpeechModelState.Failed).message
        for (word in words) assertTrue("\"$message\" should contain \"$word\"", word in message)
    }

    private fun body(from: Int = 0, to: Int = content.size) = Buffer().write(content, from, to - from)

    private fun partial(from: Int) = MockResponse().setResponseCode(206).setBody(body(from))
        .setHeader("Content-Range", "bytes $from-${content.size - 1}/${content.size}")

    @Test
    fun loadsAnExistingFile() {
        file.writeBytes(content)
        assertEquals(SpeechModelState.Ready, model().settled())
        assertEquals(1, engine.loads)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun downloadsVerifiesAndLoads() {
        server.enqueue(MockResponse().setBody(body()))
        val model = model()
        assertEquals(SpeechModelState.Missing, model.state.value)

        model.download()
        model.download()

        assertEquals(SpeechModelState.Ready, model.settled())
        assertArrayEquals(content, file.readBytes())
        assertFalse(part.exists())
        assertEquals(1, server.requestCount)
        assertNull(server.takeRequest().getHeader("Range"))
    }

    @Test
    fun resumesAfterAnInterruptedDownload() {
        server.enqueue(MockResponse().setBody(body()).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val model = model()
        model.download()
        model.assertFails("interrupted", "try again")
        val saved = part.length().toInt()
        assertTrue(saved in 1 until content.size)

        server.enqueue(partial(saved))
        model.download()

        assertEquals(SpeechModelState.Ready, model.settled())
        assertArrayEquals(content, file.readBytes())
        server.takeRequest()
        assertEquals("bytes=$saved-", server.takeRequest().getHeader("Range"))
    }

    @Test
    fun startsOverWhenTheServerIgnoresTheRange() {
        part.writeBytes(ByteArray(1000))
        server.enqueue(MockResponse().setBody(body()))
        val model = model()
        model.download()
        assertEquals(SpeechModelState.Ready, model.settled())
        assertEquals("bytes=1000-", server.takeRequest().getHeader("Range"))
    }

    @Test
    fun startsOverWhenTheServerRejectsOrMovesTheRange() {
        for (answer in listOf(MockResponse().setResponseCode(416), partial(500))) {
            file.delete()
            part.writeBytes(ByteArray(1000))
            server.enqueue(answer)
            server.enqueue(MockResponse().setBody(body()))
            val model = model()
            model.download()
            assertEquals(SpeechModelState.Ready, model.settled())
            server.takeRequest()
            assertNull(server.takeRequest().getHeader("Range"))
        }
    }

    @Test
    fun finishesACompletePartialFileWithoutTheNetwork() {
        part.writeBytes(content)
        val model = model()
        model.download()
        assertEquals(SpeechModelState.Ready, model.settled())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun deletesACorruptDownloadAndCanTryAgain() {
        part.writeBytes(ByteArray(1000))
        server.enqueue(partial(1000))
        val model = model()
        model.download()
        model.assertFails("damaged", "download it again")
        assertFalse(file.exists() || part.exists())
        assertEquals(0, engine.loads)

        server.enqueue(MockResponse().setBody(body()))
        model.download()
        assertEquals(SpeechModelState.Ready, model.settled())
    }

    @Test
    fun deletesACorruptExistingFile() {
        file.writeBytes(content.copyOf().also { it[5]++ })
        model().assertFails("damaged")
        assertFalse(file.exists())
        assertEquals(0, engine.loads)
    }

    @Test
    fun checksFreeSpaceForWhatIsMissing() {
        freeBytes = 22_000_000
        val model = model()
        model.download()
        model.assertFails("Not enough free storage", "24 MB", "22 MB")
        assertEquals(0, server.requestCount)

        part.writeBytes(content.copyOf(2_000_000))
        server.enqueue(partial(2_000_000))
        model.download()
        assertEquals(SpeechModelState.Ready, model.settled())
    }

    @Test
    fun explainsServerProblems() {
        val model = model()
        server.enqueue(MockResponse().setResponseCode(503))
        model.download()
        model.assertFails("HTTP 503")

        server.enqueue(MockResponse().setBody("<html>Log in to the Wi-Fi</html>"))
        model.download()
        model.assertFails("wrong file")
        assertFalse(file.exists() || part.exists())
    }

    @Test
    fun doesNotLoopOrDownloadAgainWhenAGoodFileFailsToLoad() {
        engine.handle = 0
        file.writeBytes(content)
        val model = model()
        model.assertFails("could not be started")
        assertEquals(1, engine.loads)
        assertTrue(file.exists())

        engine.failure = UnsatisfiedLinkError()
        model.download()
        model.assertFails("could not be started")
        assertEquals(2, engine.loads)

        engine.failure = null
        engine.handle = 1
        model.download()
        assertEquals(SpeechModelState.Ready, model.settled())
        assertEquals(0, server.requestCount)
    }

    private class FakeEngine : WhisperEngine {
        @Volatile var handle = 1L
        @Volatile var failure: Throwable? = null
        @Volatile var loads = 0

        override fun load(file: File): Long {
            loads++
            failure?.let { throw it }
            return handle
        }

        override fun decode(handle: Long, pcm: ShortArray, job: Long): ByteArray? = null
        override fun abort(job: Long) = Unit
        override fun free(handle: Long) = Unit
    }
}
