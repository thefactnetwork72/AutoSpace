package com.myspace.app.media

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.myspace.app.domain.Scene
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import java.io.File
import androidx.core.app.NotificationCompat
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.content.pm.ServiceInfo
import androidx.core.content.getSystemService
import androidx.media3.common.util.UnstableApi

@UnstableApi
class RenderWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val json = inputData.getString(KEY_SCENES) ?: return Result.failure()
        val scenes = runCatching { Json.decodeFromString<List<Scene>>(json) }.getOrElse { return Result.failure() }
        val ratio = inputData.getString(KEY_RATIO) ?: "9:16"
        val audioLanguage = inputData.getString(KEY_AUDIO_LANGUAGE) ?: "hi-IN"
        val narrationEngine = inputData.getString(KEY_NARRATION_ENGINE) ?: "android_network"
        val kittenVoice = inputData.getString(KEY_KITTEN_VOICE) ?: "vikram"
        return try {
            setForeground(foregroundInfo())
            val movieDirectory = applicationContext.getExternalFilesDir("Movies")
                ?: File(applicationContext.filesDir, "Movies")
            val output = File(movieDirectory, "MySpace_${System.currentTimeMillis()}.mp4")
            VideoRenderer(NarrationGenerator()).render(applicationContext, scenes, output, ratio, audioLanguage, narrationEngine, kittenVoice)
            Result.success(androidx.work.workDataOf(KEY_OUTPUT to output.absolutePath))
        } catch (error: Exception) {
            Result.failure(androidx.work.workDataOf(KEY_ERROR to (error.message ?: "Video rendering failed.")))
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
            .setContentText("Rendering your synchronized 30-second video…")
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
        const val KEY_RATIO = "video_ratio"
        const val KEY_AUDIO_LANGUAGE = "audio_language"
        const val KEY_NARRATION_ENGINE = "narration_engine"
        const val KEY_KITTEN_VOICE = "kitten_hindi_voice"
        const val KEY_OUTPUT = "output_path"
        const val KEY_ERROR = "error"
    }
}
