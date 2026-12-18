package com.myspace.app.data.repository

import android.content.Context
import com.myspace.app.data.local.StoryDao
import com.myspace.app.data.local.StoryEntity
import com.myspace.app.data.remote.GeminiService
import com.myspace.app.domain.Scene
import com.myspace.app.domain.StoryProject
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.data.settings.UserSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow\nimport kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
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

    suspend fun generate(type: StoryType, topic: String, onStep: suspend (String) -> Unit): StoryProject {
        val key = settings.getApiKey() ?: throw IllegalStateException("Gemini API key missing. Open Settings and add your key.")
        onStep("Writing story")
        val story = gemini.writeStory(key, type, topic)
        onStep("Creating scenes")
        val (title, draftScenes) = runCatching { gemini.createScenes(key, story) }.getOrElse {
            // One strict retry is intentionally used for malformed or invalid scene JSON.
            gemini.createScenes(key, "Return a corrected storyboard only. Original story:\n$story\nValidation error: ${it.message}")
        }
        onStep("Generating images")
        val ratio = settings.videoRatio.firstRatio()
        val directory = File(context.filesDir, "projects/${System.currentTimeMillis()}").apply { mkdirs() }
        val scenes = draftScenes.map { scene ->
            val image = File(directory, "scene_${scene.id}.png")
            gemini.generateSceneImage(key, scene.visualPrompt, image, ratio)
            scene.copy(imagePath = image.absolutePath)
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

    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun saveApiKey(key: String) = settings.saveApiKey(key)
    suspend fun validateApiKey(key: String): String = gemini.writeStory(key, StoryType.EDUCATIONAL, "Write one sentence about learning.")
    suspend fun saveDefaultType(type: StoryType) = settings.saveStoryType(type)
    suspend fun saveRatio(ratio: VideoRatio) = settings.saveRatio(ratio)

    private suspend fun UserSettings.firstRatio(): String = videoRatio.first().label
}
