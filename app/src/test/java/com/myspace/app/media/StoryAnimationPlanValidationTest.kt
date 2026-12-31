package com.myspace.app.media

import com.myspace.app.data.remote.geminiCharacterLayerError
import com.myspace.app.data.remote.isGeminiCapacityOrQuotaFailure
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.kxml2.io.KXmlParser
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Test

class StoryAnimationPlanValidationTest {

    @Before
    fun useJvmXmlParserForUnitTests() {
        SafeInlineSvgValidator.parserFactory = { KXmlParser() }
    }

    @Test
    fun recurringCharacterPaletteDriftIsRepairedInsteadOfAbortingImport() {
        val importer = GeminiVisualDesignImporter()
        val frames = listOf(
            JointKeyframePlan(0L, NormalizedPoint(0f, 0f), 0f),
            JointKeyframePlan(500L, NormalizedPoint(0f, 0f), 0f),
            JointKeyframePlan(1_000L, NormalizedPoint(0f, 0f), 0f)
        )
        val joints = JointName.entries
        fun brief(sceneId: String, handColor: String, handX: Int = 320): StorySpecific2DAssetGenerator.SceneBrief {
            val layers = joints.mapIndexed { index, joint ->
                val color = if (joint == JointName.LEFT_HAND) handColor else "#222222"
                val svg = if (joint == JointName.LEFT_HAND) {
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="$handX" cy="500" r="10" fill="$color"/></svg>"""
                } else {
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="$color" stroke-width="10" fill="none"/></svg>"""
                }
                StorySpecific2DAssetGenerator.VectorLayerSpec(
                    assetId = "$sceneId-${joint.name}", layerName = joint.name, zIndex = index,
                    pivot = NormalizedPoint(0.5f, 0.5f), svgDocument = svg
                )
            }
            val environment = listOf(StorySpecific2DAssetGenerator.VectorLayerSpec(
                assetId = "$sceneId-bg", layerName = "BACKGROUND", zIndex = 0,
                pivot = NormalizedPoint(0.5f, 0.5f),
                svgDocument = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><rect width="720" height="1280" fill="#eeeeee"/></svg>"""
            ))
            val tracks = joints.map { joint ->
                JointTrackPlan("track-${joint.name}", joint, joint.expectedParent, frames)
            }
            return StorySpecific2DAssetGenerator.SceneBrief(
                sceneId = sceneId, durationMs = 1_000L, narration = "", characterId = "Raghav",
                characterLayers = layers, environmentLayers = environment, props = emptyList(),
                joints = joints, actionTracks = tracks, contacts = emptyList(),
                camera = CameraTrackPlan(listOf(
                    CameraKeyframePlan(0L, NormalizedPoint(0.5f, 0.5f), 1f),
                    CameraKeyframePlan(1_000L, NormalizedPoint(0.5f, 0.5f), 1f)
                )), narrationCues = emptyList(), layerTracks = emptyList()
            )
        }
        val diagnostics = mutableListOf<String>()
        val normalized = importer.normalizeRecurringCharacterPalettes(
            listOf(brief("1", "#222222"), brief("2", "#ff0000", handX = 340)), diagnostics::add
        )
        val handSvg = normalized[1].characterLayers.first { it.layerName == "LEFT_HAND" }.svgDocument
        val firstHandSvg = normalized[0].characterLayers.first { it.layerName == "LEFT_HAND" }.svgDocument
        assertEquals(firstHandSvg, handSvg)
        assertTrue(handSvg.contains("""fill="#222222""""))
        assertTrue(diagnostics.single().contains("LEFT_HAND"))
        assertTrue(diagnostics.single().contains("geometry"))
    }

    @Test
    fun optionalPropWithoutLayerNameIsSkippedDuringStrictImportPreparation() {
        val importer = GeminiVisualDesignImporter()
        val layers = JSONArray().apply {
            put(JSONObject().put("assetId", "unnamed-prop").put(
                "svg", """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><rect x="10" y="10" width="40" height="40" fill="#222"/></svg>"""
            ))
            put(JSONObject().put("assetId", "named-prop").put("layerName", "BICYCLE")
                .put("pivot", JSONObject().put("x", 0.5).put("y", 0.5))
                .put("svg", """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><rect x="10" y="10" width="40" height="40" fill="#222"/></svg>"""))
        }
        val diagnostics = mutableListOf<String>()

        val parsed = importer.layers(layers, "6", "prop", false, diagnostics::add)

        assertEquals(listOf("named-prop"), parsed.map { it.assetId })
        assertTrue(diagnostics.any { it.contains("Scene 6 prop layer 0") && it.contains("was skipped") })
        assertFalse(diagnostics.any { it.contains("[ERROR]") })
    }

    @Test
    fun optionalLayerMotionTrackWithoutAssetIdIsSkippedInsteadOfFailingVisualImport() {
        val importer = GeminiVisualDesignImporter()
        val frames = JSONArray().apply {
            put(JSONObject().put("timeMs", 0).put("position", JSONObject().put("x", 0.5).put("y", 0.5)))
            put(JSONObject().put("timeMs", 500).put("position", JSONObject().put("x", 0.51).put("y", 0.5)))
            put(JSONObject().put("timeMs", 1_000).put("position", JSONObject().put("x", 0.5).put("y", 0.5)))
        }
        val input = JSONArray().apply {
            put(JSONObject().put("keyframes", frames))
            put(JSONObject().put("assetId", "unknown-layer").put("keyframes", frames))
            put(JSONObject().put("assetId", "tree-canopy").put("keyframes", frames))
        }
        val diagnostics = mutableListOf<String>()

        val parsed = importer.layerTracks(
            input,
            duration = 1_000L,
            availableAssetIds = setOf("tree-canopy"),
            onDiagnostic = diagnostics::add
        )

        assertEquals(listOf("tree-canopy"), parsed.map { it.assetId })
        assertTrue(diagnostics.any { it.contains("no assetId") })
        assertTrue(diagnostics.any { it.contains("unknown assetId") })
    }

    @Test
    fun invalidRootTrackOutsideCanvasIsSkippedAndOtherTracksRemainUsable() {
        val importer = GeminiVisualDesignImporter()
        fun track(id: String, joint: String, invalidY: Double) = JSONObject()
            .put("trackId", id)
            .put("joint", joint)
            .put("parent", if (joint == "ROOT") JSONObject.NULL else "PELVIS")
            .put("keyframes", JSONArray().apply {
                put(JSONObject().put("timeMs", 0).put("position", JSONObject().put("x", 0.5).put("y", 0.75)).put("rotationDegrees", 0))
                put(JSONObject().put("timeMs", 500).put("position", JSONObject().put("x", 0.5).put("y", invalidY)).put("rotationDegrees", 0))
                put(JSONObject().put("timeMs", 1_000).put("position", JSONObject().put("x", 0.5).put("y", 0.75)).put("rotationDegrees", 0))
            })
        val diagnostics = mutableListOf<String>()
        val parsed = importer.tracks(
            JSONArray().put(track("root", "ROOT", -0.1)).put(track("pelvis", "PELVIS", -0.1)),
            duration = 1_000L,
            allowPartialAnimation = false,
            sceneId = "1",
            onDiagnostic = diagnostics::add
        )
        // ROOT positions are absolute canvas coordinates and must be skipped
        // when outside the frame. Child-joint positions are signed local offsets,
        // so the same negative Y value is valid for PELVIS and must be retained.
        assertEquals(listOf(JointName.PELVIS), parsed.map { it.joint })
        assertEquals(1, diagnostics.size)
        assertTrue(diagnostics.single().contains("was skipped"))
        assertTrue(diagnostics.single().contains("ROOT track keyframe 1"))
    }

    @Test
    fun missingActionKeyframeTimesAreInterpolatedWithoutChangingAuthoredPoses() {
        val importer = GeminiVisualDesignImporter()
        val frames = JSONArray().apply {
            put(JSONObject().put("timeMs", 0))
            put(JSONObject())
            put(JSONObject().put("timeMs", 1_000))
        }
        assertEquals(listOf(0L, 500L, 1_000L), importer.resolveKeyframeTimes(frames, 1_000L, "test action"))
    }

    @Test
    fun missingCameraAndLayerKeyframeTimesUseTheSameOrderedInterpolation() {
        val importer = GeminiVisualDesignImporter()
        val frames = JSONArray().apply {
            put(JSONObject())
            put(JSONObject().put("timeMs", 600))
            put(JSONObject())
        }
        assertEquals(listOf(0L, 600L, 1_000L), importer.resolveKeyframeTimes(frames, 1_000L, "test layer"))
    }

    @Test
    fun invalidExplicitKeyframeTimesAreNotSilentlyRewritten() {
        val importer = GeminiVisualDesignImporter()
        val frames = JSONArray().apply {
            put(JSONObject().put("timeMs", 700))
            put(JSONObject())
            put(JSONObject().put("timeMs", 300))
        }
        val error = runCatching { importer.resolveKeyframeTimes(frames, 1_000L, "test action") }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("strictly increasing"))
    }

    @Test
    fun geminiCapacityFailuresAreNotRetriedAsInvalidVisualDesigns() {
        assertTrue(isGeminiCapacityOrQuotaFailure("Gemini is under high demand after retries"))
        assertTrue(isGeminiCapacityOrQuotaFailure("Gemini error (503): overloaded"))
        assertTrue(isGeminiCapacityOrQuotaFailure("Gemini quota/rate limit reached"))
        assertTrue(isGeminiCapacityOrQuotaFailure("2D visual design generation timed out after 5 attempts"))
        assertFalse(isGeminiCapacityOrQuotaFailure("Scene 1 character layer 'CHEST' must contain one line."))
    }

    @Test
    fun geminiCharacterPreflightAcceptsExactForearmWristSegments() {
        val layers = JSONArray()
        val names = listOf("HEAD", "CHEST", "LEFT_WRIST", "LEFT_HAND", "RIGHT_WRIST", "RIGHT_HAND", "LEFT_FOOT", "RIGHT_FOOT")
        names.forEach { name ->
            val svg = when {
                name == "HEAD" -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="360" cy="200" r="28" fill="#222"/></svg>"""
                name.endsWith("HAND") -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="320" cy="500" r="10" fill="#222"/></svg>"""
                else -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="10" stroke-linecap="round" fill="none"/></svg>"""
            }
            layers.put(JSONObject().put("layerName", name).put("svg", svg))
        }
        assertEquals(null, geminiCharacterLayerError("wrist-segments", layers))
    }

    @Test
    fun geminiCharacterPreflightAcceptsCompleteSingleSegmentStickFigureRig() {
        val layers = JSONArray()
        val names = listOf("HEAD", "CHEST", "LEFT_WRIST", "LEFT_HAND", "RIGHT_WRIST", "RIGHT_HAND", "LEFT_FOOT", "RIGHT_FOOT")
        names.forEach { name ->
            val svg = when {
                name == "HEAD" -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="360" cy="200" r="28" fill="#222"/></svg>"""
                name.endsWith("HAND") -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="320" cy="500" r="10" fill="#222"/></svg>"""
                else -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="10" fill="none"/></svg>"""
            }
            layers.put(JSONObject().put("layerName", name).put("svg", svg))
        }
        assertEquals(null, geminiCharacterLayerError("1", layers))
    }

    @Test
    fun geminiCharacterPreflightRejectsMissingRequiredRigLayer() {
        val layers = JSONArray().put(
            JSONObject().put("layerName", "HEAD").put(
                "svg",
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="360" cy="200" r="28" fill="#222"/></svg>"""
            )
        )
        val error = geminiCharacterLayerError("2", layers)
        assertTrue(error.orEmpty().contains("missing required stick-figure layers"))
        assertTrue(error.orEmpty().contains("LEFT_HAND"))
    }

    @Test
    fun geminiCharacterPreflightRejectsHeadWithExtraFaceGeometry() {
        val layers = JSONArray()
        val names = listOf("HEAD", "CHEST", "LEFT_WRIST", "LEFT_HAND", "RIGHT_WRIST", "RIGHT_HAND", "LEFT_FOOT", "RIGHT_FOOT")
        names.forEach { name ->
            val svg = when {
                name == "HEAD" -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="360" cy="200" r="28" fill="#222"/><circle cx="350" cy="195" r="2" fill="#fff"/></svg>"""
                name.endsWith("HAND") -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="320" cy="500" r="10" fill="#222"/></svg>"""
                else -> """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="10" fill="none"/></svg>"""
            }
            layers.put(JSONObject().put("layerName", name).put("svg", svg))
        }
        assertTrue(geminiCharacterLayerError("head-extra", layers).orEmpty().contains("HEAD"))
    }

    @Test
    fun geminiCharacterPreflightRejectsMultiPrimitiveCharacterLayer() {
        val layers = JSONArray()
        val names = listOf("HEAD", "CHEST", "LEFT_WRIST", "LEFT_HAND", "RIGHT_WRIST", "RIGHT_HAND", "LEFT_FOOT", "RIGHT_FOOT")
        names.forEach { name ->
            val svg = when {
                name == "HEAD" || name.endsWith("HAND") ->
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="320" cy="500" r="10" fill="#222"/></svg>"""
                name == "CHEST" ->
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="10" fill="none"/><line x1="300" y1="400" x2="380" y2="470" stroke="#222" stroke-width="10" fill="none"/></svg>"""
                else ->
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="10" fill="none"/></svg>"""
            }
            layers.put(JSONObject().put("layerName", name).put("svg", svg))
        }
        assertTrue(geminiCharacterLayerError("3", layers).orEmpty().contains("CHEST"))
    }

    @Test
    fun contactSemanticsAllowHandPropActionsAndFootPlatformSupport() {
        val importer = GeminiVisualDesignImporter()
        val valid = listOf(
            ObjectContactPlan(JointName.LEFT_HAND, "box", 100L, NormalizedPoint(0.4f, 0.5f), ContactType.HOLD),
            ObjectContactPlan(JointName.RIGHT_FOOT, "ledge", 200L, NormalizedPoint(0.6f, 0.8f), ContactType.STEP_ON)
        )
        assertTrue(importer.validateContactSemantics(valid).isEmpty())
    }

    @Test
    fun contactSemanticsRejectFootGripsAndHandStepOnEvents() {
        val importer = GeminiVisualDesignImporter()
        val invalid = listOf(
            ObjectContactPlan(JointName.LEFT_FOOT, "box", 100L, NormalizedPoint(0.4f, 0.5f), ContactType.HOLD),
            ObjectContactPlan(JointName.RIGHT_HAND, "ledge", 200L, NormalizedPoint(0.6f, 0.8f), ContactType.STEP_ON)
        )
        assertEquals(2, importer.validateContactSemantics(invalid).size)
    }

    @Test
    fun oneHandCannotContactTwoPropsAtTheSameTime() {
        val importer = GeminiVisualDesignImporter()
        val simultaneous = listOf(
            ObjectContactPlan(JointName.LEFT_HAND, "box", 500L, NormalizedPoint(0.4f, 0.5f), ContactType.HOLD),
            ObjectContactPlan(JointName.LEFT_HAND, "bicycle", 500L, NormalizedPoint(0.6f, 0.5f), ContactType.PUSH)
        )
        assertTrue(importer.validateContactSemantics(simultaneous).any { it.contains("multiple props") })
    }

    @Test
    fun contactSequenceRejectsReleaseBeforeAnyContact() {
        val importer = GeminiVisualDesignImporter()
        val events = listOf(
            ObjectContactPlan(JointName.LEFT_HAND, "box", 300L, NormalizedPoint(0.4f, 0.5f), ContactType.RELEASE)
        )
        assertTrue(importer.validateContactSemantics(events).any { it.contains("releases before contact") })
    }

    @Test
    fun contactSequenceAllowsHoldReleaseAndRegrip() {
        val importer = GeminiVisualDesignImporter()
        val events = listOf(
            ObjectContactPlan(JointName.LEFT_HAND, "box", 100L, NormalizedPoint(0.4f, 0.5f), ContactType.HOLD),
            ObjectContactPlan(JointName.LEFT_HAND, "box", 400L, NormalizedPoint(0.4f, 0.5f), ContactType.RELEASE),
            ObjectContactPlan(JointName.LEFT_HAND, "box", 700L, NormalizedPoint(0.5f, 0.5f), ContactType.TOUCH)
        )
        assertTrue(importer.validateContactSemantics(events).isEmpty())
    }

    @Test
    fun footCanReleaseAPlatformAfterSteppingOnIt() {
        val importer = GeminiVisualDesignImporter()
        val events = listOf(
            ObjectContactPlan(JointName.RIGHT_FOOT, "ledge", 100L, NormalizedPoint(0.6f, 0.8f), ContactType.STEP_ON),
            ObjectContactPlan(JointName.RIGHT_FOOT, "ledge", 500L, NormalizedPoint(0.6f, 0.8f), ContactType.RELEASE)
        )
        assertTrue(importer.validateContactSemantics(events).isEmpty())
    }

    @Test
    fun scenePlanValidationAllowsFootReleaseButRejectsFootGrip() {
        val scene = validScene()
        val ledge = LayerAssetPlan(
            "ledge", "/unused/ledge.svg", "LEDGE", 1, NormalizedPoint(0.5f, 0.5f)
        )
        val ledgeManifest = PreparedAssetRef(
            ledge.assetId, ledge.localPath, "0".repeat(64), PreparedMediaType.VECTOR_2D
        )
        val platformContacts = listOf(
            ObjectContactPlan(
                JointName.RIGHT_FOOT, ledge.assetId, 100L,
                NormalizedPoint(0.6f, 0.8f), ContactType.STEP_ON
            ),
            ObjectContactPlan(
                JointName.RIGHT_FOOT, ledge.assetId, 500L,
                NormalizedPoint(0.6f, 0.8f), ContactType.RELEASE
            )
        )
        val valid = scene.copy(
            props = listOf(ledge),
            contacts = platformContacts,
            preparedAssetManifest = scene.preparedAssetManifest + ledgeManifest
        )
        assertFalse(valid.validate().any { it.contains("Hand-object contact") })

        val invalidGrip = valid.copy(
            contacts = listOf(
                ObjectContactPlan(
                    JointName.RIGHT_FOOT, ledge.assetId, 100L,
                    NormalizedPoint(0.6f, 0.8f), ContactType.HOLD
                )
            )
        )
        assertTrue(invalidGrip.validate().any { it.contains("Hand-object contact") })
    }

    @Test
    fun contactSequenceRejectsDuplicateTimestampsForTheSameProp() {
        val importer = GeminiVisualDesignImporter()
        val duplicate = listOf(
            ObjectContactPlan(JointName.RIGHT_HAND, "box", 500L, NormalizedPoint(0.4f, 0.5f), ContactType.HOLD),
            ObjectContactPlan(JointName.RIGHT_HAND, "box", 500L, NormalizedPoint(0.6f, 0.5f), ContactType.RELEASE)
        )
        assertTrue(importer.validateContactSemantics(duplicate).any { it.contains("duplicate timestamps") })
    }

    @Test
    fun contactPointTransformIncludesParentRotationScaleAndTranslation() {
        val renderer = Prepared2DFrameRenderer()
        val scene = validScene()
        val track = scene.actionTracks.first { it.joint == JointName.LEFT_SHOULDER }
        val initial = track.keyframes.first()
        val pose = Prepared2DFrameRenderer.Pose(
            position = NormalizedPoint(0.6f, 0.45f),
            rotationDegrees = 90f,
            scaleX = 1.05f,
            scaleY = 1f
        )
        val point = NormalizedPoint(0.75f, 0.5f)
        val pivot = NormalizedPoint(0.5f, 0.5f)
        val transformed = renderer.transformPointByTrackDelta(
            point, track, pose, pivot, scene
        )
        // Apply the allowed 1.05 X scale around the pivot, rotate 90 degrees
        // clockwise in Android's downward-positive Y space, then translate.
        assertTrue(kotlin.math.abs(transformed.x - 0.6f) < 0.0001f)
        assertTrue(kotlin.math.abs(transformed.y - 0.7125f) < 0.0001f)
    }

    @Test
    fun contactAnchorTranslationKeepsPropGripPointOnHandInsteadOfPropCentre() {
        val renderer = Prepared2DFrameRenderer()
        val propPivot = NormalizedPoint(0.5f, 0.5f)
        val gripAnchor = NormalizedPoint(0.68f, 0.52f)
        val handTarget = NormalizedPoint(0.72f, 0.41f)

        val translation = renderer.contactAnchorTranslation(gripAnchor, handTarget)
        val movedAnchor = NormalizedPoint(
            gripAnchor.x + translation.x,
            gripAnchor.y + translation.y
        )
        val movedPivot = NormalizedPoint(
            propPivot.x + translation.x,
            propPivot.y + translation.y
        )

        assertEquals(handTarget.x, movedAnchor.x, 0.0001f)
        assertEquals(handTarget.y, movedAnchor.y, 0.0001f)
        assertTrue(movedPivot.x != handTarget.x || movedPivot.y != handTarget.y)
    }

    @Test
    fun rejectsNonFiniteOrOutOfCanvasPropContactAnchor() {
        val scene = validScene().copy(
            props = listOf(
                LayerAssetPlan(
                    "interactive-box",
                    "/unused/interactive-box.svg",
                    "BOX",
                    10,
                    NormalizedPoint(0.5f, 0.5f),
                    contactAnchor = NormalizedPoint(1.2f, 0.4f)
                )
            )
        )

        assertTrue(scene.validate().any { it.contains("invalid normalized contact anchor") })
    }

    @Test
    fun handAndFootContactAnchorsUseDistalGeometryEndpoints() {
        val importer = GeminiVisualDesignImporter()
        val hand = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="8"/></svg>"""
        val foot = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="M 100 200 L 120 240" stroke="#222" stroke-width="8" fill="none"/></svg>"""
        assertEquals(
            NormalizedPoint(340f / 720f, 500f / 1280f),
            importer.deriveStickFigureContactAnchor(hand, "LEFT_HAND")
        )
        assertEquals(
            NormalizedPoint(120f / 720f, 240f / 1280f),
            importer.deriveStickFigureContactAnchor(foot, "RIGHT_FOOT")
        )
        assertEquals(null, importer.deriveStickFigureContactAnchor(hand, "LEFT_ELBOW"))
    }

    @Test
    fun characterContactUsesDistalAnchorAndFallsBackToRotationPivot() {
        val renderer = Prepared2DFrameRenderer()
        val scene = validScene()
        val handAnchor = NormalizedPoint(0.73f, 0.44f)
        val footAnchor = NormalizedPoint(0.61f, 0.82f)
        val updated = scene.copy(character = scene.character.copy(
            layers = scene.character.layers.map { layer ->
                when (layer.layerName) {
                    "LEFT_HAND" -> layer.copy(contactAnchor = handAnchor)
                    "RIGHT_FOOT" -> layer.copy(contactAnchor = footAnchor)
                    else -> layer
                }
            }
        ))
        assertEquals(handAnchor, renderer.characterContactAnchor(updated, JointName.LEFT_HAND))
        assertEquals(footAnchor, renderer.characterContactAnchor(updated, JointName.RIGHT_FOOT))
        assertEquals(
            scene.character.layers.first { it.layerName == "LEFT_WRIST" }.pivot,
            renderer.characterContactAnchor(scene, JointName.LEFT_WRIST)
        )
        val hiddenHand = updated.copy(character = updated.character.copy(
            layers = updated.character.layers.map {
                if (it.layerName == "LEFT_HAND") it.copy(visible = false) else it
            }
        ))
        assertEquals(null, renderer.characterContactAnchor(hiddenHand, JointName.LEFT_HAND))
    }

    @Test
    fun segmentLayersUseTheirProximalJointAsRotationDriver() {
        val renderer = Prepared2DFrameRenderer()
        assertEquals(JointName.LEFT_SHOULDER, renderer.segmentDriverJoint(JointName.LEFT_ELBOW))
        assertEquals(JointName.LEFT_ELBOW, renderer.segmentDriverJoint(JointName.LEFT_WRIST))
        assertEquals(JointName.LEFT_WRIST, renderer.segmentDriverJoint(JointName.LEFT_HAND))
        assertEquals(JointName.LEFT_HIP, renderer.segmentDriverJoint(JointName.LEFT_KNEE))
        assertEquals(JointName.LEFT_KNEE, renderer.segmentDriverJoint(JointName.LEFT_ANKLE))
        assertEquals(JointName.LEFT_ANKLE, renderer.segmentDriverJoint(JointName.LEFT_FOOT))
        assertEquals(JointName.RIGHT_SHOULDER, renderer.segmentDriverJoint(JointName.RIGHT_ELBOW))
        assertEquals(JointName.RIGHT_ELBOW, renderer.segmentDriverJoint(JointName.RIGHT_WRIST))
        assertEquals(JointName.RIGHT_WRIST, renderer.segmentDriverJoint(JointName.RIGHT_HAND))
        assertEquals(JointName.RIGHT_HIP, renderer.segmentDriverJoint(JointName.RIGHT_KNEE))
        assertEquals(JointName.RIGHT_KNEE, renderer.segmentDriverJoint(JointName.RIGHT_ANKLE))
        assertEquals(JointName.RIGHT_ANKLE, renderer.segmentDriverJoint(JointName.RIGHT_FOOT))
    }

    @Test
    fun torsoAndHeadSegmentsRotateFromTheirProximalAttachment() {
        val renderer = Prepared2DFrameRenderer()
        assertEquals(JointName.NECK, renderer.segmentDriverJoint(JointName.HEAD))
        assertEquals(JointName.CHEST, renderer.segmentDriverJoint(JointName.NECK))
        assertEquals(JointName.SPINE, renderer.segmentDriverJoint(JointName.CHEST))
        assertEquals(JointName.PELVIS, renderer.segmentDriverJoint(JointName.SPINE))
        assertEquals(JointName.ROOT, renderer.segmentDriverJoint(JointName.PELVIS))
    }

    @Test
    fun ancestorRotationsResolveTheSegmentPivotAtTheCorrectAttachment() {
        val renderer = Prepared2DFrameRenderer()
        val scene = validScene()
        fun layerFor(joint: JointName) =
            renderer.layerForDriverJoint(scene, joint)?.layerName

        assertEquals("HEAD", layerFor(JointName.NECK))
        assertEquals("NECK", layerFor(JointName.CHEST))
        assertEquals("CHEST", layerFor(JointName.SPINE))
        assertEquals("SPINE", layerFor(JointName.PELVIS))
        assertEquals("PELVIS", layerFor(JointName.ROOT))
        assertEquals("LEFT_ELBOW", layerFor(JointName.LEFT_SHOULDER))
        assertEquals("LEFT_WRIST", layerFor(JointName.LEFT_ELBOW))
        assertEquals("LEFT_HAND", layerFor(JointName.LEFT_WRIST))
        assertEquals("LEFT_KNEE", layerFor(JointName.LEFT_HIP))
        assertEquals("LEFT_ANKLE", layerFor(JointName.LEFT_KNEE))
        assertEquals("LEFT_FOOT", layerFor(JointName.LEFT_ANKLE))
        assertEquals("RIGHT_ELBOW", layerFor(JointName.RIGHT_SHOULDER))
        assertEquals("RIGHT_WRIST", layerFor(JointName.RIGHT_ELBOW))
        assertEquals("RIGHT_HAND", layerFor(JointName.RIGHT_WRIST))
        assertEquals("RIGHT_KNEE", layerFor(JointName.RIGHT_HIP))
        assertEquals("RIGHT_ANKLE", layerFor(JointName.RIGHT_KNEE))
        assertEquals("RIGHT_FOOT", layerFor(JointName.RIGHT_ANKLE))
    }

    @Test
    fun missingIntermediateJointTrackDoesNotInjectRootAcrossBrokenLimbChain() {
        val renderer = Prepared2DFrameRenderer()
        val scene = validScene()
        val withoutLeftShoulder = scene.copy(
            actionTracks = scene.actionTracks.filter { it.joint != JointName.LEFT_SHOULDER }
        )
        val elbowTrack = withoutLeftShoulder.actionTracks.first { it.joint == JointName.LEFT_ELBOW }

        assertTrue(renderer.ancestorTracks(withoutLeftShoulder, elbowTrack).isEmpty())
    }

    @Test
    fun completeJointChainKeepsRootAsTheFinalAncestorExactlyOnce() {
        val renderer = Prepared2DFrameRenderer()
        val scene = validScene()
        val elbowTrack = scene.actionTracks.first { it.joint == JointName.LEFT_ELBOW }

        assertEquals(
            listOf(JointName.ROOT, JointName.PELVIS, JointName.SPINE, JointName.CHEST, JointName.LEFT_SHOULDER),
            renderer.ancestorTracks(scene, elbowTrack).map { it.joint }
        )
    }

    @Test
    fun ancestorPivotResolutionStaysOnTheCurrentArmOrLegBranch() {
        val renderer = Prepared2DFrameRenderer()
        val base = validScene()
        val distinctLayers = base.character.layers.mapIndexed { index, layer ->
            layer.copy(pivot = NormalizedPoint((index + 1) / 30f, (index + 1) / 30f))
        }
        val scene = base.copy(character = base.character.copy(layers = distinctLayers))

        val leftShoulder = scene.character.layers.first { it.layerName == "LEFT_SHOULDER" }
        val rightShoulder = scene.character.layers.first { it.layerName == "RIGHT_SHOULDER" }
        val leftHip = scene.character.layers.first { it.layerName == "LEFT_HIP" }
        val rightHip = scene.character.layers.first { it.layerName == "RIGHT_HIP" }

        assertEquals(leftShoulder, renderer.layerForAncestorTrack(
            scene, JointName.LEFT_SHOULDER, JointName.CHEST
        ))
        assertEquals(rightShoulder, renderer.layerForAncestorTrack(
            scene, JointName.RIGHT_SHOULDER, JointName.CHEST
        ))
        assertEquals(leftHip, renderer.layerForAncestorTrack(
            scene, JointName.LEFT_HIP, JointName.PELVIS
        ))
        assertEquals(rightHip, renderer.layerForAncestorTrack(
            scene, JointName.RIGHT_HIP, JointName.PELVIS
        ))
    }

    @Test
    fun ancestorPivotResolutionFollowsTheExactDeclaredTrackParentChain() {
        val renderer = Prepared2DFrameRenderer()
        val base = validScene()
        val redirectedShoulder = base.copy(
            actionTracks = base.actionTracks.map { track ->
                if (track.joint == JointName.LEFT_SHOULDER) {
                    track.copy(parent = JointName.RIGHT_SHOULDER)
                } else track
            }
        )

        assertEquals(
            null,
            renderer.layerForAncestorTrack(
                redirectedShoulder, JointName.LEFT_SHOULDER, JointName.LEFT_SHOULDER
            )
        )
        assertEquals(
            "RIGHT_SHOULDER",
            renderer.layerForAncestorTrack(
                redirectedShoulder, JointName.LEFT_SHOULDER, JointName.CHEST
            )?.layerName
        )

        val cyclicShoulder = base.copy(
            actionTracks = base.actionTracks.map { track ->
                if (track.joint == JointName.LEFT_SHOULDER) {
                    track.copy(parent = JointName.LEFT_ELBOW)
                } else track
            }
        )
        assertEquals(
            null,
            renderer.layerForAncestorTrack(
                cyclicShoulder, JointName.LEFT_SHOULDER, JointName.CHEST
            )
        )
    }

    @Test
    fun missingBranchAttachmentDoesNotBorrowTheOppositeLimbPivot() {
        val renderer = Prepared2DFrameRenderer()
        val base = validScene()
        val withoutLeftShoulder = base.copy(
            character = base.character.copy(
                layers = base.character.layers.filterNot { it.layerName == "LEFT_SHOULDER" }
            )
        )
        assertEquals(
            null,
            renderer.ancestorPivot(
                withoutLeftShoulder, JointName.LEFT_ELBOW, JointName.CHEST
            )
        )
        assertEquals(
            base.character.layers.first { it.layerName == "RIGHT_SHOULDER" }.pivot,
            renderer.ancestorPivot(base, JointName.RIGHT_ELBOW, JointName.CHEST)
        )
    }

    @Test
    fun ancestorPivotResolutionUsesEachIntermediateJointOnTheSameChain() {
        val renderer = Prepared2DFrameRenderer()
        val scene = validScene()
        assertEquals(
            "LEFT_SHOULDER",
            renderer.layerForAncestorTrack(scene, JointName.LEFT_ELBOW, JointName.CHEST)?.layerName
        )
        assertEquals(
            "LEFT_ELBOW",
            renderer.layerForAncestorTrack(scene, JointName.LEFT_HAND, JointName.LEFT_SHOULDER)?.layerName
        )
        assertEquals(
            "RIGHT_KNEE",
            renderer.layerForAncestorTrack(scene, JointName.RIGHT_FOOT, JointName.RIGHT_HIP)?.layerName
        )
        assertEquals(
            "CHEST",
            renderer.layerForAncestorTrack(scene, JointName.HEAD, JointName.SPINE)?.layerName
        )
    }

    @Test
    fun acceptsSingleStrokeForStickFigureLimb() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222222" stroke-width="10" stroke-linecap="round" fill="none"/></svg>"""
        assertTrue(SafeInlineSvgValidator.isSafe(svg))
        assertTrue(SafeInlineSvgValidator.isStickFigureLayer(svg, "LEFT_ELBOW"))
    }

    @Test
    fun acceptsOnlyTwoEndpointMoveLinePathForArticulatedCharacterSegments() {
        val straight = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="M300 400 L340 500" stroke="#222" stroke-width="8" fill="none"/></svg>"""
        val relative = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="m 300,400 l 40,100" stroke="#222" stroke-width="8" fill="none"/></svg>"""
        assertTrue(SafeInlineSvgValidator.isStickFigureLayer(straight, "LEFT_ELBOW"))
        assertTrue(SafeInlineSvgValidator.isStickFigureLayer(relative, "LEFT_ELBOW"))
    }

    @Test
    fun rejectsPathCommandsWhoseActualEndpointCannotBeSafelyDerivedAsTwoPoints() {
        val horizontal = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="M300 400 H340" stroke="#222" stroke-width="8" fill="none"/></svg>"""
        val curve = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="M300 400 Q320 450 340 500" stroke="#222" stroke-width="8" fill="none"/></svg>"""
        val extraPoint = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="M300 400 L320 450 340 500" stroke="#222" stroke-width="8" fill="none"/></svg>"""
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(horizontal, "LEFT_ELBOW"))
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(curve, "LEFT_ELBOW"))
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(extraPoint, "LEFT_ELBOW"))
    }

    @Test
    fun rejectsOversizedStrokeThatWouldTurnStickFigureSegmentsIntoBlobs() {
        val thick = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222222" stroke-width="80" stroke-linecap="round" fill="none"/></svg>"""
        assertTrue(SafeInlineSvgValidator.isSafe(thick))
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(thick, "LEFT_ELBOW"))
    }

    @Test
    fun rejectsInvalidOrNonPositiveStickFigureStrokeWidths() {
        val invalidValues = listOf("0", "-4", "wide", "NaN", "Infinity")
        invalidValues.forEach { width ->
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222222" stroke-width="$width" fill="none"/></svg>"""
            assertFalse("Expected stroke-width '$width' to be rejected", SafeInlineSvgValidator.isStickFigureLayer(svg, "LEFT_ELBOW"))
        }
    }

    @Test
    fun rejectsFanAndFilledWedgeStickFigureLayers() {
        val fan = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="M300 400 L350 500"/><path d="M300 400 L380 470"/></svg>"""
        val wedge = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><path d="M300 400 L350 500 L380 470 Z" fill="#222222" stroke="#222222"/></svg>"""
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(fan, "LEFT_ELBOW"))
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(wedge, "LEFT_ELBOW"))
    }

