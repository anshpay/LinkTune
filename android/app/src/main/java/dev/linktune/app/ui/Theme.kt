package dev.linktune.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF0B0E14)
val SurfaceCard = Color(0xFF141923)
val SurfaceElevated = Color(0xFF1C2331)
val AccentCyan = Color(0xFF38BDF8)
val AccentEmerald = Color(0xFF34D399)
val AccentAmber = Color(0xFFFBBF24)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val BorderSubtle = Color(0xFF242E42)

private val LinkTuneDarkScheme = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentEmerald,
    background = BgObsidian,
    surface = SurfaceCard,
    surfaceVariant = SurfaceElevated,
    onPrimary = Color(0xFF06131F),
    onSecondary = Color(0xFF051A12),
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle
)

@Composable
fun LinkTuneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LinkTuneDarkScheme,
        content = content
    )
}
