package com.myspace.app.data.remote

import com.myspace.app.domain.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class Gemini2DVisualDesignerSceneInputTest {
    @Test
    fun sendsOnlySceneIdentityDurationAndNarration() {
        val scene = Scene(
            id = 7,
            narration = "A boy walks beside a bicycle.",
            visualPrompt = "A girl flies over a castle.",
            durationSec = 6,
            subjectDescription = "A dragon",
            actionDescription = "The dragon breathes fire",
            objectDescriptions = listOf("magic sword", "treasure chest"),
            environmentDescription = "underwater city"
        )

        val payload = narrationOnlySceneInput(listOf(scene))
        val encodedScene = payload.getJSONObject(0)

        assertEquals(1, payload.length())
        assertEquals(3, encodedScene.length())
        assertEquals("7", encodedScene.getString("sceneId"))
        assertEquals(6000L, encodedScene.getLong("durationMs"))
        assertEquals("A boy walks beside a bicycle.", encodedScene.getString("narration"))
        assertFalse(encodedScene.has("visualDescription"))
        assertFalse(encodedScene.has("subject"))
        assertFalse(encodedScene.has("physicalAction"))
        assertFalse(encodedScene.has("objects"))
        assertFalse(encodedScene.has("environment"))
    }

    @Test
    fun preservesNarrationVerbatimIncludingHindiAndPunctuation() {
        val narration = "लड़का साइकिल के पास रुकता है। फिर वह घंटी बजाता है!"
        val scene = Scene(id = 2, narration = narration, visualPrompt = "ignored", durationSec = 5)

        val encodedScene = narrationOnlySceneInput(listOf(scene)).getJSONObject(0)

        assertEquals(narration, encodedScene.getString("narration"))
    }
}
