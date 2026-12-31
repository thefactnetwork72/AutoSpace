package com.myspace.app.media

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/** Strict allow-list validator for the inline SVG subset supported by the story renderer. */
object SafeInlineSvgValidator {
    private const val SVG_NAMESPACE = "http://www.w3.org/2000/svg"

    internal var parserFactory: () -> XmlPullParser = { Xml.newPullParser() }

    private const val MIN_STICK_FIGURE_STROKE_WIDTH = 0.5f
    // Scene SVGs use a 720x1280 canvas. Wider strokes become blobs/wedges
    // when independently rotated as articulated stick-figure segments.
    private const val MAX_STICK_FIGURE_STROKE_WIDTH = 24f
    private const val MAX_HAND_MARK_RADIUS = 18f

    private val allowedElements = setOf("svg", "g", "path", "rect", "circle", "ellipse", "polygon", "line")
    private val allowedAttributes = setOf(
        "xmlns", "version", "viewBox", "width", "height", "preserveAspectRatio",
        "x", "y", "x1", "y1", "x2", "y2", "cx", "cy", "r", "rx", "ry",
        "d", "points", "transform", "id",
        "fill", "fill-opacity", "fill-rule", "stroke", "stroke-width",
        "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-opacity",
        "stroke-dasharray", "stroke-dashoffset", "opacity", "vector-effect"
    )

    fun isSafe(source: String): Boolean = failureReason(source) == null


