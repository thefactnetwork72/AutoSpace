package com.myspace.app.data.repository

import android.content.Context
import com.myspace.app.data.local.StoryDao
import com.myspace.app.data.local.StoryEntity
import com.myspace.app.data.remote.GeminiService
import com.myspace.app.domain.Scene
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.StoryProject
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.data.settings.UserSettings
import com.myspace.app.media.GalleryExporter
import com.myspace.app.media.SceneImageSearch
import com.myspace.app.media.SceneImageLabeler
import dagger.hilt.android.qualifiers.ApplicationContext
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

        onStep("Automatically searching free image providers for every scene")
        val directory = File(context.filesDir, "projects/${System.currentTimeMillis()}").apply { mkdirs() }
        val imageSearch = SceneImageSearch()
        val customLogo = settings.customLogoPath.first()?.let(::File)
        val scenes = draftScenes.mapIndexed { index, scene ->
            onStep("Searching scene ${index + 1} of ${draftScenes.size} across available providers")
            val image = File(directory, "scene_${scene.id}.png")
            val searchedImage = imageSearch.create(scene, image, settings.getUnsplashAccessKey())
            check(searchedImage != null && image.exists() && image.length() > 0L) {
                "Scene ${index + 1}: image search failed. No fallback image was used; video generation stopped."
            }
            // Keep scene visuals clean: no narration or captions burned into the image.
            SceneImageLabeler.applyLogo(image, customLogo, searchedImage.attribution)
            scene.copy(
                imagePath = image.absolutePath,
                isFallbackImage = false,
                imageAttribution = searchedImage.attribution,
                imageAttributionUrl = searchedImage.attributionUrl
            )
        }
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

    suspend fun saveToSaved(project: StoryProject): Long {
        val videoPath = project.videoPath ?: throw IllegalStateException("Render the video before saving.")
        val videoFile = File(videoPath)
        if (!videoFile.exists()) throw IllegalStateException("Rendered video file is missing.")
        GalleryExporter.publish(context, videoFile)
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

}
