package com.wakeup.gemini.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MidnightBg = Color(0xFF0B1020)
val SurfaceCard = Color(0xFF141C33)
val SurfaceElevated = Color(0xFF1E2947)
val SunriseAmber = Color(0xFFFF9F43)
val SunriseCoral = Color(0xFFFF6B6B)
val MorningGold = Color(0xFFFFD166)
val CalmTeal = Color(0xFF2EC4B6)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)

private val RiseColorScheme = darkColorScheme(
    primary = SunriseAmber,
    onPrimary = Color(0xFF1A1105),
    secondary = CalmTeal,
    onSecondary = Color(0xFF041C1A),
    tertiary = MorningGold,
    background = MidnightBg,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    error = SunriseCoral
)

@Composable
fun RiseAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RiseColorScheme,
        content = content
    )
}