    @Test
    fun acceptsPixelUnitStrokeWidthsForSingleStickFigureSegments() {
        val chest = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="10px" fill="none"/></svg>"""
        val head = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0  0 720 1280"><circle cx="360" cy="300" r="28" fill="#222" stroke="#111" stroke-width="2px"/></svg>"""
        assertTrue(SafeInlineSvgValidator.isStickFigureLayer(chest, "CHEST"))
        assertTrue(SafeInlineSvgValidator.isStickFigureLayer(head, "HEAD"))
    }

    @Test
    fun rejectsContextDependentStrokeWidthUnitsForStickFigureSegments() {
        listOf("10em", "10%", "10pt").forEach { width ->
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><line x1="300" y1="400" x2="340" y2="500" stroke="#222" stroke-width="$width" fill="none"/></svg>"""
            assertFalse(SafeInlineSvgValidator.isStickFigureLayer(svg, "CHEST"))
        }
    }
    @Test
    fun stickFigureHeadMustBeOneRoundPrimitive() {
        val head = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="360" cy="360" r="35" fill="#eeeeee" stroke="#222222"/></svg>"""
        assertTrue(SafeInlineSvgValidator.isStickFigureLayer(head, "HEAD"))
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(head, "CHEST"))
    }

    @Test
    fun acceptsOnlyTinySinglePrimitiveDotHandsAndRejectsOversizedJointBlobs() {
        val tinyHand = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="320" cy="500" r="10" fill="#222222"/></svg>"""
        val oversizedHand = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="320" cy="500" r="42" fill="#222222"/></svg>"""
        assertTrue(SafeInlineSvgValidator.isStickFigureLayer(tinyHand, "LEFT_HAND"))
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(oversizedHand, "LEFT_HAND"))
        assertFalse(SafeInlineSvgValidator.isStickFigureLayer(tinyHand, "CHEST"))
    }

    @Test
    fun derivesDotHandPivotAndContactAnchorFromItsVisibleCentre() {
        val importer = GeminiVisualDesignImporter()
        val hand = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="320" cy="500" r="10" fill="#222222"/></svg>"""
        val expected = NormalizedPoint(320f / 720f, 500f / 1280f)
        assertEquals(expected, importer.deriveStickFigurePivot(hand, "LEFT_HAND"))
        assertEquals(expected, importer.deriveStickFigureContactAnchor(hand, "LEFT_HAND"))
    }

    @Test
    fun derivesLimbPivotFromProximalSvgEndpointInsteadOfCanvasCentre() {
        val importer = GeminiVisualDesignImporter()
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="100 200 720 1280"><line x1="400" y1="520" x2="480" y2="700" stroke="#222222" stroke-width="10" fill="none"/></svg>"""
        val pivot = importer.deriveStickFigurePivot(svg, "LEFT_ELBOW")
        assertTrue(pivot != null)
        assertTrue(kotlin.math.abs(pivot!!.x - (300f / 720f)) < 0.0001f)
        assertTrue(kotlin.math.abs(pivot.y - (320f / 1280f)) < 0.0001f)
    }

    @Test
    fun derivesHeadPivotFromNeckAttachmentAtBottomOfCircle() {
        val importer = GeminiVisualDesignImporter()
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 720 1280"><circle cx="360" cy="300" r="40" stroke="#222222" fill="none"/></svg>"""
        val pivot = importer.deriveStickFigurePivot(svg, "HEAD")
        assertEquals(NormalizedPoint(0.5f, 340f / 1280f), pivot)
    }

    @Test
    fun derivesTorsoSegmentPivotsFromTheirLowerAnatomicalAttachments() {
        val importer = GeminiVisualDesignImporter()
        val cases = listOf(
            "NECK" to (410f / 1280f),
            "CHEST" to (500f / 1280f),
            "SPINE" to (575f / 1280f),
            "PELVIS" to (635f / 1280f)
        )
        cases.forEach { (layerName, expectedY) ->
            val svg = importer.previewPlaceholderSvg(layerName, "character")
            val pivot = importer.deriveStickFigurePivot(svg, layerName)
            assertEquals(NormalizedPoint(0.5f, expectedY), pivot)
        }
    }

    @Test
    fun previewStickFigureLayersUseDistinctAnatomicalSegmentsAndPivots() {
        val importer = GeminiVisualDesignImporter()
        val head = importer.previewPlaceholderSvg("HEAD", "character")
        val torso = importer.previewPlaceholderSvg("CHEST", "character")
        val arm = importer.previewPlaceholderSvg("LEFT_ELBOW", "character")
        assertTrue(head.contains("<circle"))
        assertTrue(torso.contains("x1=\"360\" y1=\"410\" x2=\"360\" y2=\"500\""))
        assertTrue(arm.contains("x1=\"310\" y1=\"455\" x2=\"270\" y2=\"525\""))
        val layers = importer.completePreviewCharacterLayers(emptyList(), "anatomy")
        assertEquals(NormalizedPoint(0.5f, 360f / 1280f), layers.first { it.layerName == "HEAD" }.pivot)
        assertEquals(NormalizedPoint(0.5f, 500f / 1280f), layers.first { it.layerName == "CHEST" }.pivot)
        assertTrue(layers.all { SafeInlineSvgValidator.isSafe(it.svgDocument) })
    }

    @Test
    fun environmentDepthCannotHideCharacterRegardlessOfGeminiZIndices() {
        val scene = validScene()
        val environment = scene.environment.map { it.copy(zIndex = 10_000) }
        val character = scene.character.layers.map { it.copy(zIndex = 0) }
        val props = listOf(
            LayerAssetPlan("foreground", "/unused/foreground.svg", "WATCH", 20_000, NormalizedPoint(0.5f, 0.5f))
        )
        val renderer = Prepared2DFrameRenderer()
        val ordered = renderer.orderedVisibleLayers(
            scene.copy(environment = environment, character = scene.character.copy(layers = character), props = props)
        )
        val firstCharacter = ordered.indexOfFirst { it.assetId == character.first().assetId }
        assertTrue(firstCharacter > ordered.indexOf(environment.first()))
        assertTrue(ordered.indexOf(props.first()) > ordered.indexOf(character.last()))
    }

    @Test
    fun rejectsMissingOrHiddenVisualLayersForAnySkeletonJoint() {
        val scene = validScene()
        val missingElbow = scene.copy(character = scene.character.copy(
            layers = scene.character.layers.filterNot { it.layerName == JointName.LEFT_ELBOW.name }
        ))
        val missingErrors = missingElbow.validate()
        assertTrue(missingErrors.any {
            it.contains("visible visual layer for every supported joint") && it.contains("LEFT_ELBOW")
        })

        val hiddenKnee = scene.copy(character = scene.character.copy(
            layers = scene.character.layers.map { layer ->
                if (layer.layerName == JointName.RIGHT_KNEE.name) layer.copy(visible = false) else layer
            }
        ))
        val hiddenErrors = hiddenKnee.validate()
        assertTrue(hiddenErrors.any {
            it.contains("visible visual layer for every supported joint") && it.contains("RIGHT_KNEE")
        })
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
            it.contains("invalid local offset")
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
    fun narrationFrameDurationsAreEvenlyDistributedWithoutLongFinalFrame() {
        val durationMs = 5_012L
        val frameCount = SceneFrameTimeline.frameCount(durationMs, 30)
        val durations = (0 until frameCount).map {
            SceneFrameTimeline.frameDurationMs(durationMs, frameCount, it)
        }
        assertEquals(durationMs, durations.sum())
        assertTrue(durations.maxOrNull()!! - durations.minOrNull()!! <= 1L)
    }

    @Test
    fun animationTimelineUsesFullPreparedDurationForNarrationLength() {
        val frameCount = SceneFrameTimeline.frameCount(8_250L, 25)
        val first = SceneFrameTimeline.animationTimeMs(6_000L, frameCount, 0)
        val middle = SceneFrameTimeline.animationTimeMs(6_000L, frameCount, frameCount / 2)
        val last = SceneFrameTimeline.animationTimeMs(6_000L, frameCount, frameCount - 1)
        assertEquals(0L, first)
        assertTrue(middle in 2_900L..3_100L)
        assertTrue(last < 6_000L)
        assertTrue(last > 5_900L)
    }

    @Test
    fun singleFrameSceneStartsAtBeginningOfAnimation() {
        assertEquals(0L, SceneFrameTimeline.animationTimeMs(6_000L, 1, 0))
    }

    @Test
    fun rendererAcceptsOnlyExactSceneAssetBindings() {
        val (scene, assets) = rendererFixture(validScene())
        Prepared2DFrameRenderer().validateAssetBindings(scene, assets)
    }

    @Test
    fun rendererRejectsAssetFilesSwappedBetweenLayerIds() {
        val (scene, assets) = rendererFixture(validScene())
        val ids = assets.keys.toList()
        val swapped = assets.toMutableMap().apply {
            val first = getValue(ids[0])
            val second = getValue(ids[1])
            put(ids[0], second)
            put(ids[1], first)
        }
        val error = runCatching {
            Prepared2DFrameRenderer().validateAssetBindings(scene, swapped)
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("another layer or scene"))
    }

    @Test
    fun rendererRejectsPartialSceneAssetMaps() {
        val (scene, assets) = rendererFixture(validScene())
        val partial = assets.toMutableMap().apply { remove(keys.first()) }
        val error = runCatching {
            Prepared2DFrameRenderer().validateAssetBindings(scene, partial)
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("does not exactly match"))
    }

    @Test
    fun rejectsUnreferencedPreparedManifestAssets() {
        val scene = validScene()
        val orphan = PreparedAssetRef(
            "orphan", "/unused/orphan.svg", "0".repeat(64), PreparedMediaType.VECTOR_2D
        )
        assertTrue(scene.copy(preparedAssetManifest = scene.preparedAssetManifest + orphan)
            .validate().any { it.contains("unreferenced assets") })
    }

    @Test
    fun rejectsLayerPathThatDiffersFromItsManifestReference() {
        val scene = validScene()
        val changed = scene.copy(character = scene.character.copy(
            layers = scene.character.layers.mapIndexed { index, layer ->
                if (index == 0) layer.copy(localPath = "/different/asset.svg") else layer
            }
        ))
        assertTrue(changed.validate().any { it.contains("path does not match") })
    }

    @Test
    fun rejectsMalformedPreparedAssetChecksum() {
        val scene = validScene()
        val manifest = scene.preparedAssetManifest.mapIndexed { index, asset ->
            if (index == 0) asset.copy(contentSha256 = "not-a-sha") else asset
        }
        assertTrue(scene.copy(preparedAssetManifest = manifest).validate().any {
            it.contains("invalid SHA-256")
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
    fun importerNormalizesSignedLocalJointOffsetsAcrossSupportedFormats() {
        val importer = GeminiVisualDesignImporter()
        val normalized = importer.localOffset(
            -0.25, 0.4, "left-foot", JointName.LEFT_FOOT
        )
        val percent = importer.localOffset(
            -25.0, 40.0, "left-foot", JointName.LEFT_FOOT
        )
        val canvas = importer.localOffset(
            -180.0, -320.0, "left-foot", JointName.LEFT_FOOT
        )
        assertTrue(kotlin.math.abs(normalized.x - (-0.25f)) < 0.0001f)
        assertTrue(kotlin.math.abs(percent.x - (-0.25f)) < 0.0001f)
        assertTrue(kotlin.math.abs(percent.y - 0.4f) < 0.0001f)
        assertTrue(kotlin.math.abs(canvas.x - (-0.25f)) < 0.0001f)
        assertTrue(kotlin.math.abs(canvas.y - (-0.25f)) < 0.0001f)
    }

    @Test
    fun rejectsLocalJointOffsetsOutsideSupportedCanvasRange() {
        val importer = GeminiVisualDesignImporter()
        val error = runCatching {
            importer.localOffset(
                900.0, 0.0, "left-foot", JointName.LEFT_FOOT, 2
            )
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("keyframe 2"))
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
    fun rejectsTextAndOtherUnsupportedSvgElementsWithSpecificReason() {
        val unsupported = SafeInlineSvgValidator.failureReason(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><text x="5" y="20">EXIT</text></svg>"""
        )
        assertTrue(unsupported.orEmpty().contains("Unsupported SVG element <text>"))
    }

    @Test
    fun acceptsSignboardShapesWithoutTextAsSafeSvg() {
        assertTrue(SafeInlineSvgValidator.isSafe(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect x="10" y="10" width="80" height="40" fill="#ffffff" stroke="#222222"/><line x1="50" y1="50" x2="50" y2="90" stroke="#222222"/></svg>"""
        ))
    }

    @Test
    fun missingCharacterJointContactIsSkippedWithSpecificDiagnostic() {
        val importer = GeminiVisualDesignImporter()
        val contacts = JSONArray().put(
            JSONObject()
                .put("objectAssetId", "pocket_watch")
                .put("timeMs", 1200)
                .put("targetPoint", JSONObject().put("x", 0.5).put("y", 0.5))
                .put("contactType", "HOLD")
        )
        val diagnostics = mutableListOf<String>()
        val parsed = importer.contacts(contacts, 6_000L, "7", diagnostics::add)
        assertTrue(parsed.isEmpty())
        assertTrue(diagnostics.single().contains("missing characterJoint"))
        assertTrue(diagnostics.single().contains("skipped"))
    }

    @Test
    fun validObjectContactStillImportsAfterMalformedOptionalContact() {
        val importer = GeminiVisualDesignImporter()
        val contacts = JSONArray()
            .put(JSONObject().put("objectAssetId", "watch"))
            .put(
                JSONObject()
                    .put("characterJoint", "RIGHT_HAND")
                    .put("objectAssetId", "watch")
                    .put("timeMs", 1200)
                    .put("targetPoint", JSONObject().put("x", 0.5).put("y", 0.5))
                    .put("contactType", "HOLD")
            )
        val diagnostics = mutableListOf<String>()
        val parsed = importer.contacts(contacts, 6_000L, "7", diagnostics::add)
        assertEquals(1, parsed.size)
        assertEquals(JointName.RIGHT_HAND, parsed.single().characterJoint)
        assertEquals(1, diagnostics.size)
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

    @Test
    fun previewFallbackBuildsEveryStickFigureJointLayerWithSafeSvg() {
        val importer = GeminiVisualDesignImporter()
        val layers = importer.completePreviewCharacterLayers(emptyList(), "preview-test")
        assertEquals(JointName.entries.size, layers.size)
        assertEquals(JointName.entries.map { it.name }.toSet(), layers.map { it.layerName }.toSet())
        assertTrue(layers.all { SafeInlineSvgValidator.isSafe(it.svgDocument) })
    }

    @Test
    fun previewFallbackSvgIsSafeForCharacterPropAndEnvironmentLayers() {
        val importer = GeminiVisualDesignImporter()
        val samples = listOf(
            importer.previewPlaceholderSvg("HEAD", "character"),
            importer.previewPlaceholderSvg("LEFT_HAND", "character"),
            importer.previewPlaceholderSvg("BACKGROUND", "environment"),
            importer.previewPlaceholderSvg("BICYCLE", "prop")
        )
        assertTrue(samples.all { SafeInlineSvgValidator.isSafe(it) })
    }

    @Test
    fun duplicateCharacterDepthValuesAreNormalizedToUniqueStableOrder() {
        val importer = GeminiVisualDesignImporter()
        fun layer(id: String, z: Int) = StorySpecific2DAssetGenerator.VectorLayerSpec(
            assetId = id,
            layerName = id,
            zIndex = z,
            pivot = NormalizedPoint(0.5f, 0.5f),
            svgDocument = importer.previewPlaceholderSvg(id, "character")
        )
        val normalized = importer.normalizeCharacterLayerDepth(
            listOf(layer("HEAD", 4), layer("LEFT_ARM", 4), layer("ROOT", 1), layer("RIGHT_LEG", 9))
        )
        assertEquals(listOf("ROOT", "HEAD", "LEFT_ARM", "RIGHT_LEG"), normalized.map { it.layerName })
        assertEquals(listOf(0, 1, 2, 3), normalized.map { it.zIndex })
    }

    @Test
    fun previewNarrationCuesDropBlankTextAndUnknownTrackReferences() {
        val importer = GeminiVisualDesignImporter()
        val cues = listOf(
            NarrationCuePlan(0L, 1_000L, "  Boy starts walking  ", listOf("walk", "missing", "")),
            NarrationCuePlan(1_000L, 2_000L, "   ", listOf("walk")),
            NarrationCuePlan(2_000L, 3_000L, "Picks up the box", listOf("pick-up"))
        )
        val cleaned = importer.sanitizePreviewNarrationCues(cues, setOf("walk"))
        assertEquals(2, cleaned.size)
        assertEquals("Boy starts walking", cleaned[0].text)
        assertEquals(listOf("walk"), cleaned[0].relatedActionTrackIds)
        assertTrue(cleaned[1].relatedActionTrackIds.isEmpty())
    }

    @Test
    fun malformedNarrationCueIsReplacedByExactSourceTextWithoutInventingMotion() {
        val importer = GeminiVisualDesignImporter()
        val frames = listOf(
            JointKeyframePlan(0L, NormalizedPoint(0f, 0f), 0f),
            JointKeyframePlan(500L, NormalizedPoint(0.1f, 0f), 0f),
            JointKeyframePlan(1_000L, NormalizedPoint(0.1f, 0f), 0f)
        )
        val moving = JointTrackPlan("root", JointName.ROOT, null, frames)
        val neutral = JointTrackPlan(
            "head", JointName.HEAD, JointName.NECK,
            frames.map { it.copy(position = NormalizedPoint(0f, 0f)) }
        )
        val source = "कुणाल मिट्टी की लोई उठाता है।"
        val malformed = listOf(NarrationCuePlan(0L, 1_000L, "कुणाल मिट्टी उठाता है", listOf("missing")))
        val (aligned, repaired) = importer.alignNarrationCuesToSource(
            source, 1_000L, malformed, listOf(moving, neutral)
        )

        assertTrue(repaired)
        assertEquals(1, aligned.size)
        assertEquals(source, aligned.single().text)
        assertEquals(listOf("root"), aligned.single().relatedActionTrackIds)
    }

    @Test
    fun exactNarrationCueForNeutralSceneHasNoInventedActionTrackLinks() {
        val importer = GeminiVisualDesignImporter()
        val neutralFrames = listOf(
            JointKeyframePlan(0L, NormalizedPoint(0f, 0f), 0f),
            JointKeyframePlan(500L, NormalizedPoint(0f, 0f), 0f),
            JointKeyframePlan(1_000L, NormalizedPoint(0f, 0f), 0f)
        )
        val neutralRoot = JointTrackPlan("root", JointName.ROOT, null, neutralFrames)
        val (aligned, repaired) = importer.alignNarrationCuesToSource(
            "वह थका हुआ दिखाई देता है।",
            1_000L,
            listOf(NarrationCuePlan(0L, 1_000L, "वह धीरे चलता है", listOf("root"))),
            listOf(neutralRoot)
        )

        assertTrue(repaired)
        assertEquals("वह थका हुआ दिखाई देता है।", aligned.single().text)
        assertTrue(aligned.single().relatedActionTrackIds.isEmpty())
    }

    @Test
    fun narrationCuesMustMatchVerbatimNarrationInTheSameOrder() {
        val importer = GeminiVisualDesignImporter()
        val cues = listOf(
            NarrationCuePlan(0L, 1_500L, "A boy walks", listOf("root", "left-leg")),
            NarrationCuePlan(1_500L, 3_000L, "then climbs the hill", listOf("root", "right-arm"))
        )
        assertTrue(importer.validateNarrationCueAlignment(
            "A boy walks then climbs the hill.", cues
        ).isEmpty())
        assertTrue(importer.validateNarrationCueAlignment(
            "A boy walks then climbs the hill.",
            cues.mapIndexed { index, cue ->
                if (index == 1) cue.copy(text = "then reaches the hill") else cue
            }
        ).any { it.contains("verbatim") })
    }

    @Test
    fun narrationCueAlignmentRejectsMissingCuesAndReorderedBeats() {
        val importer = GeminiVisualDesignImporter()
        assertTrue(importer.validateNarrationCueAlignment("The boy picks up a box.", emptyList()).isNotEmpty())
        val reordered = listOf(
            NarrationCuePlan(0L, 1_000L, "puts it down", listOf("hand")),
            NarrationCuePlan(1_000L, 2_000L, "picks up the box", listOf("hand"))
        )
        assertTrue(importer.validateNarrationCueAlignment(
            "The boy picks up the box and puts it down.", reordered
        ).any { it.contains("verbatim") })
    }

    @Test
    fun walkingKneeFlexIsAddedWhenGeminiLeavesKneeRotationStraight() {
        val renderer = Prepared2DFrameRenderer()
        val left = renderer.gaitKneeRotationDegrees(
            JointName.LEFT_KNEE, 0f, 0f, lift = 0.8f, landingFlex = 0f, forwardDelta = 0.12f
        )
        val right = renderer.gaitKneeRotationDegrees(
            JointName.RIGHT_KNEE, 0f, 0f, lift = 0.8f, landingFlex = 0f, forwardDelta = -0.12f
        )
        assertTrue(left > 10f)
        assertTrue(right < -10f)
    }

    @Test
    fun walkingKneeFlexPreservesStrongerAuthoredBendAndAddsLandingAbsorption() {
        val renderer = Prepared2DFrameRenderer()
        val authored = renderer.gaitKneeRotationDegrees(
            JointName.LEFT_KNEE, 4f, 24f, lift = 0.5f, landingFlex = 0f, forwardDelta = 0.1f
        )
        val landing = renderer.gaitKneeRotationDegrees(
            JointName.LEFT_KNEE, 4f, 4f, lift = 0f, landingFlex = 1f, forwardDelta = 0.1f
        )
        assertTrue(authored > 24f)
        assertTrue(landing > 10f)
    }

    @Test
    fun walkingAnkleRollTransitionsFromToeOffToSwingAndReversesWithTravel() {
        val renderer = Prepared2DFrameRenderer()
        val toeOff = renderer.walkingAnkleRollRotationDegrees(
            JointName.LEFT_ANKLE, 0f, 0f, lift = 0f, toeOff = 1f, travelDirection = 1f
        )
        val swing = renderer.walkingAnkleRollRotationDegrees(
            JointName.LEFT_ANKLE, 0f, 0f, lift = 1f, toeOff = 0f, travelDirection = 1f
        )
        val reverse = renderer.walkingAnkleRollRotationDegrees(
            JointName.RIGHT_ANKLE, 0f, 0f, lift = 0f, toeOff = 1f, travelDirection = -1f
        )
        assertTrue(toeOff > 6f)
        assertTrue(swing < -4f)
        assertTrue(reverse < -6f)
    }

    @Test
    fun walkingAnkleRollPreservesStrongerAuthoredPose() {
        val renderer = Prepared2DFrameRenderer()
        val authored = renderer.walkingAnkleRollRotationDegrees(
            JointName.RIGHT_ANKLE, 2f, 18f, lift = 1f, toeOff = 0f, travelDirection = 1f
        )
        assertEquals(18f, authored, 0.001f)
    }

    @Test
    fun walkingStanceFootRotationUsesStableTouchdownAngleAcrossTheWholePlant() {
        val renderer = Prepared2DFrameRenderer()
        val first = renderer.walkingStanceFootRotationDegrees(
            authoredRotation = 24f, touchdownRotation = 4f, groundAmount = 0.75f
        )
        val later = renderer.walkingStanceFootRotationDegrees(
            authoredRotation = 24f, touchdownRotation = 4f, groundAmount = 0.75f
        )
        assertEquals(first, later, 0.0001f)
        assertTrue(first < 24f)
        assertTrue(first > 4f)
    }

    @Test
    fun walkingStanceFootRotationClampsGroundBlendAndPreservesTouchdownAngle() {
        val renderer = Prepared2DFrameRenderer()
        val noGround = renderer.walkingStanceFootRotationDegrees(20f, 6f, -1f)
        val fullGround = renderer.walkingStanceFootRotationDegrees(20f, 6f, 2f)
        assertEquals(20f, noGround, 0.001f)
        assertEquals(8.52f, fullGround, 0.01f)
    }

    @Test
    fun walkingArmSwingMovesOppositeToTheSteppingFoot() {
        val renderer = Prepared2DFrameRenderer()
        val left = renderer.walkingArmSwingRotationDegrees(
            JointName.LEFT_SHOULDER, 0f, 0f, oppositeFootPhase = 1f, travelDirection = 1f
        )
        val right = renderer.walkingArmSwingRotationDegrees(
            JointName.RIGHT_SHOULDER, 0f, 0f, oppositeFootPhase = 1f, travelDirection = 1f
        )
        assertTrue(left > 10f)
        assertTrue(right < -10f)
    }

    @Test
    fun walkingArmSwingReversesAcrossTheFullFootLiftAndPlantCycle() {
        val renderer = Prepared2DFrameRenderer()
        val forward = renderer.walkingArmSwingRotationDegrees(
            JointName.LEFT_SHOULDER, 0f, 0f,
            oppositeFootPhase = 1f, travelDirection = 1f
        )
        val backward = renderer.walkingArmSwingRotationDegrees(
            JointName.LEFT_SHOULDER, 0f, 0f,
            oppositeFootPhase = -1f, travelDirection = 1f
        )
        val neutral = renderer.walkingArmSwingRotationDegrees(
            JointName.LEFT_SHOULDER, 0f, 0f,
            oppositeFootPhase = 0f, travelDirection = 1f
        )
        assertTrue(forward > 10f)
        assertTrue(backward < -10f)
        assertEquals(0f, neutral, 0.001f)
    }

    @Test
    fun walkingArmSwingDoesNotOverrideStrongerAuthoredReachPose() {
        val renderer = Prepared2DFrameRenderer()
        val result = renderer.walkingArmSwingRotationDegrees(
            JointName.RIGHT_ELBOW, 5f, 35f,
            oppositeFootPhase = 1f, travelDirection = 1f
        )
        assertEquals(35f, result, 0.001f)
    }

    @Test
    fun walkingTorsoFollowThroughAlternatesAndStabilizesTheHead() {
        val renderer = Prepared2DFrameRenderer()
        val spineForward = renderer.walkingTorsoFollowThroughRotationDegrees(
            JointName.SPINE, 0f, 0f, footPhase = 1f, travelDirection = 1f
        )
        val spineBackward = renderer.walkingTorsoFollowThroughRotationDegrees(
            JointName.SPINE, 0f, 0f, footPhase = -1f, travelDirection = 1f
        )
        val neckForward = renderer.walkingTorsoFollowThroughRotationDegrees(
            JointName.NECK, 0f, 0f, footPhase = 1f, travelDirection = 1f
        )
        assertTrue(spineForward > 2f)
        assertTrue(spineBackward < -2f)
        assertTrue(neckForward < 0f)
    }

    @Test
    fun walkingTorsoFollowThroughPreservesStrongerAuthoredMotion() {
        val renderer = Prepared2DFrameRenderer()
        val authored = renderer.walkingTorsoFollowThroughRotationDegrees(
            JointName.CHEST, 0f, 12f, footPhase = 1f, travelDirection = 1f
        )
        val reverseTravel = renderer.walkingTorsoFollowThroughRotationDegrees(
            JointName.SPINE, 0f, 0f, footPhase = 1f, travelDirection = -1f
        )
        assertEquals(12f, authored, 0.001f)
        assertTrue(reverseTravel < -2f)
    }

    @Test
    fun jointScaleLimitsPreserveLimbProportionsUnderExtremeAuthoredValues() {
        val renderer = Prepared2DFrameRenderer()
        assertEquals(1.08f, renderer.constrainedJointScaleFactor(
            JointName.LEFT_ELBOW, 1f, 2f
        ), 0.001f)
        assertEquals(1f / 1.08f, renderer.constrainedJointScaleFactor(
            JointName.RIGHT_KNEE, 1f, 0.1f
        ), 0.001f)
        assertEquals(1.10f, renderer.constrainedJointScaleFactor(
            JointName.CHEST, 1f, 1.8f
        ), 0.001f)
    }

    @Test
    fun jointScaleLimitsLeaveNormalAuthoredProportionsUnchanged() {
        val renderer = Prepared2DFrameRenderer()
        assertEquals(1.04f, renderer.constrainedJointScaleFactor(
            JointName.LEFT_WRIST, 1f, 1.04f
        ), 0.001f)
        assertEquals(0.96f, renderer.constrainedJointScaleFactor(
            JointName.RIGHT_HIP, 1f, 0.96f
        ), 0.001f)
    }

    @Test
    fun anatomicalJointRotationLimitsPreventExtremeLimbFlips() {
        val renderer = Prepared2DFrameRenderer()
        assertEquals(150f, renderer.constrainedJointRotationDeltaDegrees(
            JointName.LEFT_ELBOW, 0f, 240f
        ), 0.001f)
        assertEquals(-150f, renderer.constrainedJointRotationDeltaDegrees(
            JointName.RIGHT_KNEE, 0f, -220f
        ), 0.001f)
        assertEquals(48f, renderer.constrainedJointRotationDeltaDegrees(
            JointName.HEAD, 10f, 100f
        ), 0.001f)
    }

    @Test
    fun anatomicalJointRotationLimitsPreserveNormalAuthoredMovement() {
        val renderer = Prepared2DFrameRenderer()
        assertEquals(42f, renderer.constrainedJointRotationDeltaDegrees(
            JointName.LEFT_SHOULDER, 5f, 47f
        ), 0.001f)
        assertEquals(-72f, renderer.constrainedJointRotationDeltaDegrees(
            JointName.RIGHT_WRIST, 8f, -64f
        ), 0.001f)
    }

    @Test
    fun walkingSupportBalanceShiftsTowardTheGroundedRightFootWhenLeftFootIsLifted() {
        val offset = Prepared2DFrameRenderer().walkingSupportBalanceOffset(
            leftFootLift = 1f, rightFootLift = 0f
        )
        assertTrue(offset.x > 0f)
        assertTrue(offset.y > 0f)
    }

    @Test
    fun walkingSupportBalanceShiftsTowardTheGroundedLeftFootWhenRightFootIsLifted() {
        val offset = Prepared2DFrameRenderer().walkingSupportBalanceOffset(
            leftFootLift = 0f, rightFootLift = 1f
        )
        assertTrue(offset.x < 0f)
        assertTrue(offset.y > 0f)
    }

    @Test
    fun walkingSupportBalanceIsCenteredDuringEqualDoubleSupport() {
        val offset = Prepared2DFrameRenderer().walkingSupportBalanceOffset(
            leftFootLift = 0f, rightFootLift = 0f
        )
        assertEquals(0f, offset.x, 0.0001f)
        assertTrue(offset.y > 0f)
    }

    @Test
    fun walkingSupportBalanceClampsInvalidLiftValues() {
        val clamped = Prepared2DFrameRenderer().walkingSupportBalanceOffset(
            leftFootLift = -2f, rightFootLift = 4f
        )
        val expected = Prepared2DFrameRenderer().walkingSupportBalanceOffset(
            leftFootLift = 0f, rightFootLift = 1f
        )
        assertEquals(expected.x, clamped.x, 0.0001f)
        assertEquals(expected.y, clamped.y, 0.0001f)
    }

    @Test
    fun walkingWeightTransferShiftsTowardTheSupportingSideAndSettlesThePelvis() {
        val renderer = Prepared2DFrameRenderer()
        val leftFootLift = renderer.walkingWeightTransferOffset(1f, 1f)
        val rightFootLift = renderer.walkingWeightTransferOffset(-1f, 1f)
        assertTrue(leftFootLift.x < 0f)
        assertTrue(rightFootLift.x > 0f)
        assertTrue(leftFootLift.y < 0f)
        assertEquals(leftFootLift.y, rightFootLift.y, 0.0001f)
    }

    @Test
    fun walkingWeightTransferReversesWithTravelAndRemainsSubtle() {
        val renderer = Prepared2DFrameRenderer()
        val forward = renderer.walkingWeightTransferOffset(1f, 1f)
        val backward = renderer.walkingWeightTransferOffset(1f, -1f)
        assertEquals(-forward.x, backward.x, 0.0001f)
        assertTrue(kotlin.math.abs(forward.x) <= 0.004f)
        assertTrue(kotlin.math.abs(forward.y) <= 0.0025f)
        val neutral = renderer.walkingWeightTransferOffset(0f, 1f)
        assertEquals(0f, neutral.x, 0.0001f)
        assertEquals(0f, neutral.y, 0.0001f)
    }

    @Test
    fun missingActionTracksRemainNeutralAndDoNotInventMotion() {
        val importer = GeminiVisualDesignImporter()
        for (joint in JointName.entries) {
            val track = importer.previewFallbackTrack(joint, 6_000L)
            assertEquals(3, track.keyframes.size)
            assertTrue(track.keyframes.all { it.rotationDegrees == 0f })
            assertTrue(track.keyframes.all { it.position.x == 0f && it.position.y == 0f })
        }
    }

    @Test
    fun malformedGeminiJointParentsAreCanonicalizedToTheSupportedSkeleton() {
        val importer = GeminiVisualDesignImporter()
        val source = JointName.entries.map { joint ->
            JointTrackPlan(
                trackId = "track-${joint.name.lowercase()}",
                joint = joint,
                parent = if (joint == JointName.ROOT) JointName.HEAD else JointName.ROOT,
                keyframes = listOf(
                    JointKeyframePlan(0L, NormalizedPoint(0.5f, 0.5f), 0f),
                    JointKeyframePlan(500L, NormalizedPoint(0.5f, 0.5f), 0f),
                    JointKeyframePlan(1_000L, NormalizedPoint(0.5f, 0.5f), 0f)
                )
            )
        }
        val diagnostics = mutableListOf<String>()
        val normalized = importer.normalizeTrackHierarchy(source, "8", diagnostics::add)
        assertEquals(JointName.entries.map { it.expectedParent }, normalized.map { it.parent })
        assertEquals(0, normalized.count { it.parent != it.joint.expectedParent })
        assertTrue(diagnostics.single().contains("Scene 8"))
        assertTrue(diagnostics.single().contains("corrected"))
    }

    @Test
    fun touchContactReturnsHandToAuthoredPoseInsteadOfHoldingTheProp() {
        val renderer = Prepared2DFrameRenderer()
        val scene = validScene()
        val track = scene.actionTracks.single { it.joint == JointName.RIGHT_HAND }
        val authored = JointKeyframePlan(
            1_000L, NormalizedPoint(0.5f, 0.5f), 0f
        )
        val pose = Prepared2DFrameRenderer.Pose(
            authored.position, authored.rotationDegrees, authored.scaleX, authored.scaleY
        )
        val contact = ObjectContactPlan(
            characterJoint = JointName.RIGHT_HAND,
            objectAssetId = "interactive-box",
            timeMs = 100L,
            targetPoint = NormalizedPoint(0.7f, 0.5f),
            contactType = ContactType.TOUCH
        )

        val atTouch = renderer.applyJointContact(
            scene, pose, track, JointName.RIGHT_HAND, listOf(contact), 100L
        )
        val afterTouch = renderer.applyJointContact(
            scene, pose, track, JointName.RIGHT_HAND, listOf(contact), 500L
        )

        assertEquals(0.7f, atTouch.position.x, 0.0001f)
        assertEquals(0.5f, afterTouch.position.x, 0.0001f)
    }

    @Test
    fun touchContactDoesNotDragOrRepositionTheProp() {
        val renderer = Prepared2DFrameRenderer()
        val touch = ObjectContactPlan(
            JointName.RIGHT_HAND, "box", 100L,
            NormalizedPoint(0.7f, 0.5f), ContactType.TOUCH
        )
        val hold = touch.copy(timeMs = 200L, contactType = ContactType.HOLD)
        val release = touch.copy(timeMs = 300L, contactType = ContactType.RELEASE)

        assertEquals(listOf(hold, release), renderer.propMotionContacts(listOf(touch, hold, release)))
    }

    private fun rendererFixture(source: SceneAnimationPlan): Pair<SceneAnimationPlan, Map<String, File>> {
        val root = Files.createTempDirectory("prepared-scene-assets").toFile()
        val allLayers = source.character.layers + source.environment + source.props
        val files = allLayers.associate { layer ->
            val file = File(root, "${layer.assetId}.svg").apply { writeText("<svg/>") }
            layer.assetId to file
        }
        fun updateLayers(layers: List<LayerAssetPlan>) = layers.map { layer ->
            layer.copy(localPath = files.getValue(layer.assetId).canonicalPath)
        }
        val scene = source.copy(
            character = source.character.copy(layers = updateLayers(source.character.layers)),
            environment = updateLayers(source.environment),
            props = updateLayers(source.props),
            preparedAssetManifest = source.preparedAssetManifest.map { ref ->
                ref.copy(localPath = files.getValue(ref.assetId).canonicalPath)
            }
        )
        return scene to files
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
    @Test
    fun constrainedElbowRejectsExtremeAuthoredJointWithoutMovingWristTarget() {
        val elbow = ProceduralMotionEngine.constrainedElbow(
            shoulderX = 0f, shoulderY = 0f,
            wristX = 100f, wristY = 0f,
            preferredElbowX = 4_000f, preferredElbowY = 4_000f,
            bendSide = 1f
        )
        val upper = kotlin.math.sqrt(elbow.first * elbow.first + elbow.second * elbow.second)
        val lower = kotlin.math.sqrt((100f - elbow.first) * (100f - elbow.first) + elbow.second * elbow.second)
        assertTrue(upper in 30f..75f)
        assertTrue(lower in 25f..70f)
    }

    @Test
    fun constrainedElbowPreservesValidPreparedBendSideAndPosition() {
        val elbow = ProceduralMotionEngine.constrainedElbow(
            shoulderX = 0f, shoulderY = 0f,
            wristX = 100f, wristY = 0f,
            preferredElbowX = 52f, preferredElbowY = 28f,
            bendSide = 1f
        )
        assertEquals(52f, elbow.first, 0.001f)
        assertEquals(28f, elbow.second, 0.001f)
    }

}
