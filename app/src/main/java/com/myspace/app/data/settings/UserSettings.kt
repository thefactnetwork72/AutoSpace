package com.myspace.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.VideoRatio
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

enum class SceneImageSource(val label: String, val description: String) {
    AI_HORDE("AI Horde", "Generate original scene images with the free community AI queue. Free image search is used if it fails."),
    FREE_IMAGE_SEARCH("Free Image Search", "Find real, openly licensed photos using Openverse and Wikimedia Commons. No API key required.")
}

private val Context.settingsStore by preferencesDataStore(name = "my_space_settings")

@Singleton
class UserSettings @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secureKeyStore: SecureKeyStore
) {
    private val apiKey = stringPreferencesKey("encrypted_gemini_api_key")
    private val storyType = stringPreferencesKey("default_story_type")
    private val ratio = stringPreferencesKey("video_ratio")
    private val audioLanguageKey = stringPreferencesKey("audio_language")
    private val customLogoPathKey = stringPreferencesKey("custom_logo_path")
    private val sceneImageSourceKey = stringPreferencesKey("scene_image_source")

    val defaultType: Flow<StoryType> = context.settingsStore.data.map {
        runCatching { StoryType.valueOf(it[storyType] ?: StoryType.MOTIVATIONAL.name) }
            .getOrDefault(StoryType.MOTIVATIONAL)
    }
    val videoRatio: Flow<VideoRatio> = context.settingsStore.data.map {
        runCatching { VideoRatio.valueOf(it[ratio] ?: VideoRatio.PORTRAIT.name) }
            .getOrDefault(VideoRatio.PORTRAIT)
    }

    val customLogoPath: Flow<String?> = context.settingsStore.data.map { it[customLogoPathKey] }

    val sceneImageSource: Flow<SceneImageSource> = context.settingsStore.data.map {
        runCatching { SceneImageSource.valueOf(it[sceneImageSourceKey] ?: SceneImageSource.AI_HORDE.name) }
            .getOrDefault(SceneImageSource.AI_HORDE)
    }

    val audioLanguage: Flow<AudioLanguage> = context.settingsStore.data.map {
        runCatching { AudioLanguage.valueOf(it[audioLanguageKey] ?: AudioLanguage.HINDI.name) }.getOrDefault(AudioLanguage.HINDI)
    }

    suspend fun saveApiKey(value: String) {
        context.settingsStore.edit { prefs ->
            if (value.isBlank()) prefs.remove(apiKey) else prefs[apiKey] = secureKeyStore.encrypt(value.trim())
        }
    }

    suspend fun getApiKey(): String? {
        val encrypted = context.settingsStore.data.first()[apiKey] ?: return null
        return runCatching { secureKeyStore.decrypt(encrypted) }.getOrNull()
    }

    suspend fun saveStoryType(value: StoryType) {
        context.settingsStore.edit { it[storyType] = value.name }
    }

    suspend fun saveRatio(value: VideoRatio) {
        context.settingsStore.edit { it[ratio] = value.name }
    }

    suspend fun saveSceneImageSource(value: SceneImageSource) {
        context.settingsStore.edit { it[sceneImageSourceKey] = value.name }
    }

    suspend fun saveCustomLogoPath(value: String?) {
        context.settingsStore.edit { prefs ->
            if (value.isNullOrBlank()) prefs.remove(customLogoPathKey) else prefs[customLogoPathKey] = value
        }
    }

    suspend fun saveAudioLanguage(value: AudioLanguage) {
        context.settingsStore.edit { it[audioLanguageKey] = value.name }
    }
}
