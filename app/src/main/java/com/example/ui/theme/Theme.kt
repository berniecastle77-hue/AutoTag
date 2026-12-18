package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val AutoTagDarkColorScheme = darkColorScheme(
    primary = VinylCoral,
    onPrimary = Color(0xFF1E0B04),
    primaryContainer = VinylCoralDark,
    onPrimaryContainer = VinylCoralSoft,
    secondary = WarmAmber,
    onSecondary = Color(0xFF241700),
    secondaryContainer = WarmAmberDark,
    onSecondaryContainer = WarmAmberSoft,
    tertiary = MintPulse,
    onTertiary = Color(0xFF042218),
    tertiaryContainer = MintPulseDark,
    onTertiaryContainer = MintPulse,
    background = StudioObsidian,
    onBackground = CreamInk,
    surface = StudioSurface,
    onSurface = CreamInk,
    surfaceVariant = StudioSurfaceContainer,
    onSurfaceVariant = MutedLavender,
    surfaceContainerLowest = Color(0xFF0A080F),
    surfaceContainerLow = Color(0xFF14111D),
    surfaceContainer = StudioSurfaceContainer,
    surfaceContainerHigh = StudioSurfaceHighest,
    surfaceContainerHighest = Color(0xFF38324E),
    outline = StudioOutline,
    outlineVariant = Color(0xFF2A253A),
    error = ErrorRose,
    onError = Color(0xFF2E070D)
)

private val AutoTagLightColorScheme = lightColorScheme(
    primary = BurntCoral,
    onPrimary = Color.White,
    primaryContainer = BurntCoralContainer,
    onPrimaryContainer = Color(0xFF431100),
    secondary = DeepAmber,
    onSecondary = Color.White,
    secondaryContainer = DeepAmberContainer,
    onSecondaryContainer = Color(0xFF381F00),
    tertiary = DeepMint,
    onTertiary = Color.White,
    tertiaryContainer = DeepMintContainer,
    onTertiaryContainer = Color(0xFF00281B),
    background = WarmPaper,
    onBackground = DeepInk,
    surface = WarmCard,
    onSurface = DeepInk,
    surfaceVariant = WarmContainer,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F1E8),
    surfaceContainer = WarmContainer,
    surfaceContainerHigh = WarmContainerHigh,
    surfaceContainerHighest = Color(0xFFDCD3C5),
    outline = PaperOutline,
    outlineVariant = Color(0xFFE8E0D4),
    error = Color(0xFFBA1A1A),
    onError = Color.White
)

val AutoTagShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun AutoTagTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AutoTagDarkColorScheme else AutoTagLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AutoTagTypography,
        shapes = AutoTagShapes,
        content = content
    )
}
