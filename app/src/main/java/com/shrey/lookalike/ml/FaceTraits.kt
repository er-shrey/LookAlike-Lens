package com.shrey.lookalike.ml

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** MediaPipe face-mesh landmark indices used here. */
object Mesh {
    const val IRIS_A = 468
    const val IRIS_B = 473
    const val NOSE_TIP = 1
    const val MOUTH_A = 61
    const val MOUTH_B = 291

    // Eyes (outer corner, inner corner, top lid, bottom lid) for each side.
    val EYE_1 = intArrayOf(33, 133, 159, 145)
    val EYE_2 = intArrayOf(263, 362, 386, 374)

    // Upper brow outline, outer → inner.
    val BROW_1 = intArrayOf(70, 63, 105, 66, 107)
    val BROW_2 = intArrayOf(300, 293, 334, 296, 336)

    const val NASION = 168
    const val SUBNASALE = 2
    const val ALA_1 = 98
    const val ALA_2 = 327

    const val LIP_TOP = 0
    const val LIP_UPPER_INNER = 13
    const val LIP_LOWER_INNER = 14
    const val LIP_BOTTOM = 17

    const val FOREHEAD_TOP = 10
    const val CHIN = 152
    const val CHEEK_1 = 234
    const val CHEEK_2 = 454
    const val JAW_1 = 172
    const val JAW_2 = 397
    const val CHIN_SIDE_1 = 149
    const val CHIN_SIDE_2 = 378
    const val TEMPLE_1 = 54
    const val TEMPLE_2 = 284

    val SKIN_SAMPLES = intArrayOf(50, 280, 205, 425)
    val IRIS_RING_1 = intArrayOf(469, 470, 471, 472)
    val IRIS_RING_2 = intArrayOf(474, 475, 476, 477)
}

enum class Feature(val label: String) {
    EYES("Eyes"),
    BROWS("Eyebrows"),
    NOSE("Nose"),
    LIPS("Lips & smile"),
    FACE_SHAPE("Face shape"),
    JAW("Jawline & chin"),
    SKIN("Skin tone"),
    EYE_COLOUR("Eye colour"),
}

/** One measurement with the spread expected across different people (used to judge "how different"). */
private class Spec(val key: String, val sd: Float)

// Spreads measured across different adults on front-facing portraits (see CalibrationTest).
private val FEATURE_SPECS: Map<Feature, List<Spec>> = mapOf(
    Feature.EYES to listOf(Spec("eyeWidth", 0.013f), Spec("eyeOpen", 0.035f), Spec("eyeTilt", 1.8f), Spec("eyeGap", 0.012f)),
    Feature.BROWS to listOf(Spec("browHeight", 0.018f), Spec("browArch", 0.008f), Spec("browLength", 0.016f), Spec("browTilt", 2.5f)),
    Feature.NOSE to listOf(Spec("noseWidth", 0.04f), Spec("noseLength", 0.028f), Spec("noseRatio", 0.04f)),
    Feature.LIPS to listOf(Spec("mouthWidth", 0.10f), Spec("upperLip", 0.011f), Spec("lowerLip", 0.02f), Spec("lipRatio", 0.09f)),
    Feature.FACE_SHAPE to listOf(Spec("faceLength", 0.035f), Spec("foreheadRatio", 0.035f), Spec("cheekWidth", 0.08f), Spec("midLower", 0.06f)),
    Feature.JAW to listOf(Spec("jawRatio", 0.022f), Spec("chinRatio", 0.022f), Spec("chinLength", 0.05f), Spec("jawAngle", 3f)),
)

