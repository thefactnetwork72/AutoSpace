package com.myspace.app.media

import com.myspace.app.domain.Scene
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * First stage of the on-device animation pipeline.
 *
 * This compiler converts storyboard scenes into a serializable, deterministic
 * animation plan. It does not draw frames or create still scene images.
 */
@Serializable
data class AnimationBlueprint(
    val schemaVersion: Int = 21,
    val createdAtMs: Long,
    val scenes: List<PreparedAnimationScene>
)

@Serializable
data class PreparedAnimationScene(
    val sceneId: Int,
    val durationMs: Long,
    val narration: String,
    val actionDescription: String,
    val actionId: Int,
    val actionName: String,
    val storyMotionPlan: PreparedStoryMotionPlan = PreparedStoryMotionPlan(),
    val characterSeed: Int,
    val subjectDescription: String,
    val objectDescriptions: List<String>,
    val preparedPropIds: List<String> = emptyList(),
    val preparedPropAssets: List<PreparedPropAsset> = emptyList(),
    val characterMotionFrames: List<PreparedCharacterMotionFrame> = emptyList(),
    val characterJointFrames: List<PreparedCharacterJointFrame> = emptyList(),
    val interactionFrames: List<PreparedInteractionFrame> = emptyList(),
    val environmentDescription: String,
    val preparedEnvironment: PreparedEnvironmentBlueprint,
    val preparedCharacterDesign: PreparedCharacterDesign,
    val contactProgress: Float,
    val motionBeats: List<AnimationMotionBeat>
)

@Serializable
data class PreparedStoryMotionPlan(
    val intent: String = "neutral",
    val direction: Float = 0f,
    val paceScale: Float = 1f,
    val strideScale: Float = 1f,
    val bodyLean: Float = 0f,
    val travelDistance: Float = 0f
)

@Serializable
data class PreparedCharacterDesign(
    val designId: String,
    val outfitColor: Int,
    val trousersColor: Int,
    val accentColor: Int,
    val accessory: String,
    val skinToneColor: Int,
    val hairColor: Int,
    val hairStyle: Int,
    val ageBand: String = "adult",
    val bodyWidthScale: Float = 1f,
    val bodyHeightScale: Float = 1f,
    val outfitFit: String = "regular",
    val headWidthScale: Float = 1f,
    val headHeightScale: Float = 1f,
    val shoulderWidthScale: Float = 1f,
    val limbThicknessScale: Float = 1f,
    val legWidthScale: Float = 1f,
    val upperArmLengthScale: Float = 1f,
    val forearmLengthScale: Float = 1f,
    val thighLengthScale: Float = 1f,
    val shinLengthScale: Float = 1f,
    val shoulderPivotScale: Float = 1f,
    val hipPivotScale: Float = 1f,
    val elbowBendScale: Float = 1f,
    val kneeBendScale: Float = 1f
)

@Serializable
data class PreparedEnvironmentBlueprint(
    val environmentType: String,
    val isNight: Boolean,
    val seed: Int,
    val sourceDescription: String
)

@Serializable
data class PreparedPropAsset(
    val assetId: String,
    val anchorX: Float,
    val groundY: Float,
    val scale: Float,
    val phaseOffset: Float,
    val motionType: String,
    val frameFiles: List<String> = emptyList(),
    val boundsLeft: Float = 0f,
    val boundsTop: Float = 0f,
    val boundsRight: Float = 1f,
    val boundsBottom: Float = 1f
)

@Serializable
data class PreparedCharacterMotionFrame(
    val progress: Float,
    val rootX: Float,
    val rootY: Float,
    val torsoLean: Float,
    val bodyBob: Float,
    val stride: Float,
    val workBend: Float,
    val armReach: Float,
    val armLift: Float,
    val alternating: Float,
    val footLift: Float,
    val leftFootOffset: Float,
    val rightFootOffset: Float,
    val leftFootLift: Float,
    val rightFootLift: Float
)

