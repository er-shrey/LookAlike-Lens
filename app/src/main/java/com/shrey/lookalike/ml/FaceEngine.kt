package com.shrey.lookalike.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One face found in a photo: 478 MediaPipe mesh points as interleaved pixel (x, y, z). */
class DetectedFace(val points: FloatArray) {
    val box: RectF = run {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until points.size / 3) {
            l = min(l, points[3 * i]); r = max(r, points[3 * i])
            t = min(t, points[3 * i + 1]); b = max(b, points[3 * i + 1])
        }
        RectF(l, t, r, b)
    }

    fun x(i: Int) = points[3 * i]
    fun y(i: Int) = points[3 * i + 1]

    /** The five ArcFace points, ordered by image position so mirrored selfies still align. */
    fun fivePoints(): FloatArray {
        val (eyeL, eyeR) = if (x(Mesh.IRIS_A) < x(Mesh.IRIS_B)) Mesh.IRIS_A to Mesh.IRIS_B else Mesh.IRIS_B to Mesh.IRIS_A
        val (mouthL, mouthR) = if (x(Mesh.MOUTH_A) < x(Mesh.MOUTH_B)) Mesh.MOUTH_A to Mesh.MOUTH_B else Mesh.MOUTH_B to Mesh.MOUTH_A
        return floatArrayOf(
            x(eyeL), y(eyeL), x(eyeR), y(eyeR), x(Mesh.NOSE_TIP), y(Mesh.NOSE_TIP),
            x(mouthL), y(mouthL), x(mouthR), y(mouthR),
        )
    }
}

/** A face warped onto the shared template: [bitmap] is [size]² and [points] are the mesh in that frame. */
class AlignedFace(val bitmap: Bitmap, val points: FloatArray, val size: Int)

/** A detected body pose: 33 MediaPipe points as interleaved pixel (x, y) plus per-point visibility. */
class DetectedBody(val points: FloatArray, val visibility: FloatArray) {
    fun x(i: Int) = points[2 * i]
    fun y(i: Int) = points[2 * i + 1]
    fun visible(i: Int) = visibility[i] >= 0.5f
}

/**
 * Wraps the on-device models: MediaPipe Face Landmarker (mesh), MediaPipe Pose Landmarker (body), and
 * InsightFace MobileFaceNet (w600k_mbf, 512-d identity embedding) through ONNX Runtime.
 * All calls are blocking; callers run them off the main thread. Access is serialized.
 */
class FaceEngine(private val context: Context) {
    private val lock = Any()
    private var faceLandmarker: FaceLandmarker? = null
    private var poseLandmarker: PoseLandmarker? = null
    private var ortEnv: OrtEnvironment? = null
    private var ortSession: OrtSession? = null

