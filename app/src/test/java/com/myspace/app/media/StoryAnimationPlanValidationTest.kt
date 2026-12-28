package com.myspace.app.media

import org.junit.Assert.assertTrue
import org.junit.Before
import org.kxml2.io.KXmlParser
import org.junit.Assert.assertFalse
import org.junit.Test

class StoryAnimationPlanValidationTest {

    @Before
    fun useJvmXmlParserForUnitTests() {
        SafeInlineSvgValidator.parserFactory = { KXmlParser() }
    }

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

    @Test
    fun acceptsNegativeLocalOffsetsForChildJointsIncludingLeftFoot() {
        val scene = validScene()
        val tracks = scene.actionTracks.map { track ->
            if (track.joint == JointName.LEFT_FOOT || track.joint == JointName.LEFT_KNEE) {
                track.copy(keyframes = track.keyframes.mapIndexed { index, frame ->
                    if (index == 1) frame.copy(position = NormalizedPoint(-0.08f, -0.25f)) else frame
                })
            } else track
        }
        assertFalse(scene.copy(actionTracks = tracks).validate().any {
            it.contains("local offset")
        })
    }

    @Test
    fun rejectsNegativeAbsoluteRootCoordinates() {
        val scene = validScene()
        val tracks = scene.actionTracks.map { track ->
            if (track.joint == JointName.ROOT) {
                track.copy(keyframes = track.keyframes.mapIndexed { index, frame ->
                    if (index == 1) frame.copy(position = NormalizedPoint(0.5f, -0.25f)) else frame
                })
            } else track
        }
        assertTrue(scene.copy(actionTracks = tracks).validate().any {
            it.contains("ROOT track") && it.contains("0..1")
        })
    }

    @Test
    fun rejectsChildJointOffsetsBeyondSupportedLocalRange() {
        val scene = validScene()
        val tracks = scene.actionTracks.map { track ->
            if (track.joint == JointName.LEFT_FOOT) {
                track.copy(keyframes = track.keyframes.mapIndexed { index, frame ->
                    if (index == 1) frame.copy(position = NormalizedPoint(1.1f, 0.5f)) else frame
                })
            } else track
        }
        assertTrue(scene.copy(actionTracks = tracks).validate().any {
            it.contains("local offset")
        })
    }


    @Test
    fun acceptsCompleteSafeInlineSvgGeometry() {
        assertTrue(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><g><circle cx="10" cy="10" r="5" fill="#222222"/><path d="M 0 0 L 10 10" stroke="#000000" stroke-width="2"/></g></svg>"""
        ))
        assertTrue(SafeInlineSvgValidator.isSafe(
            """<?xml version="1.0" encoding="UTF-8"?><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><circle cx="5" cy="5" r="2"/></svg>"""
        ))
    }

    @Test
    fun rejectsEllipsisPlaceholderInsideSvg() {
        assertFalse(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">...</svg>"""
        ))
    }

    @Test
    fun rejectsMalformedOrIncompleteSvgInAnyScene() {
        assertFalse(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><g><path d="M0 0"></svg>"""
        ))
        assertFalse(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="1" cy="1" r="1"/>"""
        ))
    }

    @Test
    fun rejectsUnsafeAndUnsupportedSvgContent() {
        assertFalse(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><script/></svg>"""
        ))
        assertFalse(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><image href="https://example.com/a.png"/></svg>"""
        ))
        assertFalse(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect style="fill:red" width="2" height="2"/></svg>"""
        ))
    }

    @Test
    fun reportsExactReasonForRejectedSvgLayer() {
        val reason = SafeInlineSvgValidator.failureReason(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect style="fill:red" width="2" height="2"/></svg>"""
        )
        assertTrue(reason.orEmpty().contains("style"))
    }

    @Test
    fun acceptsCommonSafeStrokeAttributes() {
        assertTrue(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><path d="M0 0 L10 10" stroke="#222" stroke-width="2" stroke-miterlimit="4"/></svg>"""
        ))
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
