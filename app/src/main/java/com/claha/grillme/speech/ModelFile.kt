package com.claha.grillme.speech

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** What to download, and how to recognise it. */
internal data class ModelSource(val url: String, val bytes: Long, val sha256: String) {
    val fileName get() = url.substringAfterLast('/')

    companion object {
        val SmallEnglish = ModelSource(
            url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/" +
                "5359861c739e955e79d9a303bcbc70fb988958b1/ggml-small-q5_1.bin",
            bytes = 190_085_487,
            sha256 = "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
        )
    }
}

/** [message] can be shown to the user. */
internal class ModelDownloadException(override val message: String, cause: Throwable? = null) :
    IOException(message, cause)

/** The model file in [directory]: a resumable download and a check of the result. */
internal class ModelFile(
    private val directory: File,
    private val source: ModelSource = ModelSource.SmallEnglish,
    private val client: OkHttpClient = defaultClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val freeBytes: (File) -> Long = File::getUsableSpace,
) {
    /** Complete, but only safe to use after [verify]. */
    val file = File(directory, source.fileName)
    private val part = File(directory, source.fileName + ".part")

    val totalBytes get() = source.bytes
    val partialBytes get() = part.length().coerceAtMost(source.bytes)

    /** Whether [file] is exactly the pinned model. Deletes it if not. */
    suspend fun verify(): Boolean = withContext(io) {
        val isGood = file.length() == source.bytes && sha256(file) == source.sha256
        if (!isGood) file.delete()
        isGood
    }

    /** Downloads [file], continuing a partial download. Throws [ModelDownloadException] on failure. */
    suspend fun download(onProgress: (Long) -> Unit) = withContext(io) {
        directory.mkdirs()
        if (part.length() > source.bytes) part.delete()
        checkSpace(source.bytes - part.length())
        if (part.length() < source.bytes) fetch(onProgress)
        file.delete()
        if (!part.renameTo(file)) throw ModelDownloadException(SAVE_FAILED)
    }

    private fun checkSpace(missing: Long) {
        val free = freeBytes(directory)
        val needed = missing + SPARE_BYTES
        if (free < needed) {
            throw ModelDownloadException(
                "Not enough free storage. The speech model needs ${needed / MB + 1} MB, but only ${free / MB} MB is free.",
            )
        }
    }

    private suspend fun fetch(onProgress: (Long) -> Unit) {
        val offset = part.length()
        val request = Request.Builder().url(source.url).header("Accept-Encoding", "identity")
        if (offset > 0) request.header("Range", "bytes=$offset-")
        val restart = request(request.build()) { response ->
            val resumes = response.code == 206 && response.header("Content-Range")?.startsWith("bytes $offset-") == true
            when {
                resumes -> save(response, offset, onProgress)
                response.code == 200 -> save(response, 0, onProgress)
                offset > 0 && (response.code == 206 || response.code == 416) -> return@request true
                else -> throw ModelDownloadException(
                    "The download server answered with an error (HTTP ${response.code}). Please try again later.",
                )
            }
            false
        }
        if (restart) {
            // The server cannot continue from here. Without a partial file, no range is asked for.
            if (!part.delete()) throw ModelDownloadException(SAVE_FAILED)
            fetch(onProgress)
        }
    }

    /** Runs a blocking request that ends as soon as the coroutine is cancelled. */
    private suspend fun <T> request(request: Request, block: suspend (Response) -> T): T = coroutineScope {
        val call = client.newCall(request)
        val canceller = launch(Dispatchers.Unconfined) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            call.execute().use { block(it) }
        } catch (e: ModelDownloadException) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            throw ModelDownloadException(INTERRUPTED, e)
        } finally {
            canceller.cancel()
        }
    }

    private suspend fun save(response: Response, offset: Long, onProgress: (Long) -> Unit) {
        val body = response.body ?: throw ModelDownloadException(INTERRUPTED)
        // For example the login page of a public Wi-Fi network.
        if (body.contentLength() !in setOf(-1L, source.bytes - offset)) throw ModelDownloadException(WRONG_FILE)
        var saved = offset
        var reported = offset
        val buffer = ByteArray(BUFFER_BYTES)
        val input = body.byteStream()
        openPart(append = offset > 0).use { output ->
            onProgress(saved)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                if (saved + read > source.bytes) {
                    part.delete()
                    throw ModelDownloadException(WRONG_FILE)
                }
                try {
                    output.write(buffer, 0, read)
                } catch (e: IOException) {
                    throw ModelDownloadException(SAVE_FAILED, e)
                }
                saved += read
                if (saved - reported >= MB) {
                    reported = saved
                    onProgress(saved)
                }
            }
        }
        if (saved < source.bytes) throw ModelDownloadException(INTERRUPTED)
        onProgress(saved)
    }

    private fun openPart(append: Boolean) = try {
        FileOutputStream(part, append)
    } catch (e: IOException) {
        throw ModelDownloadException(SAVE_FAILED, e)
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        file.inputStream().use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MB = 1_000_000L
        const val SPARE_BYTES = 20 * MB
        const val BUFFER_BYTES = 256 * 1024

        const val INTERRUPTED =
            "The download was interrupted. Check your internet connection and try again. It continues where it stopped."
        const val WRONG_FILE = "The download server sent the wrong file. Check your internet connection and try again."
        const val SAVE_FAILED = "The speech model could not be saved. Check your free storage and try again."

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
