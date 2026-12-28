package io.github.tanzhenglian.getav.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF0D0B0F)
val InkSurface = Color(0xFF17141C)
val InkCard = Color(0xFF201C27)
val Rose = Color(0xFFFF7AB0)
val HomeTopTint = Color(0xFF1F131D)
val CoverGradientStart = Color(0xFF542642)
val CoverGradientEnd = Color(0xFF1F1A2E)
val BadgeIndigo = Color(0xE64B4EDB)
val SubtleBorder = Color(0x24FFFFFF)

private val GetAVDarkScheme = darkColorScheme(
    primary = Rose,
    onPrimary = Color(0xFF2A0014),
    primaryContainer = Color(0xFF4A1830),
    onPrimaryContainer = Color(0xFFFFD8E6),
    secondary = Color(0xFFD6B9C7),
    onSecondary = Color(0xFF3A2530),
    background = Ink,
    onBackground = Color(0xFFF5F2F7),
    surface = Ink,
    onSurface = Color(0xFFF5F2F7),
    surfaceVariant = InkSurface,
    onSurfaceVariant = Color(0xFFB3ABB9),
    surfaceContainer = InkSurface,
    surfaceContainerHigh = InkCard,
    outline = Color(0xFF3A3442),
    outlineVariant = Color(0xFF292430),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000)
)

@Composable
fun GetAVTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GetAVDarkScheme,
        content = content
    )
}
