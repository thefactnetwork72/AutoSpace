package com.myspace.app.media

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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
        val svgDocument: String,
        /** Optional scene-space grip/contact point, distinct from the rotation pivot. */
        val contactAnchor: NormalizedPoint? = null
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

        val root = File(outputDirectory, safeDirectorySegment(brief.storyId))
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

            val sceneDirectory = File(root, safeDirectorySegment(scene.sceneId))
            check(sceneDirectory.mkdirs() || sceneDirectory.isDirectory) {
                "Could not create assets for scene ${scene.sceneId}."
            }

            val manifest = allSpecs.map { spec ->
                validateSvg(spec.svgDocument, scene.sceneId, spec.assetId)
                val checksum = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(spec.svgDocument.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                val assetFile = File(sceneDirectory, "${safeSegment(spec.assetId)}-$checksum.svg")
                if (!assetFile.isFile || assetFile.readText(Charsets.UTF_8) != spec.svgDocument) {
                    writeAtomically(assetFile, spec.svgDocument)
                }
                PreparedAssetRef(
                    assetId = spec.assetId,
                    localPath = assetFile.absolutePath,
                    contentSha256 = checksum,
                    mediaType = PreparedMediaType.VECTOR_2D
                )
            }

            val assetPaths = manifest.associate { it.assetId to it.localPath }
            fun toLayers(specs: List<VectorLayerSpec>) = specs.map { spec ->
                LayerAssetPlan(
                    assetId = spec.assetId,
                    localPath = assetPaths.getValue(spec.assetId),
                    layerName = spec.layerName,
                    zIndex = spec.zIndex,
                    pivot = spec.pivot,
                    contactAnchor = spec.contactAnchor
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
        writeAtomically(planFile, json)
        check(planFile.isFile && planFile.length() > 0L) { "Could not save animation plan." }

        return PreparedPackage(root, planFile, plan)
    }

    private fun validateSvg(svg: String, sceneId: String, assetId: String) {
        SafeInlineSvgValidator.failureReason(svg)?.let { reason ->
            throw IllegalArgumentException("Scene $sceneId, asset $assetId: $reason")
        }
    }

    /**
     * Directory names include a digest of the original identifier. Sanitizing or
     * truncating alone can map distinct story/scene IDs to the same folder and
     * silently make one scene overwrite another scene's assets.
     */
    private fun safeDirectorySegment(value: String): String {
        require(value.isNotBlank()) { "Directory identity is required." }
        val prefix = value.replace(Regex("[^A-Za-z0-9_-]"), "_")
            .trim('_').take(48).ifBlank { "item" }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .take(6)
            .joinToString("") { "%02x".format(it) }
        return "${prefix}_${digest}"
    }

    /** Replace prepared files without deleting the last valid version first. */
    private fun writeAtomically(target: File, content: String) {
        val parent = target.parentFile
            ?: throw IllegalStateException("Prepared asset has no parent directory.")
        check(parent.mkdirs() || parent.isDirectory) {
            "Could not create prepared asset directory."
        }
        val temporary = File.createTempFile(target.name.take(32) + "-", ".tmp", parent)
        try {
            temporary.outputStream().use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun safeSegment(value: String): String {
        val safe = value.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
        require(safe.isNotBlank() && safe != "." && safe != "..") { "Invalid asset path segment." }
        return safe
    }


    companion object {
        const val GENERATOR_VERSION = "story-2d-assets-v1"
    }
}
