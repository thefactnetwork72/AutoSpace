package com.myspace.app.media

import java.nio.file.Files
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorySceneAssetIsolationTest {
    @Test
    fun sameLayerIdsInDifferentScenesUseIndependentSvgFiles() {
        SafeInlineSvgValidator.parserFactory = { org.kxml2.io.KXmlParser() }
        val joints = JointName.entries
        val frames = listOf(0L, 500L, 1_000L).map {
            JointKeyframePlan(it, NormalizedPoint(0f, 0f), 0f)
        }
        fun scene(id: String, svg: String): StorySpecific2DAssetGenerator.SceneBrief {
            val characterLayers = joints.mapIndexed { index, joint ->
                StorySpecific2DAssetGenerator.VectorLayerSpec(
                    assetId = "same-${joint.name.lowercase()}",
                    layerName = joint.name,
                    zIndex = index,
                    pivot = NormalizedPoint(0.5f, 0.5f),
                    svgDocument = svg
                )
            }
            val background = StorySpecific2DAssetGenerator.VectorLayerSpec(
                assetId = "background",
                layerName = "BACKGROUND",
                zIndex = 0,
                pivot = NormalizedPoint(0.5f, 0.5f),
                svgDocument = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><rect width="720" height="1280" fill="#eeeeee"/></svg>"""
            )
            return StorySpecific2DAssetGenerator.SceneBrief(
                sceneId = id, durationMs = 1_000L, narration = "A character moves.",
                characterId = "same-character", characterLayers = characterLayers,
                environmentLayers = listOf(background), props = emptyList(), joints = joints,
                actionTracks = joints.map { JointTrackPlan("track-${it.name}", it, it.expectedParent, frames) },
                contacts = emptyList(),
                camera = CameraTrackPlan(listOf(
                    CameraKeyframePlan(0L, NormalizedPoint(0.5f, 0.5f), 1f),
                    CameraKeyframePlan(1_000L, NormalizedPoint(0.5f, 0.5f), 1f)
                )),
                narrationCues = emptyList()
            )
        }
        val firstSvg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="300" cy="300" r="20" fill="#222222"/></svg>"""
        val secondSvg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><rect x="280" y="280" width="40" height="40" fill="#ff0000"/></svg>"""
        val output = Files.createTempDirectory("scene-local-assets").toFile()
        val prepared = StorySpecific2DAssetGenerator().prepare(
            StorySpecific2DAssetGenerator.StoryBrief("isolated-story", listOf(scene("scene-1", firstSvg), scene("scene-2", secondSvg))),
            output
        )
        val first = prepared.plan.scenes[0].character.layers.first().localPath
        val second = prepared.plan.scenes[1].character.layers.first().localPath
        assertNotEquals(first, second)
        assertTrue(java.io.File(first).readText().contains("<circle"))
        assertTrue(java.io.File(second).readText().contains("<rect"))
        assertTrue(first.contains("scene-1"))
        assertTrue(second.contains("scene-2"))

        // Different raw IDs can normalize to the same old folder name.
        val collidingSceneIds = StorySpecific2DAssetGenerator().prepare(
            StorySpecific2DAssetGenerator.StoryBrief(
                "isolated-story",
                listOf(scene("scene/1", firstSvg), scene("scene_1", secondSvg))
            ),
            output
        )
        val normalizedFirst = java.io.File(collidingSceneIds.plan.scenes[0].character.layers.first().localPath)
        val normalizedSecond = java.io.File(collidingSceneIds.plan.scenes[1].character.layers.first().localPath)
        assertNotEquals(normalizedFirst.parentFile.canonicalPath, normalizedSecond.parentFile.canonicalPath)

        // Story IDs also need isolated roots when sanitization produces the same prefix.
        val firstStory = StorySpecific2DAssetGenerator().prepare(
            StorySpecific2DAssetGenerator.StoryBrief("story/one", listOf(scene("scene", firstSvg))),
            output
        )
        val secondStory = StorySpecific2DAssetGenerator().prepare(
            StorySpecific2DAssetGenerator.StoryBrief("story_one", listOf(scene("scene", secondSvg))),
            output
        )
        assertNotEquals(firstStory.directory.canonicalPath, secondStory.directory.canonicalPath)
    }
}