/** Everything measured on one face. Geometric values are in units of the distance between the pupils. */
class FaceTraits(
    val measures: Map<String, Float>,
    val skinLab: FloatArray,
    val eyeLab: FloatArray,
    /** How far the head is turned, 0 = facing the camera; above ~0.35 the comparison gets shaky. */
    val turn: Float,
) {
    val isTurned get() = turn > 0.35f

    fun describe(feature: Feature): String = when (feature) {
        Feature.EYES -> listOfNotNull(
            when { m("eyeOpen") > 0.36f -> "Round"; m("eyeOpen") < 0.29f -> "Narrow"; else -> "Almond" },
            when { m("eyeGap") > 0.533f -> "wide-set"; m("eyeGap") < 0.51f -> "close-set"; else -> null },
            when { m("eyeTilt") > 5.5f -> "upturned"; m("eyeTilt") < 1.5f -> "downturned"; else -> null },
        ).joinToString(", ")
        Feature.BROWS -> listOfNotNull(
            when { m("browArch") > 0.085f -> "High arch"; m("browArch") < 0.07f -> "Straight"; else -> "Soft arch" },
            when { m("browHeight") > 0.25f -> "high-set"; m("browHeight") < 0.215f -> "low-set"; else -> null },
        ).joinToString(", ")
        Feature.NOSE -> listOfNotNull(
            when { m("noseWidth") > 0.60f -> "Broad"; m("noseWidth") < 0.53f -> "Narrow"; else -> "Medium" },
            when { m("noseLength") > 0.77f -> "long"; m("noseLength") < 0.72f -> "short"; else -> null },
        ).joinToString(", ")
        Feature.LIPS -> {
            val full = m("upperLip") + m("lowerLip")
            listOfNotNull(
                when { full > 0.185f -> "Full lips"; full < 0.14f -> "Thin lips"; else -> "Medium lips" },
                when { m("mouthWidth") > 0.95f -> "wide smile"; m("mouthWidth") < 0.78f -> "small mouth"; else -> null },
            ).joinToString(", ")
        }
        Feature.FACE_SHAPE -> faceShape()
        Feature.JAW -> listOfNotNull(
            when { m("jawRatio") > 0.835f -> "Strong, square jaw"; m("jawRatio") < 0.80f -> "Tapered jaw"; else -> "Balanced jaw" },
            when { m("chinLength") > 0.60f -> "long chin"; m("chinLength") < 0.50f -> "short chin"; else -> null },
        ).joinToString(", ")
        Feature.SKIN -> skinWord(skinLab)
        Feature.EYE_COLOUR -> eyeWord(eyeLab)
    }

    fun faceShape(): String {
        val length = m("faceLength")
        val jaw = m("jawRatio")
        val forehead = m("foreheadRatio")
        return when {
            length > 1.22f -> "Long"
            jaw > 0.835f && length < 1.20f -> "Square"
            forehead > jaw + 0.08f && m("chinRatio") < 0.43f -> "Heart"
            length < 1.13f -> "Round"
            else -> "Oval"
        }
    }

    private fun m(key: String) = measures.getValue(key)

    companion object {
        fun measure(bitmap: Bitmap, face: DetectedFace): FaceTraits {
            // Work in a frame where the pupils are 1 unit apart and level.
            val t = Align.similarity(
                floatArrayOf(face.x(Mesh.IRIS_A), face.y(Mesh.IRIS_A), face.x(Mesh.IRIS_B), face.y(Mesh.IRIS_B)),
                if (face.x(Mesh.IRIS_A) < face.x(Mesh.IRIS_B)) floatArrayOf(0f, 0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f, 0f),
            )
            val p = t.mapPoints3(face.points)
            fun x(i: Int) = p[3 * i]
            fun y(i: Int) = p[3 * i + 1]
            fun d(i: Int, j: Int) = hypot(x(i) - x(j), y(i) - y(j))
            fun avg(a: Float, b: Float) = (a + b) / 2f

            fun eye(e: IntArray): FloatArray {
                val w = d(e[0], e[1])
                val h = d(e[2], e[3])
                val outerUp = y(e[1]) - y(e[0]) // positive when the outer corner sits higher
                val tilt = Math.toDegrees(atan2(outerUp.toDouble(), abs(x(e[1]) - x(e[0])).toDouble())).toFloat()
                return floatArrayOf(w, h / w, tilt)
            }
            val e1 = eye(Mesh.EYE_1); val e2 = eye(Mesh.EYE_2)

            fun brow(b: IntArray, e: IntArray): FloatArray {
                val peak = b[2]
                val lineY = (y(b[0]) + y(b[4])) / 2f
                val arch = lineY - y(peak)
                val height = y(e[2]) - y(peak)
                val tilt = Math.toDegrees(atan2((y(b[4]) - y(b[0])).toDouble(), abs(x(b[4]) - x(b[0])).toDouble())).toFloat()
                return floatArrayOf(height, arch, d(b[0], b[4]), tilt)
            }
            val b1 = brow(Mesh.BROW_1, Mesh.EYE_1); val b2 = brow(Mesh.BROW_2, Mesh.EYE_2)

            val noseW = d(Mesh.ALA_1, Mesh.ALA_2)
            val noseL = d(Mesh.NASION, Mesh.SUBNASALE)
            val upper = d(Mesh.LIP_TOP, Mesh.LIP_UPPER_INNER)
            val lower = d(Mesh.LIP_LOWER_INNER, Mesh.LIP_BOTTOM)
            val cheekW = d(Mesh.CHEEK_1, Mesh.CHEEK_2)
            val jawW = d(Mesh.JAW_1, Mesh.JAW_2)
            val chinW = d(Mesh.CHIN_SIDE_1, Mesh.CHIN_SIDE_2)
            val foreheadW = d(Mesh.TEMPLE_1, Mesh.TEMPLE_2)
            val faceH = d(Mesh.FOREHEAD_TOP, Mesh.CHIN)
            val jawAngle = avg(
                angleAt(x(Mesh.JAW_1), y(Mesh.JAW_1), x(Mesh.CHEEK_1), y(Mesh.CHEEK_1), x(Mesh.CHIN), y(Mesh.CHIN)),
                angleAt(x(Mesh.JAW_2), y(Mesh.JAW_2), x(Mesh.CHEEK_2), y(Mesh.CHEEK_2), x(Mesh.CHIN), y(Mesh.CHIN)),
            )

            val measures = mapOf(
                "eyeWidth" to avg(e1[0], e2[0]),
                "eyeOpen" to avg(e1[1], e2[1]),
                "eyeTilt" to avg(e1[2], e2[2]),
                "eyeGap" to d(Mesh.EYE_1[1], Mesh.EYE_2[1]),
                "browHeight" to avg(b1[0], b2[0]),
                "browArch" to avg(b1[1], b2[1]),
                "browLength" to avg(b1[2], b2[2]),
                "browTilt" to avg(b1[3], b2[3]),
                "noseWidth" to noseW,
                "noseLength" to noseL,
                "noseRatio" to noseW / noseL,
                "mouthWidth" to d(Mesh.MOUTH_A, Mesh.MOUTH_B),
                "upperLip" to upper,
                "lowerLip" to lower,
                "lipRatio" to upper / max(lower, 0.01f),
                "faceLength" to faceH / cheekW,
                "foreheadRatio" to foreheadW / cheekW,
                "cheekWidth" to cheekW,
                "midLower" to noseL / max(d(Mesh.SUBNASALE, Mesh.CHIN), 0.01f),
                "jawRatio" to jawW / cheekW,
                "chinRatio" to chinW / cheekW,
                "chinLength" to d(Mesh.LIP_BOTTOM, Mesh.CHIN),
                "jawAngle" to jawAngle,
            )

            // Head turn: how far the nose tip sits from the midpoint between the cheeks.
            val mid = (x(Mesh.CHEEK_1) + x(Mesh.CHEEK_2)) / 2f
            val turn = abs(x(Mesh.NOSE_TIP) - mid) / max(cheekW, 0.01f) * 2f

            val pupilPx = hypot(face.x(Mesh.IRIS_A) - face.x(Mesh.IRIS_B), face.y(Mesh.IRIS_A) - face.y(Mesh.IRIS_B))
            val skin = Colour.median(bitmap, Mesh.SKIN_SAMPLES.map { face.x(it) to face.y(it) }, pupilPx * 0.07f)
            val eye = Colour.iris(bitmap, face)
            return FaceTraits(measures, Colour.toLab(skin), Colour.toLab(eye), turn)
        }

        /** Angle (degrees) at vertex (vx, vy) between rays to (ax, ay) and (bx, by). */
        private fun angleAt(vx: Float, vy: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val a1 = atan2((ay - vy).toDouble(), (ax - vx).toDouble())
            val a2 = atan2((by - vy).toDouble(), (bx - vx).toDouble())
            var deg = Math.toDegrees(abs(a1 - a2)).toFloat()
            if (deg > 180f) deg = 360f - deg
            return deg
        }

        fun skinWord(lab: FloatArray): String {
            val l = lab[0]
            val tone = when { l > 72f -> "Fair"; l > 62f -> "Light"; l > 50f -> "Medium"; l > 38f -> "Tan"; else -> "Deep" }
            val under = when { lab[2] > lab[1] * 1.6f -> "warm"; lab[2] < lab[1] * 0.9f -> "cool"; else -> "neutral" }
            return "$tone, $under"
        }

        fun eyeWord(lab: FloatArray): String {
            val l = lab[0]; val a = lab[1]; val b = lab[2]
            val chroma = hypot(a, b)
            val hue = Math.toDegrees(atan2(b.toDouble(), a.toDouble())).toFloat()
            // Photos rarely show true iris colour (shadow, white balance), so the buckets are broad.
            return when {
                b < -2f -> "Blue"
                b < 4.5f && l >= 30f -> "Blue / grey"
                hue in 95f..160f && chroma > 6f -> "Green"
                l < 30f -> "Dark brown"
                b > 9f && l > 40f -> "Hazel"
                else -> "Brown"
            }
        }
    }
}

