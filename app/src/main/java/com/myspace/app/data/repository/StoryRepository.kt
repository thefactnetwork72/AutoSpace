package com.myspace.app.data.repository

import android.content.Context
import com.myspace.app.data.local.StoryDao
import com.myspace.app.data.local.StoryEntity
import com.myspace.app.data.remote.GeminiService
import com.myspace.app.data.remote.Gemini2DVisualDesigner
import com.myspace.app.domain.Scene
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.StoryProject
import com.myspace.app.domain.StoryType
import com.myspace.app.domain.VideoRatio
import com.myspace.app.data.settings.UserSettings
import com.myspace.app.media.GalleryExporter
import com.myspace.app.media.GeminiVisualDesignImporter
import com.myspace.app.media.NarrationActionClassifier
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StoryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gemini: GeminiService,
    private val visualDesigner: Gemini2DVisualDesigner,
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
            val narrationRule = if (language == AudioLanguage.HINDI) {
                "Keep each narration in natural Hindi using Devanagari script only and concise enough for about 6 seconds of speech (usually 8–14 words)."
            } else {
                "Keep each narration in natural English only and concise enough for about 6 seconds of speech (usually 8–14 words). Do not use Hindi or Devanagari."
            }
            gemini.createScenes(
                key,
                "Correct this storyboard. It must contain 8, 9, or 10 chronological scenes. Every scene must have a unique positive integer ID; never reuse an ID. $narrationRule Every scene must have concise narration that fits naturally in about 6 seconds; set durationSec to 6. Keep 8–10 scenes, preferably 8, for a video near one minute; transitions are separate 2-second clips. Every scene must also include non-empty subject, action, and environment fields plus an objects array (empty only when no object is involved). The action must describe visible body movement and object contact. Preserve character identity, relationships, clothing details, location continuity, and object state across scenes. Each scene must advance the plot with a distinct physical action and match its narration exactly; include a clear start pose, contact/action moment, and end state. Match facial emotion and body language to the story beat. Scene descriptions must remain concise English. Return corrected JSON only. Original story:\n$story\nValidation error: ${error.message}",
                language
            )
        }

        onStep("Preparing story-specific 2D visual assets")
        val characterSeed = story.hashCode()
        val scenes = draftScenes.map { draftScene ->
            draftScene.copy(
                characterSeed = characterSeed,
                imagePath = null,
                isFallbackImage = false,
                imageAttribution = null,
                imageAttributionUrl = null
            )
        }
        // Generate one scene per Gemini request. A full 8-10 scene SVG package can
        // exceed the model response budget and arrive truncated, causing a false
        // storyboard/package scene-count mismatch.
        val designedScenes = JSONArray()
        scenes.forEachIndexed { index, scene ->
            if (NarrationActionClassifier.classify(scene.narration) == 0) {
                onStep("[UNSUPPORTED][WARNING] Scene ${scene.id}: narration contains no supported character action; no default or metadata-based action will be inferred.")
            }
            onStep("Designing 2D scene ${index + 1} of ${scenes.size}")
            val sceneDesign = runCatching {
                val firstAttempt = try {
                    visualDesigner.design(key, listOf(scene), compactOutput = true)
                } catch (firstError: Exception) {
                    if (firstError is kotlinx.coroutines.CancellationException) throw firstError
                    onStep("[WARNING][RETRY] Scene ${scene.id}: first visual-design request failed; retrying. Reason: ${firstError.message ?: firstError.javaClass.simpleName}")
                    visualDesigner.design(key, listOf(scene), compactOutput = true)
                }
                val sceneResponse = JSONObject(firstAttempt)
                val sceneDesigns = sceneResponse.optJSONArray("scenes")
                    ?: throw IllegalStateException("Gemini returned no visual design for scene ${scene.id}.")
                require(sceneDesigns.length() == 1 &&
                    sceneDesigns.optJSONObject(0)?.optString("sceneId") == scene.id.toString()
                ) { "Gemini visual design did not match storyboard scene ${scene.id}." }
                sceneDesigns.getJSONObject(0)
            }.getOrElse { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                // A missing or malformed Gemini design must not stop diagnostic
                // rendering. The importer builds a complete neutral stick-figure
                // scene for this ID and marks the resulting geometry as preview fallback.
                onStep("[MISSING][WARNING] Scene ${scene.id}: Gemini visual design unavailable or invalid; scene-specific design was skipped and a neutral preview scene will be used. Reason: ${error.message ?: error.javaClass.simpleName}")
                JSONObject().put("sceneId", scene.id.toString())
            }
            designedScenes.put(sceneDesign)
        }
        val visualDesignJson = JSONObject().put("scenes", designedScenes).toString()
        val importDiagnostics = mutableListOf<String>()
        val preparedPackage = try {
            withContext(Dispatchers.IO) {
                val directory = File(context.filesDir, "story_2d_animation_assets")
                check(directory.mkdirs() || directory.isDirectory) { "Could not create the 2D animation asset cache." }
                val storyId = "story_${System.currentTimeMillis()}_${story.hashCode().toUInt().toString(16)}"
                GeminiVisualDesignImporter().importAndPrepare(
                    json = visualDesignJson,
                    storyId = storyId,
                    scenes = scenes,
                    outputDirectory = directory,
                    // Preview rendering may proceed with valid visual layers and neutral
                    // fallback tracks when Gemini omits or corrupts individual joint tracks.
                    allowPartialAnimation = true,
                    onDiagnostic = { importDiagnostics += it }
                )
            }
        } catch (error: Exception) {
            importDiagnostics.forEach { onStep(it) }
            onStep("[ERROR][INVALID] 2D visual package import failed: ${error.message ?: error.javaClass.simpleName}")
            throw error
        }
        importDiagnostics.forEach { onStep(it) }
        return StoryProject(title, story, scenes, visualDesignPath = preparedPackage.planFile.absolutePath)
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
        if (!videoFile.isFile || videoFile.length() <= 0L) {
            throw IllegalStateException("Rendered video file is missing or empty.")
        }
        checkNotNull(GalleryExporter.publish(context, videoFile)) {
            "Video could not be saved to the phone gallery. Check storage permission and free space, then try again."
        }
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
    suspend fun validateApiKey(key: String) = gemini.validateApiKey(key)
    suspend fun saveDefaultType(type: StoryType) = settings.saveStoryType(type)
    suspend fun saveRatio(ratio: VideoRatio) = settings.saveRatio(ratio)

}
