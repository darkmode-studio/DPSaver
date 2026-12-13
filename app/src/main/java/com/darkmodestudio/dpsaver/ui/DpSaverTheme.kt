package com.darkmodestudio.dpsaver.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object DpColors {
    val ObsidianBg = Color(0xFF0D0F12)
    val SurfaceCard = Color(0xFF161A20)
    val SurfaceElevated = Color(0xFF1E242D)
    val BorderSubtle = Color(0xFF28303C)
    val WhatsAppGreen = Color(0xFF25D366)
    val AccentCyan = Color(0xFF38BDF8)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextMuted = Color(0xFF94A3B8)
    val DangerRed = Color(0xFFEF4444)
}

private val DarkPalette = darkColorScheme(
    primary = DpColors.WhatsAppGreen,
    onPrimary = Color(0xFF071A0E),
    secondary = DpColors.AccentCyan,
    onSecondary = Color(0xFF051824),
    background = DpColors.ObsidianBg,
    onBackground = DpColors.TextPrimary,
    surface = DpColors.SurfaceCard,
    onSurface = DpColors.TextPrimary,
    surfaceVariant = DpColors.SurfaceElevated,
    onSurfaceVariant = DpColors.TextMuted,
    outline = DpColors.BorderSubtle,
    error = DpColors.DangerRed
)

@Composable
fun DpSaverTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
