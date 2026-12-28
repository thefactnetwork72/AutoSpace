package com.myspace.app.media

import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.helpers.DefaultHandler

/** Strict allow-list validator for the inline SVG subset supported by the story renderer. */
object SafeInlineSvgValidator {
    private const val SVG_NAMESPACE = "http://www.w3.org/2000/svg"

    private val allowedElements = setOf("svg", "g", "path", "rect", "circle", "ellipse", "polygon", "line")
    private val allowedAttributes = setOf(
        "xmlns", "version", "viewBox", "width", "height", "preserveAspectRatio",
        "x", "y", "x1", "y1", "x2", "y2", "cx", "cy", "r", "rx", "ry",
        "d", "points", "transform",
        "fill", "fill-opacity", "fill-rule", "stroke", "stroke-width",
        "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-opacity",
        "stroke-dasharray", "stroke-dashoffset", "opacity", "vector-effect"
    )

    fun isSafe(source: String): Boolean = failureReason(source) == null

    /** Returns null for valid SVG, otherwise a concise actionable reason for rejection. */
    fun failureReason(source: String): String? {
        val normalized = source.removePrefix("\uFEFF").trim()
        if (normalized.isEmpty()) return "SVG content is empty"
        if (Regex("(?is)<!\\s*(DOCTYPE|ENTITY)\\b").containsMatchIn(normalized)) {
            return "DOCTYPE and ENTITY declarations are not allowed"
        }

        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isXIncludeAware = false
                isExpandEntityReferences = false
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            val builder = factory.newDocumentBuilder().apply {
                setEntityResolver { _, _ -> throw IllegalArgumentException("External XML entities are not allowed") }
                setErrorHandler(object : DefaultHandler() {
                    override fun warning(e: org.xml.sax.SAXParseException) { throw e }
                    override fun error(e: org.xml.sax.SAXParseException) { throw e }
                    override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }
                })
            }
            val document = builder.parse(org.xml.sax.InputSource(StringReader(normalized)))
            val root = document.documentElement ?: return "SVG root element is missing"
            if (root.localName != "svg") return "Root element must be <svg>"
            if (root.namespaceURI != SVG_NAMESPACE) return "SVG root must declare the SVG namespace"
            validateElement(root)?.let { return it }
            if (document.doctype != null) return "DOCTYPE declarations are not allowed"
            null
        } catch (error: Exception) {
            val detail = error.message.orEmpty().replace(Regex("\\s+"), " ").take(180)
            "XML parsing failed: " + detail
        }
    }

    private fun validateElement(element: Element): String? {
        val name = element.localName ?: element.tagName
        if (name !in allowedElements) return "Unsupported SVG element <$name>"
        if (element.namespaceURI != SVG_NAMESPACE) return "Element <$name> is outside the SVG namespace"

        val attributes = element.attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            if (attribute.namespaceURI == XMLConstants.XMLNS_ATTRIBUTE_NS_URI) continue
            val attributeName = attribute.localName ?: attribute.nodeName
            if (attribute.namespaceURI != null || attributeName !in allowedAttributes ||
                attributeName.startsWith("on", ignoreCase = true)
            ) return "Unsupported or unsafe attribute '$attributeName' on <$name>"
            val value = attribute.nodeValue.orEmpty()
            if (Regex("(?i)url\\s*\\(").containsMatchIn(value) ||
                value.contains("javascript:", ignoreCase = true) ||
                value.contains("data:", ignoreCase = true) ||
                value.contains("http://", ignoreCase = true) ||
                value.contains("https://", ignoreCase = true) ||
                value.contains("file:", ignoreCase = true)
            ) return "External or executable reference in '$attributeName' on <$name>"
        }

        var child = element.firstChild
        while (child != null) {
            when (child.nodeType) {
                Node.ELEMENT_NODE -> validateElement(child as Element)?.let { return it }
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE ->
                    if (!child.nodeValue.isNullOrBlank()) return "Text content is not allowed inside SVG geometry"
                Node.COMMENT_NODE -> Unit
                else -> return "Unsupported XML node inside <$name>"
            }
            child = child.nextSibling
        }
        return null
    }
}
