package com.myspace.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.domain.VideoFrameRate
import com.myspace.app.domain.VideoQuality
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
    private val frameRateKey = stringPreferencesKey("video_frame_rate")
    private val videoQualityKey = stringPreferencesKey("video_quality")
    private val audioLanguageKey = stringPreferencesKey("audio_language")
    private val customLogoPathKey = stringPreferencesKey("custom_logo_path")

    val defaultType: Flow<StoryType> = context.settingsStore.data.map {
        runCatching { StoryType.valueOf(it[storyType] ?: StoryType.MOTIVATIONAL.name) }.getOrDefault(StoryType.MOTIVATIONAL)
    }
    val videoRatio: Flow<VideoRatio> = context.settingsStore.data.map {
        runCatching { VideoRatio.valueOf(it[ratio] ?: VideoRatio.PORTRAIT.name) }.getOrDefault(VideoRatio.PORTRAIT)
    }
    val videoFrameRate: Flow<VideoFrameRate> = context.settingsStore.data.map {
        runCatching { VideoFrameRate.valueOf(it[frameRateKey] ?: VideoFrameRate.FPS_30.name) }.getOrDefault(VideoFrameRate.FPS_30)
    }
    val videoQuality: Flow<VideoQuality> = context.settingsStore.data.map {
        runCatching { VideoQuality.valueOf(it[videoQualityKey] ?: VideoQuality.P360.name) }.getOrDefault(VideoQuality.P360)
    }
    val audioLanguage: Flow<AudioLanguage> = context.settingsStore.data.map {
        runCatching { AudioLanguage.valueOf(it[audioLanguageKey] ?: AudioLanguage.HINDI.name) }.getOrDefault(AudioLanguage.HINDI)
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
    suspend fun saveVideoFrameRate(value: VideoFrameRate) { context.settingsStore.edit { it[frameRateKey] = value.name } }
    suspend fun saveVideoQuality(value: VideoQuality) { context.settingsStore.edit { it[videoQualityKey] = value.name } }
    suspend fun saveAudioLanguage(value: AudioLanguage) { context.settingsStore.edit { it[audioLanguageKey] = value.name } }
    suspend fun saveCustomLogoPath(value: String?) {
        context.settingsStore.edit { prefs -> if (value.isNullOrBlank()) prefs.remove(customLogoPathKey) else prefs[customLogoPathKey] = value }
    }

}
