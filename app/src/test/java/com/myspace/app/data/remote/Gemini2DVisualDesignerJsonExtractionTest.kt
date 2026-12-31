package com.myspace.app.data.remote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Gemini2DVisualDesignerJsonExtractionTest {
    private val designer = Gemini2DVisualDesigner()

    @Test
    fun extractsCompleteJsonBeforeTrailingNarration() {
        val json = """{"scenes":[{"sceneId":"1","narration":"A boy walks."}]}"""
        val response = "Here is the design:\n$json\nयह अतिरिक्त वर्णन JSON के बाद है।"
        assertEquals(json, designer.extractJsonObject(response))
    }

    @Test
    fun ignoresBracesInsideSvgAndStringValues() {
        val json = """{"scenes":[{"svg":"<svg data-note=\"{shape}\"></svg>","text":"closing } brace"}]}"""
        assertEquals(json, designer.extractJsonObject(json + "\nextra text {not json}"))
    }

    @Test
    fun rejectsIncompleteJsonInsteadOfInventingClosingBraces() {
        assertNull(designer.extractJsonObject("""{"scenes":[{"sceneId":"1"}"""))
    }
    @Test
    fun repairsEscapedPropertyQuoteOutsideAJsonString() {
        val source = """{"pivot":{"x":0.23,\"y":0.5}}"""
        val normalized = Gemini2DVisualDesigner.normalizeGeminiJson(source)
        val parsed = JSONObject(normalized)
        assertEquals(0.23, parsed.getJSONObject("pivot").getDouble("x"), 0.0001)
        assertEquals(0.5, parsed.getJSONObject("pivot").getDouble("y"), 0.0001)
    }

    @Test
    fun extractsJsonWithNestedArraysAndObjects() {
        val json = """{"scenes":[{"layers":[{"svg":"<svg>{}</svg>"}]}]}"""
        assertEquals(json, designer.extractJsonObject("prefix $json suffix"))
    }

    @Test
    fun rejectsMismatchedArrayAndObjectClosers() {
        assertNull(designer.extractJsonObject("""{"scenes":[{"sceneId":"1"}}]"""))
    }

    @Test
    fun repairsObservedExtraEmptyStringBetweenObjectKeys() {
        val malformed = """{"scenes":[],"","environment":"forest"}"""
        val expected = """{"scenes":[],"environment":"forest"}"""
        assertEquals(expected, designer.normalizeGeminiJson(malformed))
    }

    @Test
    fun doesNotRepairEmptyStringInsideJsonStringValue() {
        val valid = """{"note":"text ,\"\", \"environment\": stays text"}"""
        assertEquals(valid, designer.normalizeGeminiJson(valid))
    }

}
