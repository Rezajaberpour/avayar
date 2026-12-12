package com.example.assistant

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import com.example.asr.AsrInitState
import com.example.asr.PersianAsrEngine
import com.example.audio.AudioPlayer
import com.example.audio.OfflineMicRecorder
import com.example.command.CommandAction
import com.example.command.CommandExecutionContext
import com.example.command.CommandId
import com.example.command.DeviceDiagnosticsSnapshot
import com.example.command.PersianCommandProcessor
import com.example.memory.MemoryManager
import com.example.memory.MemorySnapshot
import com.example.model.AppPreferencesStore
import com.example.model.ImportSummary
import com.example.model.ModelInventoryStatus
import com.example.model.OfflineModelStore
import com.example.tts.PersianTtsEngine
import com.example.tts.TinyAvaVoice
import com.example.tts.TtsInitState
import com.k2fsa.sherpa.onnx.SherpaNativeBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AssistantPhase(val labelFa: String) {
    INITIALIZING("در حال آماده‌سازی موتور آفلاین..."),
    READY("آماده شنیدن"),
    LISTENING("در حال گوش دادن..."),
    PROCESSING("در حال پردازش..."),
    SPEAKING("در حال پاسخگویی صوتی..."),
    NEEDS_MODELS("نیازمند تکمیل فایل‌های مدل آفلاین"),
    ERROR("خطای محلی"),
}

data class AssistantMessage(
    val id: Long,
    val isUser: Boolean,
    val textFa: String,
    val commandId: CommandId? = null,
    val spokenWithVoice: TinyAvaVoice? = null,
)

data class AssistantUiState(
    val phase: AssistantPhase = AssistantPhase.INITIALIZING,
    val selectedVoice: TinyAvaVoice = TinyAvaVoice.PARISA,
    val partialTranscript: String = "",
    val micLevel: Float = 0f,
    val ttsLevel: Float = 0f,
    val messages: List<AssistantMessage> = emptyList(),
    val inventory: ModelInventoryStatus? = null,
    val memorySnapshot: MemorySnapshot? = null,
    val hasPersistedAutoSyncFolder: Boolean = false,
    val asrStatusMessage: String = "بررسی نشده",
    val ttsStatusMessage: String = "بررسی نشده",
    val statusBannerFa: String? = null,
    val isImportingModels: Boolean = false,
    val hasMicPermission: Boolean = false,
)

class OfflineAssistant(private val context: Context) {