/** How alike two faces are on one feature. [score] is 0–100. */
data class FeatureMatch(val feature: Feature, val score: Int, val a: String, val b: String)

object FaceCompare {
    fun features(a: FaceTraits, b: FaceTraits): List<FeatureMatch> {
        val geometric = FEATURE_SPECS.map { (feature, specs) ->
            val d2 = specs.map { s ->
                val diff = (a.measures.getValue(s.key) - b.measures.getValue(s.key)) / s.sd
                diff * diff
            }.average().toFloat()
            FeatureMatch(feature, closeness(d2), a.describe(feature), b.describe(feature))
        }
        val skin = FeatureMatch(Feature.SKIN, colourCloseness(Colour.deltaE(a.skinLab, b.skinLab), 14f), a.describe(Feature.SKIN), b.describe(Feature.SKIN))
        val eye = FeatureMatch(Feature.EYE_COLOUR, colourCloseness(Colour.deltaE(a.eyeLab, b.eyeLab), 16f), a.describe(Feature.EYE_COLOUR), b.describe(Feature.EYE_COLOUR))
        return geometric + skin + eye
    }

    /**
     * Mean squared z-distance → 0..100. Two random people average d² ≈ 2 (≈ 50 %);
     * the same person photographed twice usually stays under 0.5 (≈ 85 %+).
     */
    fun closeness(d2: Float): Int = (100f * exp(-0.33f * d2)).roundToInt().coerceIn(3, 99)

