package com.myspace.app.data.remote

import com.myspace.app.domain.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Gemini2DVisualDesignerSceneInputTest {
    @Test
    fun includesVisualCompositionMetadataButExcludesActionDescription() {
        val scene = Scene(
            id = 7,
            narration = "A boy walks beside a bicycle.",
            visualPrompt = "A boy beside a red bicycle on a forest path.",
            durationSec = 6,
            subjectDescription = "A boy wearing a blue shirt",
            actionDescription = "The boy rides the bicycle quickly",
            objectDescriptions = listOf("red bicycle", "brown backpack"),
            environmentDescription = "forest path with tall trees"
        )

        val payload = sceneDesignInput(listOf(scene))
        val encodedScene = payload.getJSONObject(0)

        assertEquals(1, payload.length())
        assertEquals(7, encodedScene.length())
        assertEquals("7", encodedScene.getString("sceneId"))
        assertEquals(6000L, encodedScene.getLong("durationMs"))
        assertEquals("A boy walks beside a bicycle.", encodedScene.getString("narration"))
        assertEquals("A boy beside a red bicycle on a forest path.", encodedScene.getString("visualDescription"))
        assertEquals("A boy wearing a blue shirt", encodedScene.getString("subject"))
        assertEquals("red bicycle", encodedScene.getJSONArray("objects").getString(0))
        assertEquals("brown backpack", encodedScene.getJSONArray("objects").getString(1))
        assertEquals("forest path with tall trees", encodedScene.getString("environment"))
        assertFalse(encodedScene.has("actionDescription"))
        assertFalse(encodedScene.has("physicalAction"))
    }

    @Test
    fun preservesNarrationVerbatimIncludingHindiAndPunctuation() {
        val narration = "लड़का साइकिल के पास रुकता है। फिर वह घंटी बजाता है!"
        val scene = Scene(
            id = 2,
            narration = narration,
            visualPrompt = "A boy beside a bicycle",
            durationSec = 5,
            subjectDescription = "A boy",
            objectDescriptions = listOf("bicycle"),
            environmentDescription = "village road"
        )

        val encodedScene = sceneDesignInput(listOf(scene)).getJSONObject(0)

        assertEquals(narration, encodedScene.getString("narration"))
        assertTrue(encodedScene.has("visualDescription"))
        assertTrue(encodedScene.has("subject"))
        assertTrue(encodedScene.has("objects"))
        assertTrue(encodedScene.has("environment"))
        assertFalse(encodedScene.has("actionDescription"))
    }
}