    private fun landmarker(): FaceLandmarker = faceLandmarker ?: FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(MAX_FACES)
            .setMinFaceDetectionConfidence(0.5f)
            .setMinFacePresenceConfidence(0.5f)
            .build(),
    ).also { faceLandmarker = it }

    private fun pose(): PoseLandmarker = poseLandmarker ?: PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose_landmarker_lite.task").build())
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(4)
            .setMinPoseDetectionConfidence(0.5f)
            .build(),
    ).also { poseLandmarker = it }

    private fun session(): OrtSession = ortSession ?: run {
        val env = OrtEnvironment.getEnvironment().also { ortEnv = it }
        val bytes = context.assets.open("w600k_mbf.onnx").use { it.readBytes() }
        env.createSession(bytes, OrtSession.SessionOptions())
    }.also { ortSession = it }

    /** Loads every model now so the first comparison doesn't stall. */
    fun warmUp() = synchronized(lock) { landmarker(); session(); Unit }

    /** All faces in [bitmap], biggest first. [bitmap] must be ARGB_8888. */
    fun detectFaces(bitmap: Bitmap): List<DetectedFace> = synchronized(lock) {
        val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
        val result = landmarker().detect(BitmapImageBuilder(bitmap).build())
        result.faceLandmarks().map { marks ->
            val pts = FloatArray(marks.size * 3)
            marks.forEachIndexed { i, m ->
                pts[3 * i] = m.x() * w; pts[3 * i + 1] = m.y() * h; pts[3 * i + 2] = m.z() * w
            }
            DetectedFace(pts)
        }.sortedByDescending { it.box.width() * it.box.height() }
    }

    /** All bodies in [bitmap], biggest first. */
    fun detectBodies(bitmap: Bitmap): List<DetectedBody> = synchronized(lock) {
        val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
        val result = pose().detect(BitmapImageBuilder(bitmap).build())
        result.landmarks().map { marks ->
            val pts = FloatArray(marks.size * 2)
            val vis = FloatArray(marks.size)
            marks.forEachIndexed { i, m ->
                pts[2 * i] = m.x() * w; pts[2 * i + 1] = m.y() * h
                // A point MediaPipe placed outside the frame was guessed, not seen.
                val inside = m.x() in 0f..1f && m.y() in 0f..1f
                vis[i] = if (inside) m.visibility().orElse(1f) else 0f
            }
            DetectedBody(pts, vis)
        }.sortedByDescending { body ->
            val xs = (0 until body.points.size / 2).map { body.x(it) }
            val ys = (0 until body.points.size / 2).map { body.y(it) }
            (xs.max() - xs.min()) * (ys.max() - ys.min())
        }
    }

    /** Warps [face] onto the template so eyes, nose and mouth land on the same pixels for every face. */
    fun align(bitmap: Bitmap, face: DetectedFace, size: Int, faceFraction: Float = 0.62f): AlignedFace {
        val dst = if (size == 112) Align.ARCFACE_112 else Align.template(size, faceFraction)
        val t = Align.similarity(face.fivePoints(), dst)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { setValues(t.values()) }
        Canvas(out).drawBitmap(bitmap, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return AlignedFace(out, t.mapPoints3(face.points), size)
    }

    /** L2-normalized 512-d identity embedding (original + mirrored crop, summed). */
    fun embed(bitmap: Bitmap, face: DetectedFace): FloatArray = synchronized(lock) {
        val crop = align(bitmap, face, 112).bitmap
        val px = IntArray(112 * 112)
        crop.getPixels(px, 0, 112, 0, 0, 112, 112)
        val plane = 112 * 112
        val input = FloatArray(2 * 3 * plane)
        for (y in 0 until 112) for (x in 0 until 112) {
            val c = px[y * 112 + x]
            val r = ((c shr 16) and 0xFF).toFloat()
            val g = ((c shr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            val i = y * 112 + x
            val iFlip = y * 112 + (111 - x)
            input[i] = (r - 127.5f) / 127.5f
            input[plane + i] = (g - 127.5f) / 127.5f
            input[2 * plane + i] = (b - 127.5f) / 127.5f
            input[3 * plane + iFlip] = (r - 127.5f) / 127.5f
            input[4 * plane + iFlip] = (g - 127.5f) / 127.5f
            input[5 * plane + iFlip] = (b - 127.5f) / 127.5f
        }
        val s = session()
        val env = ortEnv!!
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(2, 3, 112, 112)).use { tensor ->
            s.run(mapOf(s.inputNames.first() to tensor)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val rows = out[0].value as Array<FloatArray>
                val e = FloatArray(rows[0].size) { rows[0][it] + rows[1][it] }
                val norm = sqrt(e.fold(0f) { acc, v -> acc + v * v })
                for (k in e.indices) e[k] /= norm
                e
            }
        }
    }

    fun close() = synchronized(lock) {
        faceLandmarker?.close(); poseLandmarker?.close(); ortSession?.close()
        faceLandmarker = null; poseLandmarker = null; ortSession = null
    }

    companion object {
        const val MAX_FACES = 6
    }
}
