package com.shrey.lookalike

import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shrey.lookalike.ml.BodyCompare
import com.shrey.lookalike.ml.BodyTraits
import com.shrey.lookalike.ml.FaceCompare
import com.shrey.lookalike.ml.FaceEngine
import com.shrey.lookalike.ml.FaceTraits
import com.shrey.lookalike.ml.MatchScale
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Prints every pairwise score for the photos in the app's external files dir `faces/`.
 * Push photos with adb, run with `./gradlew connectedDebugAndroidTest`, read `adb logcat -s Calib`.
 */
@RunWith(AndroidJUnit4::class)
class CalibrationTest {
    @Test
    fun pairwise() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = ctx.getExternalFilesDir("faces") ?: return
        val engine = FaceEngine(ctx)
        val files = dir.listFiles { f -> f.extension.lowercase() in setOf("jpg", "jpeg", "png") }!!.sortedBy { it.name }
        data class Item(val name: String, val emb: FloatArray, val traits: FaceTraits)
        val items = files.mapNotNull { f ->
            val bmp = BitmapFactory.decodeFile(f.path)
            val faces = engine.detectFaces(bmp)
            Log.i("Calib", "${f.name}: ${faces.size} faces")
            val bodies = engine.detectBodies(bmp)
            bodies.forEachIndexed { i, b -> Log.i("Calib", "${f.name} body$i " + BodyTraits.measure(b).ratios) }
            if (bodies.size >= 2) {
                val m = BodyCompare.compare(BodyTraits.measure(bodies[0]), BodyTraits.measure(bodies[1]))
                Log.i("Calib", "${f.name} body0 vs body1: ${BodyCompare.overall(m)} $m")
            }
            faces.mapIndexed { i, face ->
                val t = FaceTraits.measure(bmp, face)
                Log.i("Calib", "${f.name}#$i shape=${t.faceShape()} turn=%.2f ".format(t.turn) +
                    t.measures.entries.joinToString { "%s=%.3f".format(it.key, it.value) } +
                    " skin=${t.skinLab.joinToString { "%.1f".format(it) }} eye=${t.eyeLab.joinToString { "%.1f".format(it) }}")
                Item("${f.nameWithoutExtension}#$i", engine.embed(bmp, face), t)
            }
        }.flatten()
        for (i in items.indices) for (j in i + 1 until items.size) {
            val cos = MatchScale.cosine(items[i].emb, items[j].emb)
            val feats = FaceCompare.features(items[i].traits, items[j].traits)
            Log.i("Calib", "%-22s %-22s cos=%.3f pct=%d | %s".format(items[i].name, items[j].name, cos, MatchScale.percent(cos),
                feats.joinToString(" ") { "${it.feature.name.take(4)}=${it.score}" }))
        }
        engine.close()
    }
}
