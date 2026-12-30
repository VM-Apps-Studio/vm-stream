package com.vmapps.stream.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "vm_stream_prefs")

data class StreamSettings(
    val themeVariant: String = "MIDNIGHT_CYAN",
    val languageCode: String = "en",
    val defaultQuality: StreamQuality = StreamQuality.Q720,
    val backgroundAudio: Boolean = true,
    val audioOnlyDefault: Boolean = false,
    val clipboardExpiryMinutes: Int = 5,
    val doubleTapSeekSeconds: Int = 10,
    val customDownloadTreeUri: String = "",
    val customDownloadFolderLabel: String = "",
    val autoPlayNext: Boolean = true
)

class SettingsPrefs(private val context: Context) {
    private object Keys {
        val THEME_VARIANT = stringPreferencesKey("theme_variant")
        val LANGUAGE_CODE = stringPreferencesKey("language_code")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val BACKGROUND_AUDIO = booleanPreferencesKey("background_audio")
        val AUDIO_ONLY_DEFAULT = booleanPreferencesKey("audio_only_default")
        val CLIPBOARD_EXPIRY_MIN = intPreferencesKey("clipboard_expiry_minutes")
        val DOUBLE_TAP_SEEK_SEC = intPreferencesKey("double_tap_seek_seconds")
        val CUSTOM_DL_TREE_URI = stringPreferencesKey("custom_download_tree_uri")
        val CUSTOM_DL_FOLDER_LABEL = stringPreferencesKey("custom_download_folder_label")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
    }

    val settingsFlow: Flow<StreamSettings> = context.dataStore.data.map { prefs ->
        StreamSettings(
            themeVariant = prefs[Keys.THEME_VARIANT] ?: "MIDNIGHT_CYAN",
            languageCode = prefs[Keys.LANGUAGE_CODE] ?: "en",
            defaultQuality = StreamQuality.fromKey(prefs[Keys.DEFAULT_QUALITY] ?: StreamQuality.Q720.key),
            backgroundAudio = prefs[Keys.BACKGROUND_AUDIO] ?: true,
            audioOnlyDefault = prefs[Keys.AUDIO_ONLY_DEFAULT] ?: false,
            clipboardExpiryMinutes = prefs[Keys.CLIPBOARD_EXPIRY_MIN] ?: 5,
            doubleTapSeekSeconds = prefs[Keys.DOUBLE_TAP_SEEK_SEC] ?: 10,
            customDownloadTreeUri = prefs[Keys.CUSTOM_DL_TREE_URI] ?: "",
            customDownloadFolderLabel = prefs[Keys.CUSTOM_DL_FOLDER_LABEL] ?: "",
            autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true
        )
    }

    suspend fun setThemeVariant(value: String) {
        context.dataStore.edit { it[Keys.THEME_VARIANT] = value }
    }

    suspend fun setLanguageCode(value: String) {
        context.dataStore.edit { it[Keys.LANGUAGE_CODE] = value }
    }

    suspend fun setDefaultQuality(quality: StreamQuality) {
        context.dataStore.edit { it[Keys.DEFAULT_QUALITY] = quality.key }
    }

    suspend fun setBackgroundAudio(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BACKGROUND_AUDIO] = enabled }
    }

    suspend fun setAudioOnlyDefault(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUDIO_ONLY_DEFAULT] = enabled }
    }

    suspend fun setClipboardExpiryMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.CLIPBOARD_EXPIRY_MIN] = minutes }
    }

    suspend fun setDoubleTapSeekSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.DOUBLE_TAP_SEEK_SEC] = seconds }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setCustomDownloadFolder(treeUri: String, label: String) {
        context.dataStore.edit {
            it[Keys.CUSTOM_DL_TREE_URI] = treeUri
            it[Keys.CUSTOM_DL_FOLDER_LABEL] = label
        }
    }
}
