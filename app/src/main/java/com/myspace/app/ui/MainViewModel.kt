package com.myspace.app.ui

import android.app.Application
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.viewModelScope
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import com.myspace.app.data.local.StoryEntity
import com.myspace.app.data.repository.StoryRepository
import com.myspace.app.data.settings.UserSettings
import com.myspace.app.domain.GenerationStep
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.StoryProject
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.domain.VideoFrameRate
import com.myspace.app.domain.VideoQuality
import com.myspace.app.media.RenderWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import com.myspace.app.media.DiagnosticLogStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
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
    val diagnostics: List<String> = emptyList(),
    val apiKeyConfigured: Boolean = false,
    val apiKeyValidated: Boolean = false,
    val apiKeyDraft: String = "",
    val apiKeyMessage: String? = null,
    val ratio: VideoRatio = VideoRatio.PORTRAIT,
    val frameRate: VideoFrameRate = VideoFrameRate.FPS_30,
    val videoQuality: VideoQuality = VideoQuality.P360,
    val audioLanguage: AudioLanguage = AudioLanguage.HINDI,
    val customLogoPath: String? = null,
    val validatingKey: Boolean = false,
    val rendering: Boolean = false,
    val saving: Boolean = false
)

@androidx.media3.common.util.UnstableApi
@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val repository: StoryRepository,
    private val settings: UserSettings
) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(MainUiState())
    private var apiKeyValidationJob: Job? = null
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { restoreRenderSession() }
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
                apiKeyDraft = settings.getApiKey().orEmpty(),
                apiKeyConfigured = settings.getApiKey() != null
            )
        }
    }

    fun setType(type: StoryType) { _state.value = _state.value.copy(storyType = type) }
    fun setTopic(topic: String) { _state.value = _state.value.copy(topic = topic) }
    fun setApiKey(key: String) {
        apiKeyValidationJob?.cancel()
        _state.value = _state.value.copy(
            apiKeyDraft = key,
            apiKeyValidated = false,
            validatingKey = false,
            apiKeyMessage = if (key.isBlank()) null else "Waiting to check API key…"
        )
        if (key.isBlank()) return
        apiKeyValidationJob = viewModelScope.launch {
            delay(700)
            if (_state.value.apiKeyDraft != key) return@launch
            _state.value = _state.value.copy(validatingKey = true, apiKeyMessage = "Checking API key…")
            try {
                repository.validateApiKey(key.trim())
                repository.saveApiKey(key.trim())
                if (_state.value.apiKeyDraft == key) {
                    _state.value = _state.value.copy(
                        apiKeyConfigured = true,
                        apiKeyValidated = true,
                        validatingKey = false,
                        apiKeyMessage = "API key verified and saved securely.",
                        error = null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (_state.value.apiKeyDraft == key) {
                    val detail = error.message.orEmpty()
                    val incorrect = detail.contains("Incorrect API key", true) ||
                        detail.contains("API key invalid", true) ||
                        detail.contains("API_KEY_INVALID", true)
                    _state.value = _state.value.copy(
                        validatingKey = false,
                        apiKeyValidated = false,
                        apiKeyMessage = if (incorrect) "Incorrect API key" else detail.ifBlank { "Could not validate API key. Check your internet connection and try again." }
                    )
                }
            }
        }
    }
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



    @UnstableApi
    fun generate() = viewModelScope.launch {
        if (_state.value.rendering || _state.value.step in listOf(GenerationStep.WRITING, GenerationStep.SCENES, GenerationStep.IMAGES)) return@launch
        if (settings.getApiKey() == null) {
            _state.value = _state.value.copy(error = "Add your Gemini API key in Settings first.")
            return@launch
        }
        _state.value = _state.value.copy(step = GenerationStep.WRITING, error = null, diagnostics = emptyList(), project = null)
        runCatching {
            repository.generate(_state.value.storyType, _state.value.topic, _state.value.audioLanguage) { message ->
                // Repository emits visual-design validation issues through this progress callback.
                // Route only issue entries into the session diagnostics list; normal progress stays out.
                if (DiagnosticLogStore.isIssue(message)) addDiagnostic(message)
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
            val detail = diagnosticMessage(it)
            _state.value = _state.value.copy(step = GenerationStep.IDLE, error = detail)
            addDiagnostic("GENERATION ERROR: " + detail)
        }
    }

    @UnstableApi
    fun renderVideo() = viewModelScope.launch {
        val project = _state.value.project ?: run {
            addDiagnostic("[ERROR][RENDER] Render request ignored because no generated story is available.")
            return@launch
        }
        if (_state.value.rendering) return@launch
        val planPath = project.visualDesignPath
        if (planPath.isNullOrBlank() || !File(planPath).isFile || File(planPath).length() <= 0L) {
            val message = "Saved story-specific 2D animation plan is missing or empty. Generate the story again."
            _state.value = _state.value.copy(
                rendering = false,
                step = GenerationStep.ERROR,
                error = message,
                progressMessage = "Animation package validation failed."
            )
            addDiagnostic("[ERROR][RENDER] " + message)
            return@launch
        }
        _state.value = _state.value.copy(
            rendering = true,
            step = GenerationStep.RENDERING,
            error = null,
            progressMessage = "Queueing persistent 2D video render…"
        )
        val app = getApplication<Application>()
        runCatching {
            require(project.scenes.size in 8..10) {
                "Renderer requires 8–10 scenes; received ${project.scenes.size}."
            }
            // WorkManager jobs can outlive the app process. Keep their input outside
            // cacheDir so Android cache eviction cannot delete scene data before the worker reads it.
            val renderInputDirectory = File(app.filesDir, "render_jobs/${java.util.UUID.randomUUID()}").apply {
                check(mkdirs() || isDirectory) { "Could not create durable render input storage." }
            }
            val scenesFile = File(renderInputDirectory, "scenes.json")
            scenesFile.writeText(Json.encodeToString(project.scenes), Charsets.UTF_8)
            check(scenesFile.isFile && scenesFile.length() > 0L) {
                "Could not save scene data for the render worker."
            }
            val projectFile = File(renderInputDirectory, "project.json")
            projectFile.writeText(Json.encodeToString(project), Charsets.UTF_8)
            check(projectFile.isFile && projectFile.length() > 0L) {
                "Could not save project state for render recovery."
            }
            renderPreferences(app).edit()
                .putString(PREF_RENDER_PROJECT_PATH, projectFile.absolutePath)
                .apply()
            val input = Data.Builder()
                .putString(RenderWorker.KEY_SCENES_PATH, scenesFile.absolutePath)
                .putString(RenderWorker.KEY_ANIMATION_PLAN_PATH, planPath)
                .putString(RenderWorker.KEY_RATIO, _state.value.ratio.label)
                .putString(RenderWorker.KEY_AUDIO_LANGUAGE, _state.value.audioLanguage.name)
                .putInt(RenderWorker.KEY_FRAME_RATE, _state.value.frameRate.fps)
                .putInt(RenderWorker.KEY_VIDEO_QUALITY, _state.value.videoQuality.shortSide)
                .putString(RenderWorker.KEY_LOGO_PATH, _state.value.customLogoPath)
                .build()
            val request = OneTimeWorkRequestBuilder<RenderWorker>()
                .setInputData(input)
                .build()
            val workManager = WorkManager.getInstance(app)
            addDiagnostic("[WARNING][RENDER] Persistent render worker queued: ${request.id}.")
            _state.value = _state.value.copy(progressMessage = "Render job queued; waiting for Android to start it.")
            workManager.enqueue(request)
            renderPreferences(app).edit().putString(PREF_RENDER_WORK_ID, request.id.toString()).apply()
            awaitRenderCompletion(workManager, request.id, project)
        }.onFailure { error ->
            if (error is CancellationException) throw error
            renderPreferences(app).edit().remove(PREF_RENDER_WORK_ID).apply()
            val detail = diagnosticMessage(error)
            _state.value = _state.value.copy(
                rendering = false,
                step = GenerationStep.ERROR,
                error = detail,
                progressMessage = "Persistent 2D render failed."
            )
            addDiagnostic("[ERROR][RENDER] " + detail)
        }
    }

    private fun renderPreferences(app: Application) =
        app.getSharedPreferences(PREF_RENDER_SESSION, Application.MODE_PRIVATE)

    @UnstableApi
    private suspend fun restoreRenderSession() {
        val app = getApplication<Application>()
        val preferences = renderPreferences(app)
        val projectFile = preferences.getString(PREF_RENDER_PROJECT_PATH, null)?.let(::File)
        val project = runCatching {
            projectFile?.takeIf { it.isFile && it.length() > 0L }?.readText(Charsets.UTF_8)
                ?.let { Json.decodeFromString<StoryProject>(it) }
        }.getOrNull()
        if (project == null) {
            preferences.edit().remove(PREF_RENDER_WORK_ID).remove(PREF_RENDER_PROJECT_PATH).apply()
            return
        }
        _state.value = _state.value.copy(
            project = project,
            rendering = false,
            step = GenerationStep.COMPLETE,
            error = null,
            progressMessage = if (project.videoPath?.let(::File)?.isFile == true)
                "Restored previously rendered video."
            else "Restored story; render can be retried."
        )
        val workId = preferences.getString(PREF_RENDER_WORK_ID, null) ?: return
        val id = runCatching { java.util.UUID.fromString(workId) }.getOrNull() ?: run {
            preferences.edit().remove(PREF_RENDER_WORK_ID).apply()
            return
        }
        _state.value = _state.value.copy(
            rendering = true,
            step = GenerationStep.RENDERING,
            progressMessage = "Reconnecting to the active render job…"
        )
        runCatching {
            awaitRenderCompletion(WorkManager.getInstance(app), id, project)
        }.onFailure { error ->
            if (error is CancellationException) throw error
            preferences.edit().remove(PREF_RENDER_WORK_ID).apply()
            val detail = diagnosticMessage(error)
            _state.value = _state.value.copy(
                rendering = false,
                step = GenerationStep.ERROR,
                error = detail,
                progressMessage = "Recovered render job failed."
            )
            addDiagnostic("[ERROR][RENDER] Recovered job: " + detail)
        }
    }

    @androidx.media3.common.util.UnstableApi
    private suspend fun awaitRenderCompletion(
        workManager: WorkManager,
        workId: java.util.UUID,
        project: StoryProject
    ) {
        val completed = workManager.getWorkInfoByIdFlow(workId).first { info ->
            info != null && info.state.isFinished
        } ?: throw IllegalStateException("Render worker status could not be read.")
        when (completed.state) {
            WorkInfo.State.SUCCEEDED -> {
                val outputPath = completed.outputData.getString(RenderWorker.KEY_OUTPUT)
                    ?: throw IllegalStateException("Render worker succeeded without an output path.")
                val rendered = File(outputPath)
                check(rendered.isFile && rendered.length() > 0L) {
                    "Render worker reported success, but the MP4 is missing or empty."
                }
                val completedProject = project.copy(videoPath = rendered.absolutePath)
                val app = getApplication<Application>()
                renderPreferences(app).getString(PREF_RENDER_PROJECT_PATH, null)?.let { path ->
                    runCatching { File(path).writeText(Json.encodeToString(completedProject), Charsets.UTF_8) }
                }
                renderPreferences(app).edit().remove(PREF_RENDER_WORK_ID).apply()
                _state.value = _state.value.copy(
                    project = completedProject,
                    rendering = false,
                    step = GenerationStep.COMPLETE,
                    error = null,
                    progressMessage = "Story-specific 2D animation video ready."
                )
            }
            WorkInfo.State.FAILED -> {
                val detail = completed.outputData.getString(RenderWorker.KEY_ERROR)
                    ?: "Render worker failed without an error message."
                throw IllegalStateException(detail)
            }
            WorkInfo.State.CANCELLED -> throw CancellationException("Video render was cancelled by Android.")
            else -> throw IllegalStateException("Render worker ended in unexpected state: ${completed.state}.")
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
    fun addDiagnostic(message: String) {
        val app = getApplication<Application>()
        DiagnosticLogStore.append(app, message)
        _state.value = _state.value.copy(diagnostics = DiagnosticLogStore.read(app, 250))
    }

    private fun diagnosticMessage(error: Throwable): String = generateSequence(error) { it.cause }
        .take(8)
        .map { it.javaClass.simpleName + ": " + (it.message?.takeIf(String::isNotBlank) ?: "No detail") }
        .distinct()
        .joinToString("\nCaused by: ")
        .take(5000)

    fun clearError() { _state.value = _state.value.copy(error = null) }

    companion object {
        private const val PREF_RENDER_SESSION = "autospace_render_session"
        private const val PREF_RENDER_WORK_ID = "render_work_id"
        private const val PREF_RENDER_PROJECT_PATH = "render_project_path"
    }
}
