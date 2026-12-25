package com.myspace.app.media

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.myspace.app.domain.Scene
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
        // WorkManager Data is limited to 10 KB. Scene descriptions/prompts can exceed
        // that limit, so the ViewModel stores the payload in app cache and passes a path.
        val scenesFilePath = inputData.getString(KEY_SCENES_PATH)
        val json = if (!scenesFilePath.isNullOrBlank()) {
            val scenesFile = File(scenesFilePath)
            if (!scenesFile.isFile || scenesFile.length() <= 0L) {
                return Result.failure(androidx.work.workDataOf(KEY_ERROR to "Scene data file is missing or empty. Please generate the story again."))
            }
            scenesFile.readText(Charsets.UTF_8)
        } else {
            // Backward compatibility for any already-enqueued older work request.
            inputData.getString(KEY_SCENES)
                ?: return Result.failure(androidx.work.workDataOf(KEY_ERROR to "Scene data was not supplied to the renderer."))
        }
        val scenes = runCatching { Json.decodeFromString<List<Scene>>(json) }.getOrElse { error ->
            Log.e("AutoSpaceRender", "Could not decode scene payload", error)
            return Result.failure(androidx.work.workDataOf(KEY_ERROR to "Scene data is invalid: ${error.message ?: error.javaClass.simpleName}"))
        }
        if (scenes.size !in 8..10) {
            return Result.failure(androidx.work.workDataOf(KEY_ERROR to "Renderer expected 8–10 scenes but received ${scenes.size}."))
        }
        val ratio = inputData.getString(KEY_RATIO) ?: "9:16"
        val language = runCatching { AudioLanguage.valueOf(inputData.getString(KEY_AUDIO_LANGUAGE) ?: AudioLanguage.HINDI.name) }.getOrDefault(AudioLanguage.HINDI)
        val frameRate = inputData.getInt(KEY_FRAME_RATE, 30)
        val quality = inputData.getInt(KEY_VIDEO_QUALITY, 360)
        val logoPath = inputData.getString(KEY_LOGO_PATH)
        val logoFile = logoPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
        return try {
            setForeground(foregroundInfo())
            val movieDirectory = applicationContext.getExternalFilesDir("Movies")
                ?: File(applicationContext.filesDir, "Movies")
            val output = File(movieDirectory, "MySpace_${System.currentTimeMillis()}.mp4")
            // Refresh the small online motion catalog before frame generation.
            // The library falls back to its cached catalog if the network fails.
            RemoteMotionLibrary.refresh(applicationContext)
            FineGymPoseLibrary.refresh(applicationContext)
            VideoRenderer(NarrationGenerator()).render(applicationContext, scenes, output, ratio, language, frameRate, quality, logoFile)
            Result.success(androidx.work.workDataOf(KEY_OUTPUT to output.absolutePath))
        } catch (error: Exception) {
            // Preserve the real failure reason for the UI and Logcat instead of
            // collapsing message-less Media3/Android exceptions into a generic error.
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
        const val KEY_RATIO = "video_ratio"
        const val KEY_AUDIO_LANGUAGE = "audio_language"
        const val KEY_FRAME_RATE = "frame_rate"
        const val KEY_VIDEO_QUALITY = "video_quality"
        const val KEY_LOGO_PATH = "custom_logo_path"
        const val KEY_OUTPUT = "output_path"
        const val KEY_ERROR = "error"
    }
}
