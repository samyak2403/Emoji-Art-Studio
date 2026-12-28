package com.samyak.emojiartstudio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ObsidianColorScheme = darkColorScheme(
    primary = AccentGold,
    onPrimary = Obsidian,
    secondary = GlassChromeActive,
    onSecondary = TextPrimary,
    background = Obsidian,
    onBackground = TextPrimary,
    surface = CharcoalSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassChromeActive,
    onSurfaceVariant = TextSecondary,
    error = ErrorCoral,
    onError = TextPrimary,
    outline = GlassBorder
)

@Composable
fun PhotoFromEmojiTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        typography = Typography,
        content = content
    )
}
