package com.myspace.app.media

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/**
 * Loads only a fully prepared, locally saved story animation package.
 *
 * This is the boundary between preparation and rendering: it never downloads,
 * discovers, substitutes, or generates assets. Every referenced file must be
 * inside the package directory and match the checksum recorded at preparation.
 */
class PreparedAnimationPlanLoader(
    private val json: Json = Json { ignoreUnknownKeys = false }
) {
    data class LoadedPackage(
        val planFile: File,
        val packageDirectory: File,
        val plan: StoryAnimationPlan,
        val assetsById: Map<String, File>
    )

    fun load(planFile: File): LoadedPackage {
        require(planFile.isFile && planFile.length() > 0L) {
            "Saved story animation plan is missing or empty."
        }
        val canonicalPlan = planFile.canonicalFile
        val packageRoot = canonicalPlan.parentFile
            ?: throw IllegalArgumentException("Animation package directory is missing.")

        val plan = json.decodeFromString<StoryAnimationPlan>(
            canonicalPlan.readText(Charsets.UTF_8)
        )
        val validationErrors = plan.validate()
        require(validationErrors.isEmpty()) {
            "Saved animation plan is invalid: ${validationErrors.joinToString("; ")}"
        }

        val verifiedAssets = linkedMapOf<String, File>()
        plan.scenes.forEach { scene ->
            val manifestById = scene.preparedAssetManifest.associateBy { it.assetId }
            val layerAssets = scene.character.layers + scene.environment + scene.props

            layerAssets.forEach { layer ->
                val manifest = manifestById[layer.assetId]
                    ?: throw IllegalArgumentException(
                        "Scene ${scene.sceneId}: asset ${layer.assetId} is not in the manifest."
                    )
                require(File(layer.localPath).canonicalFile == File(manifest.localPath).canonicalFile) {
                    "Scene ${scene.sceneId}: asset path does not match its manifest."
                }
            }

            scene.preparedAssetManifest.forEach { asset ->
                require(asset.mediaType == PreparedMediaType.VECTOR_2D) {
                    "Scene ${scene.sceneId}: unsupported prepared asset type ${asset.mediaType}."
                }
                val file = File(asset.localPath).canonicalFile
                require(file.toPath().startsWith(packageRoot.toPath())) {
                    "Scene ${scene.sceneId}: asset path escapes the story package."
                }
                require(file.isFile && file.length() > 0L) {
                    "Scene ${scene.sceneId}: prepared asset ${asset.assetId} is missing."
                }
                require(sha256(file).equals(asset.contentSha256, ignoreCase = true)) {
                    "Scene ${scene.sceneId}: prepared asset ${asset.assetId} failed checksum verification."
                }
                validateSvg(file, scene.sceneId, asset.assetId)
                require(verifiedAssets.put(asset.assetId, file) == null) {
                    "Prepared asset id ${asset.assetId} is reused across scenes; asset ids must be globally unique."
                }
            }
        }

        return LoadedPackage(canonicalPlan, packageRoot, plan, verifiedAssets)
    }

    private fun validateSvg(file: File, sceneId: String, assetId: String) {
        val svg = file.readText(Charsets.UTF_8).trim()
        require(svg.startsWith("<svg", ignoreCase = true) &&
            svg.endsWith("</svg>", ignoreCase = true)) {
            "Scene $sceneId: asset $assetId is not a complete SVG document."
        }
        val forbidden = listOf(
            "<script", "javascript:", "file://", "<!entity", "<!doctype",
            "<image", "foreignObject"
        )
        val externalReference = Regex(
            """(?:href\\s*=\\s*["']https?://|url\\(\\s*["']?https?://)""",
            RegexOption.IGNORE_CASE
        )
        require(forbidden.none { svg.contains(it, ignoreCase = true) } &&
            !externalReference.containsMatchIn(svg)) {
            "Scene $sceneId: asset $assetId contains active or external SVG content."
        }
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
}
