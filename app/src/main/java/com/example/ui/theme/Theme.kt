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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val KodoDarkColorScheme = darkColorScheme(
    primary = KodoPrimaryDark,
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF262626),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFD4D4D4),
    onSecondary = Color(0xFF080808),
    secondaryContainer = Color(0xFF202020),
    onSecondaryContainer = Color(0xFFEAEAEA),
    tertiary = Color(0xFFE5E5E5),
    onTertiary = Color(0xFF080808),
    tertiaryContainer = Color(0xFF242424),
    onTertiaryContainer = Color(0xFFF2F2F2),
    error = Color(0xFFFFFFFF),
    onError = Color(0xFF000000),
    errorContainer = Color(0xFF2D2D2D),
    onErrorContainer = Color(0xFFFFFFFF),
    background = KodoBgDark,
    onBackground = KodoTextPrimaryDark,
    surface = KodoCardDark,
    onSurface = KodoTextPrimaryDark,
    surfaceVariant = KodoSecondaryBgDark,
    onSurfaceVariant = KodoTextSecondaryDark,
    surfaceContainerLowest = Color(0xFF050505),
    surfaceContainerLow = KodoCardDark,
    surfaceContainer = KodoSecondaryBgDark,
    surfaceContainerHigh = KodoSurfaceHighDark,
    surfaceContainerHighest = Color(0xFF2C2C2C),
    outline = KodoOutlineDark,
    outlineVariant = KodoBorderDark,
)

private val KodoLightColorScheme = lightColorScheme(
    primary = KodoPrimaryLight,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEAEAEA),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF333333),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDEDED),
    onSecondaryContainer = Color(0xFF111111),
    tertiary = Color(0xFF1A1A1A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF0F0F0),
    onTertiaryContainer = Color(0xFF000000),
    error = Color(0xFF000000),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFE5E5E5),
    onErrorContainer = Color(0xFF000000),
    background = KodoBgLight,
    onBackground = KodoTextPrimaryLight,
    surface = KodoCardLight,
    onSurface = KodoTextPrimaryLight,
    surfaceVariant = KodoSecondaryBgLight,
    onSurfaceVariant = KodoTextSecondaryLight,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = KodoCardLight,
    surfaceContainer = KodoSecondaryBgLight,
    surfaceContainerHigh = KodoSurfaceHighLight,
    surfaceContainerHighest = Color(0xFFE0E0E0),
    outline = KodoOutlineLight,
    outlineVariant = KodoBorderLight,
)

val CodeForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun CodeForgeTheme(
    themeMode: String = "dark",
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val scheme = if (useDark) KodoDarkColorScheme else KodoLightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            val bgColor = scheme.background.toArgb()
            @Suppress("DEPRECATION")
            window.statusBarColor = bgColor
            @Suppress("DEPRECATION")
            window.navigationBarColor = scheme.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !useDark
            controller.isAppearanceLightNavigationBars = !useDark
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = CodeForgeTypography,
        shapes = CodeForgeShapes,
        content = content,
    )
}
