package com.shrey.lookalike.ui

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shrey.lookalike.AppViewModel
import com.shrey.lookalike.MatchResult
import com.shrey.lookalike.ml.BodyMatch
import com.shrey.lookalike.ml.Feature
import com.shrey.lookalike.ml.FeatureMatch
import com.shrey.lookalike.ml.MatchScale

@Composable
fun ResultScreen(vm: AppViewModel, result: MatchResult) {
    val context = LocalContext.current
    val card = remember(result) { cardFor(result) }
    Column(Modifier.fillMaxSize()) {
        TopBar(
            title = when (result) {
                is MatchResult.Pair -> if (result.thenNow) "Then & now" else "Face match"
                is MatchResult.Parents -> "Who do I look like?"
                is MatchResult.Group -> "Group match"
                is MatchResult.Body -> "Body match"
            },
            onBack = { vm.back() },
        ) {
            IconButton(onClick = {
                val ok = Share.save(context, card)
                Toast.makeText(context, if (ok) "Saved to Pictures/LookAlike Lens" else "Couldn't save", Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Filled.Download, "Save result card", tint = Palette.Text) }
            IconButton(onClick = { Share.share(context, card) }) { Icon(Icons.Filled.Share, "Share result card", tint = Palette.Text) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            when (result) {
                is MatchResult.Pair -> PairResult(result)
                is MatchResult.Parents -> ParentsResult(result)
                is MatchResult.Group -> GroupResult(result) { i, j -> vm.openPair(result.people[i], result.people[j]) }
                is MatchResult.Body -> BodyResult(result)
            }
            Text(
                "A fun estimate from on-device AI, not identity verification. Lighting, angle, age and expression all change the numbers.",
                color = Palette.Muted.copy(alpha = 0.7f), fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            )
        }
    }
}

private fun cardFor(r: MatchResult): CardContent = when (r) {
    is MatchResult.Pair -> CardContent(
        listOf(r.a.sample.aligned.bitmap, r.b.sample.aligned.bitmap), listOf(r.a.name, r.b.name),
        "${r.percent}%", if (r.thenNow) thenNowVerdict(r.percent) else MatchScale.verdict(r.percent),
        r.features.sortedByDescending { it.score }.take(5).map { it.feature.label to "${it.score}%" },
    )
    is MatchResult.Parents -> CardContent(
        listOf(r.p1.sample.aligned.bitmap, r.child.sample.aligned.bitmap, r.p2.sample.aligned.bitmap),
        listOf(r.p1.name, r.child.name, r.p2.name),
        "${r.share1}% · ${100 - r.share1}%",
        "${r.child.name} takes after ${if (r.share1 >= 50) r.p1.name else r.p2.name}",
        r.features.take(5).map { (f, s1, s2) -> f.label to (if (s1 >= s2) r.p1.name else r.p2.name) },
    )
    is MatchResult.Group -> {
        val best = r.pairs().maxBy { it.third }
        CardContent(
            r.people.map { it.sample.aligned.bitmap }, r.people.map { it.name },
            "${best.third}%", "${r.people[best.first].name} & ${r.people[best.second].name} look most alike",
            r.pairs().sortedByDescending { it.third }.take(5).map { (i, j, s) -> "${r.people[i].name} & ${r.people[j].name}" to "$s%" },
        )
    }
    is MatchResult.Body -> CardContent(
        listOf(r.a.preview, r.b.preview), listOf(r.nameA, r.nameB),
        r.overall?.let { "$it%" } ?: "–", "Body proportions match",
        r.matches.mapNotNull { m -> m.score?.let { m.part.label to "$it%" } },
    )
}

private fun thenNowVerdict(p: Int) = when {
    p >= 75 -> "Hasn't changed a bit!"
    p >= 55 -> "Still clearly the same face"
    p >= 35 -> "Grown up, but recognisable"
    else -> "Totally transformed"
}

@Composable
fun ScoreRing(percent: Int, modifier: Modifier = Modifier, size: Int = 170, label: String? = null) {
    val anim = remember(percent) { Animatable(0f) }
    LaunchedEffect(percent) { anim.animateTo(percent / 100f, tween(1100, easing = FastOutSlowInEasing)) }
    Box(modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.dp.toPx() * 0.085f
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(Palette.SurfaceHigh, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            // Sweep gradients start at 3 o'clock, so rotate the arc to start there and the canvas back to 12.
            rotate(-90f) {
                drawArc(
                    Brush.sweepGradient(listOf(Palette.Violet, Palette.Coral, Palette.Violet)), 0f, 360f * anim.value, false,
                    Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${(anim.value * 100).toInt()}%", fontSize = (size * 0.24f).sp, fontWeight = FontWeight.ExtraBold, color = Palette.Text)
            if (label != null) Text(label, fontSize = 12.sp, color = Palette.Muted)
        }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Palette.Text, modifier = Modifier.padding(top = 26.dp, bottom = 12.dp))

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Palette.Surface).padding(16.dp)) { content() }
}

@Composable
private fun PairResult(r: MatchResult.Pair) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            FaceCircle(r.a.sample.aligned.bitmap, 96)
            ScoreRing(r.percent, Modifier.padding(horizontal = 6.dp), size = 140)
            FaceCircle(r.b.sample.aligned.bitmap, 96)
        }
        Row(Modifier.fillMaxWidth()) {
            Text(r.a.name, color = Palette.Muted, modifier = Modifier.weight(1f), textAlign = TextAlign.Start, maxLines = 1)
            Text(r.b.name, color = Palette.Muted, modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1)
        }
        Text(
            if (r.thenNow) thenNowVerdict(r.percent) else MatchScale.verdict(r.percent),
            fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Text, modifier = Modifier.padding(top = 10.dp),
        )
        Text("Overall face resemblance", color = Palette.Muted, fontSize = 13.sp)
    }
    val warn = listOfNotNull(r.a.name.takeIf { r.a.sample.traits.isTurned }, r.b.name.takeIf { r.b.sample.traits.isTurned })
    if (warn.isNotEmpty()) {
        Text("${warn.joinToString(" and ")}'s face is turned, so the score is rougher than usual.", color = Palette.Amber, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
    }

    SectionTitle("Side by side")
    Card { FaceOverlay(r.a.sample.aligned, r.b.sample.aligned, r.a.name, r.b.name) }

    SectionTitle("Feature by feature")
    Card {
        r.features.forEachIndexed { i, m ->
            FeatureRow(m)
            if (i != r.features.lastIndex) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(Palette.SurfaceHigh))
        }
    }
    val best = r.features.maxBy { it.score }
    val worst = r.features.minBy { it.score }
    Text(
        "Most alike: ${best.feature.label.lowercase()} (${best.score}%). Least alike: ${worst.feature.label.lowercase()} (${worst.score}%).",
        color = Palette.Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun FeatureRow(m: FeatureMatch) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.feature.label, fontWeight = FontWeight.SemiBold, color = Palette.Text, modifier = Modifier.weight(1f))
            Text("${m.score}%", fontWeight = FontWeight.Bold, color = Palette.forScore(m.score))
        }
        Bar(m.score / 100f, Palette.forScore(m.score), Modifier.padding(vertical = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (m.feature == Feature.SKIN || m.feature == Feature.EYE_COLOUR) {
                // Text is enough; the swatch would mostly show lighting.
            }
            Text(m.a, color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(m.b, color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val anim = remember(fraction) { Animatable(0f) }
    LaunchedEffect(fraction) { anim.animateTo(fraction, tween(900, easing = FastOutSlowInEasing)) }
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Palette.SurfaceHigh)) {
        Box(Modifier.fillMaxWidth(anim.value).height(8.dp).clip(RoundedCornerShape(50)).background(color))
    }
}

@Composable
private fun ParentsResult(r: MatchResult.Parents) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            LabeledFace(r.p1.name, r.p1.sample.aligned.bitmap, 84, "${r.pct1}% alike")
            LabeledFace(r.child.name, r.child.sample.aligned.bitmap, 116, null)
            LabeledFace(r.p2.name, r.p2.sample.aligned.bitmap, 84, "${r.pct2}% alike")
        }
        val lead = if (r.share1 >= 50) r.p1.name else r.p2.name
        Text(
            if (r.share1 in 46..54) "${r.child.name} is an even mix!" else "${r.child.name} takes after $lead",
            fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Text, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 18.dp),
        )
        // Split bar
        Row(Modifier.fillMaxWidth().padding(top = 14.dp).height(40.dp).clip(RoundedCornerShape(50))) {
            Box(Modifier.weight(r.share1.coerceAtLeast(1).toFloat()).fillMaxSize().background(Palette.Violet), contentAlignment = Alignment.Center) {
                Text("${r.share1}%", color = Color.White, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.weight((100 - r.share1).coerceAtLeast(1).toFloat()).fillMaxSize().background(Palette.Coral), contentAlignment = Alignment.Center) {
                Text("${100 - r.share1}%", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(r.p1.name, color = Palette.Violet, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(r.p2.name, color = Palette.Coral, fontWeight = FontWeight.SemiBold)
        }
    }
    SectionTitle("Who gave what")
    Card {
        r.features.forEachIndexed { i, (feature, s1, s2) ->
            val fromFirst = s1 >= s2
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(feature.label, fontWeight = FontWeight.SemiBold, color = Palette.Text, modifier = Modifier.weight(1f))
                Pill(if (s1 == s2) "Both" else if (fromFirst) r.p1.name else r.p2.name, if (fromFirst) Palette.Violet else Palette.Coral, Color.White)
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$s1%", color = Palette.Violet, fontSize = 12.sp, modifier = Modifier.width(40.dp))
                Bar(s1 / 100f, Palette.Violet, Modifier.weight(1f))
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$s2%", color = Palette.Coral, fontSize = 12.sp, modifier = Modifier.width(40.dp))
                Bar(s2 / 100f, Palette.Coral, Modifier.weight(1f))
            }
            if (i != r.features.lastIndex) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(Palette.SurfaceHigh))
        }
    }
    SectionTitle("${r.child.name} and ${if (r.share1 >= 50) r.p1.name else r.p2.name}")
    val lead = if (r.share1 >= 50) r.p1 else r.p2
    Card { FaceOverlay(r.child.sample.aligned, lead.sample.aligned, r.child.name, lead.name) }
}

