package com.myspace.app.media

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.myspace.app.domain.Scene
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Handler
import android.os.Looper
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
@UnstableApi
class VideoRenderer @Inject constructor(private val narrationGenerator: NarrationGenerator) {
    suspend fun render(context: Context, scenes: List<Scene>, output: File, ratio: String = "9:16"): File {
        require(scenes.isNotEmpty()) { "No scenes to render." }
        scenes.forEach { scene ->
            val imagePath = scene.imagePath
            require(!imagePath.isNullOrBlank()) { "Scene ${scene.id} has no image path." }
            val imageFile = File(imagePath)
            require(imageFile.exists() && imageFile.length() > 0L) { "Scene ${scene.id} image file is missing or empty." }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Scene ${scene.id} image is invalid; regenerate the scene visuals." }
        }
        val music = WebAudioMusicGenerator().generate(context)
        val audio = File(context.cacheDir, "my_space_narration_${System.currentTimeMillis()}.wav")
        val timeline = narrationGenerator.createSceneTimeline(context, scenes, audio, music)
        val (width, height) = when (ratio) {
            "1:1" -> 1080 to 1080
            "16:9" -> 1920 to 1080
            else -> 1080 to 1920
        }
        val images = scenes.mapIndexed { index, scene ->
            val item = MediaItem.Builder().setUri(Uri.fromFile(File(requireNotNull(scene.imagePath))))
                .setImageDurationMs(timeline.sceneDurationsMs[index]).build()
            val presentation = Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            // Keep each still image visible for its complete scene duration.
            // Avoid per-frame matrix transforms that can cause blank output on some devices.
            EditedMediaItem.Builder(item).setFrameRate(30)
                .setEffects(Effects(emptyList(), listOf(presentation))).build()
        }
        val audioItem = MediaItem.Builder().setUri(Uri.fromFile(timeline.audioFile)).build()
        // Explicitly declare the tracks for each sequence. The deprecated list
        // constructor enables both audio and video; the audio-only sequence would
        // then synthesize a blank video track and cover the scene images.
        val videoSequence = EditedMediaItemSequence.withVideoFrom(images)
        val audioSequence = EditedMediaItemSequence.withAudioFrom(
            listOf(EditedMediaItem.Builder(audioItem).build())
        )
        val composition = Composition.Builder(videoSequence, audioSequence).build()
        output.parentFile?.mkdirs()
        // Media3 muxers require a fresh destination; remove any stale partial export.
        if (output.exists() && !output.delete()) {
            throw IllegalStateException("Cannot replace the previous video file. Free storage and try again.")
        }
        require(timeline.sceneDurationsMs.size == scenes.size && timeline.sceneDurationsMs.all { it > 0L }) {
            "Narration timeline does not match the scene count. Generate narration again."
        }
        return withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(output)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (continuation.isActive) {\n                            val details = generateSequence(exportException as Throwable?) { it.cause }\n                                .mapNotNull { it.message?.takeIf(String::isNotBlank) }\n                                .distinct().take(4).joinToString(" → ")\n                            continuation.resumeWithException(IllegalStateException(\n                                "Video export/muxer failed: ${details.ifBlank { exportException.javaClass.simpleName }}",\n                                exportException\n                            ))\n                        }
                    }
                }).build()
            continuation.invokeOnCancellation {
                Handler(Looper.getMainLooper()).post { transformer.cancel() }
            }
            transformer.start(composition, output.absolutePath)
        }
        }
    }
}
