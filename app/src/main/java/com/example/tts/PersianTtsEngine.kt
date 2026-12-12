package com.example.tts

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.audio.AudioPlayer
import com.example.command.PersianCommandProcessor
import com.example.memory.MemoryManager
import com.example.model.OfflineModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.nio.FloatBuffer
import java.nio.LongBuffer

enum class TinyAvaVoice(
    val defaultVoiceId: Long,
    val englishName: String,
    val persianName: String,
    val descriptionFa: String,
) {
    PARISA(
        defaultVoiceId = 0L,
        englishName = "Parisa",
        persianName = "پریسا",
        descriptionFa = "فارسی • ملایم"
    ),
    MANA(
        defaultVoiceId = 2L,
        englishName = "Mana",
        persianName = "مانا",
        descriptionFa = "فارسی • استودیویی"
    ),
    MAYA(
        defaultVoiceId = 3L,
        englishName = "Maya",
        persianName = "مایا",
        descriptionFa = "انگلیسی / دوزبانه"
    );

    companion object {
        fun fromVoiceId(id: Long): TinyAvaVoice {
            return entries.firstOrNull { it.defaultVoiceId == id } ?: PARISA
        }
    }
}

sealed class TtsInitState {
    data class Ready(val details: String) : TtsInitState()
    data class Unavailable(val reasonFa: String, val technicalDetail: String) : TtsInitState()
}

data class TtsSynthesisResult(
    val samples: FloatArray,
    val sampleRateHz: Int = PersianTtsEngine.OUTPUT_SAMPLE_RATE_HZ,
    val voiceName: String,
    val voiceId: Long,
    val ipaPhonemes: String,
)

