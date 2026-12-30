package com.myspace.app.media

import kotlinx.serialization.Serializable

/**
 * Immutable, story-specific 2D animation package.
 *
 * Preparation must produce this complete plan and its referenced local assets before
 * rendering. The renderer is deliberately not allowed to infer actions, select catalog
 * assets, download resources, or synthesize missing layers at render time.
 */
@Serializable
data class StoryAnimationPlan(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val storyId: String,
    val scenes: List<SceneAnimationPlan>,
    val createdAtEpochMs: Long,
    val generatorVersion: String
) {
    fun validate(): List<String> = buildList {
        if (schemaVersion != CURRENT_SCHEMA_VERSION) add("Unsupported animation schema version: $schemaVersion")
        if (storyId.isBlank()) add("Story id is missing.")
        if (generatorVersion.isBlank()) add("Generator version is missing.")
        if (scenes.isEmpty()) add("No prepared scenes are available.")
        if (scenes.map { it.sceneId }.distinct().size != scenes.size) add("Scene ids must be unique.")
        scenes.forEachIndexed { index, scene ->
            addAll(scene.validate().map { "Scene ${index + 1}: $it" })
        }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
data class SceneAnimationPlan(
    val sceneId: String,
    val durationMs: Long,
    val canvasWidth: Int,
    val canvasHeight: Int,
    val character: CharacterRigPlan,
    val environment: List<LayerAssetPlan>,
    val props: List<LayerAssetPlan>,
    val actionTracks: List<JointTrackPlan>,
    val contacts: List<ObjectContactPlan>,
    val camera: CameraTrackPlan,
    val narrationCues: List<NarrationCuePlan>,
    val preparedAssetManifest: List<PreparedAssetRef>,
    val layerTracks: List<LayerMotionTrackPlan> = emptyList()
) {
    fun validate(): List<String> = buildList {
        if (sceneId.isBlank()) add("Scene id is missing.")
        if (durationMs <= 0L) add("Scene duration must be positive.")
        if (canvasWidth <= 0 || canvasHeight <= 0) add("Canvas dimensions must be positive.")
        if (character.characterId.isBlank()) add("Character rig is missing.")
        if (character.rootJoint != JointName.ROOT) add("Character rig rootJoint must be ROOT.")
        if (character.layers.isEmpty()) add("Character must contain prepared visual layers.")
        if (environment.isEmpty()) add("Prepared environment layers are missing.")
        if (character.layers.map { it.zIndex }.distinct().size != character.layers.size) {
            add("Character body-part layers must use unique zIndex values so front/back limb overlap is deterministic.")
        }
        if (actionTracks.isEmpty()) add("Explicit 2D action tracks are missing.")
        if (camera.keyframes.isEmpty()) add("Camera timeline is missing.")
        if (preparedAssetManifest.isEmpty()) add("Prepared asset manifest is missing.")
        val allLayers = character.layers + environment + props
        val ids = allLayers.map { it.assetId }
        if (ids.any { it.isBlank() }) add("Every layer must have an asset id.")
        allLayers.forEach { layer ->
            if (!layer.pivot.x.isFinite() || !layer.pivot.y.isFinite() ||
                layer.pivot.x !in 0f..1f || layer.pivot.y !in 0f..1f
            ) {
                add("Layer '${layer.layerName}' has an invalid normalized pivot; pivots must be finite and within the scene canvas.")
            }
            layer.contactAnchor?.let { anchor ->
                if (!anchor.x.isFinite() || !anchor.y.isFinite() ||
                    anchor.x !in 0f..1f || anchor.y !in 0f..1f
                ) {
                    add("Layer '${layer.layerName}' has an invalid normalized contact anchor; anchors must be finite and within the scene canvas.")
                }
            }
        }
        if (ids.distinct().size != ids.size) add("Layer asset ids must be unique within a scene.")
        if (preparedAssetManifest.any { it.assetId.isBlank() || it.localPath.isBlank() }) {
            add("Prepared asset manifest contains a blank asset id or local path.")
        }
        if (preparedAssetManifest.any {
                !it.contentSha256.matches(Regex("[a-fA-F0-9]{64}")) ||
                    it.mediaType != PreparedMediaType.VECTOR_2D
            }
        ) {
            add("Prepared asset manifest contains an invalid SHA-256 checksum or unsupported media type.")
        }
        if (preparedAssetManifest.map { it.assetId }.distinct().size != preparedAssetManifest.size) {
            add("Prepared asset manifest contains duplicate ids.")
        }
        val manifestById = preparedAssetManifest.associateBy { it.assetId }
        val manifestIds = manifestById.keys
        allLayers.forEach { layer ->
            val ref = manifestById[layer.assetId]
            if (ref == null) {
                add("Layer asset '${layer.assetId}' is not in the prepared manifest.")
            } else if (layer.localPath.isBlank() || ref.localPath.isBlank() ||
                layer.localPath != ref.localPath
            ) {
                add("Layer asset '${layer.assetId}' path does not match its prepared manifest reference.")
            }
        }
        if (manifestIds != ids.toSet()) {
            val orphaned = manifestIds - ids.toSet()
            if (orphaned.isNotEmpty()) {
                add("Prepared asset manifest contains unreferenced assets: ${orphaned.sorted().joinToString()}.")
            }
        }
        val animatableAssetIds = (environment + props).map { it.assetId }.toSet()
        if (layerTracks.any { it.assetId.isBlank() }) add("A layer motion track has a blank asset id.")
        if (layerTracks.map { it.assetId }.distinct().size != layerTracks.size) {
            add("Each environment or prop layer can have only one motion track.")
        }
        layerTracks.forEach { track ->
            if (track.assetId !in animatableAssetIds) {
                add("Layer motion track references an unknown environment or prop asset '${track.assetId}'.")
            }
            if (track.keyframes.size < 3) {
                add("Layer motion track '${track.assetId}' needs at least three keyframes.")
            }
            if (track.keyframes.any { it.timeMs !in 0L..durationMs }) {
                add("Layer motion track '${track.assetId}' has a keyframe outside the scene.")
            }
            if (track.keyframes.zipWithNext().any { (a, b) -> b.timeMs <= a.timeMs }) {
                add("Layer motion track '${track.assetId}' keyframes are not strictly ordered.")
            }
            if (track.keyframes.any { frame ->
                !frame.position.x.isFinite() || !frame.position.y.isFinite() ||
                    frame.position.x !in 0f..1f || frame.position.y !in 0f..1f ||
                    !frame.rotationDegrees.isFinite() || !frame.scaleX.isFinite() || !frame.scaleY.isFinite() ||
                    frame.scaleX !in 0.05f..10f || frame.scaleY !in 0.05f..10f
            }) add("Layer motion track '${track.assetId}' contains invalid transform values.")
        }
        if (actionTracks.map { it.trackId }.distinct().size != actionTracks.size) {
            add("Action track ids must be unique.")
        }
        if (actionTracks.none { it.joint == JointName.ROOT && it.parent == null }) {
            add("A root animation track with no parent is required.")
        }
        if (character.joints.toSet() != JointName.entries.toSet()) {
            add("Character rig must declare the complete supported 2D joint skeleton.")
        }
        if (actionTracks.map { it.joint }.toSet() != JointName.entries.toSet()) {
            add("Every supported 2D joint must have an animation track so child joints inherit parent motion.")
        }
        actionTracks.forEach { track ->
            if (track.trackId.isBlank()) add("An action track id is blank.")
            if (track.keyframes.size < 3) add("Action track '${track.trackId}' needs at least three keyframes.")
            if (track.keyframes.any { it.timeMs !in 0L..durationMs }) {
                add("Action track '${track.trackId}' has a keyframe outside the scene.")
            }
            if (track.keyframes.zipWithNext().any { (a, b) -> b.timeMs <= a.timeMs }) {
                add("Action track '${track.trackId}' keyframes are not strictly ordered.")
            }
            if (track.keyframes.any { frame ->
                val coordinateRange = if (track.joint == JointName.ROOT) -0f..1f else -1f..1f
                !frame.position.x.isFinite() || !frame.position.y.isFinite() ||
                    frame.position.x !in coordinateRange || frame.position.y !in coordinateRange ||
                    !frame.rotationDegrees.isFinite() || !frame.scaleX.isFinite() || !frame.scaleY.isFinite() ||
                    frame.scaleX !in 0.05f..10f || frame.scaleY !in 0.05f..10f
            }) add(
                if (track.joint == JointName.ROOT) {
                    "ROOT track '${track.trackId}' must use finite normalized absolute coordinates in 0..1."
                } else {
                    "Joint track '${track.trackId}' contains an invalid local offset; child-joint offsets must be finite and within -1..1."
                } + " Rotation and scale must also be within supported ranges."
            )
        }
        if (actionTracks.map { it.joint }.distinct().size != actionTracks.size) {
            add("Each character joint must have exactly one action track.")
        }
        val tracksByJoint = actionTracks.associateBy { it.joint }
        actionTracks.forEach { track ->
            if (track.parent == track.joint) add("Joint '${track.joint}' cannot parent itself.")
            if (track.parent != track.joint.expectedParent) {
                add("Joint '${track.joint}' must use parent '${track.joint.expectedParent}'.")
            }
            if (track.parent != null && track.parent !in tracksByJoint) {
                add("Joint '${track.joint}' references a parent without an action track.")
            }
            val visited = mutableSetOf(track.joint)
            var parent = track.parent
            while (parent != null) {
                if (!visited.add(parent)) {
                    add("Joint hierarchy contains a cycle involving '${track.joint}'.")
                    break
                }
                parent = tracksByJoint[parent]?.parent
            }
        }
        val parsedCharacterLayerJoints = character.layers.mapNotNull { layer ->
            val joint = runCatching {
                JointName.valueOf(layer.layerName.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_'))
            }.getOrNull()
            if (joint == null) {
                add("Character layer '${layer.layerName}' does not map to a supported animation joint.")
            } else if (joint !in tracksByJoint) {
                add("Character layer '${layer.layerName}' has no matching action track.")
            }
            joint
        }
        if (parsedCharacterLayerJoints.distinct().size != parsedCharacterLayerJoints.size) {
            add("Each character joint must map to exactly one visual layer; duplicate joint layers make anatomical pivots ambiguous.")
        }
        val characterLayerJoints = parsedCharacterLayerJoints.toSet()
        val visibleCharacterLayerJoints = character.layers.filter { it.visible }.mapNotNull { layer ->
            runCatching {
                JointName.valueOf(layer.layerName.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_'))
            }.getOrNull()
        }.toSet()
        val missingVisibleJoints = JointName.entries.toSet() - visibleCharacterLayerJoints
        if (missingVisibleJoints.isNotEmpty()) {
            add("Character rig must have a visible visual layer for every supported joint; missing: ${missingVisibleJoints.sortedBy { it.name }.joinToString()}.")
        }
        val requiredHands = setOf(JointName.LEFT_HAND, JointName.RIGHT_HAND)
        requiredHands.forEach { hand ->
            if (hand !in character.joints) add("Character rig is missing $hand.")
            if (hand !in characterLayerJoints) add("Character rig has no visual layer for $hand.")
            if (hand !in tracksByJoint) add("Character rig has no animation track for $hand.")
        }
        contacts.forEach { contact ->
            if (contact.timeMs !in 0L..durationMs) add("Object contact is outside the scene timeline.")
            if (!contact.targetPoint.x.isFinite() || !contact.targetPoint.y.isFinite() ||
                contact.targetPoint.x !in 0f..1f || contact.targetPoint.y !in 0f..1f
            ) add("Object contact target must be a finite normalized scene point.")
            if (contact.characterJoint !in characterLayerJoints) {
                add("Object contact joint '${contact.characterJoint}' has no matching character layer.")
            } else if (character.layers.none { layer ->
                    layer.visible && layer.layerName.uppercase()
                        .replace(Regex("[^A-Z0-9]+"), "_").trim('_') == contact.characterJoint.name
                }
            ) {
                add("Object contact joint '${contact.characterJoint}' is hidden during an action that requires visible contact.")
            }
            if (contact.characterJoint !in tracksByJoint) {
                add("Object contact joint '${contact.characterJoint}' has no matching animation track.")
            }
            val validContactJoints = when (contact.contactType) {
                ContactType.STEP_ON -> setOf(JointName.LEFT_FOOT, JointName.RIGHT_FOOT)
                ContactType.RELEASE -> setOf(
                    JointName.LEFT_HAND, JointName.RIGHT_HAND,
                    JointName.LEFT_FOOT, JointName.RIGHT_FOOT
                )
                else -> setOf(JointName.LEFT_HAND, JointName.RIGHT_HAND)
            }
            if (contact.characterJoint !in validContactJoints) {
                add(if (contact.contactType == ContactType.STEP_ON) {
                    "STEP_ON contact must use a foot joint."
                } else {
                    "Hand-object contact must use LEFT_HAND or RIGHT_HAND."
                })
            }
            val contactProp = props.firstOrNull { prop -> prop.assetId == contact.objectAssetId }
            if (contactProp == null) {
                add("Object contact references a missing prop asset.")
            } else if (!contactProp.visible) {
                add("Object contact references a hidden prop; action-critical props must remain visible.")
            }
        }
        if (contacts.groupBy { Triple(it.characterJoint, it.objectAssetId, it.timeMs) }
                .any { (_, events) -> events.size > 1 }
        ) add("A hand or foot cannot have duplicate contact events with the same prop at the same time.")
        contacts.groupBy { it.characterJoint to it.objectAssetId }.values.forEach { events ->
            if (events.sortedBy { it.timeMs }.zipWithNext().any { (a, b) -> b.timeMs <= a.timeMs }) {
                add("Contact events for the same joint and prop must have strictly increasing times.")
            }
        }
        if (camera.keyframes.size < 2) add("Camera needs at least two keyframes.")
        if (camera.keyframes.any { it.timeMs !in 0L..durationMs }) add("Camera keyframe is outside the scene.")
        if (camera.keyframes.zipWithNext().any { (a, b) -> b.timeMs <= a.timeMs }) {
            add("Camera keyframes are not strictly ordered.")
        }
        if (camera.keyframes.any {
                !it.center.x.isFinite() || !it.center.y.isFinite() ||
                    it.center.x !in 0f..1f || it.center.y !in 0f..1f ||
                    !it.zoom.isFinite() || it.zoom !in 0.25f..4f || !it.rotationDegrees.isFinite()
            }
        ) {
            add("Camera contains invalid center, zoom, or rotation values.")
        }
        val trackIds = actionTracks.map { it.trackId }.toSet()
        if (narrationCues.any { cue ->
            cue.startMs < 0L || cue.endMs > durationMs || cue.endMs <= cue.startMs ||
                cue.text.isBlank() || cue.relatedActionTrackIds.any { it !in trackIds }
        }) add("Narration cue timing, text, or action-track references are invalid.")
    }
}

@Serializable
data class CharacterRigPlan(
    val characterId: String,
    val layers: List<LayerAssetPlan>,
    val joints: List<JointName>,
    val rootJoint: JointName = JointName.ROOT
)

@Serializable
data class LayerAssetPlan(
    val assetId: String,
    val localPath: String,
    val layerName: String,
    val zIndex: Int,
    val pivot: NormalizedPoint,
    val visible: Boolean = true,
    /** Scene-space point on a prop that must meet the character's hand or foot. */
    val contactAnchor: NormalizedPoint? = null
)

@Serializable
data class NormalizedPoint(val x: Float, val y: Float)

@Serializable
enum class JointName(val expectedParent: JointName?) {
    ROOT(null),
    PELVIS(ROOT), SPINE(PELVIS), CHEST(SPINE), NECK(CHEST), HEAD(NECK),
    LEFT_SHOULDER(CHEST), LEFT_ELBOW(LEFT_SHOULDER), LEFT_WRIST(LEFT_ELBOW), LEFT_HAND(LEFT_WRIST),
    RIGHT_SHOULDER(CHEST), RIGHT_ELBOW(RIGHT_SHOULDER), RIGHT_WRIST(RIGHT_ELBOW), RIGHT_HAND(RIGHT_WRIST),
    LEFT_HIP(PELVIS), LEFT_KNEE(LEFT_HIP), LEFT_ANKLE(LEFT_KNEE), LEFT_FOOT(LEFT_ANKLE),
    RIGHT_HIP(PELVIS), RIGHT_KNEE(RIGHT_HIP), RIGHT_ANKLE(RIGHT_KNEE), RIGHT_FOOT(RIGHT_ANKLE)
}

@Serializable
data class LayerMotionTrackPlan(
    val assetId: String,
    val keyframes: List<JointKeyframePlan>
)

@Serializable
data class JointTrackPlan(
    val trackId: String,
    val joint: JointName,
    val parent: JointName? = null,
    val keyframes: List<JointKeyframePlan>
)

@Serializable
data class JointKeyframePlan(
    val timeMs: Long,
    val position: NormalizedPoint,
    val rotationDegrees: Float,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f
)

@Serializable
data class ObjectContactPlan(
    val characterJoint: JointName,
    val objectAssetId: String,
    val timeMs: Long,
    val targetPoint: NormalizedPoint,
    val contactType: ContactType
)

@Serializable
enum class ContactType { TOUCH, HOLD, PUSH, PULL, RELEASE, STEP_ON }

@Serializable
data class CameraTrackPlan(val keyframes: List<CameraKeyframePlan>)

@Serializable
data class CameraKeyframePlan(
    val timeMs: Long,
    val center: NormalizedPoint,
    val zoom: Float,
    val rotationDegrees: Float = 0f
)

@Serializable
data class NarrationCuePlan(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val relatedActionTrackIds: List<String>
)

@Serializable
data class PreparedAssetRef(
    val assetId: String,
    val localPath: String,
    val contentSha256: String,
    val mediaType: PreparedMediaType
)

@Serializable
enum class PreparedMediaType { VECTOR_2D, RASTER_LAYER, AUDIO_CUE }
