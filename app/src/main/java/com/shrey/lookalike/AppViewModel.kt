package com.shrey.lookalike

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shrey.lookalike.ml.AlignedFace
import com.shrey.lookalike.ml.BodyCompare
import com.shrey.lookalike.ml.BodyMatch
import com.shrey.lookalike.ml.BodyTraits
import com.shrey.lookalike.ml.DetectedBody
import com.shrey.lookalike.ml.DetectedFace
import com.shrey.lookalike.ml.FaceCompare
import com.shrey.lookalike.ml.FaceTraits
import com.shrey.lookalike.ml.Feature
import com.shrey.lookalike.ml.FeatureMatch
import com.shrey.lookalike.ml.MatchScale
import com.shrey.lookalike.ml.Pose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Mode(
    val title: String,
    val subtitle: String,
    val slotLabels: List<String>,
    val maxSlots: Int,
    val body: Boolean = false,
) {
    PAIR("Face match", "How alike are two faces?", listOf("Person 1", "Person 2"), 2),
    PARENTS("Who do I look like?", "A child against both parents", listOf("Child", "Mum", "Dad"), 3),
    GROUP("Group match", "Who looks most alike in 3 to 5 people", listOf("Person 1", "Person 2", "Person 3"), 5),
    THEN_NOW("Then & now", "A childhood photo against today", listOf("Then", "Now"), 2),
    BODY("Body match", "Compare body shape and proportions", listOf("Person 1", "Person 2"), 2, body = true),
}

class FaceSample(val source: Bitmap, val face: DetectedFace, val aligned: AlignedFace, val embedding: FloatArray, val traits: FaceTraits)
class BodySample(val preview: Bitmap, val body: DetectedBody, val traits: BodyTraits)

sealed interface SlotState {
    data object Empty : SlotState
    data object Loading : SlotState
    data class Error(val message: String) : SlotState
    class ChooseFace(val bitmap: Bitmap, val faces: List<DetectedFace>) : SlotState
    class ChooseBody(val bitmap: Bitmap, val bodies: List<DetectedBody>) : SlotState
    class Face(val sample: FaceSample) : SlotState
    class Body(val sample: BodySample) : SlotState
}

class Slot(label: String) {
    var name by mutableStateOf(label)
    var state by mutableStateOf<SlotState>(SlotState.Empty)
}

class Person(val name: String, val sample: FaceSample)

sealed interface MatchResult {
    class Pair(val a: Person, val b: Person, val percent: Int, val identity: Int, val features: List<FeatureMatch>, val thenNow: Boolean) : MatchResult
    class Parents(
        val child: Person, val p1: Person, val p2: Person,
        val pct1: Int, val pct2: Int, val share1: Int,
        /** feature → score against parent 1, score against parent 2 */
        val features: List<Triple<Feature, Int, Int>>,
    ) : MatchResult
    class Group(val people: List<Person>, val matrix: Array<IntArray>) : MatchResult {
        fun pairs() = people.indices.flatMap { i -> (i + 1 until people.size).map { j -> Triple(i, j, matrix[i][j]) } }
    }
    class Body(val nameA: String, val nameB: String, val a: BodySample, val b: BodySample, val overall: Int?, val matches: List<BodyMatch>) : MatchResult
}

sealed interface Screen {
    data object Home : Screen
    data class Setup(val mode: Mode) : Screen
    class Result(val result: MatchResult) : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val engine = (app as LookAlikeApp).engine

