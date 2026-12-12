package com.example.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.math.sqrt

data class AudioFrame(
    val samples: FloatArray,
    val rmsLevel: Float,
)

class OfflineMicRecorder(private val context: Context) {

    companion object {
        const val SAMPLE_RATE_HZ = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        // 512 samples = 32 ms window, matching Silero VAD 16 kHz window size
        const val CHUNK_SAMPLES = 512
    }

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    fun streamAudio(): Flow<AudioFrame> = flow {
        check(hasRecordPermission()) { "RECORD_AUDIO permission not granted" }

        val minBufBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            CHANNEL_CONFIG,
            AUDIO_FORMAT
        ).coerceAtLeast(CHUNK_SAMPLES * 2 * 4)

        val audioRecord = createAudioRecord(minBufBytes)
            ?: error("Unable to initialize AudioRecord at 16 kHz mono")

        val shortBuffer = ShortArray(CHUNK_SAMPLES)
        try {
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                error("AudioRecord failed to enter RECORDSTATE_RECORDING")
            }

            while (currentCoroutineContext().isActive) {
                val readCount = audioRecord.read(shortBuffer, 0, CHUNK_SAMPLES)
                if (readCount > 0) {
                    val floats = FloatArray(readCount)
                    var sumSquares = 0.0
                    for (i in 0 until readCount) {
                        val normalized = shortBuffer[i] / 32768.0f
                        floats[i] = normalized
                        sumSquares += normalized * normalized
                    }
                    val rms = sqrt(sumSquares / readCount).toFloat().coerceIn(0f, 1f)
                    emit(AudioFrame(samples = floats, rmsLevel = rms))
                } else if (readCount < 0) {
                    error("AudioRecord read error code: $readCount")
                }
            }
        } finally {
            runCatching {
                if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop()
                }
            }
            runCatching { audioRecord.release() }
        }
    }.flowOn(Dispatchers.IO)

    @Suppress("MissingPermission")
    private fun createAudioRecord(bufferSizeBytes: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val record = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE_HZ,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    bufferSizeBytes
                )
            }.getOrNull()
            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) {
                return record
            }
            record?.release()
        }
        return null
    }
}
