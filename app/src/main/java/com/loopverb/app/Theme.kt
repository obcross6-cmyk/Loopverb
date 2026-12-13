package com.loopverb.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

// One dark look: near-black violet background, lilac accent, pink for highlights. Glass (7.5) sits on top of this.
private val Colors = darkColorScheme(
    primary = Color(0xFFC9A7FF),
    onPrimary = Color(0xFF2A1250),
    primaryContainer = Color(0xFF4B2A85),
    onPrimaryContainer = Color(0xFFEBDDFF),
    secondary = Color(0xFFB8A9D6),
    secondaryContainer = Color(0xFF2E2740),
    onSecondaryContainer = Color(0xFFE6DDF7),
    tertiary = Color(0xFFFF8AC4),
    background = Color(0xFF0D0A13),
    onBackground = Color(0xFFEDE7F5),
    surface = Color(0xFF0D0A13),
    onSurface = Color(0xFFEDE7F5),
    surfaceVariant = Color(0xFF2A2433),
    onSurfaceVariant = Color(0xFFBCB2CB),
    surfaceContainerLowest = Color(0xFF09070D),
    surfaceContainerLow = Color(0xFF15111C),
    surfaceContainer = Color(0xFF1A1522),
    surfaceContainerHigh = Color(0xFF231D2D),
    surfaceContainerHighest = Color(0xFF2D2638),
    outline = Color(0xFF6E6480),
    outlineVariant = Color(0xFF3A3346),
    error = Color(0xFFFF8A80),
)

private val Base = Typography()
private val Type = Base.copy(
    headlineLarge = Base.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
)

// Light look: same lilac/pink identity, dark text for contrast.
private val LightColors = lightColorScheme(
    primary = Color(0xFF6B3FC4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE9DDFF),
    onPrimaryContainer = Color(0xFF23104A),
    secondary = Color(0xFF625B71),
    secondaryContainer = Color(0xFFE8E0F5),
    onSecondaryContainer = Color(0xFF1E192B),
    tertiary = Color(0xFFB0306F),
    background = Color(0xFFF6F2FA),
    onBackground = Color(0xFF1C1724),
    surface = Color(0xFFF6F2FA),
    onSurface = Color(0xFF1C1724),
    surfaceVariant = Color(0xFFE7E0EC),
    onSurfaceVariant = Color(0xFF4E4659),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF1ECF4),
    surfaceContainerHigh = Color(0xFFEBE6EE),
    surfaceContainerHighest = Color(0xFFE6E0E9),
    outline = Color(0xFF7B7287),
    outlineVariant = Color(0xFFCBC4D2),
    error = Color(0xFFB3261E),
)

@Composable
fun LoopverbTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    GlassPalette.dark = dark
    MaterialTheme(colorScheme = if (dark) Colors else LightColors, typography = Type, content = content)
}
