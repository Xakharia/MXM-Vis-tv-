package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.AppThemeStyle

val LocalAppThemeStyle = staticCompositionLocalOf { AppThemeStyle.DARK_STUDIO }

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun AAVisualizerTheme(
    themeStyle: AppThemeStyle = AppThemeStyle.DARK_STUDIO,
    accentHex: Long = 0xFF00E5FF,
    glassEnabled: Boolean = true,
    glassOpacity: Float = 0.65f,
    menuAnimationsEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val accent = Color(accentHex)
    val secondary = if (accentHex == 0xFF7C4DFF) CyberCyan else ElectricViolet
    val glassAlpha = (glassOpacity.coerceIn(0.25f, 0.95f) * 0.72f).coerceIn(0.22f, 0.88f)
    val glassVariantAlpha = (glassAlpha + 0.06f).coerceIn(0.24f, 0.90f)

    val colorScheme = when (themeStyle) {
        AppThemeStyle.PURE_OLED -> darkColorScheme(
            primary = accent,
            onPrimary = OledBlack,
            secondary = secondary,
            onSecondary = TextPrimary,
            tertiary = EmberCoral,
            background = OledBlack,
            onBackground = TextPrimary,
            surface = if (glassEnabled) OledSurface.copy(alpha = glassAlpha) else OledSurface,
            onSurface = TextPrimary,
            surfaceVariant = if (glassEnabled) Color(0xFF0F121B).copy(alpha = glassVariantAlpha) else Color(0xFF0F121B),
            onSurfaceVariant = TextSecondary,
            outline = if (glassEnabled) Color(0x44FFFFFF) else OledOutline
        )
        AppThemeStyle.GLASS -> darkColorScheme(
            primary = accent,
            onPrimary = StudioObsidian,
            secondary = secondary,
            onSecondary = TextPrimary,
            tertiary = SignalGreen,
            background = Color(0xFF070A12),
            onBackground = TextPrimary,
            surface = Color(0xFF131A2C).copy(alpha = glassAlpha.coerceAtMost(0.72f)),
            onSurface = TextPrimary,
            surfaceVariant = Color(0xFF1D2742).copy(alpha = (glassAlpha * 0.82f).coerceIn(0.20f, 0.62f)),
            onSurfaceVariant = TextSecondary,
            outline = Color(0x55FFFFFF)
        )
        AppThemeStyle.SKEUOMORPHIC -> darkColorScheme(
            primary = accent,
            onPrimary = StudioObsidian,
            secondary = AmberPeak,
            onSecondary = OledBlack,
            tertiary = SignalGreen,
            background = SkeuoMetal,
            onBackground = TextPrimary,
            surface = if (glassEnabled) SkeuoPanel.copy(alpha = glassAlpha) else SkeuoPanel,
            onSurface = TextPrimary,
            surfaceVariant = if (glassEnabled) Color(0xFF28303E).copy(alpha = glassVariantAlpha) else Color(0xFF28303E),
            onSurfaceVariant = TextSecondary,
            outline = if (glassEnabled) Color(0x48FFFFFF) else SkeuoBezel
        )
        AppThemeStyle.FLAT_MINIMAL -> darkColorScheme(
            primary = accent,
            onPrimary = OledBlack,
            secondary = secondary,
            onSecondary = TextPrimary,
            tertiary = EmberCoral,
            background = FlatBg,
            onBackground = TextPrimary,
            surface = if (glassEnabled) FlatCard.copy(alpha = glassAlpha) else FlatCard,
            onSurface = TextPrimary,
            surfaceVariant = if (glassEnabled) Color(0xFF242933).copy(alpha = glassVariantAlpha) else Color(0xFF242933),
            onSurfaceVariant = TextSecondary,
            outline = if (glassEnabled) Color(0x40FFFFFF) else Color(0xFF343B48)
        )
        AppThemeStyle.DARK_STUDIO -> darkColorScheme(
            primary = accent,
            onPrimary = StudioObsidian,
            secondary = secondary,
            onSecondary = TextPrimary,
            tertiary = SignalGreen,
            background = StudioObsidian,
            onBackground = TextPrimary,
            surface = if (glassEnabled) StudioSurface.copy(alpha = glassAlpha) else StudioSurface,
            onSurface = TextPrimary,
            surfaceVariant = if (glassEnabled) StudioSurfaceElevated.copy(alpha = glassVariantAlpha) else StudioSurfaceElevated,
            onSurfaceVariant = TextSecondary,
            outline = if (glassEnabled) Color(0x45FFFFFF) else StudioOutline
        )
    }

    CompositionLocalProvider(
        LocalAppThemeStyle provides themeStyle,
        com.example.ui.components.LocalGlassStyleConfig provides com.example.ui.components.GlassStyleConfig(
            enabled = glassEnabled,
            opacity = glassOpacity.coerceIn(0.25f, 0.95f),
            animationsEnabled = menuAnimationsEnabled
        )
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
