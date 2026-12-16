package com.shrey.lookalike.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object Palette {
    val Bg = Color(0xFF120F24)
    val Surface = Color(0xFF1D1838)
    val SurfaceHigh = Color(0xFF272048)
    val Violet = Color(0xFF7C6CFF)
    val Coral = Color(0xFFFF7A8A)
    val Mint = Color(0xFF5EE0B5)
    val Amber = Color(0xFFFFC857)
    val Text = Color(0xFFF4F2FF)
    val Muted = Color(0xFFA9A3C9)
    val Accent = Brush.linearGradient(listOf(Violet, Coral))

    /** Colour for a 0–100 score: coral (low) → amber → mint (high). */
    fun forScore(score: Int): Color = when {
        score >= 75 -> Mint
        score >= 50 -> Amber
        else -> Coral
    }
}

@Composable
fun LookAlikeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Violet,
            secondary = Palette.Coral,
            background = Palette.Bg,
            surface = Palette.Surface,
            surfaceVariant = Palette.SurfaceHigh,
            onPrimary = Color.White,
            onBackground = Palette.Text,
            onSurface = Palette.Text,
            onSurfaceVariant = Palette.Muted,
        ),
        content = content,
    )
}
