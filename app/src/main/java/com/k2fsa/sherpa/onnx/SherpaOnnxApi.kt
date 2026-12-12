/*
 * Copyright 2024-2026 Xiaomi Corporation / k2-fsa (Apache-2.0)
 * Adapted Kotlin JNI surface for k2-fsa/sherpa-onnx Android integration.
 */
package com.k2fsa.sherpa.onnx

import android.content.res.AssetManager

object SherpaNativeBridge {
    enum class LoadState {
        NOT_ATTEMPTED,
        LOADED,
        FAILED
    }

    @Volatile
    var loadState: LoadState = LoadState.NOT_ATTEMPTED
        private set

    @Volatile
    var loadedLibraryName: String? = null
        private set

    @Volatile
    var lastError: String? = null
        private set

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (loadState == LoadState.LOADED) return true
        // Load unified ONNX Runtime first so sherpa-onnx-jni resolves OrtGetApiBase cleanly.
        runCatching { System.loadLibrary("onnxruntime") }

        val candidates = listOf("sherpa-onnx-jni", "wmsherpa")
        var lastThrowable: Throwable? = null
        for (lib in candidates) {
            try {
                System.loadLibrary(lib)
                loadState = LoadState.LOADED
                loadedLibraryName = "lib$lib.so"
                lastError = null
                return true
            } catch (t: UnsatisfiedLinkError) {
                lastThrowable = t
            } catch (t: SecurityException) {
                lastThrowable = t
            }
        }
        loadState = LoadState.FAILED
        lastError = lastThrowable?.message ?: "libsherpa-onnx-jni.so not found in jniLibs"
        return false
    }
}

data class FeatureConfig(
    var sampleRate: Int = 16000,
    var featureDim: Int = 80,
    var dither: Float = 0.0f,
)

data class OfflineNemoEncDecCtcModelConfig(
    var model: String = "",
)

data class OfflineWhisperModelConfig(
    var encoder: String = "",
    var decoder: String = "",
    var language: String = "fa",
    var task: String = "transcribe",
    var tailPaddings: Int = 1000,
)

data class OfflineTransducerModelConfig(
    var encoder: String = "",
    var decoder: String = "",
    var joiner: String = "",
)

data class OfflineParaformerModelConfig(
    var model: String = "",
)

data class OfflineModelConfig(
    var transducer: OfflineTransducerModelConfig = OfflineTransducerModelConfig(),
    var paraformer: OfflineParaformerModelConfig = OfflineParaformerModelConfig(),
    var whisper: OfflineWhisperModelConfig = OfflineWhisperModelConfig(),
    var nemo: OfflineNemoEncDecCtcModelConfig = OfflineNemoEncDecCtcModelConfig(),
    var tokens: String = "",
    var numThreads: Int = 2,
    var debug: Boolean = false,
    var provider: String = "cpu",
    var modelType: String = "",
    var modelingUnit: String = "",
    var bpeVocab: String = "",
)

data class OfflineRecognizerConfig(
    var featConfig: FeatureConfig = FeatureConfig(),
    var modelConfig: OfflineModelConfig = OfflineModelConfig(),
    var decodingMethod: String = "greedy_search",
    var maxActivePaths: Int = 4,
    var hotwordsFile: String = "",
    var hotwordsScore: Float = 1.5f,
    var ruleFsts: String = "",
    var ruleFars: String = "",
    var blankPenalty: Float = 0.0f,
)

data class OfflineRecognizerResult(
    val text: String,
    val tokens: Array<String> = emptyArray(),
    val timestamps: FloatArray = floatArrayOf(),
)

class OfflineStream(private var ptr: Long) {
    fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
        if (ptr != 0L) acceptWaveform(ptr, samples, sampleRate)
    }

    fun release() {
        if (ptr != 0L) {
            delete(ptr)
            ptr = 0L
        }
    }

    internal fun rawPtr(): Long = ptr

    private external fun acceptWaveform(ptr: Long, samples: FloatArray, sampleRate: Int)
    private external fun delete(ptr: Long)
}

