package com.shrey.lookalike.ui

import android.graphics.Paint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.dp
import com.shrey.lookalike.ml.AlignedFace
import kotlin.math.max

private enum class OverlayMode(val label: String) { SPLIT("Split"), FADE("Fade"), MORPH("Morph") }

/**
 * Both faces are already warped onto the same template, so eyes, nose and mouth line up.
 * Split shows half of each, Fade cross-fades, Morph warps one face's shape into the other's.
 */
@Composable
fun FaceOverlay(a: AlignedFace, b: AlignedFace, nameA: String, nameB: String, modifier: Modifier = Modifier) {
    var mode by remember { mutableStateOf(OverlayMode.SPLIT) }
    var t by remember { mutableFloatStateOf(0.5f) }
    var playing by remember { mutableStateOf(false) }
    val morph = remember(a, b) { MorphMesh(a, b) }

    val anim = rememberInfiniteTransition(label = "morph")
    val auto by anim.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Reverse), label = "t",
    )
    val shown = if (playing && mode != OverlayMode.SPLIT) auto else t

    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OverlayMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m, onClick = { mode = m; if (m == OverlayMode.SPLIT) playing = false },
                    label = { Text(m.label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Palette.Violet, selectedLabelColor = Color.White),
                )
            }
        }
        Canvas(
            Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)),
        ) {
            val s = size.width / a.size
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                nc.save()
                nc.scale(s, s)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                when (mode) {
                    OverlayMode.SPLIT -> {
                        nc.drawBitmap(a.bitmap, 0f, 0f, paint)
                        nc.save()
                        nc.clipRect(a.size * shown, 0f, a.size.toFloat(), a.size.toFloat())
                        nc.drawBitmap(b.bitmap, 0f, 0f, paint)
                        nc.restore()
                    }
                    OverlayMode.FADE -> {
                        nc.drawBitmap(a.bitmap, 0f, 0f, paint)
                        paint.alpha = (255 * shown).toInt()
                        nc.drawBitmap(b.bitmap, 0f, 0f, paint)
                    }
                    OverlayMode.MORPH -> morph.draw(nc, shown, paint)
                }
                nc.restore()
            }
            if (mode == OverlayMode.SPLIT) {
                val x = size.width * shown
                drawLine(Color.White, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), strokeWidth = 3.dp.toPx())
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(nameA, color = Palette.Muted, maxLines = 1)
            Slider(
                value = shown, onValueChange = { t = it; playing = false },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Palette.Violet, inactiveTrackColor = Palette.Coral),
            )
            Text(nameB, color = Palette.Muted, maxLines = 1)
            if (mode != OverlayMode.SPLIT) {
                IconButton(onClick = { playing = !playing }) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (playing) "Pause" else "Play")
                }
            }
        }
    }
}

/**
 * Landmark-driven morph. Each image is drawn with Canvas.drawBitmapMesh on a grid whose vertices are pushed
 * by an inverse-distance-weighted blend of landmark offsets, so at t the shapes of both faces meet in the
 * middle and are cross-faded.
 */
private class MorphMesh(private val a: AlignedFace, private val b: AlignedFace) {
    private val grid = 24
    private val n = (grid + 1) * (grid + 1)
    private val base = FloatArray(2 * n)
    private val dispA = FloatArray(2 * n) // where A's vertices go at t = 1
    private val dispB = FloatArray(2 * n) // where B's vertices go at t = 0
    private val verts = FloatArray(2 * n)

    init {
        val size = a.size.toFloat()
        for (r in 0..grid) for (c in 0..grid) {
            val k = r * (grid + 1) + c
            base[2 * k] = size * c / grid; base[2 * k + 1] = size * r / grid
        }
        // A subset of the mesh is plenty and keeps this cheap.
        val ids = (0 until 468 step 3).toList()
        fill(dispA, a.points, b.points, ids, size)
        fill(dispB, b.points, a.points, ids, size)
    }

    private fun fill(out: FloatArray, from: FloatArray, to: FloatArray, ids: List<Int>, size: Float) {
        for (k in 0 until n) {
            val vx = base[2 * k]; val vy = base[2 * k + 1]
            // Vertices near the border are pinned so the image edge stays put.
            val edge = minOf(vx, vy, size - vx, size - vy) / (size * 0.12f)
            val pin = edge.coerceIn(0f, 1f)
            var wSum = 0f; var dx = 0f; var dy = 0f
            for (i in ids) {
                val px = from[3 * i]; val py = from[3 * i + 1]
                val d2 = max((vx - px) * (vx - px) + (vy - py) * (vy - py), 1f)
                val w = 1f / (d2 * d2)
                wSum += w
                dx += w * (to[3 * i] - px); dy += w * (to[3 * i + 1] - py)
            }
            out[2 * k] = dx / wSum * pin; out[2 * k + 1] = dy / wSum * pin
        }
    }

    fun draw(canvas: android.graphics.Canvas, t: Float, paint: Paint) {
        for (k in 0 until 2 * n) verts[k] = base[k] + dispA[k] * t
        paint.alpha = 255
        canvas.drawBitmapMesh(a.bitmap, grid, grid, verts, 0, null, 0, paint)
        for (k in 0 until 2 * n) verts[k] = base[k] + dispB[k] * (1f - t)
        paint.alpha = (255 * t).toInt()
        canvas.drawBitmapMesh(b.bitmap, grid, grid, verts, 0, null, 0, paint)
    }
}
