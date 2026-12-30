package com.myspace.app.media

import kotlin.math.abs
import kotlin.math.sin

/**
 * Lightweight data-driven 2D motion layer.
 *
 * Motion is evaluated from normalized scene time (0..1), not wall-clock time,
 * so every exported frame is deterministic and can be rendered offline.
 */
internal object ProceduralMotionEngine {
    enum class Family { TRAVEL, CYCLING, SWIMMING, CRAWLING, ROWING, JUMP, CLIMB, PLANTED_WORK, REACH, SOCIAL, REST, RHYTHMIC, SPORT, NEUTRAL }

    data class MotionFrame(
        val family: Family,
        val rootX: Float,
        val rootY: Float,
        val torsoLean: Float,
        val bodyBob: Float,
        val stride: Float,
        val workBend: Float,
        val armReach: Float,
        val armLift: Float,
        val alternating: Float,
        val footLift: Float,
        val leftFootOffset: Float,
        val rightFootOffset: Float,
        val leftFootLift: Float,
        val rightFootLift: Float
    )

    // Each grammar is a compact set of normalized pose keyframes. Values are
    // interpolated smoothly; action-specific renderers can add object contact.
    private data class Key(val at: Float, val lean: Float, val armReach: Float, val armLift: Float, val bend: Float)
    private val workKeys = listOf(
        Key(0f, 0.08f, 0.16f, -0.02f, 0.02f),
        Key(.25f, 0.18f, 0.34f, .10f, .22f),
        Key(.5f, .10f, 0.22f, -.04f, .05f),
        Key(.75f, 0.18f, 0.34f, .10f, .22f),
        Key(1f, 0.08f, 0.16f, -.02f, .02f)
    )
    private val reachKeys = listOf(
        Key(0f, 0f, .18f, .05f, 0f),
        Key(.32f, .08f, .42f, -.10f, .08f),
        Key(.62f, .04f, .54f, -.18f, .03f),
        Key(1f, 0f, .18f, .05f, 0f)
    )
    private val socialKeys = listOf(
        Key(0f, 0f, .12f, .05f, 0f),
        Key(.25f, -.03f, .30f, .18f, 0f),
        Key(.5f, 0f, .18f, .08f, 0f),
        Key(.75f, .03f, .30f, .18f, 0f),
        Key(1f, 0f, .12f, .05f, 0f)
    )
    private val climbKeys = listOf(
        Key(0f, .10f, .22f, .12f, .08f),
        Key(.24f, .22f, .52f, .30f, .18f),
        Key(.50f, .08f, .30f, .06f, .10f),
        Key(.76f, .20f, .50f, .28f, .18f),
        Key(1f, .08f, .24f, .08f, .06f)
    )

    /** Solve a two-bone arm while rejecting authored elbows that break segment proportions. */
    internal fun constrainedElbow(
        shoulderX: Float,
        shoulderY: Float,
        wristX: Float,
        wristY: Float,
        preferredElbowX: Float?,
        preferredElbowY: Float?,
        upperLengthScale: Float = 1f,
        forearmLengthScale: Float = 1f,
        bendSide: Float = 1f
    ): Pair<Float, Float> {
        val dx = wristX - shoulderX
        val dy = wristY - shoulderY
        val distance = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        val upper = distance * 0.54f * upperLengthScale.coerceIn(0.75f, 1.25f)
        val lower = distance * 0.46f * forearmLengthScale.coerceIn(0.75f, 1.25f)
        val maxReach = (upper + lower - 0.5f).coerceAtLeast(0.5f)
        val minReach = kotlin.math.abs(upper - lower) + 0.5f
        val solved = distance.coerceIn(minReach, maxReach.coerceAtLeast(minReach + 0.1f))
        val ux = dx / distance
        val uy = dy / distance
        val along = ((upper * upper - lower * lower + solved * solved) /
            (2f * solved)).coerceIn(0f, upper)
        val perpendicular = kotlin.math.sqrt((upper * upper - along * along).coerceAtLeast(0f))
        val fallbackX = shoulderX + ux * along - uy * perpendicular * bendSide
        val fallbackY = shoulderY + uy * along + ux * perpendicular * bendSide
        if (preferredElbowX == null || preferredElbowY == null ||
            !preferredElbowX.isFinite() || !preferredElbowY.isFinite()
        ) return fallbackX to fallbackY
        val preferredUpper = kotlin.math.sqrt((preferredElbowX - shoulderX) * (preferredElbowX - shoulderX) + (preferredElbowY - shoulderY) * (preferredElbowY - shoulderY))
        val preferredLower = kotlin.math.sqrt((wristX - preferredElbowX) * (wristX - preferredElbowX) + (wristY - preferredElbowY) * (wristY - preferredElbowY))
        val upperValid = preferredUpper in (upper * 0.62f)..(upper * 1.38f)
        val lowerValid = preferredLower in (lower * 0.62f)..(lower * 1.38f)
        return if (upperValid && lowerValid) preferredElbowX to preferredElbowY
        else fallbackX to fallbackY
    }

