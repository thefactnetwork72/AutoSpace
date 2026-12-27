package com.myspace.app.media

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** Loads and verifies only assets already saved in a prepared story package. */
class PreparedAnimationPlanLoader(
    private val json: Json = Json { ignoreUnknownKeys = false }
) {
    data class LoadedPackage(
        val planFile: File,
        val packageDirectory: File,
        val plan: StoryAnimationPlan,
        val assetsByScene: Map<String, Map<String, File>>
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
        val errors = plan.validate()
        require(errors.isEmpty()) {
            "Saved animation plan is invalid: ${errors.joinToString("; ")}"
        }

        val verifiedByScene = linkedMapOf<String, Map<String, File>>()
        plan.scenes.forEach { scene ->
            val manifest = scene.preparedAssetManifest.associateBy { it.assetId }
            val layers = scene.character.layers + scene.environment + scene.props
            layers.forEach { layer ->
                val ref = manifest[layer.assetId]
                    ?: throw IllegalArgumentException(
                        "Scene ${scene.sceneId}: asset ${layer.assetId} is absent from the manifest."
                    )
                require(File(layer.localPath).canonicalFile == File(ref.localPath).canonicalFile) {
                    "Scene ${scene.sceneId}: layer path differs from its manifest path."
                }
            }

            val sceneAssets = linkedMapOf<String, File>()
            scene.preparedAssetManifest.forEach { asset ->
                require(asset.mediaType == PreparedMediaType.VECTOR_2D) {
                    "Scene ${scene.sceneId}: unsupported asset type ${asset.mediaType}."
                }
                val file = File(asset.localPath).canonicalFile
                require(file.toPath().startsWith(packageRoot.toPath())) {
                    "Scene ${scene.sceneId}: asset path escapes the package directory."
                }
                require(file.isFile && file.length() > 0L) {
                    "Scene ${scene.sceneId}: asset ${asset.assetId} is missing."
                }
                require(sha256(file).equals(asset.contentSha256, ignoreCase = true)) {
                    "Scene ${scene.sceneId}: asset ${asset.assetId} checksum mismatch."
                }
                validateSvg(file, scene.sceneId, asset.assetId)
                require(sceneAssets.put(asset.assetId, file) == null) {
                    "Scene ${scene.sceneId}: duplicate asset id ${asset.assetId}."
                }
            }
            verifiedByScene[scene.sceneId] = sceneAssets
        }
        return LoadedPackage(canonicalPlan, packageRoot, plan, verifiedByScene)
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
            """(?:href\s*=\s*["']https?://|url\(\s*["']?https?://)""",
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
