package com.shrey.lookalike.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.max

/** What goes on a result card. */
class CardContent(
    val faces: List<Bitmap>,
    val names: List<String>,
    val headline: String,
    val verdict: String,
    val lines: List<Pair<String, String>>,
)

object Share {
    private const val W = 1080
    private const val H = 1350

    fun render(content: CardContent): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF120F24.toInt())
        val glow = Paint().apply {
            shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(0x557C6CFF, 0x00120F24, 0x44FF7A8A), null, Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), glow)

        val title = text(40f, 0xFFA9A3C9.toInt(), bold = true)
        c.drawText("LOOKALIKE LENS", W / 2f, 110f, title)

        // Faces in a row of circles.
        val n = content.faces.size
        val d = if (n <= 2) 340f else if (n == 3) 280f else 190f
        val gap = if (n <= 2) -40f else 24f
        val total = n * d + (n - 1) * gap
        var x = (W - total) / 2f
        val top = 170f
        val name = text(if (n <= 3) 40f else 30f, 0xFFF4F2FF.toInt(), bold = true)
        content.faces.forEachIndexed { i, face ->
            circle(c, face, RectF(x, top, x + d, top + d))
            c.drawText(ellipsize(content.names.getOrElse(i) { "" }, name, d + 20f), x + d / 2f, top + d + 56f, name)
            x += d + gap
        }

        val headlineY = top + d + 230f
        val big = text(150f, 0xFFFFFFFF.toInt(), bold = true).apply {
            shader = LinearGradient(W / 2f - 260f, 0f, W / 2f + 260f, 0f, 0xFF9C8FFF.toInt(), 0xFFFF7A8A.toInt(), Shader.TileMode.CLAMP)
        }
        if (big.measureText(content.headline) > W - 120f) big.textSize = 150f * (W - 120f) / big.measureText(content.headline)
        c.drawText(content.headline, W / 2f, headlineY, big)
        c.drawText(content.verdict, W / 2f, headlineY + 76f, text(52f, 0xFFF4F2FF.toInt(), bold = true))

        val label = text(38f, 0xFFA9A3C9.toInt()).apply { textAlign = Paint.Align.LEFT }
        val value = text(38f, 0xFFF4F2FF.toInt(), bold = true).apply { textAlign = Paint.Align.RIGHT }
        var y = headlineY + 170f
        for ((k, v) in content.lines.take(5)) {
            c.drawText(k, 160f, y, label)
            c.drawText(v, W - 160f, y, value)
            y += 62f
        }
        c.drawText("Just for fun · made on-device, photos never uploaded", W / 2f, H - 50f, text(28f, 0xFF6F6894.toInt()))
        return bmp
    }

    fun share(context: Context, content: CardContent) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "lookalike-${System.currentTimeMillis()}.png")
        file.outputStream().use { render(content).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share result"))
    }

    /** Saves the card to Pictures/LookAlike Lens. Returns false if MediaStore refused. */
    fun save(context: Context, content: CardContent): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "LookAlike_${System.currentTimeMillis()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LookAlike Lens")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { render(content).compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    private fun text(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun circle(c: Canvas, face: Bitmap, rect: RectF) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val shader = BitmapShader(face, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        paint.shader = shader
        c.drawOval(rect, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF120F24.toInt() })
        val inset = RectF(rect).apply { inset(8f, 8f) }
        // Center-crop: body photos are not square.
        val s = max(inset.width() / face.width, inset.height() / face.height)
        shader.setLocalMatrix(Matrix().apply {
            setScale(s, s)
            postTranslate(inset.centerX() - face.width * s / 2f, inset.centerY() - face.height * s / 2f)
        })
        c.drawOval(inset, paint)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 8f
            this.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, 0xFF7C6CFF.toInt(), 0xFFFF7A8A.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawOval(inset, ring)
    }

    private fun ellipsize(s: String, p: Paint, max: Float): String {
        if (p.measureText(s) <= max) return s
        var t = s
        while (t.isNotEmpty() && p.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }
}
