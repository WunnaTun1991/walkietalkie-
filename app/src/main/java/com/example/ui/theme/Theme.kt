package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val ShweDagonDarkColorScheme = darkColorScheme(
    primary = ShweDagonGold,
    onPrimary = ObsidianBg,
    primaryContainer = GoldContainer,
    onPrimaryContainer = OnGoldContainer,
    secondary = StatusOnline,
    onSecondary = ObsidianBg,
    tertiary = StatusSolo,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = TacticalSurface,
    onSurface = TextPrimary,
    surfaceVariant = TacticalSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = TacticalCardBorder,
    error = TransmitCrimson,
    onError = TextPrimary
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun ShweDagonPttTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ShweDagonDarkColorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
