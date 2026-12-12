package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.example.assistant.AssistantUiState
import com.example.assistant.OfflineAssistant
import com.example.tts.TinyAvaVoice
import kotlinx.coroutines.flow.StateFlow

class AssistantViewModel(application: Application) : AndroidViewModel(application) {

    private val assistant = OfflineAssistant(application.applicationContext)
    val uiState: StateFlow<AssistantUiState> = assistant.uiState

    fun onMicPermissionChanged(granted: Boolean) {
        assistant.onPermissionResult(granted)
    }

    fun selectVoice(voice: TinyAvaVoice) {
        assistant.selectVoice(voice)
    }

    fun toggleListening() {
        assistant.toggleListening()
    }

    fun stopAll() {
        assistant.stopAll()
    }

    fun submitQuickCommand(commandFa: String) {
        assistant.submitCommandText(commandFa)
    }

    fun speakCustomText(text: String) {
        assistant.speakCustomText(text)
    }

    fun replayMessage(textFa: String) {
        assistant.replayAssistantMessage(textFa)
    }

    fun importModels(treeUri: Uri) {
        assistant.importModelsFromDirectory(treeUri)
    }

    fun importModelFiles(uris: List<Uri>) {
        assistant.importModelsFromFiles(uris)
    }

    fun autoSyncModelsOnResume() {
        assistant.autoSyncModelsOnResume()
    }

    fun verifyModels(computeChecksums: Boolean = true) {
        assistant.refreshAndInitialize(computeChecksums = computeChecksums)
    }

    fun releaseEngineMemory() {
        assistant.releaseIdleEngineMemory(notifyUser = true)
    }

    fun refreshMemoryStats() {
        assistant.refreshMemoryStats()
    }

    fun onTrimMemory(level: Int) {
        assistant.onTrimMemory(level)
    }

    override fun onCleared() {
        super.onCleared()
        assistant.release()
    }
}
