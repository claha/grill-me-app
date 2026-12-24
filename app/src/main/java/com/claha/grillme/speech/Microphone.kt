package com.claha.grillme.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder.AudioSource
import java.io.Closeable
import java.io.IOException

/** Source of 16 kHz mono PCM16 audio. */
internal fun interface Microphone {
    /** Starts recording. Throws [MicrophoneException] if that is not possible. */
    fun open(): MicrophoneStream
}

internal interface MicrophoneStream : Closeable {
    /** Reads what is available now without waiting. Returns the sample count, or a negative number on failure. */
    fun read(buffer: ShortArray, offset: Int, size: Int): Int
}

/** [message] can be shown to the user. */
internal class MicrophoneException(override val message: String, cause: Throwable? = null) : IOException(message, cause)

internal object AndroidMicrophone : Microphone {
    private const val BUFFER_BYTES = SAMPLE_RATE * 2 * 2 // Two seconds.

    override fun open(): MicrophoneStream {
        var failure: Exception? = null
        for (source in listOf(AudioSource.VOICE_RECOGNITION, AudioSource.MIC)) {
            try {
                start(source)?.let { return AudioRecordStream(it) }
            } catch (e: SecurityException) {
                throw MicrophoneException("Grill Me needs permission to use the microphone.", e)
            } catch (e: RuntimeException) {
                failure = e
            }
        }
        throw MicrophoneException("Could not open the microphone. Another app may be using it.", failure)
    }

    // The screen asks for the permission; a missing one is handled as a SecurityException above.
    @SuppressLint("MissingPermission")
    private fun start(source: Int): AudioRecord? {
        val minBytes =
            AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBytes, BUFFER_BYTES))
            .build()
        var started = false
        try {
            if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                recorder.startRecording()
                started = recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING
            }
        } finally {
            if (!started) recorder.release()
        }
        return recorder.takeIf { started }
    }

    private class AudioRecordStream(private val recorder: AudioRecord) : MicrophoneStream {
        override fun read(buffer: ShortArray, offset: Int, size: Int): Int =
            recorder.read(buffer, offset, size, AudioRecord.READ_NON_BLOCKING)

        override fun close() {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }
}
