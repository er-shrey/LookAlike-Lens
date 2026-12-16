package com.shrey.lookalike

import com.google.common.truth.Truth.assertThat
import com.shrey.lookalike.ml.Align
import com.shrey.lookalike.ml.Colour
import com.shrey.lookalike.ml.FaceCompare
import com.shrey.lookalike.ml.MatchScale
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ScoringTest {
    @Test
    fun similarityRecoversKnownTransform() {
        val angle = 0.3f; val scale = 1.7f
        val a = scale * cos(angle); val b = scale * sin(angle)
        val src = Align.ARCFACE_112
        val dst = FloatArray(src.size) { i ->
            val x = src[i - i % 2]; val y = src[i - i % 2 + 1]
            if (i % 2 == 0) a * x - b * y + 12f else b * x + a * y - 7f
        }
        val t = Align.similarity(src, dst)
        assertThat(t.a).isWithin(1e-4f).of(a)
        assertThat(t.b).isWithin(1e-4f).of(b)
        assertThat(t.tx).isWithin(1e-3f).of(12f)
        assertThat(t.ty).isWithin(1e-3f).of(-7f)
    }

    @Test
    fun matchScaleIsMonotonicAndBounded() {
        var last = -1
        var c = -0.5f
        while (c <= 1f) {
            val p = MatchScale.percent(c)
            assertThat(p).isAtLeast(last)
            assertThat(p).isIn(0..100)
            last = p
            c += 0.01f
        }
        // Calibration points from the test portraits: strangers low, twins high.
        assertThat(MatchScale.percent(0.05f)).isLessThan(25)
        assertThat(MatchScale.percent(0.60f)).isAtLeast(90)
    }

    @Test
    fun closenessFallsWithDistance() {
        assertThat(FaceCompare.closeness(0f)).isEqualTo(99)
        assertThat(FaceCompare.closeness(2f)).isIn(45..60)
        assertThat(FaceCompare.closeness(10f)).isLessThan(10)
    }

    @Test
    fun labRoundTrips() {
        val argb = 0xFFC08A6B.toInt()
        val back = Colour.fromLabish(Colour.toLab(argb))
        for (shift in intArrayOf(16, 8, 0)) {
            assertThat((back shr shift) and 0xFF).isWithin(1).of((argb shr shift) and 0xFF)
        }
    }
}
