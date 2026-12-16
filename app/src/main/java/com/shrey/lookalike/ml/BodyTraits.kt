package com.shrey.lookalike.ml

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

/** MediaPipe pose landmark indices. */
object Pose {
    const val NOSE = 0
    const val EAR_L = 7
    const val EAR_R = 8
    const val SHOULDER_L = 11
    const val SHOULDER_R = 12
    const val ELBOW_L = 13
    const val ELBOW_R = 14
    const val WRIST_L = 15
    const val WRIST_R = 16
    const val HIP_L = 23
    const val HIP_R = 24
    const val KNEE_L = 25
    const val KNEE_R = 26
    const val ANKLE_L = 27
    const val ANKLE_R = 28

    /** Bones drawn on the skeleton overlay. */
    val BONES = listOf(
        11 to 12, 11 to 23, 12 to 24, 23 to 24,
        11 to 13, 13 to 15, 12 to 14, 14 to 16,
        23 to 25, 25 to 27, 24 to 26, 26 to 28,
        7 to 0, 0 to 8,
    )
}

enum class BodyPart(val label: String, val sd: Float) {
    SHOULDER_HIP("Shoulders vs hips", 0.16f),
    LEG_TORSO("Leg length", 0.14f),
    ARM_TORSO("Arm length", 0.12f),
    SHOULDER_HEAD("Shoulder breadth", 0.30f),
    HEAD_NECK("Head & neck", 0.07f),
}

data class BodyMatch(val part: BodyPart, val score: Int?, val a: String, val b: String)

/** Body proportions from one pose. Null entries could not be measured (limb out of frame). */
class BodyTraits(val ratios: Map<BodyPart, Float?>, val fullBody: Boolean) {

    fun shape(): String {
        val r = ratios[BodyPart.SHOULDER_HIP] ?: return "Upper body only"
        return when {
            r > 1.85f -> "Inverted triangle (V-shape)"
            r > 1.45f -> "Athletic / rectangle"
            r > 1.15f -> "Balanced / hourglass"
            else -> "Pear / triangle"
        }
    }

    fun describe(part: BodyPart): String {
        val r = ratios[part] ?: return "Not visible"
        return when (part) {
            BodyPart.SHOULDER_HIP -> when { r > 1.85f -> "Broad shoulders"; r > 1.45f -> "Shoulders a bit wider"; r > 1.15f -> "Even"; else -> "Wider hips" }
            BodyPart.LEG_TORSO -> when { r > 1.65f -> "Long legs"; r < 1.40f -> "Longer torso"; else -> "Balanced" }
            BodyPart.ARM_TORSO -> when { r > 1.18f -> "Long arms"; r < 0.98f -> "Shorter arms"; else -> "Average" }
            BodyPart.SHOULDER_HEAD -> when { r > 2.5f -> "Broad frame"; r < 2.15f -> "Slim frame"; else -> "Medium frame" }
            BodyPart.HEAD_NECK -> when { r > 0.54f -> "Longer neck"; r < 0.42f -> "Shorter neck"; else -> "Average" }
        }
    }

    companion object {
        fun measure(body: DetectedBody): BodyTraits {
            fun d(i: Int, j: Int) = hypot(body.x(i) - body.x(j), body.y(i) - body.y(j))
            fun mid(i: Int, j: Int) = floatArrayOf((body.x(i) + body.x(j)) / 2f, (body.y(i) + body.y(j)) / 2f)
            fun seen(vararg ids: Int) = ids.all { body.visible(it) }

            val torso = if (seen(Pose.SHOULDER_L, Pose.SHOULDER_R, Pose.HIP_L, Pose.HIP_R)) {
                val s = mid(Pose.SHOULDER_L, Pose.SHOULDER_R); val h = mid(Pose.HIP_L, Pose.HIP_R)
                hypot(s[0] - h[0], s[1] - h[1])
            } else null

            fun leg(hip: Int, knee: Int, ankle: Int) = if (seen(hip, knee, ankle)) d(hip, knee) + d(knee, ankle) else null
            fun arm(sh: Int, el: Int, wr: Int) = if (seen(sh, el, wr)) d(sh, el) + d(el, wr) else null
            val legs = listOfNotNull(leg(Pose.HIP_L, Pose.KNEE_L, Pose.ANKLE_L), leg(Pose.HIP_R, Pose.KNEE_R, Pose.ANKLE_R))
            val arms = listOfNotNull(arm(Pose.SHOULDER_L, Pose.ELBOW_L, Pose.WRIST_L), arm(Pose.SHOULDER_R, Pose.ELBOW_R, Pose.WRIST_R))
            val shoulders = if (seen(Pose.SHOULDER_L, Pose.SHOULDER_R)) d(Pose.SHOULDER_L, Pose.SHOULDER_R) else null
            val hips = if (seen(Pose.HIP_L, Pose.HIP_R)) d(Pose.HIP_L, Pose.HIP_R) else null
            val headNeck = if (seen(Pose.NOSE, Pose.SHOULDER_L, Pose.SHOULDER_R)) {
                val s = mid(Pose.SHOULDER_L, Pose.SHOULDER_R)
                hypot(body.x(Pose.NOSE) - s[0], body.y(Pose.NOSE) - s[1])
            } else null

            val ears = if (seen(Pose.EAR_L, Pose.EAR_R)) d(Pose.EAR_L, Pose.EAR_R) else null
            fun ratio(a: Float?, b: Float?) = if (a != null && b != null && b > 1f) a / b else null
            val ratios = mapOf(
                BodyPart.SHOULDER_HIP to ratio(shoulders, hips),
                BodyPart.LEG_TORSO to ratio(legs.maxOrNull(), torso),
                BodyPart.ARM_TORSO to ratio(arms.maxOrNull(), torso),
                // Head width (ear to ear) is the yardstick that works even when the hips are out of frame.
                BodyPart.SHOULDER_HEAD to ratio(shoulders, ears),
                BodyPart.HEAD_NECK to ratio(headNeck, shoulders),
            )
            return BodyTraits(ratios, fullBody = legs.isNotEmpty())
        }
    }
}

object BodyCompare {
    fun compare(a: BodyTraits, b: BodyTraits): List<BodyMatch> = BodyPart.entries.map { part ->
        val ra = a.ratios[part]; val rb = b.ratios[part]
        val score = if (ra != null && rb != null) {
            val z = (ra - rb) / part.sd
            (100f * exp(-0.33f * z * z)).roundToInt().coerceIn(3, 99)
        } else null
        BodyMatch(part, score, a.describe(part), b.describe(part))
    }

    fun overall(matches: List<BodyMatch>): Int? {
        val scores = matches.mapNotNull { it.score }
        return if (scores.size < 2) null else scores.average().roundToInt()
    }
}