class OfflineRecognizer(
    assetManager: AssetManager? = null,
    val config: OfflineRecognizerConfig,
) {
    private var ptr: Long = 0L

    init {
        check(SherpaNativeBridge.ensureLoaded()) {
            SherpaNativeBridge.lastError ?: "sherpa-onnx-jni native library could not be loaded"
        }
        ptr = if (assetManager != null) {
            newFromAsset(assetManager, config)
        } else {
            newFromFile(config)
        }
        require(ptr != 0L) { "Failed to initialize sherpa-onnx OfflineRecognizer" }
    }

    fun createStream(): OfflineStream {
        check(ptr != 0L) { "OfflineRecognizer already released" }
        val streamPtr = createStream(ptr)
        require(streamPtr != 0L) { "Failed to create OfflineStream" }
        return OfflineStream(streamPtr)
    }

    fun decode(stream: OfflineStream) {
        if (ptr != 0L && stream.rawPtr() != 0L) {
            decode(ptr, stream.rawPtr())
        }
    }

    fun getResult(stream: OfflineStream): OfflineRecognizerResult {
        if (ptr == 0L || stream.rawPtr() == 0L) return OfflineRecognizerResult("")
        val text = getResult(ptr, stream.rawPtr()) ?: ""
        return OfflineRecognizerResult(text = text)
    }

    fun release() {
        if (ptr != 0L) {
            delete(ptr)
            ptr = 0L
        }
    }

    private external fun newFromAsset(assetManager: AssetManager, config: OfflineRecognizerConfig): Long
    private external fun newFromFile(config: OfflineRecognizerConfig): Long
    private external fun delete(ptr: Long)
    private external fun createStream(ptr: Long): Long
    private external fun decode(ptr: Long, streamPtr: Long)
    private external fun getResult(ptr: Long, streamPtr: Long): String?
}

data class SileroVadModelConfig(
    var model: String = "",
    var threshold: Float = 0.5f,
    var minSilenceDuration: Float = 0.35f,
    var minSpeechDuration: Float = 0.25f,
    var windowSize: Int = 512,
    var maxSpeechDuration: Float = 12.0f,
)

data class VadModelConfig(
    var sileroVadModelConfig: SileroVadModelConfig = SileroVadModelConfig(),
    var sampleRate: Int = 16000,
    var numThreads: Int = 1,
    var provider: String = "cpu",
    var debug: Boolean = false,
)

class SpeechSegment(
    val start: Int,
    val samples: FloatArray,
)

class Vad(
    assetManager: AssetManager? = null,
    val config: VadModelConfig,
) {
    private var ptr: Long = 0L

    init {
        check(SherpaNativeBridge.ensureLoaded()) {
            SherpaNativeBridge.lastError ?: "sherpa-onnx-jni native library could not be loaded"
        }
        ptr = if (assetManager != null) {
            newFromAsset(assetManager, config)
        } else {
            newFromFile(config)
        }
        require(ptr != 0L) { "Failed to initialize Silero Vad" }
    }

    fun acceptWaveform(samples: FloatArray) {
        if (ptr != 0L) acceptWaveform(ptr, samples)
    }

    fun empty(): Boolean = ptr == 0L || empty(ptr)

    fun pop() {
        if (ptr != 0L) pop(ptr)
    }

    fun clear() {
        if (ptr != 0L) clear(ptr)
    }

    fun isSpeechDetected(): Boolean = ptr != 0L && isSpeechDetected(ptr)

    fun front(): SpeechSegment {
        val raw = if (ptr != 0L) front(ptr) else null
        return if (raw != null && raw.size >= 2) {
            val start = (raw[0] as? Int) ?: 0
            val samples = (raw[1] as? FloatArray) ?: FloatArray(0)
            SpeechSegment(start = start, samples = samples)
        } else {
            SpeechSegment(start = 0, samples = FloatArray(0))
        }
    }

    fun reset() {
        if (ptr != 0L) reset(ptr)
    }

    fun release() {
        if (ptr != 0L) {
            delete(ptr)
            ptr = 0L
        }
    }

    private external fun newFromAsset(assetManager: AssetManager, config: VadModelConfig): Long
    private external fun newFromFile(config: VadModelConfig): Long
    private external fun delete(ptr: Long)
    private external fun acceptWaveform(ptr: Long, samples: FloatArray)
    private external fun empty(ptr: Long): Boolean
    private external fun pop(ptr: Long)
    private external fun clear(ptr: Long)
    private external fun isSpeechDetected(ptr: Long): Boolean
    private external fun front(ptr: Long): Array<Any>?
    private external fun reset(ptr: Long)
}
