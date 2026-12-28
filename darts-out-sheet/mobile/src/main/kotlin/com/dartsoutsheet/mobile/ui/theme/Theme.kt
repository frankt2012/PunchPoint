package com.dartsoutsheet.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

// A scoreboard-at-night palette: deep ink panels, chalk-white type and a single electric accent.
val Ink = Color(0xFF070C11)
val Panel = Color(0xFF0E161E)
val PanelRaised = Color(0xFF16222D)
val Stroke = Color(0xFF273845)
val Chalk = Color(0xFFF3F7FA)
val Muted = Color(0xFF9AAEBD)
val Lime = Color(0xFFD7FF3F)
val Cyan = Color(0xFF5CE1E6)
val Amber = Color(0xFFFFB454)
val Red = Color(0xFFFF6B5E)

val ScoreMono: FontFamily = FontFamily.Monospace

private val DartsColors = darkColorScheme(
    primary = Lime,
    onPrimary = Ink,
    primaryContainer = Color(0xFF2A3B0A),
    onPrimaryContainer = Lime,
    secondary = Cyan,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF0C3438),
    onSecondaryContainer = Cyan,
    tertiary = Amber,
    onTertiary = Ink,
    background = Ink,
    onBackground = Chalk,
    surface = Panel,
    onSurface = Chalk,
    surfaceVariant = PanelRaised,
    onSurfaceVariant = Muted,
    outline = Stroke,
    outlineVariant = Color(0xFF1C2A35),
    error = Red,
    onError = Ink,
)

@Composable
fun DartsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DartsColors,
        content = content,
    )
}
