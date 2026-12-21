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

enum class NarrationEngine(val id: String, val label: String) {
    KITTEN_HINDI("kitten_hindi", "Kitten TTS 2 Nano Hindi"),
    ANDROID_NETWORK("android_network", "Android Network Voice")
}

enum class KittenHindiVoice(val id: String, val label: String, val gender: String) {
    PRIYA("priya", "Priya", "Female"),
    ANANYA("ananya", "Ananya", "Female"),
    ARJUN("arjun", "Arjun", "Male"),
    VIKRAM("vikram", "Vikram", "Male")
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
    private val narrationEngineKey = stringPreferencesKey("narration_engine")
    private val kittenHindiVoiceKey = stringPreferencesKey("kitten_hindi_voice")

    val defaultType: Flow<StoryType> = context.settingsStore.data.map {
        runCatching { StoryType.valueOf(it[storyType] ?: StoryType.MOTIVATIONAL.name) }.getOrDefault(StoryType.MOTIVATIONAL)
    }
    val videoRatio: Flow<VideoRatio> = context.settingsStore.data.map {
        runCatching { VideoRatio.valueOf(it[ratio] ?: VideoRatio.PORTRAIT.name) }.getOrDefault(VideoRatio.PORTRAIT)
    }
    val customLogoPath: Flow<String?> = context.settingsStore.data.map { it[customLogoPathKey] }
    val narrationEngine: Flow<NarrationEngine> = context.settingsStore.data.map {
        NarrationEngine.KITTEN_HINDI
    }
    val kittenHindiVoice: Flow<KittenHindiVoice> = context.settingsStore.data.map { prefs ->
        KittenHindiVoice.entries.firstOrNull { it.id == prefs[kittenHindiVoiceKey] } ?: KittenHindiVoice.VIKRAM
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
    suspend fun saveStoryType(value: StoryType) { context.settingsStore.edit { it[storyType] = value.name } }
    suspend fun saveRatio(value: VideoRatio) { context.settingsStore.edit { it[ratio] = value.name } }
    suspend fun saveCustomLogoPath(value: String?) {
        context.settingsStore.edit { prefs -> if (value.isNullOrBlank()) prefs.remove(customLogoPathKey) else prefs[customLogoPathKey] = value }
    }
    suspend fun saveAudioLanguage(value: AudioLanguage) { context.settingsStore.edit { it[audioLanguageKey] = value.name } }
    suspend fun saveNarrationEngine(value: NarrationEngine) {
        context.settingsStore.edit { it[narrationEngineKey] = NarrationEngine.KITTEN_HINDI.name }
    }
    suspend fun saveKittenHindiVoice(value: KittenHindiVoice) {
        context.settingsStore.edit { it[kittenHindiVoiceKey] = value.id }
    }
}
