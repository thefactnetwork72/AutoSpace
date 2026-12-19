package com.myspace.app.media

import android.content.Context
import android.graphics.Matrix
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.MatrixTransformation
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
    suspend fun render(context: Context, scenes: List<Scene>, output: File, ratio: String = "9:16", audioLanguage: String = "hi-IN"): File {
        require(scenes.isNotEmpty()) { "No scenes to render." }
        require(scenes.sumOf { it.durationSec } == 30) { "The video must be exactly 30 seconds." }
        scenes.forEach { scene ->
            val imagePath = scene.imagePath
            require(!imagePath.isNullOrBlank()) { "Scene ${scene.id} has no image path." }
            val imageFile = File(imagePath)
            require(imageFile.exists() && imageFile.length() > 0L) { "Scene ${scene.id} image file is missing or empty." }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Scene ${scene.id} image is invalid; regenerate the scene visuals." }
        }
        val audio = File(context.cacheDir, "my_space_narration_${System.currentTimeMillis()}.wav")
        narrationGenerator.create(context, scenes.joinToString(". ") { it.narration }, audio, audioLanguage)
        val (width, height) = when (ratio) {
            "1:1" -> 1080 to 1080
            "16:9" -> 1920 to 1080
            else -> 1080 to 1920
        }
        val images = scenes.map { scene ->
            val item = MediaItem.Builder().setUri(Uri.fromFile(File(requireNotNull(scene.imagePath))))
                .setImageDurationMs(scene.durationSec * 1_000L).build()
            val presentation = Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            val kenBurns = object : MatrixTransformation {
                override fun getMatrix(presentationTimeUs: Long): Matrix {
                    val progress = (presentationTimeUs.toFloat() / (scene.durationSec * 1_000_000L))
                        .coerceIn(0f, 1f)
                    val scale = 1.04f + (0.10f * progress)
                    val direction = if (scene.id % 2 == 0) 1f else -1f
                    val panX = direction * (progress - 0.5f) * 34f
                    val panY = (0.5f - progress) * 24f
                    return Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(panX, panY)
                    }
                }
            }
            EditedMediaItem.Builder(item).setFrameRate(30)
                .setEffects(Effects(emptyList(), listOf(presentation, kenBurns))).build()
        }
        val audioItem = MediaItem.Builder().setUri(Uri.fromFile(audio))
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(30_000L).build()).build()
        val videoSequence = EditedMediaItemSequence.Builder(images).build()
        val audioSequence = EditedMediaItemSequence.Builder(
            listOf(EditedMediaItem.Builder(audioItem).build())
        ).build()
        val composition = Composition.Builder(videoSequence, audioSequence).build()
        output.parentFile?.mkdirs()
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
                        if (continuation.isActive) continuation.resumeWithException(exportException)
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
