package com.example.model

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.avayarPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "avayar_offline_prefs"
)

class AppPreferencesStore(private val context: Context) {

    private companion object {
        val KEY_SELECTED_VOICE_ID = longPreferencesKey("selected_voice_id")
        val KEY_PERSISTED_TREE_URIS = stringSetPreferencesKey("persisted_model_tree_uris")
    }

    suspend fun getSelectedVoiceId(defaultVoiceId: Long = 0L): Long {
        return context.avayarPrefsDataStore.data
            .map { prefs -> prefs[KEY_SELECTED_VOICE_ID] ?: defaultVoiceId }
            .first()
    }

    suspend fun setSelectedVoiceId(voiceId: Long) {
        context.avayarPrefsDataStore.edit { prefs ->
            prefs[KEY_SELECTED_VOICE_ID] = voiceId
        }
    }

    suspend fun getPersistedTreeUris(): Set<String> {
        return context.avayarPrefsDataStore.data
            .map { prefs -> prefs[KEY_PERSISTED_TREE_URIS] ?: emptySet() }
            .first()
    }

    suspend fun addPersistedTreeUri(uriString: String) {
        context.avayarPrefsDataStore.edit { prefs ->
            val current = prefs[KEY_PERSISTED_TREE_URIS] ?: emptySet()
            prefs[KEY_PERSISTED_TREE_URIS] = current + uriString
        }
    }

    suspend fun removePersistedTreeUri(uriString: String) {
        context.avayarPrefsDataStore.edit { prefs ->
            val current = prefs[KEY_PERSISTED_TREE_URIS] ?: emptySet()
            prefs[KEY_PERSISTED_TREE_URIS] = current - uriString
        }
    }
}