    /**
     * Stick-figure character layers are deliberately simpler than environment art:
     * one head primitive, or one unfilled stroked limb/body segment. This prevents
     * filled wedges, fan-shaped limbs, and multi-part character artwork from being
     * independently rotated as if they were a single joint segment.
     */
    fun isStickFigureLayer(source: String, layerName: String): Boolean {
        val normalized = source.removePrefix("\uFEFF").trim()
        if (normalized.isEmpty()) return false
        return try {
            val parser = parserFactory().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(StringReader(normalized))
            }
            val isHead = layerName.equals("HEAD", ignoreCase = true)
            val isHand = layerName.equals("LEFT_HAND", ignoreCase = true) ||
                layerName.equals("RIGHT_HAND", ignoreCase = true)
            var drawableCount = 0
            var drawableName = ""
            var drawableFill: String? = null
            var drawableStroke: String? = null
            var drawableStrokeWidth: String? = null
            var pathData: String? = null
            while (true) {
                when (parser.next()) {
                    XmlPullParser.START_TAG -> {
                        when (parser.name.orEmpty()) {
                            "svg", "g" -> Unit
                            "line", "path", "circle", "ellipse", "rect", "polygon" -> {
                                drawableCount++
                                if (drawableCount > 1) return false
                                drawableName = parser.name.orEmpty()
                                drawableFill = parser.getAttributeValue(null, "fill")
                                drawableStroke = parser.getAttributeValue(null, "stroke")
                                drawableStrokeWidth = parser.getAttributeValue(null, "stroke-width")
                                pathData = parser.getAttributeValue(null, "d")
                            }
                            else -> return false
                        }
                    }
                    XmlPullParser.END_DOCUMENT -> break
                }
            }
            if (drawableCount != 1) return false
            // SVG lengths commonly include an explicit px suffix (for example,
            // stroke-width="10px"). Other units remain rejected because their
            // scale depends on viewport or font context.
            val strokeWidth = drawableStrokeWidth?.let { raw ->
                val value = raw.trim()
                val hasPxUnit = value.endsWith("px", ignoreCase = true)
                val numeric = if (hasPxUnit) value.dropLast(2).trim() else value
                if (!hasPxUnit && numeric != value) null else numeric.toFloatOrNull()
            } ?: if (drawableStrokeWidth == null) 1f else return false
            if (!strokeWidth.isFinite() || strokeWidth !in MIN_STICK_FIGURE_STROKE_WIDTH..MAX_STICK_FIGURE_STROKE_WIDTH) {
                return false
            }
            if (isHead) {
                drawableName == "circle" || drawableName == "ellipse"
            } else if (isHand && (drawableName == "circle" || drawableName == "ellipse")) {
                // A tiny filled dot/mitten is a valid minimalist hand. Keep it
                // deliberately small so it cannot become a detached joint blob.
                val geometry = Regex("""(?i)<(?:circle|ellipse)\b[^>]*>""")
                    .find(normalized)?.value.orEmpty()
                fun geometryValue(name: String): Float? =
                    Regex("""(?i)\b$name\s*=\s*["']\s*([-+0-9.eE]+)""")
                        .find(geometry)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                val radiusX = geometryValue(if (drawableName == "circle") "r" else "rx")
                val radiusY = if (drawableName == "circle") radiusX else geometryValue("ry")
                radiusX != null && radiusY != null &&
                    radiusX in 0.5f..MAX_HAND_MARK_RADIUS &&
                    radiusY in 0.5f..MAX_HAND_MARK_RADIUS &&
                    ((!drawableFill.isNullOrBlank() && !drawableFill.equals("none", true)) ||
                        (!drawableStroke.isNullOrBlank() && !drawableStroke.equals("none", true)))
            } else {
                // Pivot extraction supports only a true two-point M/L segment.
                // H/V and curve commands have different endpoint semantics; accepting
                // them here would make deriveStickFigurePivot select a control point
                // or the wrong coordinate and detach the articulated limb.
                val simplePath = pathData?.let { data ->
                    val number = """[-+]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][-+]?\d+)?"""
                    Regex("""^\s*[Mm]\s*$number[\s,]+$number\s*[Ll]\s*$number[\s,]+$number\s*$""")
                        .matches(data)
                } == true
                val simpleSegment = drawableName == "line" ||
                    (drawableName == "path" && simplePath)
                simpleSegment &&
                    (drawableFill.isNullOrBlank() || drawableFill.equals("none", true) ||
                        drawableFill.equals("transparent", true)) &&
                    !drawableStroke.isNullOrBlank() && !drawableStroke.equals("none", true)
            }
        } catch (_: Exception) {
            false
        }
    }


    /** Returns null for valid SVG, otherwise a concise actionable reason for rejection. */
    fun failureReason(source: String): String? {
        val normalized = source.removePrefix("\uFEFF").trim()
        if (normalized.isEmpty()) return "SVG content is empty"
        if (Regex("(?is)<!\\s*(DOCTYPE|ENTITY)\\b").containsMatchIn(normalized)) {
            return "DOCTYPE and ENTITY declarations are not allowed"
        }

        return try {
            val parser = parserFactory().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(StringReader(normalized))
            }
            var rootSeen = false
            var rootClosed = false
            var depth = 0

            while (true) {
                when (parser.next()) {
                    XmlPullParser.START_TAG -> {
                        depth++
                        val name = parser.name.orEmpty()
                        val namespace = parser.namespace.orEmpty()
                        if (!rootSeen) {
                            rootSeen = true
                            if (depth != 1 || name != "svg") return "Root element must be <svg>"
                            if (namespace != SVG_NAMESPACE) return "SVG root must declare the SVG namespace"
                        }
                        if (rootClosed) return "Content found after the SVG root element"
                        if (name !in allowedElements) return "Unsupported SVG element <$name>"
                        if (namespace != SVG_NAMESPACE) return "Element <$name> is outside the SVG namespace"

                        for (index in 0 until parser.attributeCount) {
                            val attributeName = parser.getAttributeName(index)
                            val attributeNamespace = parser.getAttributeNamespace(index).orEmpty()
                            if (attributeNamespace.isNotEmpty()) {
                                return "Unsupported or unsafe namespaced attribute '$attributeName' on <$name>"
                            }
                            if (attributeName !in allowedAttributes ||
                                attributeName.startsWith("on", ignoreCase = true)
                            ) return "Unsupported or unsafe attribute '$attributeName' on <$name>"

                            val value = parser.getAttributeValue(index).orEmpty()
                            if (attributeName == "id" && !value.matches(Regex("[A-Za-z_][A-Za-z0-9_.:-]{0,127}"))) {
                                return "Unsafe SVG id attribute on <$name>"
                            }
                            if (Regex("(?i)url\\s*\\(").containsMatchIn(value) ||
                                value.contains("javascript:", ignoreCase = true) ||
                                value.contains("data:", ignoreCase = true) ||
                                value.contains("http://", ignoreCase = true) ||
                                value.contains("https://", ignoreCase = true) ||
                                value.contains("file:", ignoreCase = true)
                            ) return "External or executable reference in '$attributeName' on <$name>"
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        if (depth == 1) rootClosed = true
                        depth--
                        if (depth < 0) return "Unexpected closing SVG element"
                    }

                    XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> {
                        if (!parser.isWhitespace && !parser.text.isNullOrBlank()) {
                            return "Text content is not allowed inside SVG geometry"
                        }
                    }

                    XmlPullParser.DOCDECL -> return "DOCTYPE declarations are not allowed"
                    XmlPullParser.PROCESSING_INSTRUCTION -> return "XML processing instructions are not allowed"
                }
                if (parser.eventType == XmlPullParser.END_DOCUMENT) break
            }

            if (!rootSeen) "SVG root element is missing"
            else if (!rootClosed || depth != 0) "SVG root element is incomplete"
            else null
        } catch (error: Exception) {
            val detail = error.message.orEmpty().replace(Regex("\\s+"), " ").take(180)
            "XML parsing failed: $detail"
        }
    }
}