@Serializable
data class PreparedCharacterJointFrame(
    val progress: Float,
    val leftKneeX: Float,
    val leftKneeY: Float,
    val rightKneeX: Float,
    val rightKneeY: Float,
    val leftAnkleX: Float,
    val leftAnkleY: Float,
    val rightAnkleX: Float,
    val rightAnkleY: Float,
    val leftElbowX: Float = 0f,
    val leftElbowY: Float = 0f,
    val rightElbowX: Float = 0f,
    val rightElbowY: Float = 0f,
    val leftWristX: Float = 0f,
    val leftWristY: Float = 0f,
    val rightWristX: Float = 0f,
    val rightWristY: Float = 0f,
    val leftGrip: Float = 0f,
    val rightGrip: Float = 0f,
    val leftFingerSpread: Float = 1f,
    val rightFingerSpread: Float = 1f,
    val leftThumbReach: Float = 1f,
    val rightThumbReach: Float = 1f,
    val leftIndexTipX: Float = 0f,
    val leftIndexTipY: Float = 0f,
    val rightIndexTipX: Float = 0f,
    val rightIndexTipY: Float = 0f,
    val leftThumbTipX: Float = 0f,
    val leftThumbTipY: Float = 0f,
    val rightThumbTipX: Float = 0f,
    val rightThumbTipY: Float = 0f,
    val leftHeelStrike: Float = 0f,
    val rightHeelStrike: Float = 0f,
    val leftFootPlant: Float = 0f,
    val rightFootPlant: Float = 0f
)

@Serializable
data class PreparedInteractionFrame(
    val progress: Float,
    val handX: Float,
    val handY: Float,
    val gripOffsetX: Float = 0f,
    val gripOffsetY: Float = 0f,
    val attachmentWeight: Float = 0f,
    val propTravelX: Float = 0f,
    val propTravelY: Float = 0f,
    val propRotationDegrees: Float = 0f
)

@Serializable
data class AnimationMotionBeat(
    val progress: Float,
    val phase: String
)

object AnimationPreparation {
    private val json = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private fun smoothGrip(value: Float): Float {
        val v = value.coerceIn(0f, 1f)
        return v * v * (3f - 2f * v)
    }

    /**
     * Derive per-scene motion modifiers from the actual storyboard wording.
     * These values are persisted with the scene and applied before rendering.
     */
    private fun compileStoryMotionPlan(
        text: String,
        seed: Int,
        actionId: Int
    ): PreparedStoryMotionPlan {
        val value = text.lowercase()
        val direction = NarrationActionClassifier.travelDirection(value, actionId)
        val pace = when {
            listOf("slowly", "gently", "धीरे", "आराम से").any(value::contains) -> 0.72f
            listOf("quickly", "rapidly", "fast", "तेजी से", "जल्दी").any(value::contains) -> 1.28f
            else -> 1f
        }
        val intent = when (actionId) {
            0 -> "none"
            23 -> "work"
            1 -> "walk"
            2 -> "run"
            28, 61 -> "climb"
            27, 62 -> "jump"
            33 -> "push"
            34 -> "pull"
            70, 71, 72 -> "lift"
            8 -> "reach"
            else -> "general"
        }
        val seedVariation = (Math.floorMod(seed, 7) - 3) * 0.012f
        val lean = when (intent) {
            "none" -> 0f
            "run", "climb" -> 0.12f
            "push", "pull", "lift" -> 0.16f
            else -> 0.035f
        } + seedVariation
        val distance = when (intent) {
            "walk" -> 82f
            "run" -> 148f
            else -> 0f
        } * pace
        return PreparedStoryMotionPlan(
            intent = intent,
            direction = direction,
            paceScale = pace,
            strideScale = pace * (0.94f + Math.floorMod(seed ushr 3, 5) * 0.03f),
            bodyLean = lean,
            travelDistance = distance
        )
    }