@Composable
private fun LabeledFace(name: String, bmp: android.graphics.Bitmap, size: Int, caption: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FaceCircle(bmp, size)
        Text(name, color = Palette.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
        if (caption != null) Text(caption, color = Palette.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun GroupResult(r: MatchResult.Group, onPair: (Int, Int) -> Unit) {
    val ranked = r.pairs().sortedByDescending { it.third }
    val best = ranked.first()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Most alike", color = Palette.Muted, modifier = Modifier.padding(top = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            FaceCircle(r.people[best.first].sample.aligned.bitmap, 88)
            ScoreRing(best.third, Modifier.padding(horizontal = 6.dp), size = 120)
            FaceCircle(r.people[best.second].sample.aligned.bitmap, 88)
        }
        Text(
            "${r.people[best.first].name} & ${r.people[best.second].name}",
            fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Text, modifier = Modifier.padding(top = 10.dp),
        )
    }
    SectionTitle("Everyone against everyone")
    Card {
        val n = r.people.size
        Row {
            Box(Modifier.weight(1f))
            r.people.forEach { p ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { FaceCircle(p.sample.aligned.bitmap, 34) }
            }
        }
        for (i in 0 until n) {
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { FaceCircle(r.people[i].sample.aligned.bitmap, 34) }
                for (j in 0 until n) {
                    val v = r.matrix[i][j]
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).padding(2.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (i == j) Palette.SurfaceHigh else Palette.forScore(v).copy(alpha = 0.25f + 0.6f * v / 100f))
                            .clickable(enabled = i != j) { onPair(minOf(i, j), maxOf(i, j)) },
                        contentAlignment = Alignment.Center,
                    ) { Text(if (i == j) "–" else "$v", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                }
            }
        }
        Text("Tap a square for the full breakdown.", color = Palette.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
    }
    SectionTitle("Ranking")
    Card {
        ranked.forEachIndexed { k, (i, j, v) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPair(i, j) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${k + 1}", color = Palette.Muted, modifier = Modifier.width(24.dp))
                FaceCircle(r.people[i].sample.aligned.bitmap, 36)
                FaceCircle(r.people[j].sample.aligned.bitmap, 36, Modifier.offset(x = (-10).dp))
                Text("${r.people[i].name} & ${r.people[j].name}", color = Palette.Text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$v%", color = Palette.forScore(v), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun BodyResult(r: MatchResult.Body) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
        listOf(r.nameA to r.a, r.nameB to r.b).forEach { (name, s) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    s.preview.asImageBitmap(), name, contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().aspectRatio(0.7f).clip(RoundedCornerShape(20.dp)).background(Palette.Surface),
                )
                Text(name, color = Palette.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                Text(s.traits.shape(), color = Palette.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (r.overall != null) {
            ScoreRing(r.overall, size = 140)
            Text("Body proportions match", color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        } else {
            Text("Not enough of both bodies is visible to compare.", color = Palette.Amber, textAlign = TextAlign.Center)
        }
    }
    SectionTitle("Part by part")
    Card {
        // Parts that could be measured first; out-of-frame ones at the bottom.
        val rows = r.matches.sortedBy { it.score == null }
        rows.forEachIndexed { i, m ->
            BodyRow(m)
            if (i != rows.lastIndex) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(1.dp).background(Palette.SurfaceHigh))
        }
    }
}

@Composable
private fun BodyRow(m: BodyMatch) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.part.label, fontWeight = FontWeight.SemiBold, color = Palette.Text, modifier = Modifier.weight(1f))
            Text(m.score?.let { "$it%" } ?: "n/a", fontWeight = FontWeight.Bold, color = m.score?.let { Palette.forScore(it) } ?: Palette.Muted)
        }
        Bar((m.score ?: 0) / 100f, m.score?.let { Palette.forScore(it) } ?: Palette.Muted, Modifier.padding(vertical = 6.dp))
        Row {
            Text(m.a, color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(m.b, color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
    }
}
