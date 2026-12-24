package com.hipotech.wavevideo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object Wave {
    val Background = Color(0xFF080A12)
    val Surface = Color(0xFF111522)
    val Elevated = Color(0xFF191F30)
    val Violet = Color(0xFF7867FF)
    val Cyan = Color(0xFF27C6F5)
    val Text = Color(0xFFFFFFFF)
    val Muted = Color(0xFFA8AEC0)
    val Success = Color(0xFF43D9A3)
    val Error = Color(0xFFFF5D73)
    val Accent = Brush.horizontalGradient(listOf(Violet, Cyan))
}

@Composable
fun WaveTheme(pureBlack: Boolean, content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Wave.Violet,
        secondary = Wave.Cyan,
        background = if (pureBlack) Color.Black else Wave.Background,
        surface = Wave.Surface,
        surfaceVariant = Wave.Elevated,
        surfaceContainerHigh = Wave.Elevated,
        onPrimary = Wave.Text,
        onBackground = Wave.Text,
        onSurface = Wave.Text,
        onSurfaceVariant = Wave.Muted,
        error = Wave.Error,
    )
    MaterialTheme(colorScheme = colors) {
        Surface(color = colors.background, contentColor = colors.onBackground, content = content)
    }
}
