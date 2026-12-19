package com.myspace.app.data.repository

import android.content.Context
import com.myspace.app.data.local.StoryDao
import com.myspace.app.data.local.StoryEntity
import com.myspace.app.data.remote.GeminiService
import com.myspace.app.data.remote.AiHordeImageService
import com.myspace.app.domain.Scene
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.StoryProject
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.data.settings.UserSettings
import com.myspace.app.data.settings.SceneImageSource
import com.myspace.app.media.GalleryExporter
import com.myspace.app.media.SceneFallbackImageGenerator
import com.myspace.app.media.SceneImageLabeler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StoryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gemini: GeminiService,
    private val aiHorde: AiHordeImageService,
    private val dao: StoryDao,
    private val settings: UserSettings
) {
    val savedStories: Flow<List<StoryEntity>> = dao.observeAll()

    suspend fun generate(type: StoryType, topic: String, language: AudioLanguage, onStep: suspend (String) -> Unit): StoryProject {
        val key = settings.getApiKey() ?: throw IllegalStateException("Gemini API key missing. Open Settings and add your key.")
        onStep("Writing story")
        val story = gemini.writeStory(key, type, topic, language)
        onStep("Creating scenes")
        val (title, draftScenes) = try {
            gemini.createScenes(key, story, language)
        } catch (error: org.json.JSONException) {
            gemini.createScenes(key, "Return corrected valid JSON only. Original story:\n$story\nPrevious JSON parsing error: ${error.message}", language)
        } catch (error: IllegalArgumentException) {
            gemini.createScenes(key, "Correct this storyboard. It must contain 5 or 6 scenes totaling exactly 30 seconds. Original story:\n$story\nValidation error: ${error.message}", language)
        }

        val imageSource = settings.sceneImageSource.first()
        onStep(if (imageSource == SceneImageSource.FREE_IMAGE_SEARCH) "Searching free scene images" else "Generating scene images with AI Horde")
        val ratio = settings.firstRatio()
        val directory = File(context.filesDir, "projects/${System.currentTimeMillis()}").apply { mkdirs() }
        val fallbackGenerator = SceneFallbackImageGenerator()
        val customLogo = settings.customLogoPath.first()?.let(::File)
        var useFallback = false
        var fallbackCount = 0
        var aiHordeImageRequested = false
        val scenes = draftScenes.mapIndexed { index, scene ->
            val image = File(directory, "scene_${scene.id}.png")
            var usedFallback = false
            if (imageSource == SceneImageSource.FREE_IMAGE_SEARCH) {
                onStep("Free image search: scene ${index + 1} of ${draftScenes.size}")
                fallbackGenerator.create(scene, image)
                SceneImageLabeler.apply(image, "", customLogo)
                usedFallback = true
                fallbackCount++
            } else if (!useFallback) {
                try {
                    if (aiHordeImageRequested) {
                        onStep("Waiting 30 seconds before generating the next scene image")
                        delay(30_000L)
                    }
                    aiHordeImageRequested = true
                    onStep("AI Horde image ${index + 1} of ${draftScenes.size}")
                    aiHorde.generateSceneImage(scene.visualPrompt, image, ratio)
                    // Keep scene visuals clean: no narration or captions burned into the image.
                    SceneImageLabeler.apply(image, "", customLogo)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (imageError: Exception) {
                    // If AI Horde is unavailable, switch to real free photos for this and later scenes.
                    useFallback = true
                    usedFallback = true
                    fallbackCount++
                    onStep("AI image unavailable; searching free photos for scene ${index + 1}")
                    fallbackGenerator.create(scene, image)
                    SceneImageLabeler.apply(image, "", customLogo)
                }
            } else {
                usedFallback = true
                fallbackCount++
                onStep("Free image search: scene ${index + 1} of ${draftScenes.size}")
                fallbackGenerator.create(scene, image)
                SceneImageLabeler.apply(image, "", customLogo)
            }
            scene.copy(imagePath = image.absolutePath, isFallbackImage = usedFallback)
        }
        if (fallbackCount > 0) onStep("Free image search supplied real scene photos for $fallbackCount scene(s)")
        return StoryProject(title, story, scenes)
    }

    suspend fun save(project: StoryProject, videoPath: String? = project.videoPath): Long {
        return dao.insert(StoryEntity(
            title = project.title,
            story = project.story,
            scenesJson = Json.encodeToString(project.scenes),
            videoPath = videoPath,
            createdAt = project.createdAt
        ))
    }

    suspend fun delete(id: Long) {
        val entity = dao.getById(id)
        if (entity != null) {
            runCatching {
                Json.decodeFromString<List<Scene>>(entity.scenesJson).forEach { scene ->
                    scene.imagePath?.let { File(it).delete() }
                }
            }
            entity.videoPath?.let { path ->
                val file = File(path)
                runCatching { GalleryExporter.deleteByDisplayName(context, file.name) }
                file.delete()
            }
        }
        dao.delete(id)
    }
    suspend fun saveApiKey(key: String) = settings.saveApiKey(key)
    suspend fun validateApiKey(key: String): String = gemini.writeStory(key, StoryType.EDUCATIONAL, "Write one sentence about learning.", AudioLanguage.HINDI)
    suspend fun saveDefaultType(type: StoryType) = settings.saveStoryType(type)
    suspend fun saveRatio(ratio: VideoRatio) = settings.saveRatio(ratio)

    private suspend fun UserSettings.firstRatio(): String = videoRatio.first().label
}
