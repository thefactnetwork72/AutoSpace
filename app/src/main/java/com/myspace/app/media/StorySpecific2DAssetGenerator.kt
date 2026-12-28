package com.myspace.app.media

import java.io.File
import java.security.MessageDigest

/**
 * Turns a scene-specific visual brief into immutable local SVG layer assets and a
 * validated animation plan. The brief is expected to come from story understanding;
 * this class does not choose stock characters, actions, props, or remote assets.
 */
class StorySpecific2DAssetGenerator {

    data class SceneBrief(
        val sceneId: String,
        val durationMs: Long,
        val narration: String,
        val canvasWidth: Int = 720,
        val canvasHeight: Int = 1280,
        val characterId: String,
        val characterLayers: List<VectorLayerSpec>,
        val environmentLayers: List<VectorLayerSpec>,
        val props: List<VectorLayerSpec>,
        val joints: List<JointName>,
        val actionTracks: List<JointTrackPlan>,
        val contacts: List<ObjectContactPlan>,
        val camera: CameraTrackPlan,
        val narrationCues: List<NarrationCuePlan>,
        val layerTracks: List<LayerMotionTrackPlan> = emptyList()
    )

    data class VectorLayerSpec(
        val assetId: String,
        val layerName: String,
        val zIndex: Int,
        val pivot: NormalizedPoint,
        /** Complete, self-contained SVG document generated for this story scene. */
        val svgDocument: String
    )

    data class StoryBrief(
        val storyId: String,
        val scenes: List<SceneBrief>,
        val generatorVersion: String = GENERATOR_VERSION
    )

    data class PreparedPackage(
        val directory: File,
        val planFile: File,
        val plan: StoryAnimationPlan
    )

    fun prepare(brief: StoryBrief, outputDirectory: File): PreparedPackage {
        require(brief.storyId.isNotBlank()) { "Story id is required." }
        require(brief.scenes.isNotEmpty()) { "At least one scene is required." }
        require(brief.scenes.map { it.sceneId }.distinct().size == brief.scenes.size) {
            "Scene ids must be unique."
        }
        require(brief.generatorVersion.isNotBlank()) { "Generator version is required." }

        val root = File(outputDirectory, safeSegment(brief.storyId))
        check(root.canonicalFile != outputDirectory.canonicalFile) { "Invalid output directory." }
        check(root.mkdirs() || root.isDirectory) { "Could not create story asset directory." }

        val scenePlans = brief.scenes.map { scene ->
            require(scene.durationMs > 0L) { "Scene ${scene.sceneId} has invalid duration." }
            require(scene.canvasWidth > 0 && scene.canvasHeight > 0) {
                "Scene ${scene.sceneId} has invalid canvas dimensions."
            }
            require(scene.characterId.isNotBlank()) { "Scene ${scene.sceneId} has no character id." }
            require(scene.characterLayers.isNotEmpty()) { "Scene ${scene.sceneId} has no character layers." }
            require(scene.environmentLayers.isNotEmpty()) { "Scene ${scene.sceneId} has no environment layers." }
            require(scene.actionTracks.isNotEmpty()) { "Scene ${scene.sceneId} has no explicit action tracks." }

            val allSpecs = scene.characterLayers + scene.environmentLayers + scene.props
            require(allSpecs.map { it.assetId }.distinct().size == allSpecs.size) {
                "Scene ${scene.sceneId} contains duplicate asset ids."
            }
            require(allSpecs.map { safeSegment(it.assetId) }.distinct().size == allSpecs.size) {
                "Scene ${scene.sceneId} contains asset ids that collide after safe filename normalization."
            }

            val sceneDirectory = File(root, safeSegment(scene.sceneId))
            check(sceneDirectory.mkdirs() || sceneDirectory.isDirectory) {
                "Could not create assets for scene ${scene.sceneId}."
            }

            val manifest = allSpecs.map { spec ->
                validateSvg(spec.svgDocument, scene.sceneId, spec.assetId)
                val file = File(sceneDirectory, "${safeSegment(spec.assetId)}.svg")
                file.writeText(spec.svgDocument, Charsets.UTF_8)
                check(file.isFile && file.length() > 0L) {
                    "Could not save vector asset ${spec.assetId}."
                }
                PreparedAssetRef(
                    assetId = spec.assetId,
                    localPath = file.absolutePath,
                    contentSha256 = sha256(file),
                    mediaType = PreparedMediaType.VECTOR_2D
                )
            }

            fun toLayers(specs: List<VectorLayerSpec>) = specs.map { spec ->
                LayerAssetPlan(
                    assetId = spec.assetId,
                    localPath = File(sceneDirectory, "${safeSegment(spec.assetId)}.svg").absolutePath,
                    layerName = spec.layerName,
                    zIndex = spec.zIndex,
                    pivot = spec.pivot
                )
            }

            SceneAnimationPlan(
                sceneId = scene.sceneId,
                durationMs = scene.durationMs,
                canvasWidth = scene.canvasWidth,
                canvasHeight = scene.canvasHeight,
                character = CharacterRigPlan(
                    characterId = scene.characterId,
                    layers = toLayers(scene.characterLayers),
                    joints = scene.joints
                ),
                environment = toLayers(scene.environmentLayers),
                props = toLayers(scene.props),
                actionTracks = scene.actionTracks,
                contacts = scene.contacts,
                camera = scene.camera,
                narrationCues = scene.narrationCues.ifEmpty {
                    listOf(NarrationCuePlan(0L, scene.durationMs, scene.narration, scene.actionTracks.map { it.trackId }))
                },
                preparedAssetManifest = manifest,
                layerTracks = scene.layerTracks
            )
        }

        val plan = StoryAnimationPlan(
            storyId = brief.storyId,
            scenes = scenePlans,
            createdAtEpochMs = System.currentTimeMillis(),
            generatorVersion = brief.generatorVersion
        )
        val errors = plan.validate()
        require(errors.isEmpty()) { "Prepared animation plan is incomplete: ${errors.joinToString("; ")}" }

        val planFile = File(root, "animation_plan.json")
        val json = kotlinx.serialization.json.Json {
            prettyPrint = true
            encodeDefaults = true
        }.encodeToString(StoryAnimationPlan.serializer(), plan)
        planFile.writeText(json, Charsets.UTF_8)
        check(planFile.isFile && planFile.length() > 0L) { "Could not save animation plan." }

        return PreparedPackage(root, planFile, plan)
    }

