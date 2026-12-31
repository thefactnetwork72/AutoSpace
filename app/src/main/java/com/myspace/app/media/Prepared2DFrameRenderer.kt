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
        validateAssetBindings(scene, verifiedAssets)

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

            val layers = orderedVisibleLayers(scene)

            layers.forEach { layer ->
                val file = verifiedAssets[layer.assetId]
                    ?: throw IllegalArgumentException(
                        "Scene ${scene.sceneId}: verified asset ${layer.assetId} was not supplied."
                    )
                canvas.save()
                val pivotX = layer.pivot.x * scene.canvasWidth
                val pivotY = layer.pivot.y * scene.canvasHeight
                val characterLayer = scene.character.layers.any { it.assetId == layer.assetId }
                // Segment layers are named for their distal joint (ELBOW = upper
                // arm, WRIST = forearm, KNEE = thigh, ANKLE = shin), but they
                // rotate around their proximal attachment. Drive each segment from
                // that proximal joint's track; the distal track remains in the chain
                // and drives the next segment.
                val mappedJoint = if (characterLayer) jointForLayer(layer.layerName) else null
                val driverJoint = mappedJoint?.let(::segmentDriverJoint)
                val track = if (characterLayer) {
                    driverJoint?.let { joint -> scene.actionTracks.firstOrNull { it.joint == joint } }
                        ?: scene.actionTracks.firstOrNull { it.joint == JointName.ROOT }
                } else null

                val sampledPose = track?.let { sample(it.keyframes, timeMs) }
                // Contact correction is distributed across shoulder, elbow, wrist and
                // hand so the hand does not detach from the forearm when reaching a prop.
                val pose = if (sampledPose != null && characterLayer && mappedJoint != null && track != null) {
                    val armPose = synchronizeArmContact(scene, track, sampledPose, timeMs)
                    val legPose = synchronizeLegContact(scene, track, armPose, timeMs)
                    val gaitPose = synchronizeGaitRotation(scene, track, legPose, timeMs)
                    val armSwingPose = synchronizeWalkingArmSwing(scene, track, gaitPose, timeMs)
                    synchronizeWalkingWeightTransfer(
                        scene, track,
                        synchronizeWalkingTorsoFollowThrough(scene, track, armSwingPose, timeMs),
                        timeMs
                    )
                } else sampledPose
                if (pose != null && track != null && characterLayer) {
                    if (track.joint != JointName.ROOT && mappedJoint != null) {
                        // Parent transforms are applied root-to-leaf. Every joint then
                        // applies its own delta from its rest pose, not an absolute
                        // canvas position; this prevents child offsets being counted twice.
                        ancestorTracks(scene, track).forEach { parentTrack ->
                            val sampledParentPose = sample(parentTrack.keyframes, timeMs)
                            val parentPose = sampledParentPose?.let {
                                val armSynchronized = synchronizeArmContact(scene, parentTrack, it, timeMs)
                                val legSynchronized = synchronizeLegContact(
                                    scene, parentTrack, armSynchronized, timeMs
                                )
                                val gaitPose = synchronizeGaitRotation(
                                    scene, parentTrack, legSynchronized, timeMs
                                )
                                val armSwingPose = synchronizeWalkingArmSwing(
                                    scene, parentTrack, gaitPose, timeMs
                                )
                                synchronizeWalkingWeightTransfer(
                                    scene, parentTrack,
                                    synchronizeWalkingTorsoFollowThrough(
                                        scene, parentTrack, armSwingPose, timeMs
                                    ),
                                    timeMs
                                )
                            }
                            if (parentPose != null) {
                                // Never substitute a keyframe's animated offset for an
                                // anatomical pivot. If the exact child attachment is absent,
                                // skip this ancestor delta rather than detaching the limb.
                                val parentPivot = ancestorPivot(
                                    scene, driverJoint ?: mappedJoint, parentTrack.joint
                                )
                                if (parentPivot != null) {
                                    applyTrackDelta(
                                        canvas,
                                        parentTrack,
                                        parentPose,
                                        parentPivot.x * scene.canvasWidth,
                                        parentPivot.y * scene.canvasHeight,
                                        scene
                                    )
                                }
                            }
                        }
                    }
                    applyTrackDelta(canvas, track, pose, pivotX, pivotY, scene)
                } else if (!characterLayer) {
                    // Environment planes and props can animate independently of the
                    // character rig (parallax, wind, flowing water, moving vehicles, etc.).
                    val layerTrack = scene.layerTracks.firstOrNull { it.assetId == layer.assetId }
                    var layerOffsetX = 0f
                    var layerOffsetY = 0f
                    var animatedContactAnchor = layer.contactAnchor ?: layer.pivot
                    if (layerTrack != null) {
                        val layerPose = sample(layerTrack.keyframes, timeMs)
                        if (layerPose != null) {
                            val motionTrack = JointTrackPlan(
                                trackId = "layer-${layer.assetId}",
                                joint = JointName.ROOT,
                                parent = null,
                                keyframes = layerTrack.keyframes
                            )
                            val initial = layerTrack.keyframes.minByOrNull { it.timeMs }
                            if (initial != null) {
                                layerOffsetX = (layerPose.position.x - initial.position.x) * scene.canvasWidth
                                layerOffsetY = (layerPose.position.y - initial.position.y) * scene.canvasHeight
                            }
                            applyTrackDelta(canvas, motionTrack, layerPose, pivotX, pivotY, scene)
                            animatedContactAnchor = layer.contactAnchor?.let { anchor ->
                                transformPointByTrackDelta(anchor, motionTrack, layerPose, layer.pivot, scene)
                            } ?: NormalizedPoint(
                                layer.pivot.x + layerOffsetX / scene.canvasWidth,
                                layer.pivot.y + layerOffsetY / scene.canvasHeight
                            )
                        }
                    }
                    // Keep the prop's rotation pivot independent from its grip point.
                    // Contact aligns the authored contactAnchor (or legacy pivot) to the
                    // hand target, so the visual centre is never forced into the hand.
                    val objectContacts = propMotionContacts(
                        scene.contacts.filter { it.objectAssetId == layer.assetId }
                    )
                    val objectPosition = applyPropContact(animatedContactAnchor, objectContacts, timeMs)
                    val translation = contactAnchorTranslation(animatedContactAnchor, objectPosition)
                    canvas.translate(
                        translation.x * scene.canvasWidth,
                        translation.y * scene.canvasHeight
                    )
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

    /**
     * The renderer is deliberately scene-scoped. Refuse partial, extra, or
     * cross-scene asset maps before allocating a frame or opening any SVG.
     */
    /**
     * Keep the character between the background and foreground props.
     * Gemini z-indices are local to each layer group and must not let a
     * background SVG cover the entire character.
     */
    internal fun orderedVisibleLayers(scene: SceneAnimationPlan): List<LayerAssetPlan> =
        scene.environment.filter { it.visible }.sortedBy { it.zIndex } +
            scene.character.layers.filter { it.visible }.sortedBy { it.zIndex } +
            scene.props.filter { it.visible }.sortedBy { it.zIndex }

    internal fun characterContactAnchor(
        scene: SceneAnimationPlan,
        joint: JointName
    ): NormalizedPoint? {
        val layer = scene.character.layers.firstOrNull {
            it.visible && jointForLayer(it.layerName) == joint
        } ?: return null
        return layer.contactAnchor ?: layer.pivot
    }

    internal fun contactAnchorTranslation(
        animatedAnchor: NormalizedPoint,
        targetAnchor: NormalizedPoint
    ): NormalizedPoint = NormalizedPoint(
        targetAnchor.x - animatedAnchor.x,
        targetAnchor.y - animatedAnchor.y
    )

    internal fun validateAssetBindings(
        scene: SceneAnimationPlan,
        verifiedAssets: Map<String, File>
    ) {
        val expectedIds = scene.preparedAssetManifest.map { it.assetId }.toSet()
        require(verifiedAssets.keys == expectedIds) {
            "Scene ${scene.sceneId}: supplied asset set does not exactly match its prepared manifest."
        }
        val layers = scene.environment + scene.props + scene.character.layers
        layers.forEach { layer ->
            val file = verifiedAssets[layer.assetId]
                ?: throw IllegalArgumentException(
                    "Scene ${scene.sceneId}: verified asset ${layer.assetId} was not supplied."
                )
            require(file.isFile && file.length() > 0L) {
                "Scene ${scene.sceneId}: verified asset ${layer.assetId} is missing or empty."
            }
            val expectedPath = File(layer.localPath).canonicalFile
            require(file.canonicalFile == expectedPath) {
                "Scene ${scene.sceneId}: asset ${layer.assetId} is bound to a file from another layer or scene."
            }
        }
    }

    private fun jointForLayer(layerName: String): JointName? {
        val normalized = layerName.uppercase()
            .replace(Regex("[^A-Z0-9]+"), "_")
            .trim('_')
        return JointName.entries.firstOrNull { it.name == normalized }
    }

    /**
     * A visual segment is labeled by its distal joint, while its rotation pivot is
     * the proximal attachment. Resolve the track that owns that pivot.
     */
    internal fun segmentDriverJoint(layer: JointName): JointName = when (layer) {
        JointName.HEAD -> JointName.NECK
        JointName.NECK -> JointName.CHEST
        JointName.CHEST -> JointName.SPINE
        JointName.SPINE -> JointName.PELVIS
        JointName.PELVIS -> JointName.ROOT
        JointName.LEFT_ELBOW -> JointName.LEFT_SHOULDER
        JointName.LEFT_WRIST -> JointName.LEFT_ELBOW
        JointName.LEFT_HAND -> JointName.LEFT_WRIST
        JointName.LEFT_KNEE -> JointName.LEFT_HIP
        JointName.LEFT_ANKLE -> JointName.LEFT_KNEE
        JointName.LEFT_FOOT -> JointName.LEFT_ANKLE
        JointName.RIGHT_ELBOW -> JointName.RIGHT_SHOULDER
        JointName.RIGHT_WRIST -> JointName.RIGHT_ELBOW
        JointName.RIGHT_HAND -> JointName.RIGHT_WRIST
        JointName.RIGHT_KNEE -> JointName.RIGHT_HIP
        JointName.RIGHT_ANKLE -> JointName.RIGHT_KNEE
        JointName.RIGHT_FOOT -> JointName.RIGHT_ANKLE
        else -> layer
    }

    /**
     * Finds the visual segment whose proximal attachment is driven by [driver].
     * A layer named for the distal joint (for example LEFT_ELBOW) carries the
     * pivot at its proximal joint (LEFT_SHOULDER). Ancestor rotations must use
     * that same anatomical pivot, not the pivot of a segment farther down-chain.
     */
    internal fun layerForDriverJoint(
        scene: SceneAnimationPlan,
        driver: JointName
    ): LayerAssetPlan? {
        // Prefer the segment whose proximal attachment is this driver. A layer
        // named exactly after the driver may be a different, distal segment and
        // must not steal the pivot (for example LEFT_SHOULDER vs LEFT_ELBOW).
        return scene.character.layers.firstOrNull { layer ->
            val layerJoint = jointForLayer(layer.layerName)
            layerJoint != null && layerJoint != driver &&
                segmentDriverJoint(layerJoint) == driver
        } ?: scene.character.layers.firstOrNull { layer ->
            jointForLayer(layer.layerName) == driver
        }
    }

    /**
     * Resolve an ancestor pivot using the immediate child on the current segment's
     * own joint path. This is branch-sensitive: LEFT_SHOULDER and RIGHT_SHOULDER
     * attach to different points on the chest, so one global CHEST pivot cannot
     * correctly drive both arms (the same applies to the two hip branches).
     */
    internal fun ancestorPivot(
        scene: SceneAnimationPlan,
        descendantJoint: JointName,
        ancestorJoint: JointName
    ): NormalizedPoint? = layerForAncestorTrack(
        scene, descendantJoint, ancestorJoint
    )?.pivot

    internal fun layerForAncestorTrack(
        scene: SceneAnimationPlan,
        descendantJoint: JointName,
        ancestorJoint: JointName
    ): LayerAssetPlan? {
        // Resolve the pivot from the same declared parent chain used by
        // ancestorTracks(). Mixing that chain with JointName.expectedParent can
        // rotate a segment around a different branch's attachment when a prepared
        // rig contains a corrected, partial, or malformed hierarchy.
        val tracksByJoint = scene.actionTracks.associateBy { it.joint }
        var child = descendantJoint
        val visited = mutableSetOf(child)
        while (true) {
            val childTrack = tracksByJoint[child] ?: return null
            val parent = childTrack.parent ?: return null
            if (parent == ancestorJoint) {
                return scene.character.layers.firstOrNull { jointForLayer(it.layerName) == child }
            }
            if (!visited.add(parent)) return null
            child = parent
        }
    }

    internal data class Pose(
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
        val linearT = ((timeMs - left.timeMs).toFloat() / span).coerceIn(0f, 1f)
        // Smoothstep removes abrupt velocity changes at joint keyframes. This is
        // especially important for ankle/foot transitions between lift and plant.
        val t = linearT * linearT * (3f - 2f * linearT)
        fun lerp(a: Float, b: Float) = a + (b - a) * t
        return Pose(
            position = NormalizedPoint(
                lerp(left.position.x, right.position.x),
                lerp(left.position.y, right.position.y)
            ),
            rotationDegrees = interpolateAngle(left.rotationDegrees, right.rotationDegrees, t),
            scaleX = lerp(left.scaleX, right.scaleX),
            scaleY = lerp(left.scaleY, right.scaleY)
        )
    }

    /** Interpolates along the shortest angular path to avoid full spins at wraparound. */
    private fun interpolateAngle(from: Float, to: Float, fraction: Float): Float {
        val rawDelta = to - from
        val shortestDelta = ((rawDelta % 360f) + 540f) % 360f - 180f
        return from + shortestDelta * fraction.coerceIn(0f, 1f)
    }

    private fun JointKeyframePlan.toPose() = Pose(position, rotationDegrees, scaleX, scaleY)

    internal fun ancestorTracks(scene: SceneAnimationPlan, track: JointTrackPlan): List<JointTrackPlan> {
        val tracksByJoint = scene.actionTracks.associateBy { it.joint }
        val ancestors = mutableListOf<JointTrackPlan>()
        val visited = mutableSetOf(track.joint)
        var parent = track.parent
        var hierarchyComplete = true
        while (parent != null) {
            if (!visited.add(parent)) {
                hierarchyComplete = false
                break
            }
            val parentTrack = tracksByJoint[parent]
            if (parentTrack == null) {
                // Do not jump across a missing shoulder/hip/spine track and then
                // inject ROOT as if it were the direct parent. That changes the
                // limb's transform chain and can separate adjoining segments.
                hierarchyComplete = false
                break
            }
            ancestors += parentTrack
            parent = parentTrack.parent
        }
        // ROOT remains global only when the declared ancestry is intact but omits
        // an explicit ROOT parent. Never bridge a broken or cyclic chain.
        val root = tracksByJoint[JointName.ROOT]
        if (hierarchyComplete && root != null && root.joint !in visited) ancestors += root
        return ancestors.asReversed()
    }

    /**
     * Maps a normalized scene-space point through one joint's incremental Canvas
     * transform. Canvas calls translate, rotate, then scale; the resulting point
     * experiences scale, rotation, then translation around the supplied pivot.
     */
    internal fun transformPointByTrackDelta(
        point: NormalizedPoint,
        track: JointTrackPlan,
        pose: Pose,
        pivot: NormalizedPoint,
        scene: SceneAnimationPlan
    ): NormalizedPoint {
        val initial = track.keyframes.minByOrNull { it.timeMs } ?: return point
        val scaleX = constrainedJointScaleFactor(track.joint, initial.scaleX, pose.scaleX)
        val scaleY = constrainedJointScaleFactor(track.joint, initial.scaleY, pose.scaleY)
        val scaledX = pivot.x + (point.x - pivot.x) * scaleX
        val scaledY = pivot.y + (point.y - pivot.y) * scaleY
        val radians = Math.toRadians(
            constrainedJointRotationDeltaDegrees(
                track.joint, initial.rotationDegrees, pose.rotationDegrees
            ).toDouble()
        )
        val cos = kotlin.math.cos(radians).toFloat()
        val sin = kotlin.math.sin(radians).toFloat()
        val offsetX = scaledX - pivot.x
        val offsetY = scaledY - pivot.y
        return NormalizedPoint(
            pivot.x + offsetX * cos - offsetY * sin +
                pose.position.x - initial.position.x,
            pivot.y + offsetX * sin + offsetY * cos +
                pose.position.y - initial.position.y
        )
    }

    /** Prevent joint-local scaling from stretching limb segments or changing stick-figure proportions. */
    internal fun constrainedJointScaleFactor(
        joint: JointName,
        restScale: Float,
        authoredScale: Float
    ): Float {
        val limit = when (joint) {
            JointName.ROOT -> 1.15f
            JointName.PELVIS, JointName.SPINE, JointName.CHEST, JointName.NECK, JointName.HEAD -> 1.10f
            else -> 1.08f
        }
        val safeRest = restScale.takeIf { it.isFinite() && it > 0.001f } ?: 1f
        val safeAuthored = authoredScale.takeIf { it.isFinite() } ?: safeRest
        return (safeAuthored / safeRest).coerceIn(1f / limit, limit)
    }

    /** Keep authored joint rotations inside anatomical limits so malformed poses cannot flip or fold the stick rig. */
    internal fun constrainedJointRotationDeltaDegrees(
        joint: JointName,
        restRotationDegrees: Float,
        authoredRotationDegrees: Float
    ): Float {
        val limit = when (joint) {
            JointName.ROOT -> 45f
            JointName.PELVIS -> 28f
            JointName.SPINE -> 32f
            JointName.CHEST -> 38f
            JointName.NECK -> 38f
            JointName.HEAD -> 48f
            JointName.LEFT_SHOULDER, JointName.RIGHT_SHOULDER -> 125f
            JointName.LEFT_ELBOW, JointName.RIGHT_ELBOW -> 150f
            JointName.LEFT_WRIST, JointName.RIGHT_WRIST -> 95f
            JointName.LEFT_HAND, JointName.RIGHT_HAND -> 65f
            JointName.LEFT_HIP, JointName.RIGHT_HIP -> 85f
            JointName.LEFT_KNEE, JointName.RIGHT_KNEE -> 150f
            JointName.LEFT_ANKLE, JointName.RIGHT_ANKLE -> 65f
            JointName.LEFT_FOOT, JointName.RIGHT_FOOT -> 50f
        }
        return (authoredRotationDegrees - restRotationDegrees).coerceIn(-limit, limit)
    }

    private fun applyTrackDelta(
        canvas: Canvas,
        track: JointTrackPlan,
        pose: Pose,
        pivotX: Float,
        pivotY: Float,
        scene: SceneAnimationPlan
    ) {
        val initial = track.keyframes.minByOrNull { it.timeMs } ?: return
        val dx = (pose.position.x - initial.position.x) * scene.canvasWidth
        val dy = (pose.position.y - initial.position.y) * scene.canvasHeight
        canvas.translate(dx, dy)
        canvas.rotate(
            constrainedJointRotationDeltaDegrees(
                track.joint, initial.rotationDegrees, pose.rotationDegrees
            ),
            pivotX,
            pivotY
        )
        canvas.scale(
            constrainedJointScaleFactor(track.joint, initial.scaleX, pose.scaleX),
            constrainedJointScaleFactor(track.joint, initial.scaleY, pose.scaleY),
            pivotX,
            pivotY
        )
    }

    /**
     * Converts the hand's contact correction into incremental local offsets along
     * its arm chain. The weights add to 1.0 from shoulder to hand, so the final
     * hand reaches the target while adjoining SVG parts move together.
     */
    private fun synchronizeArmContact(
        scene: SceneAnimationPlan,
        track: JointTrackPlan,
        pose: Pose,
        timeMs: Long
    ): Pose {
        val handAndWeight = when (track.joint) {
            JointName.LEFT_SHOULDER -> JointName.LEFT_HAND to 0.12f
            JointName.LEFT_ELBOW -> JointName.LEFT_HAND to 0.30f
            JointName.LEFT_WRIST -> JointName.LEFT_HAND to 0.36f
            JointName.LEFT_HAND -> JointName.LEFT_HAND to 0.22f
            JointName.RIGHT_SHOULDER -> JointName.RIGHT_HAND to 0.12f
            JointName.RIGHT_ELBOW -> JointName.RIGHT_HAND to 0.30f
            JointName.RIGHT_WRIST -> JointName.RIGHT_HAND to 0.36f
            JointName.RIGHT_HAND -> JointName.RIGHT_HAND to 0.22f
            else -> return pose
        }
        val (handJoint, weight) = handAndWeight
        val handTrack = scene.actionTracks.firstOrNull { it.joint == handJoint } ?: return pose
        val handBasePose = sample(handTrack.keyframes, timeMs) ?: return pose
        val contactEvents = scene.contacts.filter { it.characterJoint == handJoint }
        if (contactEvents.isEmpty()) return pose
        val handContactPose = applyJointContact(
            scene, handBasePose, handTrack, handJoint, contactEvents, timeMs
        )
        val correctionX = (handContactPose.position.x - handBasePose.position.x) * weight
        val correctionY = (handContactPose.position.y - handBasePose.position.y) * weight
        return pose.copy(
            position = NormalizedPoint(
                pose.position.x + correctionX,
                pose.position.y + correctionY
            )
        )
    }

    /**
     * Distributes STEP_ON foot correction through the hip, knee, ankle and foot
     * so the planted foot reaches its support point without a disconnected leg.
     */
    private fun synchronizeLegContact(
        scene: SceneAnimationPlan,
        track: JointTrackPlan,
        pose: Pose,
        timeMs: Long
    ): Pose {
        val footAndWeight = when (track.joint) {
            JointName.LEFT_HIP -> JointName.LEFT_FOOT to 0.15f
            JointName.LEFT_KNEE -> JointName.LEFT_FOOT to 0.25f
            JointName.LEFT_ANKLE -> JointName.LEFT_FOOT to 0.30f
            JointName.LEFT_FOOT -> JointName.LEFT_FOOT to 0.30f
            JointName.RIGHT_HIP -> JointName.RIGHT_FOOT to 0.15f
            JointName.RIGHT_KNEE -> JointName.RIGHT_FOOT to 0.25f
            JointName.RIGHT_ANKLE -> JointName.RIGHT_FOOT to 0.30f
            JointName.RIGHT_FOOT -> JointName.RIGHT_FOOT to 0.30f
            else -> return pose
        }
        val (footJoint, weight) = footAndWeight
        val footTrack = scene.actionTracks.firstOrNull { it.joint == footJoint } ?: return pose
        val stepContacts = scene.contacts.filter {
            it.characterJoint == footJoint && it.contactType == ContactType.STEP_ON
        }

        // Explicit platform contacts remain authoritative. For ordinary walking,
        // infer the planted interval from the foot's low-ground keyframes and lock
        // its scene-space anchor against all animated ancestor translations.
        val correction = if (stepContacts.isNotEmpty()) {
            val footPose = sample(footTrack.keyframes, timeMs) ?: return pose
            val contactPose = applyJointContact(
                scene, footPose, footTrack, footJoint, stepContacts, timeMs
            )
            NormalizedPoint(
                contactPose.position.x - footPose.position.x,
                contactPose.position.y - footPose.position.y
            )
        } else {
            walkingFootLockCorrection(scene, footTrack, timeMs) ?: return pose
        }

        return pose.copy(
            position = NormalizedPoint(
                pose.position.x + correction.x * weight,
                pose.position.y + correction.y * weight
            )
        )
    }

    /**
     * Returns the local correction needed to keep a foot at its touchdown anchor
     * during stance. The correction is distributed over hip/knee/ankle/foot by
     * synchronizeLegContact, preserving the connected stick-figure chain.
     */
    private fun walkingFootLockCorrection(
        scene: SceneAnimationPlan,
        footTrack: JointTrackPlan,
        timeMs: Long
    ): NormalizedPoint? {
        val frames = footTrack.keyframes.sortedBy { it.timeMs }
        if (frames.size < 3) return null
        val minY = frames.minOf { it.position.y }
        val maxY = frames.maxOf { it.position.y }
        val verticalRange = maxY - minY
        // A discernible vertical swing is required; otherwise a static pose or
        // an unrelated foot adjustment must not be mistaken for a walking cycle.
        if (verticalRange < 0.004f) return null

        val currentFootPose = sample(frames, timeMs) ?: return null
        val stanceThreshold = maxY - maxOf(0.0025f, verticalRange * 0.16f)
        if (currentFootPose.position.y < stanceThreshold) return null

        val lastStanceIndex = frames.indexOfLast {
            it.timeMs <= timeMs && it.position.y >= stanceThreshold
        }
        if (lastStanceIndex < 0) return null
        var stanceStartIndex = lastStanceIndex
        while (stanceStartIndex > 0 &&
            frames[stanceStartIndex - 1].position.y >= stanceThreshold
        ) {
            stanceStartIndex--
        }
        val touchdown = frames[stanceStartIndex]
        val rootTrack = scene.actionTracks.firstOrNull { it.joint == JointName.ROOT }
            ?: return null
        val rootStart = rootTrack.keyframes.minByOrNull { it.timeMs } ?: return null
        val rootNow = sample(rootTrack.keyframes, timeMs) ?: return null
        val rootTravel = kotlin.math.abs(rootNow.position.x - rootStart.position.x) +
            kotlin.math.abs(rootNow.position.y - rootStart.position.y)
        if (rootTravel < 0.0015f) return null

        // Include ROOT, PELVIS and the articulated leg ancestors. Their translation
        // deltas are cancelled while their rotations continue to provide the pose.
        var ancestorDx = 0f
        var ancestorDy = 0f
        ancestorTracks(scene, footTrack).forEach { ancestor ->
            val atTouchdown = sample(ancestor.keyframes, touchdown.timeMs) ?: return@forEach
            val now = sample(ancestor.keyframes, timeMs) ?: return@forEach
            ancestorDx += now.position.x - atTouchdown.position.x
            ancestorDy += now.position.y - atTouchdown.position.y
        }

        return NormalizedPoint(
            touchdown.position.x - currentFootPose.position.x - ancestorDx,
            touchdown.position.y - currentFootPose.position.y - ancestorDy
        )
    }

    /**
     * Adds a restrained gait correction on top of authored joint animation:
     * knee flex is emphasized during swing/landing, while ankle and foot rotations
     * ease toward their authored ground-contact angle as the sole settles.
     */
    /**
     * Adds a small counter-swing to the arms during an authored alternating walk.
     * Hand-contact actions take priority, so reaching/gripping is never overwritten.
     */
    private fun synchronizeWalkingArmSwing(
        scene: SceneAnimationPlan,
        track: JointTrackPlan,
        pose: Pose,
        timeMs: Long
    ): Pose {
        val side = when (track.joint) {
            JointName.LEFT_SHOULDER, JointName.LEFT_ELBOW -> -1f
            JointName.RIGHT_SHOULDER, JointName.RIGHT_ELBOW -> 1f
            else -> return pose
        }
        val handJoint = if (side < 0f) JointName.LEFT_HAND else JointName.RIGHT_HAND
        if (scene.contacts.any { it.characterJoint == handJoint }) return pose
        val oppositeFoot = if (side < 0f) JointName.RIGHT_FOOT else JointName.LEFT_FOOT
        val footTrack = scene.actionTracks.firstOrNull { it.joint == oppositeFoot } ?: return pose
        val footFrames = footTrack.keyframes
        if (footFrames.size < 3) return pose
        val minY = footFrames.minOf { it.position.y }
        val maxY = footFrames.maxOf { it.position.y }
        val range = maxY - minY
        if (range < 0.004f) return pose
        val rootTrack = scene.actionTracks.firstOrNull { it.joint == JointName.ROOT } ?: return pose
        val rootStart = rootTrack.keyframes.minByOrNull { it.timeMs } ?: return pose
        val rootEnd = rootTrack.keyframes.maxByOrNull { it.timeMs } ?: return pose
        val rootNow = sample(rootTrack.keyframes, timeMs) ?: return pose
        val travel = rootEnd.position.x - rootStart.position.x
        if (kotlin.math.abs(travel) < 0.0015f) return pose
        val footNow = sample(footFrames, timeMs) ?: return pose
        // Use the foot's signed position around the middle of its lift/plant range.
        // This drives the arm forward and backward across the complete gait cycle,
        // instead of adding a one-way swing only while the foot is raised.
        val midY = (minY + maxY) / 2f
        val signedFootPhase = ((midY - footNow.position.y) / (range / 2f))
            .coerceIn(-1f, 1f)
        val rest = track.keyframes.minByOrNull { it.timeMs } ?: return pose
        return pose.copy(
            rotationDegrees = walkingArmSwingRotationDegrees(
                joint = track.joint,
                restRotation = rest.rotationDegrees,
                authoredRotation = pose.rotationDegrees,
                oppositeFootPhase = signedFootPhase,
                travelDirection = kotlin.math.sign(travel)
            )
        )
    }

    /**
     * Adds restrained torso follow-through to an authored horizontal walk.
     * The spine/chest rotate with the alternating step while the neck counters
     * that motion slightly to keep the head from looking rigidly attached.
     */
    private fun synchronizeWalkingTorsoFollowThrough(
        scene: SceneAnimationPlan,
        track: JointTrackPlan,
        pose: Pose,
        timeMs: Long
    ): Pose {
        if (track.joint !in setOf(
                JointName.PELVIS, JointName.SPINE, JointName.CHEST, JointName.NECK
            )
        ) return pose
        val footTrack = scene.actionTracks.firstOrNull { it.joint == JointName.LEFT_FOOT }
            ?: return pose
        val footFrames = footTrack.keyframes
        if (footFrames.size < 3) return pose
        val minY = footFrames.minOf { it.position.y }
        val maxY = footFrames.maxOf { it.position.y }
        val range = maxY - minY
        if (range < 0.004f) return pose
        val rootTrack = scene.actionTracks.firstOrNull { it.joint == JointName.ROOT }
            ?: return pose
        val rootStart = rootTrack.keyframes.minByOrNull { it.timeMs } ?: return pose
        val rootEnd = rootTrack.keyframes.maxByOrNull { it.timeMs } ?: return pose
        val travel = rootEnd.position.x - rootStart.position.x
        if (kotlin.math.abs(travel) < 0.0015f) return pose
        val footNow = sample(footFrames, timeMs) ?: return pose
        val midY = (minY + maxY) / 2f
        val phase = ((midY - footNow.position.y) / (range / 2f)).coerceIn(-1f, 1f)
        val rest = track.keyframes.minByOrNull { it.timeMs } ?: return pose
        return pose.copy(
            rotationDegrees = walkingTorsoFollowThroughRotationDegrees(
                joint = track.joint,
                restRotation = rest.rotationDegrees,
                authoredRotation = pose.rotationDegrees,
                footPhase = phase,
                travelDirection = kotlin.math.sign(travel)
            )
        )
    }

    /**
     * Adds a subtle side-to-side weight shift and vertical body settle to a
     * translating walk. The pelvis alone receives this correction; stronger
     * authored pelvis translation is preserved independently on each axis.
     */
    private fun synchronizeWalkingWeightTransfer(
        scene: SceneAnimationPlan,
        track: JointTrackPlan,
        pose: Pose,
        timeMs: Long
    ): Pose {
        if (track.joint != JointName.PELVIS) return pose
        val leftTrack = scene.actionTracks.firstOrNull { it.joint == JointName.LEFT_FOOT }
            ?: return pose
        val rightTrack = scene.actionTracks.firstOrNull { it.joint == JointName.RIGHT_FOOT }
            ?: return pose
        fun footLift(track: JointTrackPlan): Float? {
            val frames = track.keyframes
            if (frames.size < 3) return null
            val minY = frames.minOf { it.position.y }
            val maxY = frames.maxOf { it.position.y }
            val range = maxY - minY
            if (range < 0.004f) return null
            val foot = sample(frames, timeMs) ?: return null
            return ((maxY - foot.position.y) / range).coerceIn(0f, 1f)
        }
        val leftLift = footLift(leftTrack) ?: return pose
        val rightLift = footLift(rightTrack) ?: return pose
        val rootTrack = scene.actionTracks.firstOrNull { it.joint == JointName.ROOT }
            ?: return pose
        val rootStart = rootTrack.keyframes.minByOrNull { it.timeMs } ?: return pose
        val rootEnd = rootTrack.keyframes.maxByOrNull { it.timeMs } ?: return pose
        val travel = rootEnd.position.x - rootStart.position.x
        if (kotlin.math.abs(travel) < 0.0015f) return pose
        val rest = track.keyframes.minByOrNull { it.timeMs } ?: return pose
        val offset = walkingSupportBalanceOffset(leftLift, rightLift)
        val authoredX = pose.position.x - rest.position.x
        val authoredY = pose.position.y - rest.position.y
        return pose.copy(
            position = NormalizedPoint(
                rest.position.x + if (kotlin.math.abs(authoredX) >= kotlin.math.abs(offset.x)) authoredX else offset.x,
                rest.position.y + if (kotlin.math.abs(authoredY) >= kotlin.math.abs(offset.y)) authoredY else offset.y
            )
        )
    }

    /** Shift the pelvis toward the supporting leg and add a restrained load settle. */
    internal fun walkingSupportBalanceOffset(
        leftFootLift: Float,
        rightFootLift: Float
    ): NormalizedPoint {
        val leftSupport = 1f - leftFootLift.coerceIn(0f, 1f)
        val rightSupport = 1f - rightFootLift.coerceIn(0f, 1f)
        val supportTotal = (leftSupport + rightSupport).coerceAtLeast(0.001f)
        return NormalizedPoint(
            x = ((rightSupport - leftSupport) / supportTotal) * 0.004f,
            y = maxOf(leftSupport, rightSupport) * 0.0015f
        )
    }

    internal fun walkingWeightTransferOffset(
        footPhase: Float,
        travelDirection: Float
    ): NormalizedPoint {
        val phase = footPhase.coerceIn(-1f, 1f)
        val direction = kotlin.math.sign(travelDirection)
        return NormalizedPoint(
            x = -direction * phase * 0.004f,
            y = -kotlin.math.abs(phase) * 0.0025f
        )
    }

    internal fun walkingTorsoFollowThroughRotationDegrees(
        joint: JointName,
        restRotation: Float,
        authoredRotation: Float,
        footPhase: Float,
        travelDirection: Float
    ): Float {
        val amplitude = when (joint) {
            JointName.PELVIS -> 0.8f
            JointName.SPINE -> 2.8f
            JointName.CHEST -> 1.8f
            JointName.NECK -> -1.2f
            else -> throw IllegalArgumentException(
                "Walking torso follow-through requires a pelvis, spine, chest, or neck joint."
            )
        }
        val authoredDelta = authoredRotation - restRotation
        val sway = kotlin.math.sign(travelDirection) *
            footPhase.coerceIn(-1f, 1f) * amplitude
        val delta = if (kotlin.math.abs(authoredDelta) >= kotlin.math.abs(sway)) {
            authoredDelta
        } else {
            sway
        }
        return restRotation + delta
    }

    internal fun walkingArmSwingRotationDegrees(
        joint: JointName,
        restRotation: Float,
        authoredRotation: Float,
        oppositeFootPhase: Float,
        travelDirection: Float
    ): Float {
        require(joint == JointName.LEFT_SHOULDER || joint == JointName.RIGHT_SHOULDER ||
            joint == JointName.LEFT_ELBOW || joint == JointName.RIGHT_ELBOW
        ) { "Walking arm swing requires a shoulder or elbow joint." }
        val side = if (joint == JointName.LEFT_SHOULDER || joint == JointName.LEFT_ELBOW) -1f else 1f
        val authoredDelta = authoredRotation - restRotation
        val amplitude = if (joint == JointName.LEFT_ELBOW || joint == JointName.RIGHT_ELBOW) 5f else 12f
        val counterSwing = -side * kotlin.math.sign(travelDirection) *
            oppositeFootPhase.coerceIn(-1f, 1f) * amplitude
        val delta = if (kotlin.math.abs(authoredDelta) >= kotlin.math.abs(counterSwing)) {
            authoredDelta
        } else counterSwing
        return restRotation + delta
    }

    private fun synchronizeGaitRotation(
        scene: SceneAnimationPlan,
        track: JointTrackPlan,
        sampledPose: Pose,
        timeMs: Long
    ): Pose {
        // Leg SVG segments are rigid shapes: animate them by joint rotation and
        // translation, never by per-frame scaling that changes their bone length.
        val restPose = track.keyframes.minByOrNull { it.timeMs }?.toPose()
            ?: return sampledPose
        val pose = sampledPose.copy(
            scaleX = restPose.scaleX,
            scaleY = restPose.scaleY
        )
        val footJoint = when (track.joint) {
            JointName.LEFT_HIP, JointName.LEFT_KNEE, JointName.LEFT_ANKLE, JointName.LEFT_FOOT ->
                JointName.LEFT_FOOT
            JointName.RIGHT_HIP, JointName.RIGHT_KNEE, JointName.RIGHT_ANKLE, JointName.RIGHT_FOOT ->
                JointName.RIGHT_FOOT
            else -> return pose
        }
        val footTrack = scene.actionTracks.firstOrNull { it.joint == footJoint } ?: return pose
        val frames = footTrack.keyframes.sortedBy { it.timeMs }
        if (frames.size < 3) return pose
        val minY = frames.minOf { it.position.y }
        val maxY = frames.maxOf { it.position.y }
        val range = maxY - minY
        if (range < 0.004f) return pose

        val footPose = sample(frames, timeMs) ?: return pose

        // Apply gait-only articulation when the body is actually travelling and
        // the opposite foot also has a lift/plant cycle. This avoids treating a
        // stationary leg raise or an isolated pose change as a walk cycle.
        val rootTrack = scene.actionTracks.firstOrNull { it.joint == JointName.ROOT }
            ?: return pose
        val rootStart = rootTrack.keyframes.minByOrNull { it.timeMs } ?: return pose
        val rootNow = sample(rootTrack.keyframes, timeMs) ?: return pose
        val rootTravel = kotlin.math.abs(rootNow.position.x - rootStart.position.x) +
            kotlin.math.abs(rootNow.position.y - rootStart.position.y)
        if (rootTravel < 0.0015f) return pose
        val oppositeJoint = if (footJoint == JointName.LEFT_FOOT) {
            JointName.RIGHT_FOOT
        } else {
            JointName.LEFT_FOOT
        }
        val oppositeTrack = scene.actionTracks.firstOrNull { it.joint == oppositeJoint }
            ?: return pose
        val oppositeFrames = oppositeTrack.keyframes
        if (oppositeFrames.size < 3) return pose
        val oppositeMinY = oppositeFrames.minOf { it.position.y }
        val oppositeMaxY = oppositeFrames.maxOf { it.position.y }
        val oppositeRange = oppositeMaxY - oppositeMinY
        if (oppositeRange < 0.004f) return pose
        val oppositePose = sample(oppositeFrames, timeMs) ?: return pose
        val oppositeLift = ((oppositeMaxY - oppositePose.position.y) /
            oppositeRange).coerceIn(0f, 1f)
        val oppositeGroundThreshold = oppositeMaxY -
            maxOf(0.0025f, oppositeRange * 0.16f)
        val oppositeFootGrounded = oppositePose.position.y >= oppositeGroundThreshold

        val lift = ((maxY - footPose.position.y) / range).coerceIn(0f, 1f)
        // Do not add extra swing/landing articulation when both feet are airborne.
        // A valid alternating step has one lifted foot and an opposite support foot.
        if (lift > 0.18f && !oppositeFootGrounded && oppositeLift > 0.18f) {
            return pose
        }
        val groundThreshold = maxY - maxOf(0.0025f, range * 0.16f)
        val groundedFrames = frames.filter { it.position.y >= groundThreshold }
        val stanceFrame = groundedFrames.minByOrNull {
            kotlin.math.abs(it.timeMs - timeMs)
        }
        val groundAmount = ((footPose.position.y - (minY + range * 0.55f)) /
            (range * 0.45f)).coerceIn(0f, 1f)

        if (track.joint == JointName.LEFT_KNEE || track.joint == JointName.RIGHT_KNEE) {
            val previous = frames.lastOrNull { it.timeMs <= timeMs }
            val next = frames.firstOrNull { it.timeMs > timeMs }
            val descending = previous != null && next != null &&
                next.position.y > previous.position.y
            val landingFlex = if (descending) groundAmount else 0f
            val initial = track.keyframes.minByOrNull { it.timeMs } ?: return pose
            val initialFoot = frames.minByOrNull { it.timeMs } ?: return pose
            val authoredRotation = interpolateAngle(initial.rotationDegrees, pose.rotationDegrees, 1f)
            val forwardDelta = footPose.position.x - initialFoot.position.x
            return pose.copy(
                rotationDegrees = gaitKneeRotationDegrees(
                    joint = track.joint,
                    restRotation = initial.rotationDegrees,
                    authoredRotation = authoredRotation,
                    lift = lift,
                    landingFlex = landingFlex,
                    forwardDelta = forwardDelta
                )
            )
        }

        if (track.joint == JointName.LEFT_ANKLE || track.joint == JointName.RIGHT_ANKLE) {
            val previous = frames.lastOrNull { it.timeMs <= timeMs }
            val next = frames.firstOrNull { it.timeMs > timeMs }
            val rising = previous != null && next != null &&
                next.position.y < previous.position.y
            val toeOff = if (rising) groundAmount else 0f
            val rootEnd = rootTrack.keyframes.maxByOrNull { it.timeMs } ?: return pose
            val travelDirection = kotlin.math.sign(rootEnd.position.x - rootStart.position.x)
            val initial = track.keyframes.minByOrNull { it.timeMs } ?: return pose
            return pose.copy(
                rotationDegrees = walkingAnkleRollRotationDegrees(
                    joint = track.joint,
                    restRotation = initial.rotationDegrees,
                    authoredRotation = pose.rotationDegrees,
                    lift = lift,
                    toeOff = toeOff,
                    travelDirection = travelDirection
                )
            )
        }

        if (track.joint == JointName.LEFT_FOOT || track.joint == JointName.RIGHT_FOOT) {
            if (groundAmount <= 0f) return pose
            val stanceThreshold = maxY - maxOf(0.0025f, range * 0.16f)
            val currentStanceIndex = frames.indexOfLast {
                it.timeMs <= timeMs && it.position.y >= stanceThreshold
            }
            if (currentStanceIndex < 0) return pose
            var stanceStartIndex = currentStanceIndex
            while (stanceStartIndex > 0 &&
                frames[stanceStartIndex - 1].position.y >= stanceThreshold
            ) {
                stanceStartIndex--
            }
            val touchdownPose = sample(track.keyframes, frames[stanceStartIndex].timeMs) ?: return pose
            val settle = (groundAmount * 0.82f).coerceIn(0f, 0.82f)
            return pose.copy(
                rotationDegrees = walkingStanceFootRotationDegrees(
                    authoredRotation = pose.rotationDegrees,
                    touchdownRotation = touchdownPose.rotationDegrees,
                    groundAmount = settle
                )
            )
        }
        return pose
    }

    /**
     * Preserve authored knee motion, but do not let a missing/zero knee rotation
     * turn a clearly lifted walking foot into a straight, rigid leg. Derive a
     * restrained bend from the foot's swing height and direction while keeping
     * the SVG segment at its original length (rotation only, never scaling).
     */
    /**
     * Adds a restrained heel-to-toe roll to the ankle during a walking step.
     * Toe-off pushes the foot away from the ground; swing lifts the toe clear.
     * Stronger authored ankle articulation always takes precedence.
     */
    /** Keep the sole aligned to its touchdown angle for the whole planted interval. */
    internal fun walkingStanceFootRotationDegrees(
        authoredRotation: Float,
        touchdownRotation: Float,
        groundAmount: Float
    ): Float = interpolateAngle(
        authoredRotation,
        touchdownRotation,
        (groundAmount.coerceIn(0f, 1f) * 0.82f)
    )

    internal fun walkingAnkleRollRotationDegrees(
        joint: JointName,
        restRotation: Float,
        authoredRotation: Float,
        lift: Float,
        toeOff: Float,
        travelDirection: Float
    ): Float {
        require(joint == JointName.LEFT_ANKLE || joint == JointName.RIGHT_ANKLE) {
            "Walking ankle roll requires a left or right ankle joint."
        }
        val direction = kotlin.math.sign(travelDirection)
        val procedural = direction * (
            toeOff.coerceIn(0f, 1f) * 7f - lift.coerceIn(0f, 1f) * 5f
        )
        val authoredDelta = authoredRotation - restRotation
        val delta = if (kotlin.math.abs(authoredDelta) >= kotlin.math.abs(procedural)) {
            authoredDelta
        } else {
            procedural
        }
        return restRotation + delta
    }

    internal fun gaitKneeRotationDegrees(
        joint: JointName,
        restRotation: Float,
        authoredRotation: Float,
        lift: Float,
        landingFlex: Float,
        forwardDelta: Float
    ): Float {
        require(joint == JointName.LEFT_KNEE || joint == JointName.RIGHT_KNEE) {
            "Gait knee rotation requires a left or right knee joint."
        }
        val authoredBend = interpolateAngle(restRotation, authoredRotation, 1f) - restRotation
        val direction = when {
            kotlin.math.abs(authoredBend) > 0.5f -> kotlin.math.sign(authoredBend)
            kotlin.math.abs(forwardDelta) > 0.001f -> kotlin.math.sign(forwardDelta)
            joint == JointName.LEFT_KNEE -> 1f
            else -> -1f
        }
        val swingFlex = (lift.coerceIn(0f, 1f) * 18f +
            landingFlex.coerceIn(0f, 1f) * 7f).coerceIn(0f, 22f)
        val amplifiedAuthored = authoredBend *
            (1f + 0.16f * lift.coerceIn(0f, 1f) +
                0.18f * landingFlex.coerceIn(0f, 1f))
        val bend = if (kotlin.math.abs(amplifiedAuthored) >= swingFlex) {
            amplifiedAuthored
        } else {
            direction * swingFlex
        }
        return restRotation + bend
    }

    internal fun applyJointContact(
        scene: SceneAnimationPlan,
        pose: Pose,
        track: JointTrackPlan,
        joint: JointName,
        events: List<ObjectContactPlan>,
        timeMs: Long
    ): Pose {
        if (events.isEmpty()) return pose
        val ordered = events.sortedBy { it.timeMs }
        val latest = ordered.lastOrNull { it.timeMs <= timeMs }
        val next = ordered.firstOrNull { it.timeMs > timeMs }
        val approachMs = 350L

        // Contact targets are scene-space anchors. Joint keyframe positions are
        // local deltas from each track's rest keyframe, so convert before applying.
        fun localContactPosition(target: NormalizedPoint, atMs: Long): NormalizedPoint {
            val targetPose = sample(track.keyframes, atMs) ?: pose
            val contactAnchor = characterContactAnchor(scene, joint)
                ?: return targetPose.position
            // The renderer applies each ancestor's translation, rotation and scale
            // around the same anatomical pivot. Mirror that transform chain here so
            // contact solving uses the visible fingertip/toe, not the wrist/ankle pivot.
            var world = contactAnchor
            ancestorTracks(scene, track).forEach { parentTrack ->
                val parentPose = sample(parentTrack.keyframes, atMs) ?: return@forEach
                val parentInitial = parentTrack.keyframes.minByOrNull { it.timeMs }
                    ?: return@forEach
                val parentLayer = layerForDriverJoint(scene, parentTrack.joint)
                val pivot = parentLayer?.pivot ?: parentInitial.position
                world = transformPointByTrackDelta(
                    world, parentTrack, parentPose, pivot, scene
                )
            }
            val initial = track.keyframes.minByOrNull { it.timeMs } ?: return targetPose.position
            return NormalizedPoint(
                initial.position.x + target.x - world.x,
                initial.position.y + target.y - world.y
            )
        }

        fun blend(from: NormalizedPoint, to: NormalizedPoint, amount: Float): NormalizedPoint {
            val t = amount.coerceIn(0f, 1f)
            val smooth = t * t * (3f - 2f * t)
            return NormalizedPoint(
                from.x + (to.x - from.x) * smooth,
                from.y + (to.y - from.y) * smooth
            )
        }

        if (latest?.contactType == ContactType.TOUCH) {
            // TOUCH is a brief reach/tap, not a persistent grip. Hold the authored
            // contact point at the event, then smoothly return to the authored pose.
            val touched = localContactPosition(latest.targetPoint, latest.timeMs)
            val progress = ((timeMs - latest.timeMs).toFloat() / approachMs).coerceIn(0f, 1f)
            return pose.copy(position = blend(touched, pose.position, progress))
        }

        if (latest?.contactType == ContactType.RELEASE) {
            val releaseTarget = localContactPosition(latest.targetPoint, latest.timeMs)
            val progress = ((timeMs - latest.timeMs).toFloat() / approachMs).coerceIn(0f, 1f)
            return pose.copy(position = blend(releaseTarget, pose.position, progress))
        }

        if (latest != null) {
            val release = ordered.firstOrNull {
                it.timeMs > latest.timeMs && it.contactType == ContactType.RELEASE
            }
            if (release != null && timeMs >= release.timeMs - approachMs) {
                val held = localContactPosition(latest.targetPoint, timeMs)
                val released = sample(track.keyframes, release.timeMs) ?: pose
                val transitionStart = (release.timeMs - approachMs).coerceAtLeast(latest.timeMs)
                val progress = ((timeMs - transitionStart).toFloat() /
                    (release.timeMs - transitionStart).coerceAtLeast(1L)).coerceIn(0f, 1f)
                return pose.copy(position = blend(held, released.position, progress))
            }
            if (next != null && next.contactType != ContactType.RELEASE) {
                val transitionStart = (next.timeMs - approachMs).coerceAtLeast(latest.timeMs)
                if (timeMs >= transitionStart) {
                    val progress = ((timeMs - transitionStart).toFloat() /
                        (next.timeMs - transitionStart).coerceAtLeast(1L)).coerceIn(0f, 1f)
                    val from = localContactPosition(latest.targetPoint, timeMs)
                    val to = localContactPosition(next.targetPoint, next.timeMs)
                    return pose.copy(position = blend(from, to, progress))
                }
            }
            return pose.copy(position = localContactPosition(latest.targetPoint, timeMs))
        }

        if (next != null && next.contactType != ContactType.RELEASE &&
            timeMs >= next.timeMs - approachMs
        ) {
            val progress = ((timeMs - (next.timeMs - approachMs)).toFloat() / approachMs)
                .coerceIn(0f, 1f)
            val target = localContactPosition(next.targetPoint, next.timeMs)
            return pose.copy(position = blend(pose.position, target, progress))
        }
        return pose
    }

    internal fun propMotionContacts(events: List<ObjectContactPlan>): List<ObjectContactPlan> =
        events.filter { it.contactType != ContactType.STEP_ON && it.contactType != ContactType.TOUCH }

    private fun applyPropContact(
        originalPosition: NormalizedPoint,
        events: List<ObjectContactPlan>,
        timeMs: Long
    ): NormalizedPoint {
        if (events.isEmpty()) return originalPosition
        val ordered = events.sortedBy { it.timeMs }
        val latest = ordered.lastOrNull { it.timeMs <= timeMs }
        val next = ordered.firstOrNull { it.timeMs > timeMs }
        val transitionMs = 350L

        fun blend(from: NormalizedPoint, to: NormalizedPoint, amount: Float): NormalizedPoint {
            val t = amount.coerceIn(0f, 1f)
            val smooth = t * t * (3f - 2f * t)
            return NormalizedPoint(
                from.x + (to.x - from.x) * smooth,
                from.y + (to.y - from.y) * smooth
            )
        }

        if (latest?.contactType == ContactType.RELEASE) {
            val progress = ((timeMs - latest.timeMs).toFloat() / transitionMs).coerceIn(0f, 1f)
            return blend(latest.targetPoint, originalPosition, progress)
        }

        if (latest != null) {
            val release = ordered.firstOrNull {
                it.timeMs > latest.timeMs && it.contactType == ContactType.RELEASE
            }
            if (release != null && timeMs >= release.timeMs - transitionMs) {
                val transitionStart = (release.timeMs - transitionMs).coerceAtLeast(latest.timeMs)
                val progress = ((timeMs - transitionStart).toFloat() /
                    (release.timeMs - transitionStart).coerceAtLeast(1L)).coerceIn(0f, 1f)
                return blend(latest.targetPoint, originalPosition, progress)
            }
            // Keep the prop attached while PUSH/PULL contact points advance.
            if (next != null && next.contactType != ContactType.RELEASE) {
                val transitionStart = (next.timeMs - transitionMs).coerceAtLeast(latest.timeMs)
                if (timeMs >= transitionStart) {
                    val progress = ((timeMs - transitionStart).toFloat() /
                        (next.timeMs - transitionStart).coerceAtLeast(1L)).coerceIn(0f, 1f)
                    return blend(latest.targetPoint, next.targetPoint, progress)
                }
            }
            return latest.targetPoint
        }

        if (next != null && next.contactType != ContactType.RELEASE &&
            timeMs >= next.timeMs - transitionMs
        ) {
            val progress = ((timeMs - (next.timeMs - transitionMs)).toFloat() / transitionMs)
                .coerceIn(0f, 1f)
            return blend(originalPosition, next.targetPoint, progress)
        }
        return originalPosition
    }

    private fun applyCamera(canvas: Canvas, scene: SceneAnimationPlan, timeMs: Long) {
        val frames = scene.camera.keyframes.sortedBy { it.timeMs }
        if (frames.isEmpty()) return
        val camera = constrainCamera(sampleCamera(frames, timeMs), scene)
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

    /**
     * Keep the transformed camera viewport inside the authored scene canvas.
     * Prevents camera zoom-out or panning from exposing the renderer's backing canvas.
     */
    private fun constrainCamera(camera: CameraPose, scene: SceneAnimationPlan): CameraPose {
        val width = scene.canvasWidth.toFloat().coerceAtLeast(1f)
        val height = scene.canvasHeight.toFloat().coerceAtLeast(1f)
        val rotation = camera.rotationDegrees.coerceIn(-8f, 8f)
        val radians = Math.toRadians(rotation.toDouble())
        val cos = kotlin.math.abs(kotlin.math.cos(radians)).toFloat()
        val sin = kotlin.math.abs(kotlin.math.sin(radians)).toFloat()

        // Cover the viewport's rotated bounding box with the authored scene.
        val coverZoom = maxOf(
            cos + sin * (height / width),
            cos + sin * (width / height)
        )
        val zoom = camera.zoom.coerceIn(coverZoom, 4f)
        val halfVisibleWidth = (cos * width / 2f + sin * height / 2f) / zoom
        val halfVisibleHeight = (sin * width / 2f + cos * height / 2f) / zoom
        val minCenterX = (halfVisibleWidth / width).coerceIn(0f, 0.5f)
        val minCenterY = (halfVisibleHeight / height).coerceIn(0f, 0.5f)

        return CameraPose(
            center = NormalizedPoint(
                camera.center.x.coerceIn(minCenterX, 1f - minCenterX),
                camera.center.y.coerceIn(minCenterY, 1f - minCenterY)
            ),
            zoom = zoom,
            rotationDegrees = rotation
        )
    }

    private fun sampleCamera(frames: List<CameraKeyframePlan>, timeMs: Long): CameraPose {
        if (timeMs <= frames.first().timeMs) return frames.first().toCameraPose()
        if (timeMs >= frames.last().timeMs) return frames.last().toCameraPose()
        val rightIndex = frames.indexOfFirst { it.timeMs >= timeMs }.coerceAtLeast(1)
        val left = frames[rightIndex - 1]
        val right = frames[rightIndex]
        val linearT = ((timeMs - left.timeMs).toFloat() / (right.timeMs - left.timeMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
        val t = linearT * linearT * (3f - 2f * linearT)
        fun lerp(a: Float, b: Float) = a + (b - a) * t
        return CameraPose(
            NormalizedPoint(
                lerp(left.center.x, right.center.x),
                lerp(left.center.y, right.center.y)
            ),
            lerp(left.zoom, right.zoom),
            interpolateAngle(left.rotationDegrees, right.rotationDegrees, t)
        )
    }

    private fun CameraKeyframePlan.toCameraPose() = CameraPose(center, zoom, rotationDegrees)
}