    val stack = mutableStateListOf<Screen>(Screen.Home)
    val slots = mutableStateListOf<Slot>()
    var comparing by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch(Dispatchers.Default) { runCatching { engine.warmUp() } }
    }

    val screen get() = stack.last()

    fun open(mode: Mode) {
        slots.clear()
        mode.slotLabels.forEach { slots += Slot(it) }
        stack += Screen.Setup(mode)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun addSlot(mode: Mode) {
        if (slots.size < mode.maxSlots) slots += Slot("Person ${slots.size + 1}")
    }

    fun removeSlot(slot: Slot) {
        slots.remove(slot)
    }

    fun clearSlot(slot: Slot) {
        slot.state = SlotState.Empty
    }

    fun load(slot: Slot, uri: Uri, body: Boolean) {
        slot.state = SlotState.Loading
        viewModelScope.launch {
            slot.state = withContext(Dispatchers.Default) {
                try {
                    val bitmap = decode(uri)
                    if (body) {
                        val bodies = engine.detectBodies(bitmap)
                        when (bodies.size) {
                            0 -> SlotState.Error("No person found. Use a photo that shows the whole body.")
                            1 -> SlotState.Body(bodySample(bitmap, bodies[0]))
                            else -> SlotState.ChooseBody(bitmap, bodies)
                        }
                    } else {
                        val faces = engine.detectFaces(bitmap)
                        when (faces.size) {
                            0 -> SlotState.Error("No face found. Try a clearer, front-facing photo.")
                            1 -> SlotState.Face(faceSample(bitmap, faces[0]))
                            else -> SlotState.ChooseFace(bitmap, faces)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "load failed", e)
                    SlotState.Error("Couldn't read that photo.")
                }
            }
        }
    }

    fun chooseFace(slot: Slot, bitmap: Bitmap, face: DetectedFace) {
        slot.state = SlotState.Loading
        viewModelScope.launch {
            slot.state = withContext(Dispatchers.Default) { SlotState.Face(faceSample(bitmap, face)) }
        }
    }

    fun chooseBody(slot: Slot, bitmap: Bitmap, body: DetectedBody) {
        slot.state = SlotState.Loading
        viewModelScope.launch {
            slot.state = withContext(Dispatchers.Default) { SlotState.Body(bodySample(bitmap, body)) }
        }
    }

    fun canCompare(): Boolean = slots.size >= 2 && slots.all { it.state is SlotState.Face || it.state is SlotState.Body }

    fun compare(mode: Mode) {
        if (!canCompare() || comparing) return
        comparing = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) { buildResult(mode) }
            comparing = false
            stack += Screen.Result(result)
        }
    }

    /** Opens a pair from a group result. */
    fun openPair(a: Person, b: Person) {
        stack += Screen.Result(pair(a, b, thenNow = false))
    }

    private fun buildResult(mode: Mode): MatchResult {
        if (mode.body) {
            val a = (slots[0].state as SlotState.Body).sample
            val b = (slots[1].state as SlotState.Body).sample
            val matches = BodyCompare.compare(a.traits, b.traits)
            return MatchResult.Body(slots[0].name, slots[1].name, a, b, BodyCompare.overall(matches), matches)
        }
        val people = slots.map { Person(it.name.ifBlank { "Someone" }, (it.state as SlotState.Face).sample) }
        return when (mode) {
            Mode.PARENTS -> parents(people[0], people[1], people[2])
            Mode.GROUP -> {
                val n = people.size
                val m = Array(n) { IntArray(n) }
                for (i in 0 until n) for (j in 0 until n) {
                    m[i][j] = if (i == j) 100 else overall(people[i].sample, people[j].sample).first
                }
                MatchResult.Group(people, m)
            }
            else -> pair(people[0], people[1], thenNow = mode == Mode.THEN_NOW)
        }
    }

    /** (overall %, identity-only %, feature breakdown) */
    private fun overall(a: FaceSample, b: FaceSample): kotlin.Triple<Int, Int, List<FeatureMatch>> {
        val cos = MatchScale.cosine(a.embedding, b.embedding)
        val identity = MatchScale.percent(cos)
        val features = FaceCompare.features(a.traits, b.traits)
        val shape = features.filter { it.feature != Feature.SKIN && it.feature != Feature.EYE_COLOUR }.map { it.score }.average()
        val pct = (0.85 * identity + 0.15 * shape).roundToInt().coerceIn(1, 99)
        return Triple(pct, identity, features)
    }

    private fun pair(a: Person, b: Person, thenNow: Boolean): MatchResult.Pair {
        val (pct, identity, features) = overall(a.sample, b.sample)
        return MatchResult.Pair(a, b, pct, identity, features, thenNow)
    }

    private fun parents(child: Person, p1: Person, p2: Person): MatchResult.Parents {
        val (pct1, _, f1) = overall(child.sample, p1.sample)
        val (pct2, _, f2) = overall(child.sample, p2.sample)
        // Share of resemblance: compare how far above "stranger level" each parent scores.
        val w1 = max(pct1 - 10, 1).toDouble(); val w2 = max(pct2 - 10, 1).toDouble()
        val share1 = (100 * w1 / (w1 + w2)).roundToInt()
        val features = f1.zip(f2).map { (x, y) -> Triple(x.feature, x.score, y.score) }
        return MatchResult.Parents(child, p1, p2, pct1, pct2, share1, features)
    }

    private fun faceSample(bitmap: Bitmap, face: DetectedFace): FaceSample {
        val aligned = engine.align(bitmap, face, DISPLAY_SIZE)
        val embedding = engine.embed(bitmap, face)
        val traits = FaceTraits.measure(bitmap, face)
        return FaceSample(bitmap, face, aligned, embedding, traits)
    }

    private fun bodySample(bitmap: Bitmap, body: DetectedBody): BodySample {
        val traits = BodyTraits.measure(body)
        return BodySample(skeletonPreview(bitmap, body), body, traits)
    }

    /** Crops the photo around the body and draws the measured skeleton on it. */
    private fun skeletonPreview(bitmap: Bitmap, body: DetectedBody): Bitmap {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until body.points.size / 2) {
            if (body.visibility[i] < 0.3f) continue
            l = min(l, body.x(i)); r = max(r, body.x(i)); t = min(t, body.y(i)); b = max(b, body.y(i))
        }
        val padX = (r - l) * 0.35f + 20f; val padY = (b - t) * 0.12f + 20f
        val box = RectF(max(0f, l - padX), max(0f, t - padY * 2.2f), min(bitmap.width.toFloat(), r + padX), min(bitmap.height.toFloat(), b + padY))
        val scale = min(1f, 900f / max(box.width(), box.height()))
        val out = Bitmap.createBitmap((box.width() * scale).roundToInt().coerceAtLeast(1), (box.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.scale(scale, scale)
        c.translate(-box.left, -box.top)
        c.drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        val stroke = max(3f, box.height() / 140f)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = stroke * 1.9f; strokeCap = Paint.Cap.ROUND }
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7C6CFF.toInt(); strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF7A8A.toInt() }
        for ((i, j) in Pose.BONES) {
            if (!body.visible(i) || !body.visible(j)) continue
            c.drawLine(body.x(i), body.y(i), body.x(j), body.y(j), line)
            c.drawLine(body.x(i), body.y(i), body.x(j), body.y(j), accent)
        }
        for (i in Pose.BONES.flatMap { listOf(it.first, it.second) }.toSet()) {
            if (body.visible(i)) c.drawCircle(body.x(i), body.y(i), stroke * 1.6f, dot)
        }
        return out
    }

    private fun decode(uri: Uri): Bitmap {
        val src = ImageDecoder.createSource(getApplication<Application>().contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width; val h = info.size.height
            val scale = min(1f, MAX_EDGE / max(w, h).toFloat())
            if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt(), (h * scale).roundToInt())
        }
        return if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    companion object {
        const val TAG = "LookAlike"
        const val DISPLAY_SIZE = 360
        const val MAX_EDGE = 1600f
    }
}