    private fun validateSvg(svg: String, sceneId: String, assetId: String) {
        require(isSafeSvg(svg)) {
            "Asset $assetId in scene $sceneId is not a complete safe SVG document."
        }
    }

    private fun isSafeSvg(source: String): Boolean {
        val normalized = source.removePrefix("\uFEFF").trim()
        // Ignore comments while checking tags so harmless descriptions cannot trigger
        // a false positive (for example, a comment mentioning <image>).
        val markup = normalized.replace(Regex("""(?s)<!--.*?-->"""), "").trim()
        val startsWithSvg = Regex("""(?is)^(?:<\?xml\b[^?]*\?>\s*)*<svg\b""").containsMatchIn(markup)
        val endsWithSvg = Regex("""(?is)</svg\s*>\s*$""").containsMatchIn(markup)
        if (!startsWithSvg || !endsWithSvg) return false

        val unsafeMarkup = listOf(
            Regex("""(?is)<\s*!\s*(?:DOCTYPE|ENTITY)\b"""),
            Regex("""(?is)</?\s*(?:script|image|foreignObject|style)\b"""),
            Regex("""(?is)\b(?:href|xlink:href)\s*=\s*(['"]?)\s*(?:https?:|file:|data:|javascript:|//)"""),
            Regex("""(?is)url\(\s*(['"]?)\s*(?:https?:|file:|data:|javascript:|//)"""),
            Regex("""(?i)\bon[a-z][a-z0-9_-]*\s*=""")
        )
        return unsafeMarkup.none { it.containsMatchIn(markup) }
    }

    private fun safeSegment(value: String): String {
        val safe = value.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
        require(safe.isNotBlank() && safe != "." && safe != "..") { "Invalid asset path segment." }
        return safe
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count <= 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val GENERATOR_VERSION = "story-2d-assets-v1"
    }
}