    fun evaluate(
        action: Int,
        progress: Float,
        scale: Float,
        travelDirection: Float = 1f,
        travelDistanceOverride: Float? = null
    ): MotionFrame {
        if (action == 0) {
            return MotionFrame(
                family = Family.NEUTRAL,
                rootX = 0f,
                rootY = 0f,
                torsoLean = 0f,
                bodyBob = 0f,
                stride = 0f,
                workBend = 0f,
                armReach = 0f,
                armLift = 0f,
                alternating = 0f,
                footLift = 0f,
                leftFootOffset = 0f,
                rightFootOffset = 0f,
                leftFootLift = 0f,
                rightFootLift = 0f
            )
        }
        val t = progress.coerceIn(0f, 1f)
        val family = familyFor(action)
        // Match movement cadence to the action instead of giving every activity
        // the same slow one-cycle loop.
        val cycles = when (action) {
            2, 53, 59 -> 3.2f
            1, 30, 31, 32, 54, 55, 64 -> 2.2f
            12, 21, 44, 56 -> 2.6f
            28, 61 -> 1.7f
            else -> 1.0f
        }
        val phase = t * (Math.PI * 2.0).toFloat() * cycles
        val wave = sin(phase)
        val fast = sin(phase * 2f)
        fun smooth(value: Float): Float {
            val x = value.coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }
        val climbing = family == Family.CLIMB
        val jumping = family == Family.JUMP
        // A jump has anticipation, take-off, a clear airborne arc and a soft landing.
        val jumpArc = if (jumping) sin(Math.PI.toFloat() * smooth((t - .14f) / .72f)) else 0f
        val jumpAnticipation = if (jumping) 1f - smooth(t / .18f) else 0f
        val jumpLanding = if (jumping) smooth((t - .82f) / .18f) else 0f
        val key = when (family) {
            Family.PLANTED_WORK -> sample(workKeys, t)
            Family.REACH -> sample(reachKeys, t)
            Family.SOCIAL, Family.RHYTHMIC -> sample(socialKeys, t)
            Family.CLIMB -> sample(climbKeys, t)
            else -> Key(t, 0f, 0f, 0f, 0f)
        }
        // Legacy external motion-profile catalogs retired; story motion is prepared locally.
        val contactPhase: Float? = null
        val profileReach = 1f
        val profileToolAmplitude = 0f
        val profileRootTravel = 0f
        val contactPulse = if (contactPhase == null) 0f else
            (1f - abs(t - contactPhase) / .28f).coerceIn(0f, 1f)
        val resolvedTravelDirection = if (abs(travelDirection) > 0.001f) {
            if (travelDirection < 0f) -1f else 1f
        } else {
            1f
        }
        val travel = travelDistanceOverride ?: when (action) {
            2, 27, 62 -> 300f
            in setOf(1, 28, 29, 30, 31, 32, 53, 54, 55, 58, 59, 61, 64) -> 230f
            else -> profileRootTravel
        }
        val stride = when (family) {
            Family.TRAVEL, Family.SPORT -> wave * (if (action == 2 || action == 53 || action == 59) 56f else 40f) * scale
            Family.CYCLING -> wave * 22f * scale
            Family.SWIMMING -> wave * 34f * scale
            Family.CRAWLING -> wave * 24f * scale
            Family.ROWING -> wave * 12f * scale
            Family.RHYTHMIC -> wave * 30f * scale
            Family.JUMP -> wave * 24f * scale
            else -> wave * 3f * scale
        }
        val rootX = if (travel > 0f && !climbing) (t - .5f) * travel * resolvedTravelDirection else 0f
        // Load response for carry / lift / lower / hold beats. The eased envelope
        // shifts the centre of mass and widens the stance without changing narration.
        val liftLoad = when (action) {
            70 -> smooth((t - .20f) / .42f)
            71 -> 1f - smooth((t - .62f) / .34f)
            72, 26 -> 0.82f
            else -> 0f
        }
        val liftAnticipation = if (action == 70) 1f - smooth(t / .22f) else 0f
        val loadCounterLean = liftLoad * 5.5f + liftAnticipation * 2.5f
        val stanceWidening = liftLoad * 7f
        val rootY = when {
            climbing -> -t * 118f
            jumping -> -jumpArc * 132f
            else -> -liftLoad * 3.5f + liftAnticipation * 2f
        }
        val planted = family == Family.PLANTED_WORK
        // A walk cycle has a short airborne swing followed by a longer planted
        // stance. During stance the foot travels backward relative to the body,
        // counteracting root travel and preventing the familiar skating effect.
        fun footPose(offset: Float): Pair<Float, Float> {
            val cycle = ((t * cycles + offset) % 1f + 1f) % 1f
            val swingFraction = 0.38f
            return if (cycle < swingFraction) {
                val u = cycle / swingFraction
                val eased = u * u * (3f - 2f * u)
                (-30f + 60f * eased) to (sin(u * Math.PI).toFloat() * 18f * scale)
            } else {
                val u = (cycle - swingFraction) / (1f - swingFraction)
                (30f - 60f * u) to 0f
            }
        }
        val gaitDirection = resolvedTravelDirection
        // During stance, lock the foot to its world-space contact point. The
        // local foot offset exactly cancels root translation since touchdown;
        // this avoids sliding when travel speed and gait cadence differ.
        fun plantedFootOffset(offset: Float): Float {
            val cycle = ((t * cycles + offset) % 1f + 1f) % 1f
            val swingFraction = 0.38f
            if (cycle < swingFraction || travel <= 0f) {
                return footPose(offset).first * scale * gaitDirection
            }
            val stanceStartProgress = t - (cycle - swingFraction) / cycles
            val rootAtTouchdown = (stanceStartProgress - .5f) * travel * resolvedTravelDirection
            return 30f * scale * gaitDirection - (rootX - rootAtTouchdown)
        }
        val leftFoot = if (family == Family.TRAVEL || family == Family.SPORT) footPose(0f) else 0f to 0f
        val rightFoot = if (family == Family.TRAVEL || family == Family.SPORT) footPose(0.5f) else 0f to 0f
        return MotionFrame(
            family = family,
            rootX = rootX,
            rootY = rootY,
            torsoLean = key.lean * 42f * scale + loadCounterLean * scale +
                (if (action == 2) 12f else if (action == 1) 3f else 0f) * scale +
                (if (family == Family.TRAVEL || family == Family.SPORT) wave * 2.2f * scale else 0f) +
                if (jumping) (jumpAnticipation * 10f - jumpArc * 5f + jumpLanding * 8f) * scale else 0f,
            bodyBob = when (family) {
                Family.JUMP -> (jumpAnticipation * 7f + jumpLanding * 5f - jumpArc * 2f) * scale
                Family.CYCLING -> abs(wave) * 1.8f * scale
                Family.SWIMMING -> wave * 1.2f * scale
                Family.CRAWLING -> abs(wave) * 2.8f * scale
                Family.ROWING -> abs(wave) * 3.5f * scale
                Family.RHYTHMIC, Family.SOCIAL -> abs(wave) * 7f * scale
                Family.PLANTED_WORK -> abs(fast) * 3f * scale
                Family.TRAVEL, Family.SPORT -> abs(sin(phase * 2f)) * (if (action == 2) 5.2f else 2.8f) * scale +
                    sin(phase * .5f) * 1.2f * scale
                else -> wave * 2.5f * scale + sin(phase * .5f) * 2.4f * scale
            },
            stride = stride,
            workBend = if (planted) key.bend * 58f * scale + abs(fast) * 5f * scale + liftLoad * 13f * scale + liftAnticipation * 5f * scale else 0f,
            armReach = key.armReach * 190f * scale * profileReach * (0.82f + contactPulse * 0.18f),
            armLift = key.armLift * 150f * scale + profileToolAmplitude * sin(phase * 2f) * scale * (0.35f + contactPulse * 0.65f),
            alternating = wave,
            footLift = if (climbing) abs(wave) * 34f * scale else if (jumping) jumpArc * 42f * scale else 0f,
            leftFootOffset = (if (jumping) wave * 18f * scale else if (climbing) wave * 12f * scale else if (family == Family.TRAVEL || family == Family.SPORT) plantedFootOffset(0f) else leftFoot.first * scale * gaitDirection) - stanceWidening,
            rightFootOffset = (if (jumping) -wave * 18f * scale else if (climbing) -wave * 12f * scale else if (family == Family.TRAVEL || family == Family.SPORT) plantedFootOffset(0.5f) else rightFoot.first * scale * gaitDirection) + stanceWidening,
            leftFootLift = if (jumping) jumpArc * 42f * scale else if (climbing) maxOf(0f, wave) * 34f * scale else leftFoot.second,
            rightFootLift = if (jumping) jumpArc * 42f * scale else if (climbing) maxOf(0f, -wave) * 34f * scale else rightFoot.second
        )
    }

