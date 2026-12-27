package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.caverock.androidsvg.SVG
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Rasterizes a prepared 2D scene at a requested timeline position.
 *
 * No catalog lookup, network access, fallback art, or render-time asset generation
 * is performed. Only checksum-verified files from PreparedAnimationPlanLoader are used.
 *
 * Character layer naming convention: a layerName may equal a JointName (for example
 * HEAD, LEFT_HAND, RIGHT_FOOT). Unmapped layers inherit only the ROOT track.
 */
class Prepared2DFrameRenderer {
    private val svgCache = ConcurrentHashMap<String, SVG>()

    fun renderFrame(
        scene: SceneAnimationPlan,
        verifiedAssets: Map<String, File>,
        timeMs: Long,
        outputWidth: Int,
        outputHeight: Int,
        backgroundColor: Int = Color.WHITE
    ): Bitmap {
        require(outputWidth > 0 && outputHeight > 0) { "Output frame dimensions must be positive." }
        require(timeMs in 0L..scene.durationMs) { "Frame time is outside the prepared scene." }

        val bitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(backgroundColor)
            canvas.save()
            val fitScale = minOf(
                outputWidth.toFloat() / scene.canvasWidth,
                outputHeight.toFloat() / scene.canvasHeight
            )
            val offsetX = (outputWidth - scene.canvasWidth * fitScale) / 2f
            val offsetY = (outputHeight - scene.canvasHeight * fitScale) / 2f
            canvas.translate(offsetX, offsetY)
            canvas.scale(fitScale, fitScale)
            applyCamera(canvas, scene, timeMs)

            val layers = buildList {
                addAll(scene.environment)
                addAll(scene.props)
                addAll(scene.character.layers)
            }.filter { it.visible }.sortedBy { it.zIndex }

            layers.forEach { layer ->
                val file = verifiedAssets[layer.assetId]
                    ?: throw IllegalArgumentException(
                        "Scene ${scene.sceneId}: verified asset ${layer.assetId} was not supplied."
                    )
                canvas.save()
                val pivotX = layer.pivot.x * scene.canvasWidth
                val pivotY = layer.pivot.y * scene.canvasHeight
                val characterLayer = scene.character.layers.any { it.assetId == layer.assetId }
                val mappedJoint = if (characterLayer) jointForLayer(layer.layerName) else null
                val track = if (characterLayer) {
                    mappedJoint?.let { joint -> scene.actionTracks.firstOrNull { it.joint == joint } }
                        ?: scene.actionTracks.firstOrNull { it.joint == JointName.ROOT }
                } else null

                val sampledPose = track?.let { sample(it.keyframes, timeMs) }
                // A prepared contact is a hard alignment constraint at the contact
                // moment: the named hand/foot must reach the prop's declared point.
                // RELEASE ends that constraint and leaves subsequent motion to its track.
                val contactConstraint = if (characterLayer && mappedJoint != null) {
                    scene.contacts
                        .asSequence()
                        .filter { it.characterJoint == mappedJoint && it.timeMs <= timeMs }
                        .maxByOrNull { it.timeMs }
                        ?.takeUnless { it.contactType == ContactType.RELEASE }
                } else null
                val pose = if (sampledPose != null && contactConstraint != null) {
                    sampledPose.copy(position = contactConstraint.targetPoint)
                } else sampledPose
                if (pose != null && track != null) {
                    if (track.joint == JointName.ROOT) {
                        // Root motion is a delta shared by all unbound character layers.
                        // Do not collapse every limb onto the root joint's absolute point.
                        val initial = track.keyframes.minByOrNull { it.timeMs }
                        if (initial != null) {
                            val dx = (pose.position.x - initial.position.x) * scene.canvasWidth
                            val dy = (pose.position.y - initial.position.y) * scene.canvasHeight
                            canvas.translate(dx, dy)
                            canvas.rotate(
                                pose.rotationDegrees - initial.rotationDegrees,
                                pivotX,
                                pivotY
                            )
                            canvas.scale(
                                pose.scaleX / initial.scaleX.coerceAtLeast(0.001f),
                                pose.scaleY / initial.scaleY.coerceAtLeast(0.001f),
                                pivotX,
                                pivotY
                            )
                        }
                    } else {
                        val targetX = pose.position.x * scene.canvasWidth
                        val targetY = pose.position.y * scene.canvasHeight
                        canvas.translate(targetX - pivotX, targetY - pivotY)
                        canvas.rotate(pose.rotationDegrees, targetX, targetY)
                        canvas.scale(pose.scaleX, pose.scaleY, targetX, targetY)
                    }
                } else if (!characterLayer) {
                    val contact = scene.contacts
                        .asSequence()
                        .filter { it.objectAssetId == layer.assetId && it.timeMs <= timeMs }
                        .maxByOrNull { it.timeMs }
                        ?.takeUnless { it.contactType == ContactType.RELEASE }
                    if (contact != null) {
                        val targetX = contact.targetPoint.x * scene.canvasWidth
                        val targetY = contact.targetPoint.y * scene.canvasHeight
                        canvas.translate(targetX - pivotX, targetY - pivotY)
                    }
                }

                val svg = svgCache[file.canonicalPath] ?: file.inputStream().use { SVG.getFromInputStream(it) }.also {
                    svgCache[file.canonicalPath] = it
                }
                svg.renderToCanvas(
                    canvas,
                    RectF(0f, 0f, scene.canvasWidth.toFloat(), scene.canvasHeight.toFloat())
                )
                canvas.restore()
            }
            canvas.restore()
            return bitmap
        } catch (error: Throwable) {
            bitmap.recycle()
            throw error
        }
    }

    fun clearCache() {
        svgCache.clear()
    }

    private fun jointForLayer(layerName: String): JointName? {
        val normalized = layerName.uppercase()
            .replace(Regex("[^A-Z0-9]+"), "_")
            .trim('_')
        return JointName.entries.firstOrNull { it.name == normalized }
    }

    private data class Pose(
        val position: NormalizedPoint,
        val rotationDegrees: Float,
        val scaleX: Float,
        val scaleY: Float
    )

    private fun sample(keyframes: List<JointKeyframePlan>, timeMs: Long): Pose? {
        if (keyframes.isEmpty()) return null
        val ordered = keyframes.sortedBy { it.timeMs }
        if (timeMs <= ordered.first().timeMs) return ordered.first().toPose()
        if (timeMs >= ordered.last().timeMs) return ordered.last().toPose()
        val rightIndex = ordered.indexOfFirst { it.timeMs >= timeMs }.coerceAtLeast(1)
        val left = ordered[rightIndex - 1]
        val right = ordered[rightIndex]
        val span = (right.timeMs - left.timeMs).coerceAtLeast(1L)
        val t = ((timeMs - left.timeMs).toFloat() / span).coerceIn(0f, 1f)
        fun lerp(a: Float, b: Float) = a + (b - a) * t
        return Pose(
            position = NormalizedPoint(
                lerp(left.position.x, right.position.x),
                lerp(left.position.y, right.position.y)
            ),
            rotationDegrees = lerp(left.rotationDegrees, right.rotationDegrees),
            scaleX = lerp(left.scaleX, right.scaleX),
            scaleY = lerp(left.scaleY, right.scaleY)
        )
    }

    private fun JointKeyframePlan.toPose() = Pose(position, rotationDegrees, scaleX, scaleY)

    private fun applyCamera(canvas: Canvas, scene: SceneAnimationPlan, timeMs: Long) {
        val frames = scene.camera.keyframes.sortedBy { it.timeMs }
        if (frames.isEmpty()) return
        val camera = sampleCamera(frames, timeMs)
        val centerX = camera.center.x * scene.canvasWidth
        val centerY = camera.center.y * scene.canvasHeight
        // The animated camera center is the point that must remain at the
        // viewport center; zoom and rotation are applied around that target.
        canvas.translate(scene.canvasWidth / 2f, scene.canvasHeight / 2f)
        canvas.rotate(camera.rotationDegrees)
        canvas.scale(
            camera.zoom.coerceIn(0.25f, 4f),
            camera.zoom.coerceIn(0.25f, 4f)
        )
        canvas.translate(-centerX, -centerY)
    }

    private data class CameraPose(
        val center: NormalizedPoint,
        val zoom: Float,
        val rotationDegrees: Float
    )

    private fun sampleCamera(frames: List<CameraKeyframePlan>, timeMs: Long): CameraPose {
        if (timeMs <= frames.first().timeMs) return frames.first().toCameraPose()
        if (timeMs >= frames.last().timeMs) return frames.last().toCameraPose()
        val rightIndex = frames.indexOfFirst { it.timeMs >= timeMs }.coerceAtLeast(1)
        val left = frames[rightIndex - 1]
        val right = frames[rightIndex]
        val t = ((timeMs - left.timeMs).toFloat() / (right.timeMs - left.timeMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
        fun lerp(a: Float, b: Float) = a + (b - a) * t
        return CameraPose(
            NormalizedPoint(
                lerp(left.center.x, right.center.x),
                lerp(left.center.y, right.center.y)
            ),
            lerp(left.zoom, right.zoom),
            lerp(left.rotationDegrees, right.rotationDegrees)
        )
    }

    private fun CameraKeyframePlan.toCameraPose() = CameraPose(center, zoom, rotationDegrees)
}
