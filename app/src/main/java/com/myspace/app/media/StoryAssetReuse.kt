package com.myspace.app.media

import com.myspace.app.domain.Scene
import java.io.File
import java.security.MessageDigest

/** Story-scoped identity helpers and content-addressed storage for reusable vector assets. */
internal object StoryAssetIdentity {
    fun characterKey(scene: Scene): String {
        val description = scene.subjectDescription.trim().lowercase().replace(Regex("\\s+"), " ")
        return if (description.isNotBlank()) description else "seed:${scene.characterSeed}"
    }

    fun characterSeed(scene: Scene): Int = characterKey(scene).hashCode()

    fun environmentSeed(description: String, environmentType: String, isNight: Boolean): Int {
        val key = description.trim().lowercase().replace(Regex("\\s+"), " ")
            .ifBlank { "$environmentType|night:$isNight" }
        return key.hashCode()
    }
}

internal class StoryAssetStore(private val root: File) {
    data class StoredAsset(val file: File, val sha256: String)

    private val checksumByAssetId = linkedMapOf<String, String>()
    private val fileByChecksum = linkedMapOf<String, File>()

    fun store(assetId: String, svgDocument: String): StoredAsset {
        require(assetId.isNotBlank()) { "Asset id is required." }
        require(svgDocument.isNotBlank()) { "Asset $assetId has empty SVG content." }
        val bytes = svgDocument.toByteArray(Charsets.UTF_8)
        val checksum = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        val previous = checksumByAssetId[assetId]
        require(previous == null || previous == checksum) {
            "Reusable asset '$assetId' changed between scenes; preserve its design or assign a new identity."
        }
        checksumByAssetId[assetId] = checksum

        val file = fileByChecksum[checksum] ?: run {
            check(root.mkdirs() || root.isDirectory) { "Could not create shared story asset directory." }
            val target = File(root, "$checksum.svg")
            if (!target.isFile || target.readText(Charsets.UTF_8) != svgDocument) {
                val temporary = File(root, "$checksum.svg.tmp")
                temporary.writeText(svgDocument, Charsets.UTF_8)
                if (target.exists() && !target.delete()) {
                    temporary.delete()
                    throw IllegalStateException("Could not replace shared vector asset.")
                }
                if (!temporary.renameTo(target)) {
                    temporary.delete()
                    throw IllegalStateException("Could not save shared vector asset.")
                }
            }
            target
        }.also { fileByChecksum[checksum] = it }
        return StoredAsset(file, checksum)
    }
}