    private fun familyFor(action: Int): Family = when (action) {
        30 -> Family.CYCLING
        31 -> Family.SWIMMING
        29 -> Family.CRAWLING
        54 -> Family.ROWING
        1, 2, 32, 53, 55, 58, 59, 64, 68, 69 -> Family.TRAVEL
        27, 62 -> Family.JUMP
        28, 61 -> Family.CLIMB
        15, 16, 19, 20, 22, 23, 24, 25, 26, 48, 49, 50, 51, 52, 65, 66, 67 -> Family.PLANTED_WORK
        8, 9, 13, 14, 17, 33, 34, 35, 36, 37, 42, 43, 45, 46, 47 -> Family.REACH
        70, 71, 72, 73, 74 -> Family.PLANTED_WORK
        6, 7, 10, 11, 39, 40, 41 -> Family.SOCIAL
        12, 21, 44, 56 -> Family.RHYTHMIC
        3, 18 -> Family.REST
        else -> Family.NEUTRAL
    }

    private fun sample(keys: List<Key>, t: Float): Key {
        val index = keys.indexOfFirst { it.at >= t }.let { if (it <= 0) 1 else it }
        val a = keys[index - 1]
        val b = keys[index]
        val span = (b.at - a.at).coerceAtLeast(.0001f)
        val raw = ((t - a.at) / span).coerceIn(0f, 1f)
        val eased = raw * raw * (3f - 2f * raw)
        fun mix(x: Float, y: Float) = x + (y - x) * eased
        return Key(t, mix(a.lean, b.lean), mix(a.armReach, b.armReach), mix(a.armLift, b.armLift), mix(a.bend, b.bend))
    }
}