    private fun colourCloseness(deltaE: Float, scale: Float): Int =
        (100f * exp(-(deltaE / scale).pow(2) * 0.35f)).roundToInt().coerceIn(3, 99)
}

object Colour {
    /** Per-channel median RGB of disks of [radius] px around [centres]. */
    fun median(bitmap: Bitmap, centres: List<Pair<Float, Float>>, radius: Float): Int {
        val rs = ArrayList<Int>(); val gs = ArrayList<Int>(); val bs = ArrayList<Int>()
        val r = max(1, radius.roundToInt())
        for ((cx, cy) in centres) {
            for (dy in -r..r) for (dx in -r..r) {
                if (dx * dx + dy * dy > r * r) continue
                val px = cx.roundToInt() + dx; val py = cy.roundToInt() + dy
                if (px !in 0 until bitmap.width || py !in 0 until bitmap.height) continue
                val c = bitmap.getPixel(px, py)
                rs += (c shr 16) and 0xFF; gs += (c shr 8) and 0xFF; bs += c and 0xFF
            }
        }
        if (rs.isEmpty()) return 0xFF808080.toInt()
        rs.sort(); gs.sort(); bs.sort()
        return (0xFF shl 24) or (rs[rs.size / 2] shl 16) or (gs[gs.size / 2] shl 8) or bs[bs.size / 2]
    }

