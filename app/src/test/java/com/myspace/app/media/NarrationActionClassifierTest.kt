package com.myspace.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationActionClassifierTest {
    @Test
    fun mapsNarratedClimbingToClimbAnimationInsteadOfNeutralOrWalking() {
        assertEquals(28, NarrationActionClassifier.classify("The boy climbed the mountain."))
        assertEquals(28, NarrationActionClassifier.classify("लड़का पहाड़ पर चढ़ रहा है।"))
    }

    @Test
    fun spokenNarrationOverridesConflictingActionDescriptionAndVisualPrompt() {
        assertEquals(
            1,
            NarrationActionClassifier.classifySceneAction(
                "The boy walks through the forest.",
                "The boy pushes a cart.",
                "A character is running."
            )
        )
        assertEquals(
            33,
            NarrationActionClassifier.classifySceneAction(
                "The boy is beside the cart.",
                "The boy pushes the cart.",
                "The character is climbing."
            )
        )
        assertEquals(
            28,
            NarrationActionClassifier.classifySceneAction(
                "The boy is in the mountains.",
                "",
                "The boy is climbing a mountain."
            )
        )
    }

    @Test
    fun distinguishesWalkingRunningAndOtherLocomotionActions() {
        assertEquals(1, NarrationActionClassifier.classify("A boy is walking through the forest."))
        assertEquals(2, NarrationActionClassifier.classify("A boy is running across the field."))
        assertEquals(27, NarrationActionClassifier.classify("The child jumps over a stream."))
        assertEquals(29, NarrationActionClassifier.classify("The child is crawling under a table."))
    }

    @Test
    fun distinguishesPushFromPullAndPickupFromCarry() {
        assertEquals(33, NarrationActionClassifier.classify("She pushes the cart forward."))
        assertEquals(34, NarrationActionClassifier.classify("She pulls the cart toward herself."))
        assertEquals(70, NarrationActionClassifier.classify("He picks up the box."))
        assertEquals(26, NarrationActionClassifier.classify("He is carrying a box."))
    }

    @Test
    fun doesNotTreatAnOrdinaryLeftHandReferenceAsTravelDirection() {
        assertEquals(1f, NarrationActionClassifier.travelDirection(
            "The boy walks while holding a bag in his left hand.", 1
        ), 0.001f)
    }

    @Test
    fun usesExplicitNarratedTravelDirectionAndAConsistentDefault() {
        assertEquals(-1f, NarrationActionClassifier.travelDirection("walks to the left", 1), 0.001f)
        assertEquals(1f, NarrationActionClassifier.travelDirection("walks to the right", 1), 0.001f)
        assertEquals(1f, NarrationActionClassifier.travelDirection("walks along a path", 1), 0.001f)
        assertEquals(0f, NarrationActionClassifier.travelDirection("climbs a mountain", 28), 0.001f)
    }

    @Test
    fun pushAndPullPropMotionFollowsExplicitNarratedDirection() {
        assertEquals(-1f, NarrationActionClassifier.propTravelDirection(
            "She pushes the cart to the left.", 33
        ), 0.001f)
        assertEquals(1f, NarrationActionClassifier.propTravelDirection(
            "She pulls the cart toward the right.", 34
        ), 0.001f)
        assertEquals(1f, NarrationActionClassifier.propTravelDirection(
            "She pushes the cart forward.", 33
        ), 0.001f)
        assertEquals(-1f, NarrationActionClassifier.propTravelDirection(
            "She pulls the cart toward herself.", 34
        ), 0.001f)
    }

    @Test
    fun preparedMotionMovesInTheNarratedDirectionRatherThanActionIdParity() {
        val forward = ProceduralMotionEngine.evaluate(
            1, 0.75f, 1f, travelDirection = 1f, travelDistanceOverride = 82f
        )
        val reverse = ProceduralMotionEngine.evaluate(
            1, 0.75f, 1f, travelDirection = -1f, travelDistanceOverride = 82f
        )
        assertTrue(forward.rootX > 0f)
        assertTrue(reverse.rootX < 0f)
    }

    @Test
    fun defaultTravelDirectionIsConsistentAcrossOddAndEvenActionIds() {
        val walking = ProceduralMotionEngine.evaluate(1, 0.75f, 1f, travelDistanceOverride = 82f)
        val running = ProceduralMotionEngine.evaluate(2, 0.75f, 1f, travelDistanceOverride = 82f)
        assertTrue(walking.rootX > 0f)
        assertTrue(running.rootX > 0f)
    }

    @Test
    fun zeroDirectionFallbackUsesTheSameDirectionForRootAndFootPlanting() {
        val movingRight = ProceduralMotionEngine.evaluate(
            1, 0.75f, 1f, travelDirection = 0f, travelDistanceOverride = 82f
        )
        val movingLeft = ProceduralMotionEngine.evaluate(
            1, 0.75f, 1f, travelDirection = -1f, travelDistanceOverride = 82f
        )
        assertTrue(movingRight.rootX > 0f)
        assertTrue(movingLeft.rootX < 0f)
        assertTrue(movingRight.leftFootOffset.isFinite())
        assertTrue(movingLeft.leftFootOffset.isFinite())
    }
}
