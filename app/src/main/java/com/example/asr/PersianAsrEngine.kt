package com.example.asr

import com.example.audio.OfflineMicRecorder
import com.example.memory.MemoryManager
import com.example.model.OfflineModelStore
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.SherpaNativeBridge
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed class AsrInitState {
    data object Ready : AsrInitState()
    data class Unavailable(val reasonFa: String, val technicalDetail: String) : AsrInitState()
}

data class AsrStreamingUpdate(
    val partialText: String,
    val finalUtterance: String? = null,
    val isSpeechActive: Boolean = false,
)

class PersianAsrEngine(
    private val modelStore: OfflineModelStore,
    private val memoryManager: MemoryManager,
) {

    companion object {
        const val SAMPLE_RATE_HZ = OfflineMicRecorder.SAMPLE_RATE_HZ
        const val SHENAVA_MODEL_TYPE = "nemo_ctc"
        const val VAD_WINDOW_SIZE = 512
        // Cap single-utterance capture buffer at 18 seconds (~1.15 MB FloatArray) for low-RAM Android 6+ phones
        private const val MAX_BUFFER_SAMPLES = SAMPLE_RATE_HZ * 18
    }

    private val engineMutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null
    private val capturedSamples = ArrayList<Float>(SAMPLE_RATE_HZ * 4)

    suspend fun initialize(): AsrInitState = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            if (recognizer != null && vad != null) {
                return@withContext AsrInitState.Ready
            }

            if (!SherpaNativeBridge.ensureLoaded()) {
                return@withContext AsrInitState.Unavailable(
                    reasonFa = "کتابخانه بومی Sherpa-ONNX در بسته برنامه یافت نشد.",
                    technicalDetail = SherpaNativeBridge.lastError ?: "libsherpa-onnx-jni.so missing"
                )
            }

            val modelFile = modelStore.getModelFile("shenava-fa/model.onnx")
            val tokensFile = modelStore.getModelFile("shenava-fa/tokens.txt")
            val vadFile = modelStore.getModelFile("vad/silero_vad.onnx")

            val missing = listOf(modelFile, tokensFile, vadFile)
                .filter { !it.exists() || it.length() == 0L }

            if (missing.isNotEmpty()) {
                val names = missing.joinToString(", ") { it.name }
                return@withContext AsrInitState.Unavailable(
                    reasonFa = "فایل‌های مدل تشخیص گفتار سبک یا VAD کامل نیستند: $names",
                    technicalDetail = "Missing files in ${modelStore.modelsRootDir.absolutePath}: $names"
                )
            }

            return@withContext try {
                val threads = memoryManager.recommendedOrtThreads()
                val recConfig = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(
                        sampleRate = SAMPLE_RATE_HZ,
                        featureDim = 80,
                        dither = 0.0f
                    ),
                    modelConfig = OfflineModelConfig(
                        nemo = OfflineNemoEncDecCtcModelConfig(
                            model = modelFile.absolutePath
                        ),
                        tokens = tokensFile.absolutePath,
                        numThreads = threads,
                        provider = "cpu",
                        modelType = SHENAVA_MODEL_TYPE,
                        debug = false
                    ),
                    decodingMethod = "greedy_search"
                )

                val vadConfig = VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = vadFile.absolutePath,
                        threshold = 0.45f,
                        minSilenceDuration = 0.45f,
                        minSpeechDuration = 0.20f,
                        windowSize = VAD_WINDOW_SIZE,
                        maxSpeechDuration = 15.0f
                    ),
                    sampleRate = SAMPLE_RATE_HZ,
                    numThreads = 1,
                    provider = "cpu",
                    debug = false
                )

                recognizer = OfflineRecognizer(assetManager = null, config = recConfig)
                vad = Vad(assetManager = null, config = vadConfig)
                AsrInitState.Ready
            } catch (t: Throwable) {
                releaseLocked()
                AsrInitState.Unavailable(
                    reasonFa = "خطا در بارگذاری مدل Shenava-Rizeh یا Silero VAD.",
                    technicalDetail = "${t::class.java.simpleName}: ${t.message}"
                )
            }
        }
    }

    suspend fun startUtterance() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            capturedSamples.clear()
            vad?.reset()
        }
    }

    suspend fun acceptAudioChunk(samples: FloatArray): AsrStreamingUpdate = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            val rec = recognizer ?: return@withContext AsrStreamingUpdate(partialText = "")
            val detector = vad ?: return@withContext AsrStreamingUpdate(partialText = "")

            detector.acceptWaveform(samples)
            val speechActive = detector.isSpeechDetected()

            if (speechActive || capturedSamples.isNotEmpty()) {
                for (s in samples) {
                    if (capturedSamples.size >= MAX_BUFFER_SAMPLES) break
                    capturedSamples.add(s)
                }
            }

            var finalized: String? = null
            if (!detector.empty()) {
                val segment = detector.front()
                while (!detector.empty()) {
                    detector.pop()
                }
                val audioToDecode = if (segment.samples.isNotEmpty()) {
                    segment.samples
                } else {
                    capturedSamples.toFloatArray()
                }
                capturedSamples.clear()
                finalized = decodeSegmentLocked(rec, audioToDecode)
            }

            AsrStreamingUpdate(
                partialText = if (speechActive) "در حال دریافت گفتار فارسی..." else "",
                finalUtterance = finalized,
                isSpeechActive = speechActive
            )
        }
    }

    suspend fun finishUtterance(): String = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            val rec = recognizer ?: return@withContext ""
            val detector = vad
            val audioToDecode = if (detector != null && !detector.empty()) {
                val seg = detector.front()
                while (!detector.empty()) detector.pop()
                seg.samples
            } else {
                capturedSamples.toFloatArray()
            }
            capturedSamples.clear()
            detector?.reset()
            if (audioToDecode.size < SAMPLE_RATE_HZ / 5) {
                ""
            } else {
                decodeSegmentLocked(rec, audioToDecode)
            }
        }
    }

    private fun decodeSegmentLocked(rec: OfflineRecognizer, pcm: FloatArray): String {
        if (pcm.isEmpty()) return ""
        val stream = rec.createStream()
        return try {
            stream.acceptWaveform(pcm, SAMPLE_RATE_HZ)
            rec.decode(stream)
            rec.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    suspend fun cancelActiveStream() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            capturedSamples.clear()
            capturedSamples.trimToSize()
            vad?.reset()
        }
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        capturedSamples.clear()
        capturedSamples.trimToSize()
        runCatching { vad?.release() }
        vad = null
        runCatching { recognizer?.release() }
        recognizer = null
    }
}
