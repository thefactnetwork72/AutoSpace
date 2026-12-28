package com.myspace.app.media

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class StoryAnimationPlanValidationTest {

    @Test
    fun rejectsNonFiniteOrOutOfBoundsJointCoordinates() {
        val scene = validScene()
        val tracks = scene.actionTracks.map { track ->
            if (track.joint == JointName.HEAD) {
                track.copy(keyframes = track.keyframes.mapIndexed { index, frame ->
                    if (index == 1) frame.copy(position = NormalizedPoint(Float.NaN, 0.5f)) else frame
                })
            } else track
        }
        assertTrue(scene.copy(actionTracks = tracks).validate().any {
            it.contains("invalid position, rotation, or scale")
        })
    }

    @Test
    fun rejectsOutOfBoundsCameraCenter() {
        val scene = validScene()
        val camera = scene.camera.copy(keyframes = scene.camera.keyframes.mapIndexed { index, frame ->
            if (index == 1) frame.copy(center = NormalizedPoint(1.2f, 0.5f)) else frame
        })
        assertTrue(scene.copy(camera = camera).validate().any {
            it.contains("invalid center, zoom, or rotation")
        })
    }

    @Test
    fun acceptsCompleteNormalizedRig() {
        assertFalse(validScene().validate().isNotEmpty())
    }

    private fun validScene(): SceneAnimationPlan {
        val frames = listOf(0L, 500L, 1000L).map { time ->
            JointKeyframePlan(time, NormalizedPoint(0.5f, 0.5f), 0f)
        }
        val joints = JointName.entries
        val layers = joints.mapIndexed { index, joint ->
            LayerAssetPlan("asset-${joint.name}", "/unused/${joint.name}.svg", joint.name, index, NormalizedPoint(0.5f, 0.5f))
        }
        val environment = LayerAssetPlan("environment", "/unused/environment.svg", "BACKGROUND", 0, NormalizedPoint(0.5f, 0.5f))
        val manifest = (layers + environment).map { layer ->
            PreparedAssetRef(layer.assetId, layer.localPath, "0".repeat(64), PreparedMediaType.VECTOR_2D)
        }
        val tracks = joints.map { joint ->
            JointTrackPlan("track-${joint.name}", joint, joint.expectedParent, frames)
        }
        return SceneAnimationPlan(
            sceneId = "1",
            durationMs = 1000L,
            canvasWidth = 720,
            canvasHeight = 1280,
            character = CharacterRigPlan("stick-figure", layers, joints),
            environment = listOf(environment),
            props = emptyList(),
            actionTracks = tracks,
            contacts = emptyList(),
            camera = CameraTrackPlan(listOf(
                CameraKeyframePlan(0L, NormalizedPoint(0.5f, 0.5f), 1f),
                CameraKeyframePlan(1000L, NormalizedPoint(0.5f, 0.5f), 1f)
            )),
            narrationCues = emptyList(),
            preparedAssetManifest = manifest
        )
    }
}
