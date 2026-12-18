package com.myspace.app.media

import android.content.Context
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
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
@UnstableApi
class VideoRenderer @Inject constructor(
    private val narrationGenerator: NarrationGenerator
) {
    suspend fun render(context: Context, scenes: List<Scene>, output: File): File {
        require(scenes.isNotEmpty()) { "No scenes to render." }
        require(scenes.sumOf { it.durationSec } == 30) { "The video must be exactly 30 seconds." }
        val missing = scenes.filter { it.imagePath.isNullOrBlank() || !File(it.imagePath).exists() }
        require(missing.isEmpty()) { "One or more scene images are missing." }

        val audio = File(context.cacheDir, "my_space_narration_${System.currentTimeMillis()}.wav")
        narrationGenerator.create(context, scenes.joinToString(" ") { it.narration }, audio)

        val imageItems = scenes.map { scene ->
            val imageUri = Uri.fromFile(File(requireNotNull(scene.imagePath)))
            val mediaItem = MediaItem.Builder()
                .setUri(imageUri)
                .setImageDurationMs(scene.durationSec * 1_000L)
                .build()
            val presentation = Presentation.createForWidthAndHeight(
                1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT
            )
            EditedMediaItem.Builder(mediaItem)
                .setFrameRate(30)
                .setEffects(Effects(emptyList(), listOf(presentation)))
                .build()
        }
        val audioItem = MediaItem.Builder()
            .setUri(Uri.fromFile(audio))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setEndPositionMs(30_000L).build()
            )
            .build()
        val videoSequence = EditedMediaItemSequence.withVideoFrom(imageItems)
        val audioSequence = EditedMediaItemSequence.withAudioFrom(
            listOf(EditedMediaItem.Builder(audioItem).build())
        )
        val composition = Composition.Builder(videoSequence, audioSequence).build()
        output.parentFile?.mkdirs()
        return suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(output)
                    }
                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (continuation.isActive) continuation.resumeWithException(exportException)
                    }
                })
                .build()
            continuation.invokeOnCancellation { transformer.cancel() }
            transformer.start(composition, output.absolutePath)
        }
    }
}