    companion object {
        private const val MAX_MESSAGES_IN_MEMORY = 40
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val prefsStore = AppPreferencesStore(context)
    val memoryManager = MemoryManager(context)
    val modelStore = OfflineModelStore(context, prefsStore)
    val micRecorder = OfflineMicRecorder(context)
    val audioPlayer = AudioPlayer()
    val asrEngine = PersianAsrEngine(modelStore, memoryManager)
    val ttsEngine = PersianTtsEngine(modelStore, memoryManager)
    val commandProcessor = PersianCommandProcessor()

    private val _uiState = MutableStateFlow(
        AssistantUiState(
            hasMicPermission = micRecorder.hasRecordPermission(),
            memorySnapshot = memoryManager.captureSnapshot()
        )
    )
    val uiState: StateFlow<AssistantUiState> = _uiState.asStateFlow()

    private var listenJob: Job? = null
    private var speakJob: Job? = null
    private var messageCounter = 1L
    private var lastAssistantSpokenText: String? = null

    init {
        scope.launch {
            audioPlayer.playbackLevel.collectLatest { level ->
                _uiState.update { it.copy(ttsLevel = level) }
            }
        }
        scope.launch {
            val savedVoiceId = prefsStore.getSelectedVoiceId(TinyAvaVoice.PARISA.defaultVoiceId)
            val savedVoice = TinyAvaVoice.fromVoiceId(savedVoiceId)
            _uiState.update { it.copy(selectedVoice = savedVoice) }
            refreshAndInitialize(computeChecksums = false)
        }
    }

    fun selectVoice(voice: TinyAvaVoice) {
        _uiState.update {
            it.copy(
                selectedVoice = voice,
                statusBannerFa = "گوینده فعال به ${voice.persianName} (${voice.englishName}) تغییر یافت."
            )
        }
        scope.launch {
            prefsStore.setSelectedVoiceId(voice.defaultVoiceId)
        }
    }

    fun onPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(hasMicPermission = granted) }
    }

    fun refreshMemoryStats() {
        _uiState.update { it.copy(memorySnapshot = memoryManager.captureSnapshot()) }
    }

    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            releaseIdleEngineMemory(notifyUser = false)
        }
    }

    fun releaseIdleEngineMemory(notifyUser: Boolean = true) {
        if (_uiState.value.phase == AssistantPhase.LISTENING || _uiState.value.phase == AssistantPhase.SPEAKING) {
            return
        }
        scope.launch {
            asrEngine.release()
            ttsEngine.release()
            val snap = memoryManager.captureSnapshot()
            _uiState.update {
                it.copy(
                    memorySnapshot = snap,
                    statusBannerFa = if (notifyUser) {
                        "حافظه موتورهای صوتی آزاد شد (رم آزاد: ${snap.availableRamMb} مگابایت)."
                    } else {
                        it.statusBannerFa
                    }
                )
            }
        }
    }

    /**
     * Automatically checks internal/external/persisted download folders on resume
     * and connects engines immediately if missing models just arrived.
     */
    fun autoSyncModelsOnResume() {
        val currentPhase = _uiState.value.phase
        if (currentPhase == AssistantPhase.LISTENING ||
            currentPhase == AssistantPhase.SPEAKING ||
            currentPhase == AssistantPhase.INITIALIZING ||
            _uiState.value.isImportingModels
        ) {
            return
        }

        scope.launch {
            val synced = modelStore.autoSyncLocalModels()
            if (synced > 0) {
                _uiState.update {
                    it.copy(statusBannerFa = "$synced فایل مدل جدید به‌صورت خودکار در حافظه داخلی ذخیره و متصل شد.")
                }
                refreshAndInitialize(computeChecksums = true)
            }
        }
    }

    fun refreshAndInitialize(computeChecksums: Boolean = false) {
        scope.launch {
            _uiState.update { it.copy(phase = AssistantPhase.INITIALIZING) }
            val autoSynced = modelStore.autoSyncLocalModels()
            val hasAutoFolder = modelStore.hasPersistedAutoSyncFolder()

            val sherpaOk = SherpaNativeBridge.ensureLoaded()
            val (ortOk, ortErr) = ttsEngine.checkOrtRuntimeAvailable()
            val inventory = modelStore.inspectInventory(
                sherpaLoaded = sherpaOk,
                sherpaLibName = SherpaNativeBridge.loadedLibraryName,
                sherpaError = SherpaNativeBridge.lastError,
                onnxRuntimeAvailable = ortOk,
                onnxRuntimeError = ortErr,
                computeChecksums = computeChecksums
            )

            val asrInit = asrEngine.initialize()
            val ttsInit = ttsEngine.initialize()

            val (asrMsg, asrReady) = when (asrInit) {
                is AsrInitState.Ready -> "Shenava-Rizeh v1.0 + Silero VAD متصل و آماده (16kHz)" to true
                is AsrInitState.Unavailable -> asrInit.reasonFa to false
            }
            val (ttsMsg, ttsReady) = when (ttsInit) {
                is TtsInitState.Ready -> "Tiny-Ava متصل • صداهای پریسا، مانا و مایا فعال (24kHz)" to true
                is TtsInitState.Unavailable -> ttsInit.reasonFa to false
            }

            val nextPhase = if (asrReady && ttsReady) {
                AssistantPhase.READY
            } else {
                AssistantPhase.NEEDS_MODELS
            }

            val banner = if (autoSynced > 0) {
                "$autoSynced فایل مدل در برنامه ذخیره و به‌صورت خودکار متصل شد."
            } else {
                _uiState.value.statusBannerFa
            }

            _uiState.update {
                it.copy(
                    phase = nextPhase,
                    inventory = inventory,
                    memorySnapshot = memoryManager.captureSnapshot(),
                    hasPersistedAutoSyncFolder = hasAutoFolder,
                    asrStatusMessage = asrMsg,
                    ttsStatusMessage = ttsMsg,
                    statusBannerFa = banner,
                    hasMicPermission = micRecorder.hasRecordPermission()
                )
            }
        }
    }

    fun importModelsFromDirectory(treeUri: Uri) {
        scope.launch {
            _uiState.update { it.copy(isImportingModels = true, statusBannerFa = "در حال ذخیره مدل‌ها در حافظه داخلی برنامه و اتصال خودکار...") }
            val result: Result<ImportSummary> = runCatching {
                modelStore.importFromTreeUri(treeUri)
            }
            handleImportResult(result, emptyMessage = "هیچ فایل مدل معتبری در پوشه انتخاب‌شده پیدا نشد (پوشه برای همگام‌سازی خودکار ذخیره شد).")
        }
    }

    fun importModelsFromFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            _uiState.update { it.copy(isImportingModels = true, statusBannerFa = "در حال ذخیره فایل‌های دانلودشده در برنامه و اتصال خودکار...") }
            val result: Result<ImportSummary> = runCatching {
                modelStore.importFromDocumentUris(uris)
            }
            handleImportResult(result, emptyMessage = "فایل‌های انتخاب‌شده با نام فایل‌های مدل (Shenava-Rizeh / VAD / Tiny-Ava) مطابقت نداشتند.")
        }
    }

    private fun handleImportResult(result: Result<ImportSummary>, emptyMessage: String) {
        result.onSuccess { summary ->
            val mb = summary.copiedBytes / (1024.0 * 1024.0)
            val msg = if (summary.copiedFilesCount > 0) {
                "${summary.copiedFilesCount} فایل مدل (${String.format("%.1f", mb)} مگابایت) در حافظه برنامه ذخیره و متصل شد."
            } else {
                emptyMessage
            }
            _uiState.update { it.copy(isImportingModels = false, statusBannerFa = msg) }
            refreshAndInitialize(computeChecksums = true)
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    isImportingModels = false,
                    statusBannerFa = "خطا در ذخیره فایل‌های مدل: ${err.message}"
                )
            }
        }
    }

    fun toggleListening() {
        if (_uiState.value.phase == AssistantPhase.LISTENING) {
            stopListeningAndFinalize()
        } else {
            startListening()
        }
    }

    fun startListening() {
        if (!micRecorder.hasRecordPermission()) {
            _uiState.update { it.copy(hasMicPermission = false, statusBannerFa = "دسترسی میکروفون اعطا نشده است.") }
            return
        }

        stopSpeakingOnly()

        listenJob?.cancel()
        listenJob = scope.launch {
            val asrInit = asrEngine.initialize()
            if (asrInit is AsrInitState.Unavailable) {
                _uiState.update {
                    it.copy(
                        phase = AssistantPhase.NEEDS_MODELS,
                        statusBannerFa = asrInit.reasonFa
                    )
                }
                return@launch
            }

            asrEngine.startUtterance()
            _uiState.update {
                it.copy(
                    phase = AssistantPhase.LISTENING,
                    partialTranscript = "",
                    micLevel = 0f,
                    statusBannerFa = null,
                    memorySnapshot = memoryManager.captureSnapshot()
                )
            }

            try {
                micRecorder.streamAudio().collect { frame ->
                    _uiState.update { it.copy(micLevel = frame.rmsLevel) }
                    val update = asrEngine.acceptAudioChunk(frame.samples)
                    if (update.partialText.isNotEmpty()) {
                        _uiState.update { it.copy(partialTranscript = update.partialText) }
                    }
                    val finalText = update.finalUtterance
                    if (!finalText.isNullOrBlank()) {
                        asrEngine.cancelActiveStream()
                        _uiState.update { it.copy(micLevel = 0f, partialTranscript = "") }
                        handleRecognizedUtterance(finalText)
                        listenJob?.cancel()
                    }
                }
            } catch (_: CancellationException) {
                // Normal user stop/interruption
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        phase = AssistantPhase.ERROR,
                        micLevel = 0f,
                        statusBannerFa = "خطا در دریافت صدا: ${t.message}"
                    )
                }
            }
        }
    }

    fun stopListeningAndFinalize() {
        val activeJob = listenJob
        listenJob = null
        activeJob?.cancel()

        scope.launch {
            _uiState.update { it.copy(phase = AssistantPhase.PROCESSING, micLevel = 0f) }
            val finalized = runCatching { asrEngine.finishUtterance() }.getOrDefault("")
            val text = finalized.ifBlank { _uiState.value.partialTranscript.trim() }
            _uiState.update { it.copy(partialTranscript = "") }
            if (text.isNotBlank()) {
                handleRecognizedUtterance(text)
            } else {
                _uiState.update { it.copy(phase = resolveIdlePhase()) }
            }
        }
    }

    fun submitCommandText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        stopAll()
        handleRecognizedUtterance(trimmed)
    }

    fun speakCustomText(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(statusBannerFa = "متنی برای خواندن وارد یا چسبانده نشده است.") }
            return
        }
        stopAll()
        lastAssistantSpokenText = trimmed
        speakResponseWithVoice(trimmed, commandId = null, addToConversation = false)
    }

    fun stopAll() {
        listenJob?.cancel()
        listenJob = null
        speakJob?.cancel()
        speakJob = null
        audioPlayer.stop()
        scope.launch {
            asrEngine.cancelActiveStream()
            _uiState.update {
                it.copy(
                    phase = resolveIdlePhase(),
                    partialTranscript = "",
                    micLevel = 0f,
                    ttsLevel = 0f,
                    memorySnapshot = memoryManager.captureSnapshot()
                )
            }
        }
    }

    private fun stopSpeakingOnly() {
        speakJob?.cancel()
        speakJob = null
        audioPlayer.stop()
    }

    private fun handleRecognizedUtterance(utterance: String) {
        appendMessage(isUser = true, text = utterance)

        val response = commandProcessor.process(
            rawInput = utterance,
            context = CommandExecutionContext(
                lastAssistantResponse = lastAssistantSpokenText,
                deviceDiagnostics = buildDiagnosticsSnapshot()
            )
        )

        if (response.action == CommandAction.STOP_ALL) {
            stopAll()
            appendMessage(isUser = false, text = response.spokenResponseFa, commandId = response.commandId)
            return
        }

        if (response.commandId != CommandId.REPEAT) {
            lastAssistantSpokenText = response.spokenResponseFa
        }

        speakResponseWithVoice(response.spokenResponseFa, response.commandId, addToConversation = true)
    }

    fun replayAssistantMessage(textFa: String) {
        stopAll()
        speakResponseWithVoice(textFa, commandId = CommandId.REPEAT, addToConversation = true)
    }

    private fun speakResponseWithVoice(
        textFa: String,
        commandId: CommandId?,
        addToConversation: Boolean,
    ) {
        val voice = _uiState.value.selectedVoice
        speakJob?.cancel()
        speakJob = scope.launch {
            val ttsInit = ttsEngine.initialize()
            if (ttsInit is TtsInitState.Unavailable) {
                if (addToConversation) {
                    appendMessage(
                        isUser = false,
                        text = textFa,
                        commandId = commandId,
                        spokenWithVoice = null
                    )
                }
                _uiState.update {
                    it.copy(
                        phase = resolveIdlePhase(),
                        statusBannerFa = "برای پخش صوتی با صدای ${voice.persianName}، فایل‌های مدل Tiny-Ava را از بخش مدل‌ها دریافت و ذخیره کنید."
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    phase = AssistantPhase.SPEAKING,
                    statusBannerFa = null,
                    memorySnapshot = memoryManager.captureSnapshot()
                )
            }
            if (addToConversation) {
                appendMessage(
                    isUser = false,
                    text = textFa,
                    commandId = commandId,
                    spokenWithVoice = voice
                )
            }

            try {
                val synthesis = ttsEngine.synthesize(textFa, voice)
                audioPlayer.playMonoFloatPcm(synthesis.samples, synthesis.sampleRateHz)
            } catch (_: CancellationException) {
                // Stopped mid-speech cleanly
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(statusBannerFa = "خطا در سنتز صوتی تاینی‌آوا (${voice.persianName}): ${t.message}")
                }
            } finally {
                _uiState.update {
                    it.copy(
                        phase = resolveIdlePhase(),
                        ttsLevel = 0f,
                        memorySnapshot = memoryManager.captureSnapshot()
                    )
                }
            }
        }
    }

    private fun appendMessage(
        isUser: Boolean,
        text: String,
        commandId: CommandId? = null,
        spokenWithVoice: TinyAvaVoice? = null,
    ) {
        val msg = AssistantMessage(
            id = messageCounter++,
            isUser = isUser,
            textFa = text,
            commandId = commandId,
            spokenWithVoice = spokenWithVoice
        )
        _uiState.update { state ->
            val updated = (state.messages + msg).takeLast(MAX_MESSAGES_IN_MEMORY)
            state.copy(messages = updated)
        }
    }

    private fun resolveIdlePhase(): AssistantPhase {
        val inv = _uiState.value.inventory
        return if (inv != null && inv.allReadyForSpeech) AssistantPhase.READY else AssistantPhase.NEEDS_MODELS
    }

    private fun buildDiagnosticsSnapshot(): DeviceDiagnosticsSnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else null
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val airplaneOn = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        }.getOrDefault(false)

        val inv = _uiState.value.inventory
        val mem = memoryManager.captureSnapshot()
        return DeviceDiagnosticsSnapshot(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString(),
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            batteryPercent = pct,
            isCharging = isCharging,
            modelsReady = inv?.allReadyForSpeech == true,
            missingModelsCount = inv?.missingRequiredCount ?: 0,
            isAirplaneOrOffline = airplaneOn || true,
            availableRamMb = mem.availableRamMb
        )
    }

    fun release() {
        listenJob?.cancel()
        speakJob?.cancel()
        audioPlayer.release()
        scope.launch {
            asrEngine.release()
            ttsEngine.release()
        }.invokeOnCompletion {
            scope.cancel()
        }
    }
}