    /**
     * Iris colour: pixels in the ring between pupil and iris edge of both eyes, skipping specular highlights
     * and the darkest (pupil, lashes) quarter.
     */
    fun iris(bitmap: Bitmap, face: DetectedFace): Int {
        val samples = ArrayList<IntArray>()
        for ((centre, ring) in listOf(Mesh.IRIS_A to Mesh.IRIS_RING_1, Mesh.IRIS_B to Mesh.IRIS_RING_2)) {
            val cx = face.x(centre); val cy = face.y(centre)
            val radius = ring.map { hypot(face.x(it) - cx, face.y(it) - cy) }.average().toFloat()
            val r = max(2, radius.roundToInt())
            for (dy in -r..r) for (dx in -r..r) {
                val dist = sqrt((dx * dx + dy * dy).toFloat())
                if (dist < radius * 0.40f || dist > radius * 0.85f) continue
                val px = cx.roundToInt() + dx; val py = cy.roundToInt() + dy
                if (px !in 0 until bitmap.width || py !in 0 until bitmap.height) continue
                val c = bitmap.getPixel(px, py)
                samples += intArrayOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
            }
        }
        if (samples.isEmpty()) return 0xFF402a20.toInt()
        val sorted = samples.sortedBy { it[0] + it[1] + it[2] }
        val kept = sorted.subList(sorted.size / 4, max(sorted.size / 4 + 1, sorted.size * 9 / 10))
        val r = kept.map { it[0] }.average().roundToInt()
        val g = kept.map { it[1] }.average().roundToInt()
        val b = kept.map { it[2] }.average().roundToInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** sRGB → CIELAB (D65). */
    fun toLab(argb: Int): FloatArray {
        fun lin(c: Int): Double { val v = c / 255.0; return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
        val r = lin((argb shr 16) and 0xFF); val g = lin((argb shr 8) and 0xFF); val b = lin(argb and 0xFF)
        val x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883
        fun f(t: Double) = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116.0
        return floatArrayOf((116 * f(y) - 16).toFloat(), (500 * (f(x) - f(y))).toFloat(), (200 * (f(y) - f(z))).toFloat())
    }

    fun deltaE(a: FloatArray, b: FloatArray): Float =
        sqrt((a[0] - b[0]).pow(2) + (a[1] - b[1]).pow(2) + (a[2] - b[2]).pow(2))

    fun fromLabish(lab: FloatArray): Int {
        // Inverse of toLab, for drawing a swatch.
        val fy = (lab[0] + 16.0) / 116.0
        val fx = fy + lab[1] / 500.0
        val fz = fy - lab[2] / 200.0
        fun inv(t: Double) = if (t.pow(3) > 0.008856) t.pow(3) else (t - 16.0 / 116.0) / 7.787
        val x = inv(fx) * 0.95047; val y = inv(fy); val z = inv(fz) * 1.08883
        val rl = 3.2406 * x - 1.5372 * y - 0.4986 * z
        val gl = -0.9689 * x + 1.8758 * y + 0.0415 * z
        val bl = 0.0557 * x - 0.2040 * y + 1.0570 * z
        fun gam(v: Double): Int {
            val c = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - 0.055
            return (c * 255).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (gam(rl) shl 16) or (gam(gl) shl 8) or gam(bl)
    }
}

/** Maps an ArcFace cosine similarity to a friendly 0–100 "looks alike" percentage. */
object MatchScale {
    // (cosine, percent) anchors. Strangers sit near cos 0.0–0.15, family/lookalikes 0.25–0.45,
    // the same person in different photos 0.45+.
    private val anchors = floatArrayOf(
        -0.20f, 2f,
        0.00f, 12f,
        0.10f, 25f,
        0.20f, 42f,
        0.30f, 60f,
        0.40f, 76f,
        0.50f, 88f,
        0.65f, 96f,
        0.80f, 99f,
    )

    fun percent(cos: Float): Int {
        if (cos <= anchors[0]) return anchors[1].roundToInt()
        var i = 0
        while (i + 2 < anchors.size) {
            val x0 = anchors[i]; val y0 = anchors[i + 1]; val x1 = anchors[i + 2]; val y1 = anchors[i + 3]
            if (cos <= x1) return (y0 + (y1 - y0) * (cos - x0) / (x1 - x0)).roundToInt()
            i += 2
        }
        return anchors.last().roundToInt()
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    fun verdict(percent: Int): String = when {
        percent >= 90 -> "Practically twins!"
        percent >= 75 -> "Striking resemblance"
        percent >= 60 -> "Clearly look alike"
        percent >= 45 -> "Some family vibes"
        percent >= 30 -> "A little alike"
        else -> "Not much alike"
    }

}
