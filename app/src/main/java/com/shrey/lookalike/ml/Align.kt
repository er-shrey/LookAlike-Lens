package com.shrey.lookalike.ml

/**
 * 2D similarity transform (uniform scale + rotation + translation):
 *   u = a·x − b·y + tx
 *   v = b·x + a·y + ty
 * Kept as plain floats so it is unit-testable off-device.
 */
data class Similarity(val a: Float, val b: Float, val tx: Float, val ty: Float) {
    fun mapX(x: Float, y: Float) = a * x - b * y + tx
    fun mapY(x: Float, y: Float) = b * x + a * y + ty

    /** Row-major 3x3 values for android.graphics.Matrix.setValues. */
    fun values() = floatArrayOf(a, -b, tx, b, a, ty, 0f, 0f, 1f)

    /** Applies this transform to interleaved (x, y, z) points; z is scaled by the transform's scale. */
    fun mapPoints3(points: FloatArray): FloatArray {
        val scale = kotlin.math.sqrt(a * a + b * b)
        val out = FloatArray(points.size)
        var i = 0
        while (i < points.size) {
            val x = points[i]; val y = points[i + 1]
            out[i] = mapX(x, y); out[i + 1] = mapY(x, y); out[i + 2] = points[i + 2] * scale
            i += 3
        }
        return out
    }
}

object Align {
    /** ArcFace 112×112 reference points: image-left eye, image-right eye, nose tip, mouth left, mouth right. */
    val ARCFACE_112 = floatArrayOf(
        38.2946f, 51.6963f,
        73.5318f, 51.5014f,
        56.0252f, 71.7366f,
        41.5493f, 92.3655f,
        70.7299f, 92.2041f,
    )

    /** ArcFace template scaled into a square of [size] px, with the face taking [faceFraction] of it. */
    fun template(size: Int, faceFraction: Float = 0.62f): FloatArray {
        val k = size * faceFraction / 112f
        val offX = size / 2f - 56f * k
        val offY = size * 0.5f - 62f * k
        return FloatArray(ARCFACE_112.size) { i -> if (i % 2 == 0) ARCFACE_112[i] * k + offX else ARCFACE_112[i] * k + offY }
    }

    /** Least-squares similarity transform taking interleaved (x, y) [src] points onto [dst]. */
    fun similarity(src: FloatArray, dst: FloatArray): Similarity {
        require(src.size == dst.size && src.size >= 4 && src.size % 2 == 0)
        val n = src.size / 2
        var mx = 0f; var my = 0f; var mu = 0f; var mv = 0f
        for (i in 0 until n) {
            mx += src[2 * i]; my += src[2 * i + 1]; mu += dst[2 * i]; mv += dst[2 * i + 1]
        }
        mx /= n; my /= n; mu /= n; mv /= n
        var numA = 0f; var numB = 0f; var den = 0f
        for (i in 0 until n) {
            val xc = src[2 * i] - mx; val yc = src[2 * i + 1] - my
            val uc = dst[2 * i] - mu; val vc = dst[2 * i + 1] - mv
            numA += xc * uc + yc * vc
            numB += xc * vc - yc * uc
            den += xc * xc + yc * yc
        }
        val a = numA / den
        val b = numB / den
        return Similarity(a, b, mu - (a * mx - b * my), mv - (b * mx + a * my))
    }
}
