package com.myspace.app.data.remote

import com.myspace.app.domain.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Gemini2DVisualDesignerSceneInputTest {
    @Test
    fun separatesVisualSceneMetadataAndSceneFromActionMetadataAndNarration() {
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
        val visualMetadata = encodedScene.getJSONObject("visualSceneMetadata")

        assertEquals(1, payload.length())
        assertEquals(6, encodedScene.length())
        assertEquals("7", encodedScene.getString("sceneId"))
        assertEquals(6000L, encodedScene.getLong("durationMs"))
        assertEquals("A boy wearing a blue shirt; red bicycle, brown backpack", encodedScene.getString("scene"))
        assertEquals("A boy wearing a blue shirt", visualMetadata.getString("subject"))
        assertEquals("red bicycle", visualMetadata.getJSONArray("objects").getString(0))
        assertEquals("brown backpack", visualMetadata.getJSONArray("objects").getString(1))
        assertEquals(2, visualMetadata.length())
        assertFalse(visualMetadata.has("environment"))
        assertEquals("The boy rides the bicycle quickly", encodedScene.getString("actionMetadata"))
        assertEquals("A boy walks beside a bicycle.", encodedScene.getString("narration"))
        assertFalse(encodedScene.has("visualDescription"))
        assertFalse(encodedScene.has("actionDescription"))
        assertFalse(encodedScene.has("physicalAction"))
    }

    @Test
    fun preservesHindiNarrationVerbatimAndKeepsActionMetadataSeparate() {
        val narration = "लड़का साइकिल के पास रुकता है। फिर वह घंटी बजाता है!"
        val actionMetadata = "पहले रुकना, फिर घंटी बजाना"
        val scene = Scene(
            id = 2,
            narration = narration,
            visualPrompt = "A boy beside a bicycle",
            durationSec = 5,
            subjectDescription = "A boy",
            actionDescription = actionMetadata,
            objectDescriptions = listOf("bicycle"),
            environmentDescription = "village road"
        )

        val encodedScene = sceneDesignInput(listOf(scene)).getJSONObject(0)

        assertEquals(narration, encodedScene.getString("narration"))
        assertEquals(actionMetadata, encodedScene.getString("actionMetadata"))
        assertEquals("A boy; bicycle", encodedScene.getString("scene"))
        assertTrue(encodedScene.has("visualSceneMetadata"))
    }

    @Test
    fun emptyActionMetadataIsPreservedWithoutInventingAnActionSource() {
        val scene = Scene(
            id = 3,
            narration = "वह पहाड़ के पास खड़ा है।",
            visualPrompt = "A boy standing near a mountain",
            durationSec = 4
        )
        val encodedScene = sceneDesignInput(listOf(scene)).getJSONObject(0)

        assertEquals("", encodedScene.getString("actionMetadata"))
        assertEquals(scene.narration, encodedScene.getString("narration"))
        assertTrue(encodedScene.getJSONObject("visualSceneMetadata").getJSONArray("objects").length() == 0)
    }
}