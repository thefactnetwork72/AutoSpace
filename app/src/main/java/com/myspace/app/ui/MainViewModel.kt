package com.myspace.app.ui

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import androidx.lifecycle.AndroidViewModel
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.viewModelScope
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.myspace.app.data.local.StoryEntity
import com.myspace.app.data.repository.StoryRepository
import com.myspace.app.data.settings.UserSettings
import com.myspace.app.domain.GenerationStep
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.Scene
import com.myspace.app.domain.StoryProject
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.domain.VideoFrameRate
import com.myspace.app.domain.VideoQuality
import com.myspace.app.media.RenderWorker
import com.myspace.app.media.AnimationPreparation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class MainUiState(
    val storyType: StoryType = StoryType.MOTIVATIONAL,
    val topic: String = "",
    val step: GenerationStep = GenerationStep.IDLE,
    val progressMessage: String = "",
    val project: StoryProject? = null,
    val saved: List<StoryEntity> = emptyList(),
    val error: String? = null,
    val apiKeyConfigured: Boolean = false,
    val apiKeyValidated: Boolean = false,
    val apiKeyDraft: String = "",
    val ratio: VideoRatio = VideoRatio.PORTRAIT,
    val frameRate: VideoFrameRate = VideoFrameRate.FPS_30,
    val videoQuality: VideoQuality = VideoQuality.P360,
    val audioLanguage: AudioLanguage = AudioLanguage.HINDI,
    val customLogoPath: String? = null,
    val validatingKey: Boolean = false,
    val rendering: Boolean = false,
    val saving: Boolean = false
)

