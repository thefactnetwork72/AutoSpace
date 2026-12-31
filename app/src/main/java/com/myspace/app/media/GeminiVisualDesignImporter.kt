package com.myspace.app.media

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Converts the validated JSON response from Gemini into the app's typed 2D
 * animation model. No stock assets or inferred motion are introduced here.
 */
class GeminiVisualDesignImporter(
    private val assetGenerator: StorySpecific2DAssetGenerator = StorySpecific2DAssetGenerator()
) {
    fun importAndPrepare(
        json: String,
        storyId: String,
        scenes: List<com.myspace.app.domain.Scene>,
        outputDirectory: java.io.File,
        allowPartialAnimation: Boolean = false,
        onDiagnostic: (String) -> Unit = {}
    ): StorySpecific2DAssetGenerator.PreparedPackage {
        try {
            require(storyId.isNotBlank()) { "Story id is required." }
            require(scenes.isNotEmpty()) { "Storyboard is empty." }
            val root = runCatching { JSONObject(json) }.getOrElse { error ->
                if (allowPartialAnimation) {
                    onDiagnostic("[INVALID][WARNING] Visual-design response is not valid JSON; using empty design data for preview. Reason: ${error.message ?: error.javaClass.simpleName}")
                    JSONObject()
                } else throw error
            }
            val designs = root.optJSONArray("scenes") ?: JSONArray().also {
                onDiagnostic("[MISSING][WARNING] Visual-design response has no 'scenes' array.")
            }
            if (designs.length() != scenes.size) {
                onDiagnostic("[INVALID][${if (allowPartialAnimation) "WARNING" else "ERROR"}] Visual-design scene count mismatch: expected ${scenes.size}, received ${designs.length()}.")
            }
            require(allowPartialAnimation || designs.length() == scenes.size) {
                "Visual design scene count mismatch."
            }
            val byId = (0 until designs.length()).mapNotNull { index ->
                val item = designs.optJSONObject(index) ?: return@mapNotNull null
                item.optString("sceneId").takeIf { it.isNotBlank() }?.let { it to item }
            }.toMap()

            val briefs = scenes.map { source ->
                val design = byId[source.id.toString()] ?: if (allowPartialAnimation) {
                    onDiagnostic("[MISSING][WARNING] Scene ${source.id}: no Gemini visual-design object was returned; using preview geometry.")
                    JSONObject().put("sceneId", source.id.toString())
                } else {
                    throw IllegalArgumentException("Visual design missing for scene ${source.id}.")
                }
                val duration = source.durationSec.toLong().coerceAtLeast(1L) * 1000L
                val parsedCharacterLayers = layers(design.optJSONArray("characterLayers") ?: JSONArray(), source.id.toString(), "character", allowPartialAnimation, onDiagnostic)
                if (parsedCharacterLayers.isEmpty()) {
                    val severity = if (allowPartialAnimation) "WARNING" else "ERROR"
                    val consequence = if (allowPartialAnimation) "preview stick-figure layers will be generated" else "generation cannot continue and no fallback character will be generated"
                    onDiagnostic("[MISSING][$severity] Scene ${source.id}: character layers are missing; $consequence.")
                } else if (allowPartialAnimation && parsedCharacterLayers.size < JointName.entries.size) {
                    onDiagnostic("[MISSING][WARNING] Scene ${source.id}: only ${parsedCharacterLayers.size} character layers were supplied; preview-only rig layers will be filled.")
                }
                val completedCharacterLayers = if (allowPartialAnimation) completePreviewCharacterLayers(parsedCharacterLayers, source.id.toString()) else parsedCharacterLayers
                // Gemini can repeat zIndex values across body-part layers. Preserve its
                // requested depth order, then canonicalize to unique stable indices.
                val characterLayers = normalizeCharacterLayerDepth(completedCharacterLayers)
                val parsedEnvironmentLayers = layers(design.optJSONArray("environmentLayers") ?: JSONArray(), source.id.toString(), "environment", allowPartialAnimation, onDiagnostic)
                val environmentLayers = if (parsedEnvironmentLayers.isEmpty() && allowPartialAnimation) {
                    onDiagnostic("[MISSING][WARNING] Scene ${source.id}: environment layers are missing; a neutral preview background will be substituted.")
                    listOf(previewLayer("BACKGROUND", "environment", source.id.toString(), 0))
                } else {
                    if (parsedEnvironmentLayers.isEmpty()) {
                        onDiagnostic("[MISSING][ERROR] Scene ${source.id}: environment layers are missing; generation cannot continue and no fallback background will be generated.")
                    }
                    parsedEnvironmentLayers
                }
                val props = layers(design.optJSONArray("props") ?: JSONArray(), source.id.toString(), "prop", allowPartialAnimation, onDiagnostic)
                if (props.isEmpty()) onDiagnostic("[INFO][OPTIONAL] Scene ${source.id}: no prop layers were declared; no prop overlay is required by the supplied visual design.")
                val parsedTracks = tracks(design.optJSONArray("actionTracks") ?: JSONArray(), duration, allowPartialAnimation, source.id.toString(), onDiagnostic)
                val availableLayerAssetIds = (characterLayers + environmentLayers + props).map { it.assetId }.toSet()
                val layerTracks = layerTracks(
                    design.optJSONArray("layerTracks") ?: JSONArray(),
                    duration,
                    availableLayerAssetIds,
                    onDiagnostic
                )
                val parsedContacts = contacts(
                    design.optJSONArray("contacts") ?: JSONArray(),
                    duration,
                    source.id.toString(),
                    onDiagnostic
                )
                val contacts = if (allowPartialAnimation) parsedContacts.filter { contact ->
                    characterLayers.any { it.layerName.equals(contact.characterJoint.name, ignoreCase = true) } &&
                        props.any { it.assetId == contact.objectAssetId }
                }.also { kept ->
                    val skipped = parsedContacts.size - kept.size
                    if (skipped > 0) onDiagnostic("[SKIPPED][WARNING] Scene ${source.id}: skipped ${skipped} object-contact records because the referenced joint layer or prop is missing.")
                } else parsedContacts
                val jointsArray = design.optJSONArray("joints") ?: JSONArray()
                val declaredJoints = if (allowPartialAnimation) {
                    runCatching { enumList(jointsArray) }.getOrElse {
                        onDiagnostic("[INVALID][WARNING] Scene ${source.id}: unsupported or invalid rig-joint list; using the supported joint skeleton. Reason: ${it.message ?: it.javaClass.simpleName}")
                        JointName.entries
                    }
                } else enumList(jointsArray)
                require(allowPartialAnimation || declaredJoints.size == jointsArray.length()) {
                    "Scene ${source.id} contains duplicate rig joints."
                }
                // Keep Gemini's explicit motion, then fill only missing, non-moving
                // skeleton joints with neutral tracks. This preserves hierarchy without
                // forcing the model to invent 22 separate animations per scene.
                val normalizedParsedTracks = normalizeTrackHierarchy(
                    parsedTracks,
                    source.id.toString(),
                    onDiagnostic
                ).let { normalized ->
                    if (allowPartialAnimation) normalized.distinctBy { it.joint } else normalized
                }
                val tracksByJointInput = normalizedParsedTracks.associateBy { it.joint }
                require(tracksByJointInput.size == normalizedParsedTracks.size) {
                    "Scene ${source.id} has more than one action track for the same joint."
                }
                val visibleCharacterJoints = characterLayers.mapNotNull { layer ->
                    runCatching {
                        enumValue<JointName>(layer.layerName.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_'))
                    }.getOrNull()
                }.toSet()
                val missingVisibleTracks = visibleCharacterJoints - tracksByJointInput.keys
                if (missingVisibleTracks.isNotEmpty()) {
                    onDiagnostic(
                        "[MISSING][WARNING] Scene ${source.id}: visible character joints have no authored action tracks: ${missingVisibleTracks.map { it.name }.sorted().joinToString()}; these joints will remain in neutral pose while available scene content continues rendering."
                    )
                }
                val neutralTimes = listOf(0L, duration / 2L, duration).distinct()
                val tracks = JointName.entries.map { joint ->
                    tracksByJointInput[joint] ?: if (allowPartialAnimation) {
                        previewFallbackTrack(joint, duration)
                    } else {
                        JointTrackPlan(
                            trackId = "auto-neutral-${joint.name.lowercase()}",
                            joint = joint,
                            parent = joint.expectedParent,
                            keyframes = neutralTimes.map { time ->
                                JointKeyframePlan(
                                    timeMs = time,
                                    position = NormalizedPoint(0f, 0f),
                                    rotationDegrees = 0f
                                )
                            }
                        )
                    }
                }
                val joints = JointName.entries
                val assetIds = (characterLayers + environmentLayers + props).map { it.assetId }.toSet()
                require(tracks.all { it.joint in joints && (it.parent == null || it.parent in joints) }) {
                    "Scene ${source.id} has a track referencing a joint absent from its character rig."
                }
                val characterLayerJoints = characterLayers.mapNotNull { layer ->
                    runCatching {
                        enumValue<JointName>(
                            layer.layerName.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_')
                        )
                    }.getOrNull()
                }.toSet()
                val missingHandLayers = setOf(JointName.LEFT_HAND, JointName.RIGHT_HAND) - characterLayerJoints
                if (missingHandLayers.isNotEmpty()) {
                    onDiagnostic(
                        "[MISSING][WARNING] Scene ${source.id}: optional hand layers are unavailable: ${missingHandLayers.map { it.name }.sorted().joinToString()}; remaining character layers will render."
                    )
                }
                val validContacts = contacts.filter { contact ->
                    contact.characterJoint in joints &&
                        contact.characterJoint in characterLayerJoints &&
                        tracks.any { it.joint == contact.characterJoint } &&
                        props.any { prop -> prop.assetId == contact.objectAssetId }
                }
                val skippedContacts = contacts.size - validContacts.size
                if (skippedContacts > 0) {
                    onDiagnostic(
                        "[SKIPPED][WARNING] Scene ${source.id}: skipped ${skippedContacts} object-contact records because a referenced joint layer, track, or prop is unavailable."
                    )
                }
                val contactErrors = validateContactSemantics(validContacts)
                require(contactErrors.isEmpty()) {
                    "Scene ${source.id} has invalid object contacts: ${contactErrors.distinct().joinToString("; ")}"
                }
                require(tracks.map { it.trackId }.distinct().size == tracks.size) {
                    "Scene ${source.id} has duplicate action track IDs."
                }
                require(tracks.map { it.joint }.distinct().size == tracks.size) {
                    "Scene ${source.id} has more than one action track for the same joint."
                }
                val tracksByJoint = tracks.associateBy { it.joint }
                require(tracksByJoint[JointName.ROOT]?.parent == null) {
                    "Scene ${source.id} must have a ROOT animation track with no parent."
                }
                require(tracks.all { it.trackId.isNotBlank() }) {
                    "Scene ${source.id} contains an action track with an empty ID."
                }
                require(tracks.all { track ->
                    track.parent == track.joint.expectedParent &&
                        (track.parent == null || tracksByJoint.containsKey(track.parent))
                }) {
                    "Scene ${source.id} has an incomplete or incorrect parent-child joint hierarchy."
                }
                tracks.forEach { track ->
                    val visited = mutableSetOf(track.joint)
                    var parent = track.parent
                    while (parent != null) {
                        require(visited.add(parent)) {
                            "Scene ${source.id} has a cyclic joint hierarchy at ${track.joint}."
                        }
                        parent = tracksByJoint[parent]?.parent
                    }
                }
                characterLayers.forEach { layer ->
                    val joint = runCatching {
                        enumValue<JointName>(
                            layer.layerName.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_')
                        )
                    }.getOrElse {
                        throw IllegalArgumentException(
                            "Scene ${source.id} character layer '${layer.layerName}' must map to a supported JointName."
                        )
                    }
                    require(joint in joints && tracksByJoint.containsKey(joint)) {
                        "Scene ${source.id} character layer ${layer.layerName} has no matching rig joint and action track."
                    }
                }
                require(assetIds.size == characterLayers.size + environmentLayers.size + props.size) {
                    "Scene ${source.id} has duplicate vector asset IDs."
                }
                val camera = runCatching {
                    camera(design.getJSONObject("camera"), duration)
                }.getOrElse {
                    if (allowPartialAnimation) {
                        onDiagnostic("[MISSING][WARNING] Scene ${source.id}: camera track is missing or invalid; static preview framing will be used. Reason: ${it.message ?: it.javaClass.simpleName}")
                        previewCamera(duration)
                    } else {
                        onDiagnostic("[MISSING][ERROR] Scene ${source.id}: camera track is missing or invalid; generation cannot continue. Reason: ${it.message ?: it.javaClass.simpleName}")
                        throw it
                    }
                }
                val parsedCues = runCatching {
                    narrationCues(design.optJSONArray("narrationCues") ?: JSONArray(), duration)
                }.getOrElse {
                    if (allowPartialAnimation) {
                        onDiagnostic("[INVALID][WARNING] Scene ${source.id}: invalid narration cues were skipped. Reason: ${it.message ?: it.javaClass.simpleName}")
                        emptyList()
                    } else throw it
                }
                val trackIds = tracks.map { it.trackId }.toSet()
                // Gemini sometimes emits blank cue text or references action-track IDs
                // that it did not actually return. In preview mode, keep valid cue text
                // and discard only unknown optional links; strict imports still reject them.
                val cues = if (allowPartialAnimation) {
                    sanitizePreviewNarrationCues(parsedCues, trackIds)
                } else {
                    val (aligned, repaired) = alignNarrationCuesToSource(
                        source.narration, duration, parsedCues, tracks
                    )
                    if (repaired) {
                        onDiagnostic("[REPAIRED][WARNING] Scene ${source.id}: narration cue text/order was replaced with the exact source narration; only authored moving tracks remain linked.")
                    }
                    aligned
                }
                require(cues.all { cue ->
                    cue.text.isNotBlank() && cue.relatedActionTrackIds.all { it in trackIds }
                }) {
                    "Scene ${source.id} has a narration cue with empty text or an unknown action track."
                }
                StorySpecific2DAssetGenerator.SceneBrief(
                    sceneId = source.id.toString(),
                    durationMs = duration,
                    narration = source.narration,
                    characterId = design.optString("characterId").takeIf { it.isNotBlank() }
                        ?: if (allowPartialAnimation) "preview-character-${storyId.hashCode()}" else throw IllegalArgumentException("Scene ${source.id} is missing characterId."),
                    characterLayers = characterLayers,
                    environmentLayers = environmentLayers,
                    props = props,
                    joints = joints,
                    actionTracks = tracks,
                    contacts = contacts,
                    camera = camera,
                    narrationCues = cues,
                    layerTracks = layerTracks
                )
            }
            val consistentBriefs = if (!allowPartialAnimation) {
                normalizeRecurringCharacterPalettes(briefs, onDiagnostic)
            } else briefs
            return assetGenerator.prepare(
                StorySpecific2DAssetGenerator.StoryBrief(storyId = storyId, scenes = consistentBriefs),
                outputDirectory
            )
        } catch (error: Exception) {
            onDiagnostic("[ERROR][INVALID] Visual-design import failed: ${error.message ?: error.javaClass.simpleName}")
            if (error is IOException) throw error
            throw IOException("Gemini visual design could not be converted into a complete 2D animation package: ${error.message}", error)
        }
    }


    /**
     * Scenes are generated independently, so compare the actual SVG fill palette
     * for recurring character IDs before writing the package. A scene may omit a
     * color when a detail is occluded, but it may not introduce a new identity
     * color for the same character.
     */
    /**
     * Independently generated scenes can drift slightly in SVG colors even when
     * they refer to the same recurring character. Preserve the first appearance
     * as the identity palette and normalize later segment SVGs to it instead of
     * aborting an otherwise renderable story.
     */
    internal fun normalizeRecurringCharacterPalettes(
        scenes: List<StorySpecific2DAssetGenerator.SceneBrief>,
        onDiagnostic: (String) -> Unit = {}
    ): List<StorySpecific2DAssetGenerator.SceneBrief> {
        val referenceLayers = scenes.groupBy { it.characterId }.mapValues { (_, group) ->
            group.first().characterLayers.associateBy { it.layerName }
        }
        return scenes.map { scene ->
            val references = referenceLayers[scene.characterId].orEmpty()
            val normalizedLayers = scene.characterLayers.map { layer ->
                val reference = references[layer.layerName] ?: return@map layer
                val normalizedSvg = normalizeSvgPalette(layer.svgDocument, reference.svgDocument)
                if (normalizedSvg != layer.svgDocument) {
                    onDiagnostic("[REPAIRED][WARNING] Recurring character ${scene.characterId} scene ${scene.sceneId}: normalized ${layer.layerName} SVG colors to the first appearance palette.")
                    layer.copy(svgDocument = normalizedSvg)
                } else layer
            }
            scene.copy(characterLayers = normalizedLayers)
        }
    }

    private fun normalizeSvgPalette(svg: String, referenceSvg: String): String {
        fun colors(source: String, attribute: String): List<String> =
            Regex("""(?i)\\b$attribute\\s*=\\s*["']([^"']+)["']""")
                .findAll(source)
                .map { it.groupValues[1].trim() }
                .filter { value ->
                    value.isNotBlank() && !value.equals("none", true) &&
                        !value.equals("currentColor", true) && !value.startsWith("url(", true)
                }
                .distinctBy { it.lowercase() }
                .toList()

        var result = svg
        listOf("fill", "stroke").forEach { attribute ->
            val referenceColors = colors(referenceSvg, attribute)
            if (referenceColors.isEmpty()) return@forEach
            val currentColors = colors(result, attribute)
            if (currentColors.all { current -> referenceColors.any { it.equals(current, true) } }) return@forEach
            val replacements = currentColors.mapIndexed { index, current ->
                current to referenceColors[index.coerceAtMost(referenceColors.lastIndex)]
            }.toMap()
            replacements.forEach { (current, canonical) ->
                result = Regex("""(?i)(\\b$attribute\\s*=\\s*["'])${Regex.escape(current)}(["'])""")
                    .replace(result) { match -> match.groupValues[1] + canonical + match.groupValues[2] }
            }
        }
        return result
    }

    private fun svgFillColors(svg: String): Set<String> =
        Regex("""(?i)\\bfill\\s*=\\s*["']([^"']+)["']""")
            .findAll(svg).map { it.groupValues[1].trim().lowercase() }
            .filter { it.isNotBlank() && it != "none" && it != "currentcolor" && !it.startsWith("url(") }
            .toSet()

    internal fun layers(
        array: JSONArray,
        sceneId: String,
        category: String,
        allowPartialAnimation: Boolean,
        onDiagnostic: (String) -> Unit = {}
    ): List<StorySpecific2DAssetGenerator.VectorLayerSpec> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index)
            if (item == null) {
                onDiagnostic("[INVALID][${if (allowPartialAnimation) "WARNING" else "ERROR"}] Scene $sceneId $category layer $index is not a JSON object.")
                require(allowPartialAnimation) { "Scene $sceneId $category layer $index is not a JSON object." }
                return@mapNotNull null
            }
            val layerName = item.optString("layerName").trim()
            if (layerName.isBlank()) {
                val optionalLayer = category != "character"
                val severity = if (allowPartialAnimation || optionalLayer) "WARNING" else "ERROR"
                onDiagnostic("[MISSING][$severity] Scene $sceneId $category layer $index has no layerName and was skipped.")
                // Props and environment decorations are optional. Missing identity
                // metadata makes an item unusable, but must not abort the whole scene.
                require(allowPartialAnimation || optionalLayer) {
                    "Scene $sceneId $category layer $index is missing layerName."
                }
                return@mapNotNull null
            }
            // Gemini occasionally omits assetId even when the SVG layer is complete.
            // Supply a deterministic, scene-scoped ID; never invent or alter the SVG.
            val suppliedAssetId = item.optString("assetId").trim()
            val safeLayerName = layerName.lowercase()
                .replace(Regex("[^a-z0-9]+"), "-")
                .trim('-')
                .ifBlank { "layer" }
            val assetId = suppliedAssetId.ifBlank {
                onDiagnostic("[MISSING][INFO] Scene $sceneId $category layer '$layerName' has no assetId; assigned a deterministic scene-local ID.")
                "scene-$sceneId-$category-$index-$safeLayerName"
            }
            val svg = item.optString("svg")
            val safeSvgValid = runCatching { SafeInlineSvgValidator.isSafe(svg) }.getOrDefault(false)
            val stickFigureValid = category != "character" ||
                runCatching { SafeInlineSvgValidator.isStickFigureLayer(svg, layerName) }.getOrDefault(false)
            val safeSvg = if (safeSvgValid && stickFigureValid) svg else {
                val reason = if (!safeSvgValid) "SVG failed safety validation" else "character SVG is not one simple stick-figure segment"
                onDiagnostic("[INVALID][${if (allowPartialAnimation) "WARNING" else "ERROR"}] Scene $sceneId $category layer '$layerName' was rejected: $reason.")
                require(allowPartialAnimation) {
                    if (!safeSvgValid) {
                        "Scene $sceneId $category layer '$layerName' contains invalid SVG."
                    } else {
                        "Scene $sceneId character layer '$layerName' must contain exactly one simple stick-figure segment."
                    }
                }
                onDiagnostic("[SKIPPED][WARNING] Scene $sceneId $category layer '$layerName' SVG was skipped and replaced with a neutral preview placeholder.")
                previewPlaceholderSvg(layerName, category)
            }
            // Derive character pivots from the SVG's actual proximal geometry.
            // Gemini's supplied pivot can be inaccurate, and a missing pivot must
            // never silently rotate a limb around the canvas centre.
            val suppliedPivot = runCatching {
                point(item.getJSONObject("pivot"), "layer pivot")
            }.getOrNull()
            val geometryPivot = if (category == "character") {
                deriveStickFigurePivot(safeSvg, layerName)
            } else null
            val pivot = geometryPivot ?: suppliedPivot ?: run {
                onDiagnostic("[MISSING][${if (allowPartialAnimation) "WARNING" else "ERROR"}] Scene $sceneId $category layer '$layerName' has no usable attachment pivot.")
                require(allowPartialAnimation) {
                    "Scene $sceneId $category layer '$layerName' has no usable attachment pivot."
                }
                onDiagnostic("[SKIPPED][WARNING] Scene $sceneId $category layer '$layerName' geometry pivot could not be derived; preview centre pivot was substituted.")
                NormalizedPoint(0.5f, 0.5f)
            }
            val suppliedContactAnchor = item.optJSONObject("contactAnchor")?.let {
                point(it, "layer contactAnchor")
            }
            // Hand and foot interaction targets are at the distal end of their
            // stick segments (fingertips / toe), not at the proximal wrist/ankle
            // pivot used to rotate the segment.
            val contactAnchor = suppliedContactAnchor ?: if (category == "character") {
                deriveStickFigureContactAnchor(safeSvg, layerName)
            } else null
            StorySpecific2DAssetGenerator.VectorLayerSpec(
                assetId = assetId,
                layerName = layerName,
                zIndex = item.optInt("zIndex", index),
                pivot = pivot,
                svgDocument = safeSvg,
                contactAnchor = contactAnchor
            )
        }



    /**
     * Reads the proximal attachment from the one-piece SVG geometry. The renderer
     * rotates each limb around this point, so a centre-of-canvas/default pivot would
     * make independent limbs swing like spokes instead of remaining connected.
     *
     * Coordinates are normalized against the SVG viewBox because renderToCanvas
     * maps that viewBox onto the complete scene canvas.
     */
    internal fun deriveStickFigurePivot(svg: String, layerName: String): NormalizedPoint? {
        val viewBox = Regex(
            """(?i)\bviewBox\s*=\s*["']\s*([-+0-9.eE]+)[,\s]+([-+0-9.eE]+)[,\s]+([-+0-9.eE]+)[,\s]+([-+0-9.eE]+)"""
        ).find(svg)?.groupValues?.drop(1)?.mapNotNull { it.toFloatOrNull() }
            ?: return null
        if (viewBox.size != 4) return null
        val (minX, minY, width, height) = viewBox
        if (!minX.isFinite() || !minY.isFinite() || !width.isFinite() ||
            !height.isFinite() || width <= 0f || height <= 0f
        ) return null

        fun attribute(name: String): Float? =
            Regex("""(?i)\b$name\s*=\s*["']\s*([-+0-9.eE]+)""")
                .find(svg)?.groupValues?.getOrNull(1)?.toFloatOrNull()

        val normalizedName = layerName.uppercase()
        val coordinates = if (normalizedName == "HEAD") {
            val cx = attribute("cx") ?: return null
            val cy = attribute("cy") ?: return null
            val radius = attribute("r") ?: attribute("ry") ?: return null
            require(radius > 0f) { "HEAD circle must have a positive radius." }
            // The neck attaches at the bottom edge of the head, not its centre.
            cx to (cy + radius)
        } else if (normalizedName == "LEFT_HAND" || normalizedName == "RIGHT_HAND") {
            // A dot/mitten hand rotates around its centre; line hands use x1/y1.
            val hasHandShape = Regex("""(?is)<(?:circle|ellipse)\b""").containsMatchIn(svg)
            if (hasHandShape) {
                (attribute("cx") ?: return null) to (attribute("cy") ?: return null)
            } else {
                (attribute("x1") ?: return null) to (attribute("y1") ?: return null)
            }
        } else {
            val torsoAttachmentUsesDistalEndpoint = normalizedName in setOf(
                "NECK", "CHEST", "SPINE", "PELVIS"
            )
            val lineStart = if (torsoAttachmentUsesDistalEndpoint) {
                attribute("x2")?.let { x -> attribute("y2")?.let { y -> x to y } }
            } else {
                attribute("x1")?.let { x -> attribute("y1")?.let { y -> x to y } }
            }
            lineStart ?: run {
                val path = Regex("""(?is)<path\b[^>]*\bd\s*=\s*["']([^"']+)["']""")
                    .find(svg)?.groupValues?.getOrNull(1) ?: return null
                val pairPattern = Regex(
                    """([-+]?(?:\d*\.)?\d+(?:[eE][-+]?\d+)?)\s*[,\s]+([-+]?(?:\d*\.)?\d+(?:[eE][-+]?\d+)?)"""
                )
                val pairs = pairPattern.findAll(path).toList()
                val selected = (if (torsoAttachmentUsesDistalEndpoint) pairs.lastOrNull() else pairs.firstOrNull())
                    ?: return null
                val x = selected.groupValues[1].toFloatOrNull() ?: return null
                val y = selected.groupValues[2].toFloatOrNull() ?: return null
                x to y
            }
        }
        val x = (coordinates.first - minX) / width
        val y = (coordinates.second - minY) / height
        if (!x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f) return null
        return NormalizedPoint(x, y)
    }

    /**
     * Returns the distal interaction point for a hand or foot segment. The
     * rotation pivot remains proximal; this separate anchor is where a prop or
     * platform should meet the visible fingertip/toe.
     */
    internal fun deriveStickFigureContactAnchor(svg: String, layerName: String): NormalizedPoint? {
        val normalizedName = layerName.uppercase()
        if (normalizedName !in setOf(
                "LEFT_HAND", "RIGHT_HAND", "LEFT_FOOT", "RIGHT_FOOT"
            )
        ) return null
        val viewBox = Regex(
            """(?i)\bviewBox\s*=\s*["']\s*([-+0-9.eE]+)[,\s]+([-+0-9.eE]+)[,\s]+([-+0-9.eE]+)[,\s]+([-+0-9.eE]+)"""
        ).find(svg)?.groupValues?.drop(1)?.mapNotNull { it.toFloatOrNull() }
            ?: return null
        if (viewBox.size != 4) return null
        val (minX, minY, width, height) = viewBox
        if (!minX.isFinite() || !minY.isFinite() || !width.isFinite() ||
            !height.isFinite() || width <= 0f || height <= 0f
        ) return null

        fun attribute(name: String): Float? =
            Regex("""(?i)\b$name\s*=\s*["']\s*([-+0-9.eE]+)""")
                .find(svg)?.groupValues?.getOrNull(1)?.toFloatOrNull()

        val handCenter = if (normalizedName == "LEFT_HAND" || normalizedName == "RIGHT_HAND") {
            val hasHandShape = Regex("""(?is)<(?:circle|ellipse)\b""").containsMatchIn(svg)
            if (hasHandShape) {
                attribute("cx")?.let { x -> attribute("cy")?.let { y -> x to y } }
            } else null
        } else null
        val endpoint = handCenter ?: attribute("x2")?.let { x ->
            attribute("y2")?.let { y -> x to y }
        } ?: run {
            val path = Regex("""(?is)<path\b[^>]*\bd\s*=\s*["']([^"']+)["']""")
                .find(svg)?.groupValues?.getOrNull(1) ?: return null
            val pairPattern = Regex(
                """([-+]?(?:\d*\.)?\d+(?:[eE][-+]?\d+)?)\s*[ ,]+([-+]?(?:\d*\.)?\d+(?:[eE][-+]?\d+)?)"""
            )
            val last = pairPattern.findAll(path).lastOrNull() ?: return null
            val x = last.groupValues[1].toFloatOrNull() ?: return null
            val y = last.groupValues[2].toFloatOrNull() ?: return null
            x to y
        }
        val x = (endpoint.first - minX) / width
        val y = (endpoint.second - minY) / height
        if (!x.isFinite() || !y.isFinite() || x !in 0f..1f || y !in 0f..1f) return null
        return NormalizedPoint(x, y)
    }

    internal fun previewFallbackTrack(joint: JointName, duration: Long): JointTrackPlan {
        // Missing model-authored tracks must never create inferred or generic motion.
        // Keep the joint at rest; only explicit narration-grounded tracks may animate it.
        val times = listOf(0L, duration / 2L, duration).distinct()
        return JointTrackPlan(
            trackId = "preview-neutral-${joint.name.lowercase()}",
            joint = joint,
            parent = joint.expectedParent,
            keyframes = times.map { time ->
                JointKeyframePlan(
                    timeMs = time,
                    position = NormalizedPoint(0f, 0f),
                    rotationDegrees = 0f
                )
            }
        )
    }

    /**
     * JointName defines the one supported anatomical skeleton. Treat model-supplied
     * parent links as advisory and canonicalize them before building the rig, so a
     * single malformed parent value cannot abort an otherwise usable scene.
     */
    internal fun normalizeTrackHierarchy(
        tracks: List<JointTrackPlan>,
        sceneId: String,
        onDiagnostic: (String) -> Unit = {}
    ): List<JointTrackPlan> {
        val corrected = tracks.count { it.parent != it.joint.expectedParent }
        if (corrected > 0) {
            onDiagnostic("[REPAIRED][WARNING] Scene $sceneId: corrected $corrected action-track parent link(s) to the canonical 2D skeleton hierarchy.")
        }
        return tracks.map { track ->
            track.copy(parent = track.joint.expectedParent)
        }
    }

    internal fun normalizeCharacterLayerDepth(
        layers: List<StorySpecific2DAssetGenerator.VectorLayerSpec>
    ): List<StorySpecific2DAssetGenerator.VectorLayerSpec> =
        layers.sortedBy { it.zIndex }
            .mapIndexed { layerIndex, layer -> layer.copy(zIndex = layerIndex) }

    internal fun completePreviewCharacterLayers(
        supplied: List<StorySpecific2DAssetGenerator.VectorLayerSpec>,
        sceneId: String
    ): List<StorySpecific2DAssetGenerator.VectorLayerSpec> {
        val supported = supplied.filter { layer ->
            runCatching {
                enumValue<JointName>(
                    layer.layerName.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_')
                )
            }.isSuccess
        }.distinctBy { it.layerName.uppercase() }
        val present = supported.mapNotNull { layer ->
            runCatching {
                enumValue<JointName>(
                    layer.layerName.uppercase().replace(Regex("[^A-Z0-9]+"), "_").trim('_')
                )
            }.getOrNull()
        }.toSet()
        val missing = JointName.entries.filterNot { it in present }
        return supported + missing.mapIndexed { index, joint ->
            previewLayer(joint.name, "character", sceneId, supported.size + index)
        }
    }

    private fun previewLayer(
        layerName: String,
        category: String,
        sceneId: String,
        index: Int
    ): StorySpecific2DAssetGenerator.VectorLayerSpec {
        val svg = previewPlaceholderSvg(layerName, category)
        val pivot = if (category == "character") {
            deriveStickFigurePivot(svg, layerName) ?: NormalizedPoint(0.5f, 0.5f)
        } else {
            NormalizedPoint(0.5f, 0.5f)
        }
        return StorySpecific2DAssetGenerator.VectorLayerSpec(
            assetId = "preview-scene-$sceneId-$category-${layerName.lowercase()}",
            layerName = layerName,
            zIndex = index,
            pivot = pivot,
            svgDocument = svg
        )
    }

    private fun previewCamera(duration: Long) = CameraTrackPlan(
        listOf(
            CameraKeyframePlan(0L, NormalizedPoint(0.5f, 0.5f), 1f),
            CameraKeyframePlan(duration, NormalizedPoint(0.5f, 0.5f), 1f)
        )
    )

    /**
     * Explicit preview-only geometry keeps a scene renderable when one SVG is
     * malformed. It is intentionally a neutral placeholder, not claimed as the
     * missing artwork; the layer name and rig mapping remain intact for diagnosis.
     */
    internal fun previewPlaceholderSvg(layerName: String, category: String): String {
        val normalized = layerName.uppercase()
        val geometry = when {
            category == "environment" ->
                """<rect x="40" y="40" width="640" height="1200" fill="#eeeeee" stroke="#555555" stroke-width="8"/>"""
            category == "prop" ->
                """<rect x="260" y="520" width="200" height="200" fill="#dddddd" stroke="#333333" stroke-width="8"/>"""
            normalized == "HEAD" ->
                """<circle cx="360" cy="315" r="45" fill="#eeeeee" stroke="#222222" stroke-width="12"/>"""
            else -> {
                val (x1, y1, x2, y2) = when (normalized) {
                    "NECK" -> listOf(360, 360, 360, 410)
                    "CHEST" -> listOf(360, 410, 360, 500)
                    "SPINE" -> listOf(360, 500, 360, 575)
                    "PELVIS" -> listOf(360, 575, 360, 635)
                    "ROOT" -> listOf(360, 635, 360, 650)
                    "LEFT_SHOULDER" -> listOf(360, 430, 310, 455)
                    "LEFT_ELBOW" -> listOf(310, 455, 270, 525)
                    "LEFT_WRIST" -> listOf(270, 525, 235, 590)
                    "LEFT_HAND" -> listOf(235, 590, 225, 610)
                    "RIGHT_SHOULDER" -> listOf(360, 430, 410, 455)
                    "RIGHT_ELBOW" -> listOf(410, 455, 450, 525)
                    "RIGHT_WRIST" -> listOf(450, 525, 485, 590)
                    "RIGHT_HAND" -> listOf(485, 590, 495, 610)
                    "LEFT_HIP" -> listOf(360, 610, 325, 680)
                    "LEFT_KNEE" -> listOf(325, 680, 305, 770)
                    "LEFT_ANKLE" -> listOf(305, 770, 295, 850)
                    "LEFT_FOOT" -> listOf(295, 850, 255, 865)
                    "RIGHT_HIP" -> listOf(360, 610, 395, 680)
                    "RIGHT_KNEE" -> listOf(395, 680, 415, 770)
                    "RIGHT_ANKLE" -> listOf(415, 770, 425, 850)
                    "RIGHT_FOOT" -> listOf(425, 850, 465, 865)
                    else -> listOf(360, 410, 360, 500)
                }
                """<line x1="$x1" y1="$y1" x2="$x2" y2="$y2" stroke="#222222" stroke-width="12" stroke-linecap="round" fill="none"/>"""
            }
        }
        return """<svg xmlns="http://www.w3.org/2000/svg" version="1.1" viewBox="0 0 720 1280" width="720" height="1280">$geometry</svg>"""
    }

    /**
     * Gemini occasionally omits timeMs on one or more ordered keyframes. Preserve
     * supplied timestamps and interpolate only missing timestamps between the
     * nearest known anchors (scene start/end anchor missing endpoints). This does
     * not add or alter authored poses; it only restores their timeline positions.
     */
    internal fun resolveKeyframeTimes(
        frames: JSONArray,
        duration: Long,
        context: String
    ): List<Long> {
        require(frames.length() >= 2) { "$context needs at least two keyframes." }
        require(duration >= frames.length() - 1L) { "$context has too many keyframes for its duration." }
        val times = MutableList<Long?>(frames.length()) { index ->
            val frame = frames.optJSONObject(index)
                ?: throw IllegalArgumentException("$context keyframe $index is not a JSON object.")
            if (!frame.has("timeMs") || frame.isNull("timeMs")) null
            else frame.optLong("timeMs", Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }
                ?: throw IllegalArgumentException("$context keyframe $index has an invalid timeMs value.")
        }
        if (times.first() == null) times[0] = 0L
        if (times.last() == null) times[times.lastIndex] = duration
        val anchors = times.indices.filter { times[it] != null }
        anchors.zipWithNext().forEach { (left, right) ->
            val start = times[left]!!
            val end = times[right]!!
            require(end > start) { "$context keyframe timestamps must be strictly increasing." }
            val missingCount = right - left - 1
            require(end - start > missingCount) {
                "$context has insufficient time between keyframes $left and $right to interpolate missing timeMs values."
            }
            for (index in (left + 1) until right) {
                times[index] = start + ((end - start) * (index - left)) / (right - left)
            }
        }
        return times.mapIndexed { index, time ->
            time ?: throw IllegalArgumentException("$context keyframe $index is missing timeMs and could not be interpolated.")
        }.also { resolved ->
            require(resolved.all { it in 0L..duration }) { "$context keyframe is outside the scene." }
            require(resolved.zipWithNext().all { (first, second) -> second > first }) {
                "$context keyframe timestamps must be in strictly increasing time order."
            }
        }
    }

    internal fun tracks(
        array: JSONArray,
        duration: Long,
        allowPartialAnimation: Boolean,
        sceneId: String = "unknown",
        onDiagnostic: (String) -> Unit = {}
    ): List<JointTrackPlan> =
        (0 until array.length()).mapNotNull { index ->
            runCatching {
            val item = array.getJSONObject(index)
            val trackId = item.optString("trackId").trim().ifBlank { "action-track-$index" }
            val rawJoint = item.optString("joint").trim()
            // A missing joint name is a common malformed-model response. Never let
            // JSONObject.getString throw the vague "No value for joint" exception.
            // Recover only when the track ID itself is an exact supported joint name.
            val inferredJoint = trackId.uppercase().takeIf { candidate ->
                JointName.entries.any { it.name == candidate }
            }
            val jointName = rawJoint.ifBlank { inferredJoint.orEmpty() }
            require(jointName.isNotBlank()) {
                "Action track '$trackId' is missing its required joint field. Set joint to an exact supported JointName (for example HEAD, LEFT_ELBOW, or ROOT)."
            }
            val joint = enumValue<JointName>(jointName)
            val frames = item.optJSONArray("keyframes")
                ?: throw IllegalArgumentException("Action track '$trackId' ($joint) is missing its keyframes array.")
            require(frames.length() >= 3) { "Action track $trackId ($joint) needs start, action/contact, and end keyframes." }
            val frameTimes = resolveKeyframeTimes(frames, duration, "Action track '$trackId' ($joint)")
            val parsedFrames = (0 until frames.length()).map { frameIndex ->
                val frame = frames.getJSONObject(frameIndex)
                val time = frameTimes[frameIndex]
                val rotation = frame.getDouble("rotationDegrees").toFloat()
                val scaleX = frame.optDouble("scaleX", 1.0).toFloat()
                val scaleY = frame.optDouble("scaleY", 1.0).toFloat()
                require(rotation.isFinite() && scaleX.isFinite() && scaleY.isFinite() &&
                    scaleX in 0.05f..10f && scaleY in 0.05f..10f
                ) { "Action track ${item.optString("trackId")} contains an invalid rotation or scale." }
                JointKeyframePlan(
                    timeMs = time,
                    // ROOT is an absolute canvas point (0..1). Child joints are
                    // local offsets from their rest pose and may be negative.
                    position = if (joint == JointName.ROOT) {
                        point(frame.getJSONObject("position"), "ROOT track keyframe " + frameIndex)
                    } else {
                        localOffset(frame.getJSONObject("position"), item.optString("trackId"), joint, frameIndex)
                    },
                    rotationDegrees = rotation,
                    scaleX = scaleX,
                    scaleY = scaleY
                )
            }
            require(parsedFrames.zipWithNext().all { (first, second) -> second.timeMs > first.timeMs }) {
                "Action keyframes must be in strictly increasing time order."
            }
            JointTrackPlan(
                trackId = trackId,
                joint = joint,
                parent = item.optString("parent").takeIf { it.isNotBlank() && it != "null" }?.let { enumValue<JointName>(it) },
                keyframes = parsedFrames
            )
            }.getOrElse { error ->
                onDiagnostic(
                    "[INVALID][WARNING] Scene $sceneId: action track at index $index was skipped because its keyframes or joint data are invalid; the affected joint(s) will remain neutral and no inferred movement will be added. Reason: ${error.message ?: error.javaClass.simpleName}"
                )
                null
            }
        }

    internal fun layerTracks(
        array: JSONArray,
        duration: Long,
        availableAssetIds: Set<String>,
        onDiagnostic: (String) -> Unit = {}
    ): List<LayerMotionTrackPlan> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index)
            if (item == null) {
                onDiagnostic("[INVALID][WARNING] Optional layer motion track $index is not a JSON object and was skipped.")
                return@mapNotNull null
            }
            val assetId = item.optString("assetId").trim()
            if (assetId.isBlank()) {
                onDiagnostic("[MISSING][WARNING] Optional layer motion track $index has no assetId and was skipped; no scene layer can be safely associated with it.")
                return@mapNotNull null
            }
            if (assetId !in availableAssetIds) {
                onDiagnostic("[INVALID][WARNING] Optional layer motion track $index references unknown assetId '$assetId' and was skipped.")
                return@mapNotNull null
            }
            runCatching {
                val frames = item.optJSONArray("keyframes")
                    ?: throw IllegalArgumentException("keyframes array is missing")
                require(frames.length() >= 3) {
                    "Layer motion track '$assetId' needs at least three keyframes."
                }
                val frameTimes = resolveKeyframeTimes(frames, duration, "Layer motion track '$assetId'")
                val parsedFrames = (0 until frames.length()).map { frameIndex ->
                    val frame = frames.getJSONObject(frameIndex)
                    val time = frameTimes[frameIndex]
                    val rotation = frame.optDouble("rotationDegrees", 0.0).toFloat()
                    val scaleX = frame.optDouble("scaleX", 1.0).toFloat()
                    val scaleY = frame.optDouble("scaleY", 1.0).toFloat()
                    require(rotation.isFinite() && scaleX.isFinite() && scaleY.isFinite() &&
                        scaleX in 0.05f..10f && scaleY in 0.05f..10f
                    ) { "Layer motion track contains invalid rotation or scale values." }
                    JointKeyframePlan(
                        timeMs = time,
                        position = point(frame.getJSONObject("position"), "layer motion keyframe " + frameIndex),
                        rotationDegrees = rotation,
                        scaleX = scaleX,
                        scaleY = scaleY
                    )
                }
                require(parsedFrames.zipWithNext().all { (first, second) -> second.timeMs > first.timeMs }) {
                    "Layer motion keyframes must be in strictly increasing time order."
                }
                LayerMotionTrackPlan(assetId = assetId, keyframes = parsedFrames)
            }.getOrElse { error ->
                onDiagnostic("[INVALID][WARNING] Optional layer motion track for '$assetId' was skipped. Reason: ${error.message ?: error.javaClass.simpleName}")
                null
            }
        }

    internal fun contacts(
        array: JSONArray,
        duration: Long,
        sceneId: String = "unknown",
        onDiagnostic: (String) -> Unit = {}
    ): List<ObjectContactPlan> =
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index)
            if (item == null) {
                onDiagnostic("[INVALID][WARNING] Scene $sceneId: object-contact record $index is not a JSON object and was skipped.")
                return@mapNotNull null
            }
            val requiredFields = listOf("characterJoint", "objectAssetId", "timeMs", "targetPoint", "contactType")
            val missing = requiredFields.filter { !item.has(it) || item.isNull(it) }
            if (missing.isNotEmpty()) {
                onDiagnostic("[MISSING][WARNING] Scene $sceneId: object-contact record $index is missing ${missing.joinToString()} and was skipped.")
                return@mapNotNull null
            }
            runCatching {
                val time = item.getLong("timeMs")
                require(time in 0L..duration) { "Object contact is outside its scene." }
                ObjectContactPlan(
                    characterJoint = enumValue(item.getString("characterJoint")),
                    objectAssetId = item.getString("objectAssetId"),
                    timeMs = time,
                    targetPoint = point(item.getJSONObject("targetPoint"), "object contact targetPoint"),
                    contactType = enumValue(item.getString("contactType"))
                )
            }.getOrElse { error ->
                onDiagnostic("[INVALID][WARNING] Scene $sceneId: object-contact record $index was skipped. Reason: ${error.message ?: error.javaClass.simpleName}")
                null
            }
        }

    private fun camera(item: JSONObject, duration: Long): CameraTrackPlan {
        val frames = item.getJSONArray("keyframes")
        require(frames.length() >= 2) { "Camera needs at least two keyframes." }
        val frameTimes = resolveKeyframeTimes(frames, duration, "Camera track")
        val parsed = (0 until frames.length()).map { index ->
            val frame = frames.getJSONObject(index)
            val time = frameTimes[index]
            val zoom = frame.getDouble("zoom").toFloat()
            val rotation = frame.optDouble("rotationDegrees", 0.0).toFloat()
            require(zoom.isFinite() && zoom in 0.25f..4f && rotation.isFinite()) {
                "Camera zoom or rotation is outside the supported range."
            }
            CameraKeyframePlan(
                timeMs = time,
                center = point(frame.getJSONObject("center"), "camera keyframe " + index + " center"),
                zoom = zoom,
                rotationDegrees = rotation
            )
        }
        require(parsed.zipWithNext().all { (first, second) -> second.timeMs > first.timeMs }) {
            "Camera keyframes must be in strictly increasing time order."
        }
        return CameraTrackPlan(parsed)
    }

    /**
     * Reject contact plans that cannot be performed by the named body part.
     * Hands may touch, hold, push, pull, or release props; feet may only step
     * onto supporting props. A single hand cannot contact two different props
     * at the same instant.
     */
    internal fun validateContactSemantics(contacts: List<ObjectContactPlan>): List<String> {
        val errors = mutableListOf<String>()
        val hands = setOf(JointName.LEFT_HAND, JointName.RIGHT_HAND)
        val feet = setOf(JointName.LEFT_FOOT, JointName.RIGHT_FOOT)

        contacts.forEachIndexed { index, contact ->
            val validJoint = when (contact.contactType) {
                ContactType.STEP_ON -> contact.characterJoint in feet
                ContactType.RELEASE -> contact.characterJoint in hands || contact.characterJoint in feet
                else -> contact.characterJoint in hands
            }
            if (!validJoint) {
                errors += "Contact ${index + 1}: ${contact.contactType} is not valid for ${contact.characterJoint}."
            }
        }

        contacts.groupBy { it.characterJoint to it.objectAssetId }.forEach { (key, events) ->
            val duplicateTimes = events.groupBy { it.timeMs }.filterValues { it.size > 1 }.keys
            if (duplicateTimes.isNotEmpty()) {
                errors += "Contact sequence for ${key.first} and ${key.second} contains duplicate timestamps."
            }
        }
        contacts.groupBy { it.characterJoint to it.objectAssetId }.forEach { (key, events) ->
            var engaged = false
            events.sortedBy { it.timeMs }.forEach { event ->
                when (event.contactType) {
                    ContactType.RELEASE -> {
                        if (!engaged) {
                            errors += "Contact sequence for ${key.first} and ${key.second} releases before contact."
                        }
                        engaged = false
                    }
                    ContactType.STEP_ON, ContactType.TOUCH, ContactType.HOLD,
                    ContactType.PUSH, ContactType.PULL -> engaged = true
                }
            }
        }
        contacts.groupBy { it.characterJoint to it.timeMs }.forEach { (key, events) ->
            if (events.map { it.objectAssetId }.distinct().size > 1) {
                errors += "${key.first} cannot contact multiple props at the same time."
            }
        }
        return errors
    }

    /**
     * Keeps visual action beats anchored to the actual spoken narration.
     * Cue text must be copied verbatim and in the same order; paraphrased or
     * reordered cues can otherwise make a correct animation play at the wrong line.
     */
    internal fun alignNarrationCuesToSource(
        narration: String,
        duration: Long,
        cues: List<NarrationCuePlan>,
        tracks: List<JointTrackPlan>
    ): Pair<List<NarrationCuePlan>, Boolean> {
        val validTrackIds = tracks.map { it.trackId }.toSet()
        val cueReferencesAreValid = cues.all { cue ->
            cue.text.isNotBlank() && cue.relatedActionTrackIds.all { it in validTrackIds }
        }
        if (cueReferencesAreValid && validateNarrationCueAlignment(narration, cues).isEmpty()) {
            return cues to false
        }

        // Narration is the source of truth. If Gemini paraphrases or reorders cue
        // text, replace only the timing labels with one exact source-text cue.
        // Link only tracks that contain authored movement; never create motion.
        val movingTrackIds = tracks.filter { track ->
            track.keyframes.zipWithNext().any { (first, second) ->
                kotlin.math.abs(first.position.x - second.position.x) > 0.0001f ||
                    kotlin.math.abs(first.position.y - second.position.y) > 0.0001f ||
                    kotlin.math.abs(first.rotationDegrees - second.rotationDegrees) > 0.0001f
            }
        }.map { it.trackId }
        return listOf(NarrationCuePlan(0L, duration, narration, movingTrackIds)) to true
    }

    internal fun validateNarrationCueAlignment(
        narration: String,
        cues: List<NarrationCuePlan>
    ): List<String> {
        if (narration.isBlank()) {
            return if (cues.isEmpty()) emptyList() else listOf("Cues exist but the scene narration is blank.")
        }
        if (cues.isEmpty()) return listOf("No narration cues were supplied for a narrated scene.")

        val errors = mutableListOf<String>()
        var narrationCursor = 0
        var previousStartMs = -1L
        cues.forEachIndexed { index, cue ->
            val cueText = cue.text.trim()
            if (cueText.isBlank()) {
                errors += "Cue ${index + 1} has blank text."
            } else {
                val matchIndex = narration.indexOf(cueText, narrationCursor)
                if (matchIndex < 0) {
                    errors += "Cue ${index + 1} is not a verbatim, in-order part of the narration."
                } else {
                    narrationCursor = matchIndex + cueText.length
                }
            }
            if (cue.startMs <= previousStartMs) {
                errors += "Cue start times are not in strictly increasing narration order."
            }
            previousStartMs = cue.startMs
        }
        return errors
    }

    internal fun sanitizePreviewNarrationCues(
        cues: List<NarrationCuePlan>,
        validTrackIds: Set<String>
    ): List<NarrationCuePlan> = cues.mapNotNull { cue ->
        val text = cue.text.trim()
        if (text.isBlank()) null
        else cue.copy(
            text = text,
            relatedActionTrackIds = cue.relatedActionTrackIds
                .filter { it.isNotBlank() && it in validTrackIds }
                .distinct()
        )
    }

    private fun narrationCues(array: JSONArray, duration: Long): List<NarrationCuePlan> =
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val start = item.getLong("startMs")
            val end = item.getLong("endMs")
            require(start >= 0L && end > start && end <= duration) { "Narration cue timing is invalid." }
            val ids = item.optJSONArray("relatedActionTrackIds") ?: JSONArray()
            NarrationCuePlan(
                startMs = start,
                endMs = end,
                text = item.getString("text"),
                relatedActionTrackIds = (0 until ids.length()).map { ids.getString(it) }
            )
        }

    private fun enumList(array: JSONArray): List<JointName> =
        (0 until array.length()).map { enumValue<JointName>(array.getString(it)) }.distinct()

    internal fun localOffset(
        value: JSONObject,
        trackId: String,
        joint: JointName,
        frameIndex: Int = -1
    ): NormalizedPoint = localOffset(
        value.getDouble("x"), value.getDouble("y"), trackId, joint, frameIndex
    )

    /** Numeric overload keeps coordinate conversion independently testable on the JVM. */
    internal fun localOffset(
        rawXValue: Double,
        rawYValue: Double,
        trackId: String,
        joint: JointName,
        frameIndex: Int = -1
    ): NormalizedPoint {
        val rawX = rawXValue.toFloat()
        val rawY = rawYValue.toFloat()
        require(rawX.isFinite() && rawY.isFinite()) {
            "Joint track $trackId ($joint) has non-finite local coordinates at keyframe $frameIndex."
        }
        // Child-joint positions are signed offsets from rest pose, not absolute
        // canvas coordinates. Never clamp negative values to the scene origin.
        val (x, y) = when {
            rawX in -1f..1f && rawY in -1f..1f -> rawX to rawY
            rawX in -100f..100f && rawY in -100f..100f &&
                (kotlin.math.abs(rawX) > 1f || kotlin.math.abs(rawY) > 1f) ->
                (rawX / 100f) to (rawY / 100f)
            rawX in -720f..720f && rawY in -1280f..1280f &&
                (kotlin.math.abs(rawX) > 100f || kotlin.math.abs(rawY) > 100f) ->
                (rawX / 720f) to (rawY / 1280f)
            else -> throw IllegalArgumentException(
                "Joint track $trackId ($joint) has unsupported local offset at keyframe $frameIndex (x=$rawX, y=$rawY); use signed normalized values -1..1."
            )
        }
        require(x in -1f..1f && y in -1f..1f) {
            "Joint track $trackId ($joint) local offset exceeds -1..1 at keyframe $frameIndex (x=$x, y=$y)."
        }
        return NormalizedPoint(x, y)
    }

    private fun point(value: JSONObject, context: String = "2D point"): NormalizedPoint {
        val rawX = value.getDouble("x").toFloat()
        val rawY = value.getDouble("y").toFloat()
        require(rawX.isFinite() && rawY.isFinite()) {
            "$context must contain finite numeric coordinates."
        }

        // Gemini may occasionally return percentages (0..100) or 720x1280
        // canvas coordinates despite the normalized-coordinate instruction.
        // Convert those common formats before validating the animation plan.
        val (x, y) = when {
            rawX in 0f..1f && rawY in 0f..1f -> rawX to rawY
            rawX in 0f..100f && rawY in 0f..100f &&
                (rawX > 1f || rawY > 1f) -> (rawX / 100f) to (rawY / 100f)
            rawX in 0f..720f && rawY in 0f..1280f &&
                (rawX > 1f || rawY > 1f) -> (rawX / 720f) to (rawY / 1280f)
            else -> {
                // Repair only tiny floating-point overshoots; reject genuinely
                // out-of-frame coordinates instead of silently distorting motion.
                require(rawX in -0.02f..1.02f && rawY in -0.02f..1.02f) {
                    "$context is outside supported normalized, percentage, and 720x1280 canvas ranges (x=$rawX, y=$rawY)."
                }
                rawX.coerceIn(0f, 1f) to rawY.coerceIn(0f, 1f)
            }
        }
        return NormalizedPoint(x, y)
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String): T =
        try { enumValueOf<T>(value) } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Unsupported ${T::class.simpleName} value: $value", error)
        }
}
