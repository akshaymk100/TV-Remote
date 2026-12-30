package com.akshaymk100.tvremote.connection

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.akshaymk100.tvremote.protocol.RemoteSession
import kotlin.concurrent.thread

/** Records the microphone in the format and chunk size the TV expects. */
class VoiceRecorder(private val onChunk: (ByteArray) -> Unit) {
    private var record: AudioRecord? = null
    private var reader: Thread? = null

    /** Audio that didn't fill a chunk. Written by the reader before it ends. */
    private var rest = ByteArray(0)

    @Volatile
    private var isStopped = false

    /** Returns whether recording started. [onChunk] is called on another thread. */
    @SuppressLint("MissingPermission") // TVController asks for it first.
    fun start(): Boolean {
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(RemoteSession.VOICE_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, format)
        if (minimum <= 0) return false
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RemoteSession.VOICE_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, format, maxOf(minimum, RemoteSession.VOICE_CHUNK_SIZE),
            )
        } catch (_: IllegalArgumentException) {
            return false
        } catch (_: SecurityException) {
            return false
        }
        this.record = record
        if (record.state != AudioRecord.STATE_INITIALIZED) return false
        try {
            record.startRecording()
        } catch (_: IllegalStateException) {
            return false
        }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return false
        reader = thread(name = "voice") { read(record) }
        return true
    }

    /** Stops recording and returns the audio that had not filled a chunk yet. */
    fun stop(): ByteArray {
        isStopped = true
        reader?.join(300) // Reads are 50 ms long.
        record?.release()
        record = null
        return rest
    }

    private fun read(record: AudioRecord) {
        val chunk = ByteArray(RemoteSession.VOICE_CHUNK_SIZE)
        var filled = 0
        while (!isStopped) {
            val count = record.read(chunk, filled, minOf(READ_SIZE, chunk.size - filled))
            if (count <= 0) break
            filled += count
            if (filled == chunk.size) {
                onChunk(chunk.copyOf())
                filled = 0
            }
        }
        rest = chunk.copyOf(filled)
    }

    private companion object {
        /** 50 ms of audio. */
        const val READ_SIZE = RemoteSession.VOICE_SAMPLE_RATE * 2 / 20
    }
}
