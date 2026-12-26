package com.myspace.app.media

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.myspace.app.domain.Scene
import com.myspace.app.media.AnimationPreparation
import com.myspace.app.domain.AudioLanguage
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import java.io.File
import androidx.core.app.NotificationCompat
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import android.content.pm.ServiceInfo
import androidx.core.content.getSystemService
import androidx.media3.common.util.UnstableApi

@UnstableApi
class RenderWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            // WorkManager Data is limited to 10 KB. Scene descriptions/prompts are stored
            // in app cache and only the path is passed to this worker.
            val scenesFilePath = inputData.getString(KEY_SCENES_PATH)
            val json = if (!scenesFilePath.isNullOrBlank()) {
                val scenesFile = File(scenesFilePath)
                require(scenesFile.isFile && scenesFile.length() > 0L) {
                    "Scene data file is missing or empty. Please generate the story again."
                }
                scenesFile.readText(Charsets.UTF_8).also {
                    require(it.isNotBlank()) { "Scene data file is blank. Please generate the story again." }
                }
            } else {
                // Backward compatibility for requests queued by older app versions.
                inputData.getString(KEY_SCENES)
                    ?: throw IllegalArgumentException("Scene data was not supplied to the renderer.")
            }

            val scenes = try {
                Json.decodeFromString<List<Scene>>(json)
            } catch (error: Exception) {
                throw IllegalArgumentException(
                    "Scene data is invalid: ${error.message ?: error.javaClass.simpleName}", error
                )
            }
            require(scenes.size in 8..10) {
                "Renderer expected 8–10 scenes but received ${scenes.size}."
            }

            val blueprintPath = inputData.getString(KEY_BLUEPRINT_PATH)
            val blueprint = if (!blueprintPath.isNullOrBlank()) {
                AnimationPreparation.read(File(blueprintPath))
            } else {
                val fallback = File(applicationContext.cacheDir, "legacy_blueprint_${id}.json")
                AnimationPreparation.prepare(scenes, fallback)
            }
            require(blueprint.scenes.size == scenes.size &&
                blueprint.scenes.map { it.sceneId } == scenes.map { it.id }) {
                "Prepared animation blueprint does not match the storyboard scenes."
            }

            val ratio = inputData.getString(KEY_RATIO) ?: "9:16"
            val language = runCatching {
                AudioLanguage.valueOf(inputData.getString(KEY_AUDIO_LANGUAGE) ?: AudioLanguage.HINDI.name)
            }.getOrDefault(AudioLanguage.HINDI)
            val frameRate = inputData.getInt(KEY_FRAME_RATE, 30).coerceIn(25, 30)
            val quality = inputData.getInt(KEY_VIDEO_QUALITY, 360).coerceIn(360, 720)
            val logoPath = inputData.getString(KEY_LOGO_PATH)
            val logoFile = logoPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }

            setForeground(foregroundInfo())
            val movieDirectory = applicationContext.getExternalFilesDir("Movies")
                ?: File(applicationContext.filesDir, "Movies")
            if (!movieDirectory.exists() && !movieDirectory.mkdirs()) {
                throw IllegalStateException("Could not create the video output folder.")
            }
            val output = File(movieDirectory, "AutoSpace_${System.currentTimeMillis()}.mp4")

            // Motion catalogs are optional enhancements. A network/cache failure must
            // never prevent the offline renderer from producing the video.
            runCatching { RemoteMotionLibrary.refresh(applicationContext) }
                .onFailure { Log.w("AutoSpaceRender", "Remote motion catalog unavailable; using built-in motion.", it) }
            runCatching { FineGymPoseLibrary.refresh(applicationContext) }
                .onFailure { Log.w("AutoSpaceRender", "Pose catalog unavailable; using built-in poses.", it) }

            val rendered = VideoRenderer(NarrationGenerator()).render(
                applicationContext, scenes, output, ratio, language, frameRate, quality, logoFile, blueprint
            )
            require(rendered.isFile && rendered.length() > 0L) {
                "Renderer completed without creating a playable video file."
            }
            Result.success(androidx.work.workDataOf(KEY_OUTPUT to rendered.absolutePath))
        } catch (error: Exception) {
            Log.e("AutoSpaceRender", "Video rendering failed", error)
            val causes = generateSequence(error as Throwable?) { it.cause }
                .take(6)
                .map { cause ->
                    val detail = cause.message?.takeIf(String::isNotBlank)
                    if (detail == null) cause.javaClass.simpleName
                    else "${cause.javaClass.simpleName}: $detail"
                }
                .distinct()
                .joinToString(" -> ")
                .take(1800)
            val message = causes.ifBlank { "Unknown rendering error (${error.javaClass.simpleName})." }
            Result.failure(androidx.work.workDataOf(KEY_ERROR to message))
        }
    }

    private fun foregroundInfo(): ForegroundInfo {
        val channelId = "my_space_render"
        val manager = applicationContext.getSystemService<NotificationManager>()
        if (Build.VERSION.SDK_INT >= 26) manager?.createNotificationChannel(
            NotificationChannel(channelId, "Video rendering", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("My Space")
            .setContentText("Rendering video to match narration length…")
            .setOngoing(true)
            .build()
        return when {
            Build.VERSION.SDK_INT >= 35 ->
                ForegroundInfo(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            Build.VERSION.SDK_INT >= 34 ->
                ForegroundInfo(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else -> ForegroundInfo(101, notification)
        }
    }

    companion object {
        const val KEY_SCENES = "scenes_json"
        const val KEY_SCENES_PATH = "scenes_json_path"
        const val KEY_BLUEPRINT_PATH = "animation_blueprint_path"
        const val KEY_RATIO = "video_ratio"
        const val KEY_AUDIO_LANGUAGE = "audio_language"
        const val KEY_FRAME_RATE = "frame_rate"
        const val KEY_VIDEO_QUALITY = "video_quality"
        const val KEY_LOGO_PATH = "custom_logo_path"
        const val KEY_OUTPUT = "output_path"
        const val KEY_ERROR = "error"
    }
}