@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val repository: StoryRepository,
    private val settings: UserSettings
) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(MainUiState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repository.savedStories.collectLatest { _state.value = _state.value.copy(saved = it) }
        }
        viewModelScope.launch { settings.defaultType.collectLatest { _state.value = _state.value.copy(storyType = it) } }
        viewModelScope.launch { settings.videoRatio.collectLatest { _state.value = _state.value.copy(ratio = it) } }
        viewModelScope.launch { settings.videoFrameRate.collectLatest { _state.value = _state.value.copy(frameRate = it) } }
        viewModelScope.launch { settings.videoQuality.collectLatest { _state.value = _state.value.copy(videoQuality = it) } }
        viewModelScope.launch { settings.audioLanguage.collectLatest { _state.value = _state.value.copy(audioLanguage = it) } }
        viewModelScope.launch { settings.customLogoPath.collectLatest { _state.value = _state.value.copy(customLogoPath = it) } }
        viewModelScope.launch {
            _state.value = _state.value.copy(
                apiKeyConfigured = settings.getApiKey() != null
            )
        }
    }

    fun setType(type: StoryType) { _state.value = _state.value.copy(storyType = type) }
    fun setTopic(topic: String) { _state.value = _state.value.copy(topic = topic) }
    fun setApiKey(key: String) { _state.value = _state.value.copy(apiKeyDraft = key, apiKeyValidated = false) }
    fun setRatio(ratio: VideoRatio) { viewModelScope.launch { repository.saveRatio(ratio) } }
    fun setFrameRate(value: VideoFrameRate) { viewModelScope.launch { settings.saveVideoFrameRate(value) } }
    fun setVideoQuality(value: VideoQuality) { viewModelScope.launch { settings.saveVideoQuality(value) } }
    fun setAudioLanguage(language: AudioLanguage) { viewModelScope.launch { settings.saveAudioLanguage(language) } }
    fun saveCustomLogo(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val app = getApplication<Application>()
            val directory = File(app.filesDir, "branding").apply { mkdirs() }
            val destination = File(directory, "custom_logo")
            app.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Could not read the selected logo.")
            settings.saveCustomLogoPath(destination.absolutePath)
        }.onFailure { error ->
            _state.value = _state.value.copy(error = error.message ?: "Could not save custom logo.")
        }
    }

    fun removeCustomLogo() = viewModelScope.launch {
        settings.saveCustomLogoPath(null)
    }
    fun saveDefaultType(type: StoryType) { viewModelScope.launch { repository.saveDefaultType(type) } }

    fun saveApiKey() = viewModelScope.launch {
        runCatching { repository.saveApiKey(_state.value.apiKeyDraft) }
            .onSuccess { _state.value = _state.value.copy(apiKeyConfigured = _state.value.apiKeyDraft.isNotBlank(), error = null) }
            .onFailure { _state.value = _state.value.copy(error = it.message) }
    }

    fun validateApiKey() = viewModelScope.launch {
        val key = _state.value.apiKeyDraft.trim()
        if (key.isBlank()) { _state.value = _state.value.copy(error = "Paste your Gemini API key first."); return@launch }
        _state.value = _state.value.copy(validatingKey = true, error = null)
        runCatching { repository.validateApiKey(key) }
            .onSuccess { _state.value = _state.value.copy(validatingKey = false, apiKeyValidated = true, error = null) }
            .onFailure { _state.value = _state.value.copy(validatingKey = false, error = it.message) }
    }

    fun generate() = viewModelScope.launch {
        if (_state.value.rendering || _state.value.step in listOf(GenerationStep.WRITING, GenerationStep.SCENES, GenerationStep.IMAGES)) return@launch
        if (settings.getApiKey() == null) {
            _state.value = _state.value.copy(error = "Add your Gemini API key in Settings first.")
            return@launch
        }
        _state.value = _state.value.copy(step = GenerationStep.WRITING, error = null, project = null)
        runCatching {
            repository.generate(_state.value.storyType, _state.value.topic, _state.value.audioLanguage) { message ->
                val next = when (message) {
                    "Writing story" -> GenerationStep.WRITING
                    "Creating scenes" -> GenerationStep.SCENES
                    else -> GenerationStep.IMAGES
                }
                _state.value = _state.value.copy(step = next, progressMessage = message)
            }
        }.onSuccess { project ->
            // Scene instructions are ready; render directly into animated frames without still images.
            _state.value = _state.value.copy(
                project = project,
                step = GenerationStep.COMPLETE,
                progressMessage = "Scene instructions ready; starting 2D animation render."
            )
            renderVideo()
        }.onFailure {
            _state.value = _state.value.copy(step = GenerationStep.IDLE, error = it.message ?: "Generation failed.")
        }
    }

    @OptIn(markerClass = [UnstableApi::class])
    fun renderVideo() {
        if (_state.value.rendering) return
        val project = _state.value.project ?: return
        // WorkManager Data has a 10 KB limit; keep full scene JSON in app cache.
        viewModelScope.launch {
            var scenesFile: File? = null
            try {
                val scenesJson = Json.encodeToString(project.scenes)
                val preparedInput = withContext(Dispatchers.IO) {
                    val directory = File(getApplication<Application>().cacheDir, "render_input").apply { mkdirs() }
                    val token = System.currentTimeMillis()
                    val sceneFile = File(directory, "scenes_${token}.json").apply {
                        writeText(scenesJson, Charsets.UTF_8)
                        check(isFile && length() > 0L) { "Could not prepare scene data for video rendering." }
                    }
                    // Keep the prepared animation library in persistent app storage,
                    // not cacheDir: Android may clear cache files before the renderer reads them.
                    val libraryDirectory = File(
                        getApplication<Application>().filesDir,
                        "animation_library/project_${token}"
                    ).apply { mkdirs() }
                    val blueprintFile = File(libraryDirectory, "animation_blueprint.json")
                    AnimationPreparation.prepare(project.scenes, blueprintFile)
                    check(blueprintFile.isFile && blueprintFile.length() > 0L) {
                        "Could not prepare the complete animation blueprint."
                    }
                    sceneFile to blueprintFile
                }
                val preparedScenesFile = preparedInput.first
                val preparedBlueprintFile = preparedInput.second
                scenesFile = preparedScenesFile
                val request = OneTimeWorkRequestBuilder<RenderWorker>()
                    .setInputData(Data.Builder()
                        .putString(RenderWorker.KEY_SCENES_PATH, preparedScenesFile.absolutePath)
                        .putString(RenderWorker.KEY_BLUEPRINT_PATH, preparedBlueprintFile.absolutePath)
                        .putString(RenderWorker.KEY_RATIO, _state.value.ratio.label)
                        .putString(RenderWorker.KEY_AUDIO_LANGUAGE, _state.value.audioLanguage.name)
                        .putInt(RenderWorker.KEY_FRAME_RATE, _state.value.frameRate.fps)
                        .putInt(RenderWorker.KEY_VIDEO_QUALITY, _state.value.videoQuality.shortSide)
                        .putString(RenderWorker.KEY_LOGO_PATH, _state.value.customLogoPath)
                        .build())
                    .build()
                WorkManager.getInstance(getApplication()).enqueue(request)
                _state.value = _state.value.copy(rendering = true, step = GenerationStep.RENDERING, error = null, progressMessage = "Rendering in background.")
                WorkManager.getInstance(getApplication()).getWorkInfoByIdFlow(request.id).collectLatest { info ->
                    if (info?.state?.isFinished == true) {
                        val path = info.outputData.getString(RenderWorker.KEY_OUTPUT)
                        val error = info.outputData.getString(RenderWorker.KEY_ERROR)
                        if (path != null) {
                            _state.value.project?.let { p -> _state.value = _state.value.copy(project = p.copy(videoPath = path)) }
                            _state.value = _state.value.copy(rendering = false, step = GenerationStep.COMPLETE, progressMessage = "Video ready.")
                        } else {
                            _state.value = _state.value.copy(
                                rendering = false,
                                step = GenerationStep.IDLE,
                                error = error ?: "Video rendering failed (worker state: ${info.state.name}). Check free storage and retry."
                            )
                        }
                        withContext(Dispatchers.IO) { scenesFile?.delete() }
                    }
                }
            } catch (error: Exception) {
                withContext(Dispatchers.IO) { scenesFile?.delete() }
                _state.value = _state.value.copy(
                    rendering = false,
                    step = GenerationStep.IDLE,
                    error = "Could not start video rendering: ${error.message ?: error.javaClass.simpleName}"
                )
            }
        }
    }

    fun saveVideo() = viewModelScope.launch {
        val project = _state.value.project ?: return@launch
        val path = project.videoPath ?: return@launch
        if (_state.value.saved.any { it.videoPath == path } || _state.value.saving) return@launch
        _state.value = _state.value.copy(saving = true, error = null)
        runCatching { repository.saveToSaved(project) }
            .onFailure { _state.value = _state.value.copy(error = it.message ?: "Could not save video.") }
        _state.value = _state.value.copy(saving = false)
    }
    fun deleteStory(id: Long) = viewModelScope.launch { repository.delete(id) }
    fun clearError() { _state.value = _state.value.copy(error = null) }
}
