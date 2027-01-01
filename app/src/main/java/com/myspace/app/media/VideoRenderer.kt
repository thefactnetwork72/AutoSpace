package com.myspace.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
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
import com.myspace.app.domain.AudioLanguage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

@Singleton
@UnstableApi
class VideoRenderer @Inject constructor(private val narrationGenerator: NarrationGenerator) {
    private data class VisualClip(val file: File, val durationMs: Long)
    private enum class TransitionEffect {
        FADE, ZOOM, SLIDE_HORIZONTAL, SLIDE_VERTICAL, WIPE, CIRCLE_REVEAL, DIAGONAL_WIPE, FLASH, ROTATE_REVEAL, VERTICAL_WIPE, SHUTTER, SPLIT_VERTICAL, SPLIT_HORIZONTAL, DIAMOND_REVEAL, IRIS_REVEAL, PUSH_LEFT, PUSH_RIGHT, BOUNCE_ZOOM, GLITCH_SLICE, BLUR_DISSOLVE, MOSAIC_REVEAL, CORNER_WIPE
    }

    suspend fun render(context: Context, scenes: List<Scene>, output: File, ratio: String = "9:16", language: AudioLanguage = AudioLanguage.HINDI, frameRate: Int = 30, quality: Int = 360, logoFile: File? = null, blueprint: AnimationBlueprint? = null, preparedPlanFile: File? = null, onDiagnostic: (String) -> Unit = {}): File {
        require(scenes.size in 8..10) { "A video must contain 8–10 scenes." }
        // Scenes are rendered from narration and structured action prompts; still image files are not inputs.

        val audio = File(context.cacheDir, "my_space_narration_${System.currentTimeMillis()}.wav")
        var visualClips: List<VisualClip> = emptyList()
        var exportSucceeded = false
        try {
            if (logoFile != null && (!logoFile.isFile || logoFile.length() <= 0L)) {
                onDiagnostic("[MISSING][WARNING] Optional logo file is missing or empty; logo overlay was skipped.")
            }
            onDiagnostic("Preparing narration timeline for " + scenes.size + " scenes.")
            val timeline = narrationGenerator.createSceneTimeline(context, scenes, audio, null, language)
            onDiagnostic("Narration prepared; mixing scene audio.")
            // Generate mood music and scene cues locally; no network or external audio assets.
            withContext(Dispatchers.IO) {
                ProceduralAudioEngine().mixSceneAudio(timeline.audioFile, scenes, timeline.sceneDurationsMs)
            }
            onDiagnostic("Scene audio mix completed.")
            val shortSide = quality.coerceIn(360, 720)
            val longSide = (((shortSide * 16f / 9f) + 1f).toInt() / 2) * 2
            val (width, height) = when (ratio) {
                "1:1" -> shortSide to shortSide
                "16:9" -> longSide to shortSide
                else -> shortSide to longSide
            }
            require(timeline.sceneDurationsMs.size == scenes.size && timeline.sceneDurationsMs.all { it > 0L }) {
                "Narration timeline does not match the scene count. Generate narration again."
            }

            require(preparedPlanFile?.isFile == true) { "Saved story-specific 2D animation plan is missing. Prepare the animation before rendering." }
            onDiagnostic("Rendering animated 2D frames at " + width + "x" + height + " / " + frameRate + " fps.")
            visualClips = createVisualTimeline(context, scenes, timeline.sceneDurationsMs, width, height, frameRate, logoFile, preparedPlanFile, onDiagnostic)
            onDiagnostic("2D frames ready (" + visualClips.size + "); encoding MP4.")
            val images = visualClips.map { clip ->
                val item = MediaItem.Builder().setUri(Uri.fromFile(clip.file))
                    .setImageDurationMs(clip.durationMs).build()
                val presentation = Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT)
                EditedMediaItem.Builder(item).setFrameRate(frameRate.coerceIn(25, 30))
                    .setEffects(Effects(emptyList(), listOf(presentation))).build()
            }
            val audioItem = MediaItem.Builder().setUri(Uri.fromFile(timeline.audioFile)).build()
            val videoSequence = EditedMediaItemSequence.withVideoFrom(images)
            val audioSequence = EditedMediaItemSequence.withAudioFrom(
                listOf(EditedMediaItem.Builder(audioItem).build())
            )
            val composition = Composition.Builder(videoSequence, audioSequence).build()
            output.parentFile?.mkdirs()
            if (output.exists() && !output.delete()) {
                throw IllegalStateException("Cannot replace the previous video file. Free storage and try again.")
            }
            onDiagnostic("Starting H.264/AAC video export.")
            val result = withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val transformer = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (!continuation.isActive) return
                                // Transformer completion is not enough: verify that a playable
                                // file was actually written before reporting success to WorkManager.
                                if (output.isFile && output.length() > 0L) {
                                    onDiagnostic("MP4 export completed; checking output file.")
                                    continuation.resume(output)
                                } else {
                                    continuation.resumeWithException(
                                        IllegalStateException("Video export finished without creating a valid MP4. Check free storage and try again.")
                                    )
                                }
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException
                            ) {
                                if (continuation.isActive) {
                                    val details = generateSequence(exportException as Throwable?) { it.cause }
                                        .mapNotNull { it.message?.takeIf(String::isNotBlank) }
                                        .distinct()
                                        .take(4)
                                        .joinToString(" → ")
                                    onDiagnostic("EXPORT ERROR: " + details.ifBlank { exportException.javaClass.simpleName })
                                    continuation.resumeWithException(
                                        IllegalStateException(
                                            "Video export/muxer failed: ${details.ifBlank { exportException.javaClass.simpleName }}",
                                            exportException
                                        )
                                    )
                                }
                            }
                        }).build()
                    continuation.invokeOnCancellation {
                        Handler(Looper.getMainLooper()).post { transformer.cancel() }
                    }
                    transformer.start(composition, output.absolutePath)
                }
            }
            withContext(Dispatchers.IO) { verifyExportedMp4(result) }
            onDiagnostic("MP4 validation passed: video and audio tracks are readable.")
            exportSucceeded = true
            return result
        } catch (error: Throwable) {
            onDiagnostic("[ERROR][RENDER] " + (error.message?.takeIf(String::isNotBlank) ?: error.javaClass.simpleName))
            throw error
        } finally {
            audio.delete()
            visualClips.firstOrNull()?.file?.parentFile?.parentFile?.deleteRecursively()
            if (!exportSucceeded) output.delete()
        }
    }

    /**
     * A non-empty file is not necessarily a playable MP4. Re-open the completed
     * export with Android's demuxer and require readable video and audio tracks.
     */
    private fun verifyExportedMp4(file: File) {
        check(file.isFile && file.length() > 0L) {
            "Video export did not create a non-empty MP4 file."
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var hasVideo = false
            var hasAudio = false
            var hasDuration = false
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) hasVideo = true
                if (mime.startsWith("audio/")) hasAudio = true
                if (format.containsKey(MediaFormat.KEY_DURATION) &&
                    format.getLong(MediaFormat.KEY_DURATION) > 0L
                ) {
                    hasDuration = true
                }
            }
            check(hasVideo) { "Exported MP4 has no readable video track." }
            check(hasAudio) { "Exported MP4 has no readable audio track." }
            check(hasDuration) { "Exported MP4 has no valid media duration." }
        } finally {
            extractor.release()
        }
    }

    private suspend fun createVisualTimeline(
        context: Context,
        scenes: List<Scene>,
        sceneDurationsMs: List<Long>,
        width: Int,
        height: Int,
        frameRate: Int,
        logoFile: File?,
        preparedPlanFile: File,
        onDiagnostic: (String) -> Unit
    ): List<VisualClip> = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "prepared_2d_frames_${System.currentTimeMillis()}").apply { mkdirs() }
        val clips = mutableListOf<VisualClip>()
        val loaded = PreparedAnimationPlanLoader().load(preparedPlanFile)
        require(loaded.plan.scenes.size == scenes.size) {
            "Prepared 2D plan scene count does not match the storyboard."
        }
        val plansById = loaded.plan.scenes.associateBy { it.sceneId }
        require(plansById.size == scenes.size && scenes.all { plansById.containsKey(it.id.toString()) }) {
            "Prepared 2D plan scene IDs do not match the storyboard."
        }
        val frameRenderer = Prepared2DFrameRenderer()
        val logo = logoFile?.takeIf { it.isFile && it.length() > 0L }?.let {
            BitmapFactory.decodeFile(it.absolutePath)
        }
        try {
            scenes.forEachIndexed { index, scene ->
                onDiagnostic("Scene " + scene.id + " / " + scenes.size + ": preparing animation frames.")
                val scenePlan = requireNotNull(plansById[scene.id.toString()])
                val assets = requireNotNull(loaded.assetsByScene[scenePlan.sceneId])
                val durationMs = sceneDurationsMs[index]
                require(durationMs > 0L) { "Scene ${scene.id} has an empty narration duration." }
                val fps = frameRate.coerceIn(25, 30)
                val frameCount = SceneFrameTimeline.frameCount(durationMs, fps)
                val sceneDirectory = File(folder, "scene_${scene.id}").apply { mkdirs() }
                try {
                    repeat(frameCount) { frameIndex ->
                        if (frameIndex == 0 || frameIndex == frameCount - 1 || frameIndex % (frameCount / 4).coerceAtLeast(1) == 0) {
                            onDiagnostic("Scene " + scene.id + ": frame " + (frameIndex + 1) + "/" + frameCount + ".")
                        }
                        // Map the narration clip's normalized progress onto the complete
                        // authored animation timeline, so shorter/longer TTS clips do not
                        // truncate the action or leave it frozen at the end.
                        val frameTimeMs = SceneFrameTimeline.animationTimeMs(
                            animationDurationMs = scenePlan.durationMs,
                            frameCount = frameCount,
                            frameIndex = frameIndex
                        )
                        val bitmap = frameRenderer.renderFrame(
                            scene = scenePlan,
                            verifiedAssets = assets,
                            timeMs = frameTimeMs.coerceIn(0L, scenePlan.durationMs),
                            outputWidth = width,
                            outputHeight = height,
                            backgroundColor = Color.BLACK
                        )
                        try {
                            if (logo != null) {
                                val canvas = Canvas(bitmap)
                                val maxLogoWidth = width * 0.18f
                                val maxLogoHeight = height * 0.09f
                                val ratio = minOf(maxLogoWidth / logo.width, maxLogoHeight / logo.height)
                                val logoWidth = logo.width * ratio
                                val logoHeight = logo.height * ratio
                                val left = width * 0.04f
                                val top = height * 0.035f
                                canvas.drawBitmap(
                                    logo,
                                    null,
                                    android.graphics.RectF(left, top, left + logoWidth, top + logoHeight),
                                    Paint(Paint.FILTER_BITMAP_FLAG)
                                )
                            }
                            val frameFile = File(sceneDirectory, "frame_${frameIndex.toString().padStart(6, '0')}.jpg")
                            FileOutputStream(frameFile).use { stream ->
                                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)) {
                                    "Could not write prepared 2D animation frame for scene ${scene.id}."
                                }
                            }
                            clips += VisualClip(
                                frameFile,
                                SceneFrameTimeline.frameDurationMs(durationMs, frameCount, frameIndex)
                            )
                        } finally {
                            bitmap.recycle()
                        }
                    }
                } finally {
                    // Scene assets are verified and rendered one scene at a time to cap memory use.
                    frameRenderer.clearCache()
                }
            }
            require(clips.isNotEmpty()) { "Prepared 2D renderer produced no video frames." }
            onDiagnostic("All scene frames rendered successfully.")
            clips
        } catch (error: Throwable) {
            folder.deleteRecursively()
            throw error
        } finally {
            logo?.recycle()
        }
    }

    private fun decodeFit(file: File, width: Int, height: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("Could not decode scene image: ${file.name}")
        val scale = minOf(width.toFloat() / decoded.width, height.toFloat() / decoded.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((width - decoded.width * scale) / 2f, (height - decoded.height * scale) / 2f)
        }
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(result).apply {
            // Preserve the complete 9:16 illustration when exporting to landscape or square.
            drawColor(0xFF101820.toInt())
            drawBitmap(decoded, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        decoded.recycle()
        return result
    }

    private fun drawTransition(
        canvas: Canvas, from: Bitmap, to: Bitmap, progress: Float,
        width: Int, height: Int, effect: TransitionEffect
    ) {
        when (effect) {
            TransitionEffect.FADE -> drawFade(canvas, from, to, progress)
            TransitionEffect.ZOOM -> drawZoom(canvas, from, to, progress, width, height)
            TransitionEffect.SLIDE_HORIZONTAL -> drawSlide(canvas, from, to, progress, width, height)
            TransitionEffect.SLIDE_VERTICAL -> {
                canvas.drawColor(android.graphics.Color.BLACK)
                canvas.drawBitmap(from, 0f, -progress * height, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.drawBitmap(to, 0f, (1f - progress) * height, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            TransitionEffect.WIPE -> {
                canvas.drawBitmap(from, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                val save = canvas.save()
                canvas.clipRect(0f, 0f, width * progress, height.toFloat())
                canvas.drawBitmap(to, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(save)
            }
            TransitionEffect.CIRCLE_REVEAL -> {
                canvas.drawBitmap(from, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                val save = canvas.save()
                val radius = kotlin.math.hypot(width.toDouble(), height.toDouble()).toFloat() * progress
                val path = Path().apply { addCircle(width / 2f, height / 2f, radius, Path.Direction.CW) }
                canvas.clipPath(path)
                canvas.drawBitmap(to, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(save)
            }
            TransitionEffect.DIAGONAL_WIPE -> {
                canvas.drawBitmap(from, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                val save = canvas.save()
                val edge = (width + height) * progress
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(edge, 0f)
                    lineTo(edge - height, height.toFloat())
                    lineTo(0f, height.toFloat())
                    close()
                }
                canvas.clipPath(path)
                canvas.drawBitmap(to, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(save)
            }
            TransitionEffect.FLASH -> {
                if (progress < 0.5f) {
                    canvas.drawBitmap(from, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                } else {
                    canvas.drawBitmap(to, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
                val intensity = if (progress < 0.5f) progress * 2f else (1f - progress) * 2f
                val overlay = Paint().apply {
                    color = android.graphics.Color.WHITE
                    alpha = (190f * intensity).toInt().coerceIn(0, 190)
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlay)
            }
            TransitionEffect.VERTICAL_WIPE -> {
                canvas.drawBitmap(from, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                val save = canvas.save()
                canvas.clipRect(0f, height * (1f - progress), width.toFloat(), height.toFloat())
                canvas.drawBitmap(to, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(save)
            }
            TransitionEffect.ROTATE_REVEAL -> {
                canvas.drawBitmap(from, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                val save = canvas.save()
                canvas.rotate((1f - progress) * -7f, width / 2f, height / 2f)
                val inset = (1f - progress) * width * 0.12f
                canvas.clipRect(inset, inset, width - inset, height - inset)
                canvas.drawBitmap(to, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                canvas.restoreToCount(save)
            }
            TransitionEffect.SHUTTER -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG))
                for(i in 0 until 12) { val top=i*height.toFloat()/12f; val save=canvas.save()
                    val offset=if(i%2==0) -width*(1f-progress) else width*(1f-progress)
                    canvas.clipRect(0f,top,width.toFloat(),top+height/12f+1f)
                    canvas.drawBitmap(to,offset,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(save) }
            }
            TransitionEffect.SPLIT_VERTICAL -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); val half=width*progress/2f
                val a=canvas.save(); canvas.clipRect(0f,0f,width/2f,height.toFloat()); canvas.drawBitmap(to,-width/2f+half,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(a)
                val b=canvas.save(); canvas.clipRect(width/2f,0f,width.toFloat(),height.toFloat()); canvas.drawBitmap(to,width/2f-half,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(b)
            }
            TransitionEffect.SPLIT_HORIZONTAL -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); val half=height*progress/2f
                val a=canvas.save(); canvas.clipRect(0f,0f,width.toFloat(),height/2f); canvas.drawBitmap(to,0f,-height/2f+half,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(a)
                val b=canvas.save(); canvas.clipRect(0f,height/2f,width.toFloat(),height.toFloat()); canvas.drawBitmap(to,0f,height/2f-half,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(b)
            }
            TransitionEffect.DIAMOND_REVEAL -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); val r=kotlin.math.hypot(width.toDouble(),height.toDouble()).toFloat()*progress
                val path=Path().apply { moveTo(width/2f,height/2f-r); lineTo(width/2f+r,height/2f); lineTo(width/2f,height/2f+r); lineTo(width/2f-r,height/2f); close() }
                val save=canvas.save(); canvas.clipPath(path); canvas.drawBitmap(to,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(save)
            }
            TransitionEffect.IRIS_REVEAL -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); val r=kotlin.math.hypot(width.toDouble(),height.toDouble()).toFloat()*progress
                val path=Path().apply { addCircle(width/2f,height/2f,r,Path.Direction.CW) }; val save=canvas.save()
                canvas.clipPath(path); canvas.drawBitmap(to,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(save)
            }
            TransitionEffect.PUSH_LEFT -> { canvas.drawBitmap(from,-progress*width,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.drawBitmap(to,(1f-progress)*width,0f,Paint(Paint.FILTER_BITMAP_FLAG)) }
            TransitionEffect.PUSH_RIGHT -> { canvas.drawBitmap(from,progress*width,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.drawBitmap(to,-(1f-progress)*width,0f,Paint(Paint.FILTER_BITMAP_FLAG)) }
            TransitionEffect.BOUNCE_ZOOM -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG))
                val scale=0.72f+0.28f*progress*(1f+0.16f*(1f-progress)*kotlin.math.sin(progress*Math.PI).toFloat())
                canvas.drawBitmap(to,null,centeredRect(width,height,scale),Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha=(255*progress).toInt() })
            }
            TransitionEffect.GLITCH_SLICE -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG))
                for(i in 0 until 18) { val top=i*height.toFloat()/18f; val save=canvas.save(); canvas.clipRect(0f,top,width.toFloat(),top+height/18f+1f)
                    val shift=(1f-progress)*if(i%2==0) width*0.12f else -width*0.12f
                    canvas.drawBitmap(to,shift,0f,Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha=(255*progress).toInt() }); canvas.restoreToCount(save) }
            }
            TransitionEffect.BLUR_DISSOLVE -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha=(255*(1f-progress)).toInt() })
                canvas.drawBitmap(to,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha=(255*progress).toInt() })
                val veil=Paint().apply { color=android.graphics.Color.WHITE; alpha=(24f*(1f-kotlin.math.abs(progress-0.5f)*2f)).toInt() }
                canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),veil)
            }
            TransitionEffect.MOSAIC_REVEAL -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); val cell=(18f-12f*progress).coerceAtLeast(4f); val p=Paint(Paint.FILTER_BITMAP_FLAG)
                var y=0f; while(y<height) { var x=0f; while(x<width) {
                    if(((x/cell).toInt()+(y/cell).toInt())%3==0 || progress>0.72f) { val save=canvas.save(); canvas.clipRect(x,y,x+cell+1f,y+cell+1f); canvas.drawBitmap(to,0f,0f,p); canvas.restoreToCount(save) }
                    x+=cell }; y+=cell }
            }
            TransitionEffect.CORNER_WIPE -> {
                canvas.drawBitmap(from,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); val edge=progress*max(width,height).toFloat()
                val path=Path().apply { moveTo(0f,0f); lineTo(edge,0f); lineTo(0f,edge); close() }
                val save=canvas.save(); canvas.clipPath(path); canvas.drawBitmap(to,0f,0f,Paint(Paint.FILTER_BITMAP_FLAG)); canvas.restoreToCount(save)
            }
        }
    }

    private fun drawFade(canvas: Canvas, from: Bitmap, to: Bitmap, progress: Float) {
        canvas.drawColor(android.graphics.Color.BLACK)
        canvas.drawBitmap(from, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * (1f - progress)).toInt() })
        canvas.drawBitmap(to, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * progress).toInt() })
    }

    private fun drawZoom(canvas: Canvas, from: Bitmap, to: Bitmap, progress: Float, width: Int, height: Int) {
        val oldScale = 1f + 0.10f * progress
        val newScale = 1.10f - 0.10f * progress
        canvas.drawBitmap(from, null, centeredRect(width, height, oldScale), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * (1f - progress)).toInt() })
        canvas.drawBitmap(to, null, centeredRect(width, height, newScale), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * progress).toInt() })
    }

    private fun drawSlide(canvas: Canvas, from: Bitmap, to: Bitmap, progress: Float, width: Int, height: Int) {
        canvas.drawColor(android.graphics.Color.BLACK)
        canvas.drawBitmap(from, -progress * width, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.drawBitmap(to, (1f - progress) * width, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun centeredRect(width: Int, height: Int, scale: Float): android.graphics.RectF {
        val scaledWidth = width * scale
        val scaledHeight = height * scale
        return android.graphics.RectF(
            (width - scaledWidth) / 2f,
            (height - scaledHeight) / 2f,
            (width + scaledWidth) / 2f,
            (height + scaledHeight) / 2f
        )
    }
}

/**
 * Converts a narration duration into evenly distributed still-frame durations
 * and maps those frames over the full prepared animation timeline.
 */
internal object SceneFrameTimeline {
    fun frameCount(durationMs: Long, framesPerSecond: Int): Int {
        require(durationMs > 0L) { "Narration duration must be positive." }
        require(framesPerSecond in 1..120) { "Frame rate is outside the supported range." }
        val wholeSeconds = durationMs / 1_000L
        val remainingMs = durationMs % 1_000L
        val count = wholeSeconds * framesPerSecond +
            (remainingMs * framesPerSecond + 999L) / 1_000L
        require(count in 1L..Int.MAX_VALUE.toLong()) { "Narration duration produces too many video frames." }
        return count.toInt()
    }

    fun frameDurationMs(durationMs: Long, frameCount: Int, frameIndex: Int): Long {
        require(durationMs > 0L && frameCount > 0 && frameIndex in 0 until frameCount) {
            "Invalid narration frame timing."
        }
        val base = durationMs / frameCount
        val remainder = durationMs % frameCount
        return base + if (frameIndex.toLong() < remainder) 1L else 0L
    }

    fun animationTimeMs(animationDurationMs: Long, frameCount: Int, frameIndex: Int): Long {
        require(animationDurationMs > 0L && frameCount > 0 && frameIndex in 0 until frameCount) {
            "Invalid prepared animation frame timing."
        }
        return if (frameCount == 1) 0L
        else (frameIndex.toLong() * animationDurationMs) / frameCount
    }
}
