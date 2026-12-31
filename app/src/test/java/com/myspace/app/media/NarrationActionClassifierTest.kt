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
    fun unsupportedNarrationDoesNotBorrowAnActionFromSceneMetadata() {
        assertEquals(0, NarrationActionClassifier.classify("The boy is beside a cart."))
        assertEquals(0, NarrationActionClassifier.classify("The boy looks at the forest."))
    }

    @Test
    fun narratedActionWinsBecauseOnlyNarrationIsClassified() {
        assertEquals(1, NarrationActionClassifier.classify("The boy walks through the forest."))
        assertEquals(33, NarrationActionClassifier.classify("The boy pushes the cart."))
    }

    @Test
    fun consistentActionMetadataSuppliesAnUnrecognizedNarratedAction() {
        assertEquals(23, NarrationActionClassifier.classify(
            "The boy is beside a sewing machine.", "sewing shoes at the machine"
        ))
    }

    @Test
    fun narratedActionOverridesConflictingActionMetadata() {
        assertEquals(3, NarrationActionClassifier.classify(
            "The boy is sitting beside a sewing machine.", "walking around the workshop"
        ))
    }

    @Test
    fun recognizesHindiSewingActionInNarration() {
        assertEquals(23, NarrationActionClassifier.classify(
            "वह सिलाई मशीन पर फटे जूतों को रोज़ सीलता था।"
        ))
    }

    @Test
    fun unsupportedActionProducesNoProceduralCharacterMotion() {
        val start = ProceduralMotionEngine.evaluate(0, 0f, 1f)
        val middle = ProceduralMotionEngine.evaluate(0, 0.5f, 1f)
        val end = ProceduralMotionEngine.evaluate(0, 1f, 1f)
        assertEquals(0f, start.rootX, 0f)
        assertEquals(0f, middle.bodyBob, 0f)
        assertEquals(0f, middle.torsoLean, 0f)
        assertEquals(0f, middle.stride, 0f)
        assertEquals(0f, end.leftFootLift, 0f)
        assertEquals(0f, end.rightFootLift, 0f)
        assertEquals(0f, middle.armReach, 0f)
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
