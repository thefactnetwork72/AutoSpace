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
import androidx.core.content.getSystemService
import androidx.media3.common.util.UnstableApi

@UnstableApi
class RenderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val scenesJson = inputData.getString(KEY_SCENES) ?: return Result.failure()
        val scenes = runCatching { Json.decodeFromString<List<Scene>>(scenesJson) }.getOrElse { return Result.failure() }
        return try {
            setForeground(foregroundInfo())
            val output = File(applicationContext.getExternalFilesDir("Movies"), "MySpace_${System.currentTimeMillis()}.mp4")
            VideoRenderer(NarrationGenerator()).render(applicationContext, scenes, output)
            Result.success(androidx.work.workDataOf(KEY_OUTPUT to output.absolutePath))
        } catch (error: Exception) {
            Result.failure(androidx.work.workDataOf(KEY_ERROR to (error.message ?: "Video rendering failed.")))
        }
    }

    private fun foregroundInfo(): ForegroundInfo {
        val channelId = "my_space_render"
        val manager = applicationContext.getSystemService<NotificationManager>()
        if (Build.VERSION.SDK_INT >= 26) {
            manager?.createNotificationChannel(NotificationChannel(channelId, "Video rendering", NotificationManager.IMPORTANCE_LOW))
        }
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("My Space")
            .setContentText("Rendering your 30-second video…")
            .setOngoing(true)
            .build()
        return ForegroundInfo(101, notification)
    }

    companion object {
        const val KEY_SCENES = "scenes_json"
        const val KEY_OUTPUT = "output_path"
        const val KEY_ERROR = "error"
    }
}
