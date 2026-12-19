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

enum class SceneImageSource(val label: String, val description: String, val requiresApiKey: Boolean = false) {
    OPENVERSE("Openverse", "Free openly licensed photos; no API key required."),
    WIKIMEDIA("Wikimedia Commons", "CC0 and public-domain photos; no API key required."),
    PIXABAY("Pixabay", "Free stock photos matched to each scene; requires a free Pixabay API key.", true),
    PEXELS("Pexels", "Free stock photos matched to each scene; requires a free Pexels API key.", true),
    UNSPLASH("Unsplash", "Free photo search matched to each scene; requires an Unsplash access key.", true)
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
    private val openverseKey = stringPreferencesKey("encrypted_openverse_key")
    private val wikimediaKey = stringPreferencesKey("encrypted_wikimedia_key")
    private val pixabayKey = stringPreferencesKey("encrypted_pixabay_key")
    private val pexelsKey = stringPreferencesKey("encrypted_pexels_key")
    private val unsplashKey = stringPreferencesKey("encrypted_unsplash_key")

    val defaultType: Flow<StoryType> = context.settingsStore.data.map {
        runCatching { StoryType.valueOf(it[storyType] ?: StoryType.MOTIVATIONAL.name) }.getOrDefault(StoryType.MOTIVATIONAL)
    }
    val videoRatio: Flow<VideoRatio> = context.settingsStore.data.map {
        runCatching { VideoRatio.valueOf(it[ratio] ?: VideoRatio.PORTRAIT.name) }.getOrDefault(VideoRatio.PORTRAIT)
    }
    val customLogoPath: Flow<String?> = context.settingsStore.data.map { it[customLogoPathKey] }
    val sceneImageSource: Flow<SceneImageSource> = context.settingsStore.data.map {
        runCatching { SceneImageSource.valueOf(it[sceneImageSourceKey] ?: SceneImageSource.OPENVERSE.name) }
            .getOrDefault(SceneImageSource.OPENVERSE)
    }
    val audioLanguage: Flow<AudioLanguage> = context.settingsStore.data.map {
        runCatching { AudioLanguage.valueOf(it[audioLanguageKey] ?: AudioLanguage.HINDI.name) }.getOrDefault(AudioLanguage.HINDI)
    }

    suspend fun saveApiKey(value: String) = saveEncrypted(apiKey, value)
    suspend fun getApiKey(): String? = getDecrypted(apiKey)
    suspend fun saveImageSearchApiKey(source: SceneImageSource, value: String) {
        val key = when (source) {
            SceneImageSource.OPENVERSE -> openverseKey
            SceneImageSource.WIKIMEDIA -> wikimediaKey
            SceneImageSource.PIXABAY -> pixabayKey
            SceneImageSource.PEXELS -> pexelsKey
            SceneImageSource.UNSPLASH -> unsplashKey
        }
        saveEncrypted(key, value)
    }
    suspend fun getImageSearchApiKey(source: SceneImageSource): String? {
        val key = when (source) {
            SceneImageSource.OPENVERSE -> openverseKey
            SceneImageSource.WIKIMEDIA -> wikimediaKey
            SceneImageSource.PIXABAY -> pixabayKey
            SceneImageSource.PEXELS -> pexelsKey
            SceneImageSource.UNSPLASH -> unsplashKey
        }
        return getDecrypted(key)
    }
    private suspend fun saveEncrypted(key: androidx.datastore.preferences.core.Preferences.Key<String>, value: String) {
        context.settingsStore.edit { prefs ->
            if (value.isBlank()) prefs.remove(key) else prefs[key] = secureKeyStore.encrypt(value.trim())
        }
    }
    private suspend fun getDecrypted(key: androidx.datastore.preferences.core.Preferences.Key<String>): String? {
        val encrypted = context.settingsStore.data.first()[key] ?: return null
        return runCatching { secureKeyStore.decrypt(encrypted) }.getOrNull()
    }
    suspend fun saveStoryType(value: StoryType) { context.settingsStore.edit { it[storyType] = value.name } }
    suspend fun saveRatio(value: VideoRatio) { context.settingsStore.edit { it[ratio] = value.name } }
    suspend fun saveSceneImageSource(value: SceneImageSource) { context.settingsStore.edit { it[sceneImageSourceKey] = value.name } }
    suspend fun saveCustomLogoPath(value: String?) {
        context.settingsStore.edit { prefs -> if (value.isNullOrBlank()) prefs.remove(customLogoPathKey) else prefs[customLogoPathKey] = value }
    }
    suspend fun saveAudioLanguage(value: AudioLanguage) { context.settingsStore.edit { it[audioLanguageKey] = value.name } }
}
