package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

class AudioPlayer {

    companion object {
        const val TTS_SAMPLE_RATE_HZ = 24000
        private const val CHUNK_SIZE_SAMPLES = 1024
    }

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackLevel = MutableStateFlow(0f)
    val playbackLevel: StateFlow<Float> = _playbackLevel.asStateFlow()

    private val trackLock = Any()
    private var activeTrack: AudioTrack? = null
    private val stopRequested = AtomicBoolean(false)

    suspend fun playMonoFloatPcm(
        samples: FloatArray,
        sampleRateHz: Int = TTS_SAMPLE_RATE_HZ,
    ) = withContext(Dispatchers.IO) {
        if (samples.isEmpty()) return@withContext
        stop()
        stopRequested.set(false)

        val pcm16 = floatToPcm16(samples)
        val minBytes = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_SIZE_SAMPLES * 2)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        synchronized(trackLock) {
            activeTrack = track
        }

        try {
            _isPlaying.value = true
            track.play()

            var offset = 0
            while (offset < pcm16.size && currentCoroutineContext().isActive && !stopRequested.get()) {
                val count = minOf(CHUNK_SIZE_SAMPLES, pcm16.size - offset)
                _playbackLevel.value = computeShortRms(pcm16, offset, count)
                val written = track.write(pcm16, offset, count, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
        } finally {
            _playbackLevel.value = 0f
            _isPlaying.value = false
            synchronized(trackLock) {
                if (activeTrack === track) {
                    activeTrack = null
                }
            }
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
                track.stop()
            }
            runCatching { track.release() }
        }
    }

    fun stop() {
        stopRequested.set(true)
        synchronized(trackLock) {
            activeTrack?.let { track ->
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                }
            }
        }
        _playbackLevel.value = 0f
        _isPlaying.value = false
    }

    fun release() {
        stop()
    }

    fun floatToPcm16(samples: FloatArray): ShortArray {
        val output = ShortArray(samples.size)
        for (i in samples.indices) {
            val clamped = samples[i].coerceIn(-1.0f, 1.0f)
            output[i] = (clamped * 32767.0f).toInt().toShort()
        }
        return output
    }

    private fun computeShortRms(buffer: ShortArray, offset: Int, count: Int): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in offset until offset + count) {
            val norm = buffer[i] / 32768.0
            sumSq += norm * norm
        }
        return sqrt(sumSq / count).toFloat().coerceIn(0f, 1f)
    }
}
