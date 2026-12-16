package com.shrey.lookalike.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shrey.lookalike.AppViewModel
import com.shrey.lookalike.Mode
import com.shrey.lookalike.Screen
import com.shrey.lookalike.Slot
import com.shrey.lookalike.SlotState
import com.shrey.lookalike.ml.DetectedBody

@Composable
fun LookAlikeRoot(vm: AppViewModel = viewModel()) {
    LookAlikeTheme {
        Surface(color = Palette.Bg, modifier = Modifier.fillMaxSize()) {
            BackHandler(enabled = vm.stack.size > 1) { vm.back() }
            Box(Modifier.safeDrawingPadding()) {
                when (val s = vm.screen) {
                    Screen.Home -> HomeScreen(onOpen = vm::open)
                    is Screen.Setup -> SetupScreen(vm, s.mode)
                    is Screen.Result -> ResultScreen(vm, s.result)
                }
            }
        }
    }
}

private fun Mode.icon(): ImageVector = when (this) {
    Mode.PAIR -> Icons.Filled.CompareArrows
    Mode.PARENTS -> Icons.Filled.FamilyRestroom
    Mode.GROUP -> Icons.Filled.Groups
    Mode.THEN_NOW -> Icons.Filled.History
    Mode.BODY -> Icons.Filled.AccessibilityNew
}

@Composable
private fun HomeScreen(onOpen: (Mode) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text("LookAlike Lens", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Palette.Text)
        Text(
            "\"You look just like…\" Find out how much, feature by feature.",
            color = Palette.Muted, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp, bottom = 22.dp),
        )
        Mode.entries.forEachIndexed { i, mode ->
            ModeCard(mode, highlighted = i == 0) { onOpen(mode) }
            Spacer(Modifier.height(12.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Surface).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Lock, null, tint = Palette.Mint, modifier = Modifier.size(20.dp))
            Text(
                "Photos never leave your phone. The app has no internet permission at all.",
                color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

@Composable
private fun ModeCard(mode: Mode, highlighted: Boolean, onClick: () -> Unit) {
    val bg = if (highlighted) Modifier.background(Palette.Accent) else Modifier.background(Palette.Surface)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).then(bg).clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(if (highlighted) Color.White.copy(alpha = 0.22f) else Palette.SurfaceHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(mode.icon(), null, tint = if (highlighted) Color.White else Palette.Violet) }
        Column(Modifier.padding(start = 16.dp)) {
            Text(mode.title, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Palette.Text)
            Text(mode.subtitle, fontSize = 14.sp, color = if (highlighted) Color.White.copy(alpha = 0.85f) else Palette.Muted)
        }
    }
}

