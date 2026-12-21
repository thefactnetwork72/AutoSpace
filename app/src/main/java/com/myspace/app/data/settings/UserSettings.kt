package com.myspace.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore by preferencesDataStore(name = "my_space_settings")

@Singleton
class UserSettings @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secureKeyStore: SecureKeyStore
) {
    private val apiKey = stringPreferencesKey("encrypted_gemini_api_key")
    private val storyType = stringPreferencesKey("default_story_type")
    private val ratio = stringPreferencesKey("video_ratio")
    private val customLogoPathKey = stringPreferencesKey("custom_logo_path")
    private val azureSpeechKey = stringPreferencesKey("encrypted_azure_speech_key")
    private val azureSpeechRegion = stringPreferencesKey("azure_speech_region")

    val defaultType: Flow<StoryType> = context.settingsStore.data.map {
        runCatching { StoryType.valueOf(it[storyType] ?: StoryType.MOTIVATIONAL.name) }.getOrDefault(StoryType.MOTIVATIONAL)
    }
    val videoRatio: Flow<VideoRatio> = context.settingsStore.data.map {
        runCatching { VideoRatio.valueOf(it[ratio] ?: VideoRatio.PORTRAIT.name) }.getOrDefault(VideoRatio.PORTRAIT)
    }
    val customLogoPath: Flow<String?> = context.settingsStore.data.map { it[customLogoPathKey] }

    suspend fun saveApiKey(value: String) {
        context.settingsStore.edit { prefs ->
            if (value.isBlank()) prefs.remove(apiKey) else prefs[apiKey] = secureKeyStore.encrypt(value.trim())
        }
    }
    suspend fun getApiKey(): String? {
        val encrypted = context.settingsStore.data.first()[apiKey] ?: return null
        return runCatching { secureKeyStore.decrypt(encrypted) }.getOrNull()
    }
    suspend fun saveStoryType(value: StoryType) { context.settingsStore.edit { it[storyType] = value.name } }
    suspend fun saveRatio(value: VideoRatio) { context.settingsStore.edit { it[ratio] = value.name } }
    suspend fun saveCustomLogoPath(value: String?) {
        context.settingsStore.edit { prefs -> if (value.isNullOrBlank()) prefs.remove(customLogoPathKey) else prefs[customLogoPathKey] = value }
    }
    val azureSpeechRegionValue: Flow<String> = context.settingsStore.data.map { it[azureSpeechRegion] ?: "centralindia" }
    val azureSpeechKeyConfigured: Flow<Boolean> = context.settingsStore.data.map { !it[azureSpeechKey].isNullOrBlank() }

    suspend fun saveAzureSpeechCredentials(key: String, region: String) {
        require(region.matches(Regex("[a-z0-9-]{3,32}"))) { "Enter a valid Azure Speech region, for example centralindia." }
        context.settingsStore.edit { prefs ->
            if (key.isNotBlank()) prefs[azureSpeechKey] = secureKeyStore.encrypt(key.trim())
            prefs[azureSpeechRegion] = region.trim().lowercase()
        }
    }

    suspend fun getAzureSpeechKey(): String? {
        val encrypted = context.settingsStore.data.first()[azureSpeechKey] ?: return null
        return runCatching { secureKeyStore.decrypt(encrypted) }.getOrNull()
    }
}