    /**
     * Compile every scene before rendering starts. The result is written atomically
     * so a cancelled preparation cannot leave a partially-written blueprint.
     */
    fun prepare(scenes: List<Scene>, destination: File): AnimationBlueprint {
        require(scenes.size in 8..10) {
            "Animation preparation requires 8–10 scenes; received ${scenes.size}."
        }

        val illustrator = SceneIllustrator()
        val preparedPropSpriteCache = linkedMapOf<String, Pair<List<String>, List<Float>>>()
        val prepared = scenes.mapIndexed { index, scene ->
            require(scene.narration.isNotBlank()) {
                "Scene ${scene.id} is missing narration."
            }
            require(scene.durationSec > 0) {
                "Scene ${scene.id} has an invalid duration."
            }

            // Narration is authoritative; consistent structured action metadata may
            // clarify an action that the narration classifier does not yet recognize.
            val actionId = NarrationActionClassifier.classify(scene.narration, scene.actionDescription)
            val motionText = scene.narration
            val storyMotionPlan = compileStoryMotionPlan(
                motionText, scene.characterSeed xor scene.id, actionId
            )
            val actionName = storyMotionPlan.intent
            val contact = 0.5f
            val environmentText = listOf(scene.narration, scene.visualPrompt, scene.environmentDescription).joinToString(" ").lowercase()
            val designPrompt = (scene.subjectDescription.takeIf { it.isNotBlank() }
                ?: listOf(scene.narration, scene.visualPrompt, scene.actionDescription).joinToString(" ")).lowercase()
            // Repeated subject descriptions resolve to the same visual identity across scenes.
            val appearanceSeed = StoryVisualIdentity.characterSeed(scene)
            // Legacy role-based character library retired; use per-story generated palette values.
            // Build a story-specific appearance during preparation and persist it.
            // The renderer must consume these saved values; it must not choose a new look.
            val skinTones = intArrayOf(
                0xFFF2C9A5.toInt(), 0xFFE5B58D.toInt(), 0xFFD39A70.toInt(),
                0xFFB87958.toInt(), 0xFF9B6348.toInt(), 0xFF80513D.toInt(),
                0xFF6E4638.toInt(), 0xFF4F342B.toInt()
            )
            val hairColors = intArrayOf(
                0xFF211C1A.toInt(), 0xFF493326.toInt(), 0xFF302522.toInt(),
                0xFF6A4630.toInt(), 0xFF8A6747.toInt(), 0xFFB08A58.toInt(),
                0xFF343B48.toInt(), 0xFF5B343A.toInt()
            )
            val ageBand = when {
                listOf("newborn", "baby", "toddler", "infant", "शिशु", "नवजात", "छोटा बच्चा").any(designPrompt::contains) -> "toddler"
                listOf("child", "kid", "boy", "girl", "schoolboy", "schoolgirl", "बच्चा", "लड़का", "लड़की", "बालक", "बालिका").any(designPrompt::contains) -> "child"
                listOf("teen", "teenager", "adolescent", "किशोर", "किशोरी").any(designPrompt::contains) -> "teen"
                listOf("elderly", "old man", "old woman", "grandfather", "grandmother", "बुजुर्ग", "वृद्ध", "दादा", "दादी", "नाना", "नानी").any(designPrompt::contains) -> "older"
                else -> "adult"
            }
            val bodyBuild = when {
                listOf("muscular", "strong build", "athletic", "मजबूत शरीर", "मांसल", "ताकतवर").any(designPrompt::contains) -> "broad"
                listOf("slim", "thin", "lean", "पतला", "दुबला").any(designPrompt::contains) -> "slim"
                listOf("heavyset", "stocky", "भारी शरीर").any(designPrompt::contains) -> "stocky"
                else -> listOf("regular", "slim", "broad")[Math.floorMod(appearanceSeed ushr 11, 3)]
            }
            val heightScale = when (ageBand) {
                "toddler" -> 0.68f
                "child" -> 0.80f
                "teen" -> 0.92f
                "older" -> 0.98f
                else -> 1f
            }
            val widthScale = when (bodyBuild) {
                "slim" -> 0.88f
                "broad" -> 1.12f
                "stocky" -> 1.18f
                else -> 1f
            }
            val outfitFit = when {
                listOf("loose", "oversized", "ढीले कपड़े").any(designPrompt::contains) -> "loose"
                listOf("fitted", "tight", "चुस्त कपड़े").any(designPrompt::contains) -> "fitted"
                else -> "regular"
            }
            val preparedCharacterDesign = PreparedCharacterDesign(
                designId = "story_${Math.floorMod(appearanceSeed, 100000)}",
                outfitColor = intArrayOf(0xFF315B78.toInt(), 0xFF6B7650.toInt(), 0xFF8A5548.toInt(), 0xFF66547D.toInt())[Math.floorMod(appearanceSeed ushr 5, 4)],
                trousersColor = intArrayOf(0xFF343D4C.toInt(), 0xFF4C443B.toInt(), 0xFF3C5148.toInt())[Math.floorMod(appearanceSeed ushr 9, 3)],
                accentColor = intArrayOf(0xFFFFD16A.toInt(), 0xFFE4A18A.toInt(), 0xFF8FC1B5.toInt())[Math.floorMod(appearanceSeed ushr 13, 3)],
                accessory = "NONE",
                skinToneColor = skinTones[Math.floorMod(appearanceSeed, skinTones.size)],
                hairColor = hairColors[Math.floorMod(appearanceSeed ushr 3, hairColors.size)],
                hairStyle = Math.floorMod(appearanceSeed ushr 7, 6),
                ageBand = ageBand,
                bodyWidthScale = widthScale * if (outfitFit == "loose") 1.04f else if (outfitFit == "fitted") 0.98f else 1f,
                bodyHeightScale = heightScale,
                outfitFit = outfitFit,
                headWidthScale = 0.94f + Math.floorMod(appearanceSeed ushr 13, 13) * 0.01f,
                headHeightScale = when (ageBand) {
                    "toddler", "child" -> 1.06f
                    "older" -> 1.02f
                    else -> 0.98f + Math.floorMod(appearanceSeed ushr 17, 5) * 0.01f
                },
                shoulderWidthScale = widthScale,
                limbThicknessScale = when (bodyBuild) {
                    "slim" -> 0.88f
                    "broad", "stocky" -> 1.12f
                    else -> 1f
                },
                legWidthScale = when (bodyBuild) {
                    "slim" -> 0.92f
                    "broad" -> 1.10f
                    "stocky" -> 1.14f
                    else -> 1f
                },
                upperArmLengthScale = 0.96f + Math.floorMod(appearanceSeed ushr 5, 9) * 0.01f,
                forearmLengthScale = 0.95f + Math.floorMod(appearanceSeed ushr 9, 10) * 0.01f,
                thighLengthScale = when (ageBand) {
                    "toddler", "child" -> 0.88f
                    "older" -> 0.96f
                    else -> 0.96f + Math.floorMod(appearanceSeed ushr 19, 9) * 0.01f
                },
                shinLengthScale = when (ageBand) {
                    "toddler", "child" -> 0.86f
                    "older" -> 0.94f
                    else -> 0.95f + Math.floorMod(appearanceSeed ushr 23, 8) * 0.01f
                },
                shoulderPivotScale = 0.96f + Math.floorMod(appearanceSeed ushr 11, 9) * 0.01f,
                hipPivotScale = 0.94f + Math.floorMod(appearanceSeed ushr 15, 11) * 0.01f,
                elbowBendScale = 0.92f + Math.floorMod(appearanceSeed ushr 21, 15) * 0.01f,
                kneeBendScale = 0.92f + Math.floorMod(appearanceSeed ushr 25, 15) * 0.01f
            )
            val environmentType = when {
                listOf("room", "house", "home", "office", "classroom", "कमरा", "घर", "मंच").any(environmentText::contains) -> "indoor"
                listOf("sea", "ocean", "river", "lake", "beach", "water", "boat", "समुद्र", "नदी", "झील", "पानी").any(environmentText::contains) -> "water"
                listOf("city", "town", "street", "building", "urban", "road", "market", "शहर", "सड़क", "बाजार").any(environmentText::contains) -> "city"
                listOf("forest", "mountain", "hill", "village", "field", "garden", "जंगल", "पहाड़", "गाँव", "खेत", "बगीचा").any(environmentText::contains) -> "nature"
                else -> "open"
            }
            val isNight = listOf("night", "midnight", "dark", "stars", "moon", "रात", "अंधेरा", "चाँद").any(environmentText::contains)
            val stableEnvironmentDescription = scene.environmentDescription.trim().ifBlank { "$environmentType|night:$isNight" }
            val preparedEnvironment = PreparedEnvironmentBlueprint(
                environmentType = environmentType,
                isNight = isNight,
                seed = StoryVisualIdentity.environmentSeed(scene.environmentDescription, environmentType, isNight),
                sourceDescription = stableEnvironmentDescription
            )

            val characterMotionFrames = (0..20).map { frameIndex ->
                val progress = frameIndex / 20f
                val baseMotion = ProceduralMotionEngine.evaluate(
                    actionId,
                    progress,
                    1f,
                    travelDirection = storyMotionPlan.direction,
                    travelDistanceOverride = storyMotionPlan.travelDistance
                )
                val motion = baseMotion.copy(
                    rootX = baseMotion.rootX,
                    // Counter-rotate the torso subtly against alternating foot travel,
                    // and let the hips absorb a small part of the swing/landing impact.
                    torsoLean = baseMotion.torsoLean + storyMotionPlan.bodyLean +
                        (baseMotion.leftFootOffset - baseMotion.rightFootOffset) *
                        (if (storyMotionPlan.intent == "walk" || storyMotionPlan.intent == "run") 0.05f else 0.035f) *
                        storyMotionPlan.strideScale,
                    stride = baseMotion.stride * storyMotionPlan.strideScale,
                    bodyBob = baseMotion.bodyBob * storyMotionPlan.paceScale +
                        kotlin.math.abs(baseMotion.leftFootLift - baseMotion.rightFootLift) *
                        (if (storyMotionPlan.intent == "walk" || storyMotionPlan.intent == "run") 0.12f else 0.10f) *
                        storyMotionPlan.paceScale
                )
                PreparedCharacterMotionFrame(
                    progress, motion.rootX, motion.rootY, motion.torsoLean, motion.bodyBob,
                    motion.stride, motion.workBend, motion.armReach, motion.armLift,
                    motion.alternating, motion.footLift, motion.leftFootOffset,
                    motion.rightFootOffset, motion.leftFootLift, motion.rightFootLift
                )
            }

            val contactShapeText = (scene.narration + " " + scene.visualPrompt + " " +
                scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ")).lowercase()
            val (fingerSpread, thumbReach) = when {
                listOf("ball", "football", "cricket ball", "गेंद", "बॉल").any(contactShapeText::contains) -> 1.18f to 1.12f
                listOf("book", "notebook", "किताब", "पुस्तक").any(contactShapeText::contains) -> 0.78f to 0.82f
                listOf("phone", "mobile", "मोबाइल", "फोन").any(contactShapeText::contains) -> 0.72f to 0.88f
                listOf("cup", "glass", "mug", "गिलास", "कप").any(contactShapeText::contains) -> 0.92f to 1.24f
                listOf("hammer", "brush", "paintbrush", "spoon", "हथौड़ा", "ब्रश", "चम्मच").any(contactShapeText::contains) -> 0.62f to 1.30f
                listOf("box", "carton", "package", "डिब्बा", "बक्सा").any(contactShapeText::contains) -> 1.12f to 0.72f
                else -> 1f to 1f
            }
            val characterJointFrames = characterMotionFrames.mapIndexed { frameIndex, frame ->
                val nextFrame = characterMotionFrames.getOrNull(frameIndex + 1) ?: frame
                // Save a short toe-up phase while each foot is descending toward contact.
                val leftHeelStrike = ((frame.leftFootLift - nextFrame.leftFootLift) / 6f)
                    .coerceIn(0f, 1f) * (1f - (frame.leftFootLift / 10f).coerceIn(0f, 1f))
                val rightHeelStrike = ((frame.rightFootLift - nextFrame.rightFootLift) / 6f)
                    .coerceIn(0f, 1f) * (1f - (frame.rightFootLift / 10f).coerceIn(0f, 1f))
                // A foot is considered planted only when it is close to the floor
                // and its vertical motion has settled between prepared samples.
                val leftFootPlant = (1f - (frame.leftFootLift / 6f).coerceIn(0f, 1f)) *
                    (1f - (kotlin.math.abs(nextFrame.leftFootLift - frame.leftFootLift) / 3f).coerceIn(0f, 1f))
                val rightFootPlant = (1f - (frame.rightFootLift / 6f).coerceIn(0f, 1f)) *
                    (1f - (kotlin.math.abs(nextFrame.rightFootLift - frame.rightFootLift) / 3f).coerceIn(0f, 1f))
                PreparedCharacterJointFrame(
                    progress = frame.progress,
                    leftKneeX = -28f + frame.leftFootOffset * 0.46f * storyMotionPlan.strideScale,
                    // Let the knee rise more than the ankle during swing,
                    // producing a clearer hinge instead of a nearly straight leg.
                    leftKneeY = -82f - frame.leftFootLift * 0.48f * storyMotionPlan.paceScale,
                    rightKneeX = 28f + frame.rightFootOffset * 0.46f * storyMotionPlan.strideScale,
                    rightKneeY = -82f - frame.rightFootLift * 0.48f * storyMotionPlan.paceScale,
                    leftAnkleX = -20f + frame.leftFootOffset * storyMotionPlan.strideScale,
                    leftAnkleY = -12f - frame.leftFootLift * storyMotionPlan.paceScale,
                    rightAnkleX = 20f + frame.rightFootOffset * storyMotionPlan.strideScale,
                    rightAnkleY = -12f - frame.rightFootLift * storyMotionPlan.paceScale,
                    leftElbowX = when (actionId) { 7 -> -53f; 6 -> -66f; 13 -> -55f; 14 -> -53f; 15 -> -46f; 16 -> -58f; else -> -53f - frame.leftFootOffset * 0.24f * storyMotionPlan.strideScale },
                    leftElbowY = when (actionId) { 7 -> -156.5f; 6 -> -170.5f + kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 4f; 13 -> -156f; 14 -> -147f; 15 -> -157f; 16 -> -139f; else -> -198f + ((-118f - frame.alternating * 7f) - -198f) * 0.55f },
                    rightElbowX = when (actionId) { 7 -> 56f; 6 -> 66f; 13 -> 55f; 14 -> 42f; 15 -> 45f; 16 -> 51f + frame.armReach * 0.12f; else -> 53f - frame.rightFootOffset * 0.24f * storyMotionPlan.strideScale },
                    rightElbowY = when (actionId) { 7 -> -238f; 6 -> -170.5f - kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 4f; 13 -> -156f; 14 -> -170f; 15 -> -169f + frame.armLift * 0.08f; 16 -> -147f + frame.armReach * 0.08f; else -> -198f + ((-118f + frame.alternating * 7f) - -198f) * 0.55f },
                    leftWristX = when (actionId) { 7 -> -62f; 6 -> -88f; 13 -> -12f; 14 -> -62f; 15 -> -74f; 16 -> -78f; else -> -62f - frame.leftFootOffset * 0.48f * storyMotionPlan.strideScale },
                    leftWristY = when (actionId) { 7 -> -115f; 6 -> -143f + kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 8f; 13 -> -136f + kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 2f; 14 -> -97f; 15 -> -104f; 16 -> -80f; else -> -118f - frame.alternating * 7f * storyMotionPlan.paceScale },
                    rightWristX = when (actionId) { 7 -> 72f; 6 -> 88f; 13 -> 12f; 14 -> 40f; 15 -> 72f + kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 7f; 16 -> 68f + frame.armReach * 0.12f; else -> 62f - frame.rightFootOffset * 0.48f * storyMotionPlan.strideScale },
                    rightWristY = when (actionId) { 7 -> -278f + kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 13f; 6 -> -143f - kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 8f; 13 -> -136f - kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 2f; 14 -> -142f + kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 1.5f; 15 -> -122f + kotlin.math.sin(frame.progress * (Math.PI * 2.0)).toFloat() * 5f; 16 -> -100f + frame.armReach * 0.08f; else -> -118f + frame.alternating * 7f * storyMotionPlan.paceScale },
                    leftGrip = when (actionId) {
                        70 -> smoothGrip((frame.progress - 0.26f) / 0.18f) * (1f - smoothGrip((frame.progress - 0.78f) / 0.16f))
                        71 -> 1f - smoothGrip((frame.progress - 0.72f) / 0.20f)
                        72 -> 0.88f
                        15, 16, 19, 20, 23, 26 -> 0.58f
                        49, 50, 51, 52 -> 0.24f
                        else -> 0f
                    },
                    rightGrip = when (actionId) {
                        70 -> smoothGrip((frame.progress - 0.26f) / 0.18f) * (1f - smoothGrip((frame.progress - 0.78f) / 0.16f))
                        71 -> 1f - smoothGrip((frame.progress - 0.72f) / 0.20f)
                        72 -> 0.88f
                        73, 74, 25 -> 0.68f
                        15, 16, 19, 20, 23, 26 -> 0.58f
                        49, 50, 51, 52 -> 0.84f
                        else -> 0f
                    },
                    leftFingerSpread = fingerSpread,
                    rightFingerSpread = fingerSpread,
                    leftThumbReach = thumbReach,
                    rightThumbReach = thumbReach,
                    // Tip coordinates are local to the palm and compiled per motion sample.
                    // Grip closure follows the same pickup/hold/release timing as the saved hand.
                    leftIndexTipX = (4f + (1f - when (actionId) {
                        70 -> smoothGrip((frame.progress - 0.26f) / 0.18f) * (1f - smoothGrip((frame.progress - 0.78f) / 0.16f))
                        71 -> 1f - smoothGrip((frame.progress - 0.72f) / 0.20f)
                        72 -> 0.88f
                        15, 16, 19, 20, 23, 26 -> 0.58f
                        73, 74, 25 -> 0.68f
                        else -> 0f
                    }) * 4.8f + when (actionId) { 70, 71, 72, 73, 74, 25, 15, 16, 19, 20, 23, 26, 49, 50, 51, 52 -> 1.5f else -> 0f }),
                    leftIndexTipY = -(13f - 1.8f * 1.5f) * (1f - when (actionId) {
                        70 -> smoothGrip((frame.progress - 0.26f) / 0.18f) * (1f - smoothGrip((frame.progress - 0.78f) / 0.16f))
                        71 -> 1f - smoothGrip((frame.progress - 0.72f) / 0.20f)
                        72 -> 0.88f
                        15, 16, 19, 20, 23, 26 -> 0.58f
                        73, 74, 25 -> 0.68f
                        else -> 0f
                    } * 0.42f),
                    rightIndexTipX = (4f + (1f - when (actionId) {
                        70 -> smoothGrip((frame.progress - 0.26f) / 0.18f) * (1f - smoothGrip((frame.progress - 0.78f) / 0.16f))
                        71 -> 1f - smoothGrip((frame.progress - 0.72f) / 0.20f)
                        72 -> 0.88f
                        15, 16, 19, 20, 23, 26 -> 0.58f
                        73, 74, 25 -> 0.68f
                        else -> 0f
                    }) * 4.8f + when (actionId) { 70, 71, 72, 73, 74, 25, 15, 16, 19, 20, 23, 26, 49, 50, 51, 52 -> 1.5f else -> 0f }),
                    rightIndexTipY = -(13f - 1.8f * 1.5f) * (1f - when (actionId) {
                        70 -> smoothGrip((frame.progress - 0.26f) / 0.18f) * (1f - smoothGrip((frame.progress - 0.78f) / 0.16f))
                        71 -> 1f - smoothGrip((frame.progress - 0.72f) / 0.20f)
                        72 -> 0.88f
                        15, 16, 19, 20, 23, 26 -> 0.58f
                        73, 74, 25 -> 0.68f
                        else -> 0f
                    } * 0.42f),
                    leftThumbTipX = 17f * thumbReach,
                    leftThumbTipY = 5f,
                    rightThumbTipX = 17f * thumbReach,
                    rightThumbTipY = 5f,
                    leftHeelStrike = leftHeelStrike,
                    rightHeelStrike = rightHeelStrike,
                    leftFootPlant = leftFootPlant,
                    rightFootPlant = rightFootPlant
                )
            }

            val preparedProps = illustrator.preparePropAssets(scene).map { asset ->
                val stableAssetId = asset.assetId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
                require(stableAssetId.isNotBlank()) { "Prepared prop has an invalid reusable asset id." }
                val cached = preparedPropSpriteCache[stableAssetId] ?: run {
                    val assetDir = File(
                        destination.parentFile ?: destination.absoluteFile.parentFile,
                        "objects/$stableAssetId"
                    )
                    val frameFiles = illustrator.preparePropSpriteFrames(asset, assetDir).map { it.absolutePath }
                    val bounds = illustrator.measurePreparedPropBounds(asset).toList()
                    (frameFiles to bounds).also { preparedPropSpriteCache[stableAssetId] = it }
                }
                asset.copy(
                    frameFiles = cached.first,
                    boundsLeft = cached.second[0],
                    boundsTop = cached.second[1],
                    boundsRight = cached.second[2],
                    boundsBottom = cached.second[3]
                )
            }

            val interactionFrames = illustrator.prepareInteractionFrames(
                scene, actionId, characterMotionFrames, preparedProps
            )

            PreparedAnimationScene(
                sceneId = scene.id.takeIf { it > 0 } ?: index + 1,
                durationMs = scene.durationSec.toLong() * 1_000L,
                narration = scene.narration,
                actionDescription = scene.actionDescription.ifBlank { scene.visualPrompt },
                actionId = actionId,
                actionName = actionName,
                storyMotionPlan = storyMotionPlan,
                characterSeed = scene.characterSeed,
                subjectDescription = scene.subjectDescription,
                objectDescriptions = scene.objectDescriptions,
                preparedPropIds = illustrator.preparePropIds(scene),
                preparedPropAssets = preparedProps,
                characterMotionFrames = characterMotionFrames,
                characterJointFrames = characterJointFrames,
                interactionFrames = interactionFrames,
                environmentDescription = scene.environmentDescription,
                preparedEnvironment = preparedEnvironment,
                preparedCharacterDesign = preparedCharacterDesign,
                contactProgress = contact,
                motionBeats = listOf(
                    AnimationMotionBeat(0f, "anticipation"),
                    AnimationMotionBeat((contact - 0.18f).coerceAtLeast(0.08f), "approach_contact"),
                    AnimationMotionBeat(contact, "primary_action"),
                    AnimationMotionBeat((contact + 0.18f).coerceAtMost(0.92f), "follow_through"),
                    AnimationMotionBeat(1f, "settle")
                )
            )
        }

        require(prepared.map { it.sceneId }.distinct().size == prepared.size) {
            "Animation preparation found duplicate scene IDs."
        }
        require(prepared.all { it.durationMs > 0L && it.motionBeats.size >= 5 }) {
            "Animation blueprint contains an incomplete scene plan."
        }

        val blueprint = AnimationBlueprint(
            createdAtMs = System.currentTimeMillis(),
            scenes = prepared
        )
        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile ?: destination.absoluteFile.parentFile,
            destination.name + ".tmp")
        temporary.writeText(json.encodeToString(blueprint), Charsets.UTF_8)
        if (destination.exists() && !destination.delete()) {
            temporary.delete()
            throw IllegalStateException("Could not replace the previous animation blueprint.")
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete()
            throw IllegalStateException("Could not save the prepared animation blueprint.")
        }
        return blueprint
    }

    fun read(source: File): AnimationBlueprint {
        require(source.isFile && source.length() > 0L) {
            "Prepared animation blueprint is missing or empty."
        }
        return json.decodeFromString<AnimationBlueprint>(source.readText(Charsets.UTF_8)).also { blueprint ->
            require(blueprint.schemaVersion in 1..21) {
                "Unsupported animation blueprint version: ${blueprint.schemaVersion}."
            }
            require(blueprint.scenes.isNotEmpty()) {
                "Prepared animation blueprint has no scenes."
            }
        }
    }
}