class PersianTtsEngine(
    private val modelStore: OfflineModelStore,
    private val memoryManager: MemoryManager,
) {

    companion object {
        // Verified tiny-ava-v2 speaker IDs from mallahyari/tiny-ava & mehdi-hf/tiny-ava/onnx/tiny-ava-v2.json
        const val VOICE_ID_PARISA: Long = 0L
        const val VOICE_ID_MANA: Long = 2L
        const val VOICE_ID_MAYA: Long = 3L
        const val VOICE_PARISA_NAME: String = "Parisa"
        const val VOICE_MANA_NAME: String = "Mana"
        const val VOICE_MAYA_NAME: String = "Maya"
        const val OUTPUT_SAMPLE_RATE_HZ: Int = AudioPlayer.TTS_SAMPLE_RATE_HZ // 24 kHz mono

        private const val G2P_MAX_DECODE_STEPS = 192
        private const val BYT5_OFFSET = 3L // HuggingFace ByT5 reserves 0=<pad>, 1=</s>, 2=<unk>; UTF-8 byte b -> b + 3
        private const val TOKEN_PAD = 0L
        private const val TOKEN_EOS = 1L

        /**
         * Fallback unified 84-symbol IPA table when tiny-ava-v2.json is absent;
         * overridden automatically whenever tiny-ava/tiny-ava-v2.json is present.
         */
        private val DEFAULT_IPA_TABLE: Map<String, Long> by lazy {
            val symbols = listOf(
                "<pad>", "<bos>", "<eos>", " ", ".", ",", "!", "?", ";", ":", "-",
                "a", "b", "d", "e", "f", "g", "h", "i", "j", "k", "l", "m", "n",
                "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z",
                "ɑ", "æ", "ɒ", "ɔ", "ə", "ɛ", "ɪ", "ʊ", "ʌ", "ʃ", "ʒ", "ʧ", "ʤ",
                "tʃ", "dʒ", "ŋ", "θ", "ð", "ʔ", "ɢ", "ɣ", "χ", "ɾ", "ː", "ˈ", "ˌ"
            )
            symbols.mapIndexed { idx, sym -> sym to idx.toLong() }.toMap()
        }
    }

    private val ttsMutex = Mutex()
    private var ortEnv: OrtEnvironment? = null
    private var g2pEncoderSession: OrtSession? = null
    private var g2pDecoderSession: OrtSession? = null
    private var tinyAvaSession: OrtSession? = null
    private var symbolToId: Map<String, Long> = DEFAULT_IPA_TABLE
    private var bosId: Long = 1L
    private var eosId: Long = 2L
    private var padId: Long = 0L
    private val resolvedVoiceIds: MutableMap<TinyAvaVoice, Long> = mutableMapOf(
        TinyAvaVoice.PARISA to VOICE_ID_PARISA,
        TinyAvaVoice.MANA to VOICE_ID_MANA,
        TinyAvaVoice.MAYA to VOICE_ID_MAYA,
    )

    fun resolveVoiceId(voice: TinyAvaVoice): Long = resolvedVoiceIds[voice] ?: voice.defaultVoiceId

    fun checkOrtRuntimeAvailable(): Pair<Boolean, String?> {
        return try {
            OrtEnvironment.getEnvironment()
            true to null
        } catch (t: Throwable) {
            false to (t.message ?: t::class.java.simpleName)
        }
    }

    suspend fun initialize(): TtsInitState = withContext(Dispatchers.IO) {
        ttsMutex.withLock {
            if (g2pEncoderSession != null && g2pDecoderSession != null && tinyAvaSession != null) {
                return@withContext TtsInitState.Ready("Tiny-Ava voices active: Parisa(0), Mana(2), Maya(3)")
            }

            val g2pEncFile = modelStore.getModelFile("tiny-ava/g2p_encoder.onnx")
            val g2pDecFile = modelStore.getModelFile("tiny-ava/g2p_decoder.onnx")
            val avaFile = modelStore.getModelFile("tiny-ava/tiny-ava-v2.onnx")
            val jsonFile = modelStore.getModelFile("tiny-ava/tiny-ava-v2.json")

            val missing = listOf(g2pEncFile, g2pDecFile, avaFile)
                .filter { !it.exists() || it.length() == 0L }

            if (missing.isNotEmpty()) {
                val names = missing.joinToString(", ") { it.name }
                return@withContext TtsInitState.Unavailable(
                    reasonFa = "فایل‌های مدل تبدیل متن به گفتار (Tiny-Ava) کامل نیستند: $names",
                    technicalDetail = "Missing Tiny-Ava ONNX files: $names"
                )
            }

            return@withContext try {
                val env = OrtEnvironment.getEnvironment()
                ortEnv = env
                val threads = memoryManager.recommendedOrtThreads()

                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(threads)
                    setInterOpNumThreads(1)
                    setMemoryPatternOptimization(true)
                    setCPUArenaAllocator(false)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }

                g2pEncoderSession = env.createSession(g2pEncFile.absolutePath, opts)
                g2pDecoderSession = env.createSession(g2pDecFile.absolutePath, opts)
                tinyAvaSession = env.createSession(avaFile.absolutePath, opts)

                if (jsonFile.exists() && jsonFile.length() > 0L) {
                    loadModelConfigJson(jsonFile.readText())
                }

                val encInputs = g2pEncoderSession?.inputNames?.joinToString() ?: ""
                val decInputs = g2pDecoderSession?.inputNames?.joinToString() ?: ""
                val avaInputs = tinyAvaSession?.inputNames?.joinToString() ?: ""
                TtsInitState.Ready(
                    "Voices=[Parisa(${resolveVoiceId(TinyAvaVoice.PARISA)}), Mana(${resolveVoiceId(TinyAvaVoice.MANA)}), Maya(${resolveVoiceId(TinyAvaVoice.MAYA)})] | G2P_Enc[$encInputs] | G2P_Dec[$decInputs] | TinyAva[$avaInputs]"
                )
            } catch (t: Throwable) {
                releaseLocked()
                TtsInitState.Unavailable(
                    reasonFa = "خطا در بارگذاری مدل‌های ONNX تاینی‌آوا.",
                    technicalDetail = "${t::class.java.simpleName}: ${t.message}"
                )
            }
        }
    }

    suspend fun synthesize(
        text: String,
        voice: TinyAvaVoice = TinyAvaVoice.PARISA,
    ): TtsSynthesisResult = withContext(Dispatchers.IO) {
        ttsMutex.withLock {
            val env = ortEnv ?: error("ORT Environment not initialized")
            val g2pEnc = g2pEncoderSession ?: error("g2p_encoder.onnx not loaded")
            val g2pDec = g2pDecoderSession ?: error("g2p_decoder.onnx not loaded")
            val ava = tinyAvaSession ?: error("tiny-ava-v2.onnx not loaded")

            val cleanedText = PersianCommandProcessor.normalizePersianText(text)
                .ifEmpty { text.trim() }

            currentCoroutineContext().ensureActive()

            // Stage 1: Grapheme-to-Phoneme via persian-g2p-tiny ONNX encoder-decoder
            val ipaString = runG2pOnnx(env, g2pEnc, g2pDec, cleanedText)

            currentCoroutineContext().ensureActive()

            // Stage 2: Phoneme tokens + selected speaker Voice ID (Parisa=0, Mana=2, Maya=3) -> 24 kHz mono waveform
            val targetVoiceId = resolveVoiceId(voice)
            val (tokenIds, stressIds) = tokenizeIpaAndStress(ipaString)
            val waveform = runTinyAvaV2(env, ava, tokenIds, stressIds, targetVoiceId)

            TtsSynthesisResult(
                samples = waveform,
                sampleRateHz = OUTPUT_SAMPLE_RATE_HZ,
                voiceName = voice.englishName,
                voiceId = targetVoiceId,
                ipaPhonemes = ipaString
            )
        }
    }

    suspend fun synthesizeParisa(persianText: String): TtsSynthesisResult =
        synthesize(persianText, TinyAvaVoice.PARISA)

    private suspend fun runG2pOnnx(
        env: OrtEnvironment,
        encoder: OrtSession,
        decoder: OrtSession,
        text: String,
    ): String {
        val utf8 = text.toByteArray(Charsets.UTF_8)
        val inputIds = LongArray(utf8.size + 1)
        for (i in utf8.indices) {
            inputIds[i] = (utf8[i].toInt() and 0xFF).toLong() + BYT5_OFFSET
        }
        inputIds[utf8.size] = TOKEN_EOS
        val attentionMask = LongArray(inputIds.size) { 1L }

        val encInputShape = longArrayOf(1L, inputIds.size.toLong())
        val encInputs = mutableMapOf<String, OnnxTensor>()
        try {
            for (name in encoder.inputNames) {
                val lower = name.lowercase()
                when {
                    "mask" in lower -> encInputs[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(attentionMask), encInputShape)
                    else -> encInputs[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(inputIds), encInputShape)
                }
            }

            encoder.run(encInputs).use { encOut ->
                val encHiddenTensor = encOut[0] as OnnxTensor
                val encHiddenShape = encHiddenTensor.info.shape
                val encHiddenFloatBuf = encHiddenTensor.floatBuffer

                val generatedIds = mutableListOf<Long>()
                val decoderIds = mutableListOf(TOKEN_PAD)

                for (step in 0 until G2P_MAX_DECODE_STEPS) {
                    currentCoroutineContext().ensureActive()

                    val decIdArr = decoderIds.toLongArray()
                    val decShape = longArrayOf(1L, decIdArr.size.toLong())
                    val decInputs = mutableMapOf<String, OnnxTensor>()
                    try {
                        for (name in decoder.inputNames) {
                            val lower = name.lowercase()
                            when {
                                "input_ids" in lower || "decoder_input" in lower || lower == "tokens" -> {
                                    decInputs[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(decIdArr), decShape)
                                }
                                "attention_mask" in lower || "encoder_attention" in lower -> {
                                    decInputs[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(attentionMask), encInputShape)
                                }
                                "encoder" in lower || "hidden" in lower -> {
                                    encHiddenFloatBuf.rewind()
                                    decInputs[name] = OnnxTensor.createTensor(env, encHiddenFloatBuf, encHiddenShape)
                                }
                            }
                        }

                        decoder.run(decInputs).use { decOut ->
                            val logitsTensor = decOut[0] as OnnxTensor
                            val logitsShape = logitsTensor.info.shape // [1, seqLen, vocabSize]
                            val vocabSize = logitsShape.last().toInt()
                            val seqLen = if (logitsShape.size >= 3) logitsShape[1].toInt() else 1
                            val buf = logitsTensor.floatBuffer
                            val offset = (seqLen - 1) * vocabSize
                            var bestId = TOKEN_EOS
                            var bestLogit = Float.NEGATIVE_INFINITY
                            for (v in 0 until vocabSize) {
                                val score = buf.get(offset + v)
                                if (score > bestLogit) {
                                    bestLogit = score
                                    bestId = v.toLong()
                                }
                            }
                            if (bestId == TOKEN_EOS) {
                                return decodeByt5Bytes(generatedIds)
                            }
                            generatedIds += bestId
                            decoderIds += bestId
                        }
                    } finally {
                        decInputs.values.forEach { runCatching { it.close() } }
                    }
                }
                return decodeByt5Bytes(generatedIds)
            }
        } finally {
            encInputs.values.forEach { runCatching { it.close() } }
        }
    }

    private fun decodeByt5Bytes(ids: List<Long>): String {
        val bytes = ArrayList<Byte>(ids.size)
        for (id in ids) {
            val raw = id - BYT5_OFFSET
            if (raw in 0..255) {
                bytes.add(raw.toInt().toByte())
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8).trim()
    }

    private fun runTinyAvaV2(
        env: OrtEnvironment,
        ava: OrtSession,
        tokenIds: LongArray,
        stressIds: LongArray,
        voiceId: Long,
    ): FloatArray {
        val seqShape = longArrayOf(1L, tokenIds.size.toLong())
        val scalarShape = longArrayOf(1L)

        val inputs = mutableMapOf<String, OnnxTensor>()
        try {
            for (name in ava.inputNames) {
                val lower = name.lowercase()
                when {
                    "token" in lower || "input_ids" in lower || lower == "x" -> {
                        inputs[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenIds), seqShape)
                    }
                    "stress" in lower -> {
                        inputs[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(stressIds), seqShape)
                    }
                    "voice" in lower || "sid" in lower || "speaker" in lower -> {
                        inputs[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(voiceId)), scalarShape)
                    }
                    "speed" in lower || "length_scale" in lower -> {
                        inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1.0f)), scalarShape)
                    }
                    "pitch_shift" in lower -> {
                        inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(0.0f)), scalarShape)
                    }
                    "pitch_range" in lower -> {
                        inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1.0f)), scalarShape)
                    }
                }
            }

            ava.run(inputs).use { out ->
                val audioTensor = out[0] as OnnxTensor
                val fb = audioTensor.floatBuffer
                val samples = FloatArray(fb.remaining())
                fb.get(samples)
                return samples
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    internal fun tokenizeIpaAndStress(ipa: String): Pair<LongArray, LongArray> {
        val tokens = mutableListOf(bosId)
        val stress = mutableListOf(0L)

        var pendingStress = 0L
        var i = 0
        while (i < ipa.length) {
            val ch = ipa[i]
            when (ch) {
                'ˈ' -> {
                    pendingStress = 1L
                    i++
                    continue
                }
                'ˌ' -> {
                    pendingStress = 2L
                    i++
                    continue
                }
            }
            // Check digraphs first (e.g. "tʃ", "dʒ")
            val digraph = if (i + 1 < ipa.length) ipa.substring(i, i + 2) else null
            val digraphId = if (digraph != null) symbolToId[digraph] else null
            if (digraphId != null) {
                tokens += digraphId
                stress += pendingStress
                pendingStress = 0L
                i += 2
            } else {
                val singleId = symbolToId[ch.toString()]
                if (singleId != null) {
                    tokens += singleId
                    stress += pendingStress
                    pendingStress = 0L
                }
                i++
            }
        }

        tokens += eosId
        stress += 0L
        return tokens.toLongArray() to stress.toLongArray()
    }

    internal fun loadModelConfigJson(rawJson: String) {
        val root = JSONObject(rawJson)
        val vocabObj = root.optJSONObject("vocab")
            ?: root.optJSONObject("symbols")
            ?: root.optJSONObject("phoneme_to_id")
        if (vocabObj != null) {
            val map = mutableMapOf<String, Long>()
            val keys = vocabObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = vocabObj.getLong(k)
            }
            if (map.isNotEmpty()) {
                symbolToId = map
                bosId = map["<bos>"] ?: map["^"] ?: 1L
                eosId = map["<eos>"] ?: map["$"] ?: 2L
                padId = map["<pad>"] ?: 0L
            }
        } else {
            val symbolsArr = root.optJSONArray("phonemes") ?: root.optJSONArray("tokens")
            if (symbolsArr != null) {
                val map = mutableMapOf<String, Long>()
                for (i in 0 until symbolsArr.length()) {
                    map[symbolsArr.getString(i)] = i.toLong()
                }
                if (map.isNotEmpty()) {
                    symbolToId = map
                    bosId = map["<bos>"] ?: 1L
                    eosId = map["<eos>"] ?: 2L
                    padId = map["<pad>"] ?: 0L
                }
            }
        }

        // Cross-check speaker/voice IDs if provided in tiny-ava-v2.json
        val voicesObj = root.optJSONObject("voices")
            ?: root.optJSONObject("speakers")
            ?: root.optJSONObject("voice_ids")
        if (voicesObj != null) {
            val keys = voicesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = voicesObj.opt(key)
                val parsedId: Long? = when (value) {
                    is Number -> value.toLong()
                    is JSONObject -> value.optLong("id", -1L).takeIf { it >= 0L }
                    else -> null
                }
                if (parsedId != null) {
                    TinyAvaVoice.entries.firstOrNull { it.englishName.equals(key, ignoreCase = true) }?.let { v ->
                        resolvedVoiceIds[v] = parsedId
                    }
                }
            }
        }
    }

    suspend fun release() = withContext(Dispatchers.IO) {
        ttsMutex.withLock {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        runCatching { g2pEncoderSession?.close() }
        g2pEncoderSession = null
        runCatching { g2pDecoderSession?.close() }
        g2pDecoderSession = null
        runCatching { tinyAvaSession?.close() }
        tinyAvaSession = null
        ortEnv = null
    }
}