@Composable
fun TopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Palette.Text) }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.Text, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
private fun SetupScreen(vm: AppViewModel, mode: Mode) {
    var picking by remember { mutableStateOf<Slot?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val slot = picking
        if (uri != null && slot != null) vm.load(slot, uri, mode.body)
        picking = null
    }
    fun pick(slot: Slot) {
        picking = slot
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(mode.title, onBack = { vm.back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(hint(mode), color = Palette.Muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 16.dp))
            val wide = vm.slots.size == 2
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    vm.slots.forEach { slot -> SlotCard(slot, mode, Modifier.weight(1f), onPick = { pick(slot) }, onClear = { vm.clearSlot(slot) }, onRemove = null) }
                }
            } else {
                vm.slots.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                        row.forEach { slot ->
                            val removable = mode == Mode.GROUP && vm.slots.size > 3
                            SlotCard(slot, mode, Modifier.weight(1f), onPick = { pick(slot) }, onClear = { vm.clearSlot(slot) },
                                onRemove = if (removable) ({ vm.removeSlot(slot) }) else null)
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (mode == Mode.GROUP && vm.slots.size < mode.maxSlots) {
                TextButton(onClick = { vm.addSlot(mode) }) {
                    Icon(Icons.Filled.PersonAdd, null)
                    Text("  Add person")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Button(
            onClick = { vm.compare(mode) },
            enabled = vm.canCompare() && !vm.comparing,
            modifier = Modifier.fillMaxWidth().padding(20.dp).height(56.dp),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Violet, disabledContainerColor = Palette.SurfaceHigh),
        ) {
            if (vm.comparing) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
            else Text(if (mode == Mode.GROUP) "Find the lookalikes" else "Compare", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }

    // Several faces/people in one photo: ask which one.
    vm.slots.forEach { slot ->
        when (val st = slot.state) {
            is SlotState.ChooseFace -> PersonChooser(st.bitmap, st.faces.map { it.box.let { b -> floatArrayOf(b.left, b.top, b.right, b.bottom) } },
                onChoose = { vm.chooseFace(slot, st.bitmap, st.faces[it]) }, onCancel = { vm.clearSlot(slot) })
            is SlotState.ChooseBody -> PersonChooser(st.bitmap, st.bodies.map { bodyBox(it, st.bitmap.width.toFloat(), st.bitmap.height.toFloat()) },
                onChoose = { vm.chooseBody(slot, st.bitmap, st.bodies[it]) }, onCancel = { vm.clearSlot(slot) })
            else -> Unit
        }
    }
}

private fun hint(mode: Mode) = when (mode) {
    Mode.PAIR -> "Pick two photos. Front-facing faces in good light give the best result."
    Mode.PARENTS -> "Add the child and both parents. Rename them if you like."
    Mode.GROUP -> "Add 3 to 5 people. We'll compare every pair."
    Mode.THEN_NOW -> "A childhood photo and a recent one of the same person."
    Mode.BODY -> "Full-length photos, standing straight and facing the camera. Just for fun: clothes and camera angle matter a lot."
}

private fun bodyBox(b: DetectedBody, bitmapW: Float, bitmapH: Float): FloatArray {
    val xs = (0 until b.points.size / 2).filter { b.visibility[it] > 0.3f }.map { b.x(it) }
    val ys = (0 until b.points.size / 2).filter { b.visibility[it] > 0.3f }.map { b.y(it) }
    if (xs.isEmpty()) return floatArrayOf(0f, 0f, 1f, 1f)
    // Pose points stop at the eyes and ears, so leave room above them for the top of the head.
    val earSpan = kotlin.math.abs(b.x(7) - b.x(8)).coerceAtLeast((xs.max() - xs.min()) * 0.15f)
    val pad = earSpan * 0.25f
    return floatArrayOf(
        (xs.min() - pad).coerceAtLeast(0f), (ys.min() - earSpan * 1.1f).coerceAtLeast(0f),
        (xs.max() + pad).coerceAtMost(bitmapW), (ys.max() + pad).coerceAtMost(bitmapH),
    )
}

@Composable
private fun SlotCard(slot: Slot, mode: Mode, modifier: Modifier, onPick: () -> Unit, onClear: () -> Unit, onRemove: (() -> Unit)?) {
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (mode.body) 0.7f else 1f).clip(RoundedCornerShape(22.dp))
                .background(Palette.Surface).border(1.5.dp, Palette.SurfaceHigh, RoundedCornerShape(22.dp))
                .clickable(onClick = onPick),
            contentAlignment = Alignment.Center,
        ) {
            when (val st = slot.state) {
                SlotState.Empty, is SlotState.ChooseFace, is SlotState.ChooseBody -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.AddAPhoto, null, tint = Palette.Violet, modifier = Modifier.size(34.dp))
                    Text("Add photo", color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
                SlotState.Loading -> CircularProgressIndicator(color = Palette.Violet)
                is SlotState.Error -> Text(st.message, color = Palette.Coral, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp))
                is SlotState.Face -> Image(st.sample.aligned.bitmap.asImageBitmap(), slot.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                is SlotState.Body -> Image(st.sample.preview.asImageBitmap(), slot.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            val filled = slot.state is SlotState.Face || slot.state is SlotState.Body || slot.state is SlotState.Error
            if (filled || onRemove != null) {
                IconButton(
                    onClick = { if (filled) onClear() else onRemove?.invoke() },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
                ) { Icon(Icons.Filled.Close, "Remove", tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
        }
        OutlinedTextField(
            value = slot.name, onValueChange = { slot.name = it.take(18) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Palette.SurfaceHigh, focusedBorderColor = Palette.Violet),
        )
        val st = slot.state
        if (st is SlotState.Face && st.sample.traits.isTurned) {
            Text("Face is turned. Results may be less accurate.", color = Palette.Amber, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        if (st is SlotState.Body && !st.sample.traits.fullBody) {
            Text("Legs not visible. Only upper body is compared.", color = Palette.Amber, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Photo with numbered boxes; tap one to pick that person. Boxes are (l, t, r, b) in bitmap pixels. */
@Composable
private fun PersonChooser(bitmap: Bitmap, boxes: List<FloatArray>, onChoose: (Int) -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel) {
        Column(Modifier.clip(RoundedCornerShape(24.dp)).background(Palette.Surface).padding(16.dp)) {
            Text("Who should we use?", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Palette.Text)
            Text("${boxes.size} people found. Tap one.", color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 12.dp))
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)) {
                val scale = constraints.maxWidth.toFloat() / bitmap.width
                Image(bitmap.asImageBitmap(), null, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
                Canvas(
                    Modifier.fillMaxSize().pointerInput(boxes) {
                        detectTapGestures { p ->
                            val hit = boxes.indexOfFirst { b -> p.x / scale in b[0]..b[2] && p.y / scale in b[1]..b[3] }
                            if (hit >= 0) onChoose(hit)
                        }
                    },
                ) {
                    boxes.forEach { b ->
                        drawRoundRect(
                            Palette.Coral, topLeft = Offset(b[0] * scale, b[1] * scale),
                            size = Size((b[2] - b[0]) * scale, (b[3] - b[1]) * scale),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f), style = Stroke(3.dp.toPx()),
                        )
                    }
                }
            }
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
        }
    }
}

@Composable
fun FaceCircle(bitmap: Bitmap, size: Int, modifier: Modifier = Modifier) {
    Image(
        bitmap.asImageBitmap(), null, contentScale = ContentScale.Crop,
        modifier = modifier.size(size.dp).clip(CircleShape).border(3.dp, Palette.Accent, CircleShape),
    )
}

@Composable
fun Pill(text: String, color: Color = Palette.SurfaceHigh, textColor: Color = Palette.Text) {
    Text(
        text, color = textColor, fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun Gap(w: Int = 0, h: Int = 0) = Spacer(Modifier.width(w.dp).height(h.dp))
