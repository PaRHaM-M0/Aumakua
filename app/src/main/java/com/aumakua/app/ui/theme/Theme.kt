package com.aumakua.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import com.aumakua.app.R
import com.aumakua.app.core.SettingsRepository

val LocalLiquidGlass = staticCompositionLocalOf { false }

/** Neutral Music-like semantic colors. Every Material slot used by controls is explicit. */
internal fun musicColors(dark: Boolean) = if (dark) darkColorScheme(
    primary = Color(0xFFF53850), onPrimary = Color(0xFF171719),
    primaryContainer = Color(0xFF530E25), onPrimaryContainer = Color(0xFFFFB4C3),
    secondary = Color(0xFFABABAF), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF353537), onSecondaryContainer = Color(0xFFF5F5F7),
    tertiary = Color(0xFFF53850), onTertiary = Color(0xFF171719),
    tertiaryContainer = Color(0xFF530E25), onTertiaryContainer = Color.White,
    background = Color(0xFF161719), onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF1C1C1E), onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = Color(0xFFB2B2B8),
    surfaceContainerLowest = Color(0xFF121315), surfaceContainerLow = Color(0xFF151517),
    surfaceContainer = Color(0xFF1C1C1E), surfaceContainerHigh = Color(0xFF242426),
    surfaceContainerHighest = Color(0xFF2C2C2E),
    outline = Color(0xFF68686C), outlineVariant = Color(0xFF38383A),
    inverseSurface = Color(0xFFF2F2F7), inverseOnSurface = Color(0xFF161618),
    inversePrimary = Color(0xFFB90B32), surfaceTint = Color.Transparent,
) else lightColorScheme(
    primary = Color(0xFF9E1233), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE8ED), onPrimaryContainer = Color(0xFF8C0928),
    secondary = Color(0xFF636368), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8E8ED), onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = Color(0xFF9E1233), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE8ED), onTertiaryContainer = Color(0xFF8C0928),
    background = Color(0xFFF9F9FB), onBackground = Color(0xFF161618),
    surface = Color.White, onSurface = Color(0xFF161618),
    surfaceVariant = Color(0xFFF2F2F7), onSurfaceVariant = Color(0xFF626269),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF2F2F7), surfaceContainerHigh = Color(0xFFEDEDF2),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    outline = Color(0xFF8E8E93), outlineVariant = Color(0xFFD8D8DE),
    inverseSurface = Color(0xFF1C1C1E), inverseOnSurface = Color(0xFFF5F5F7),
    inversePrimary = Color(0xFFFF6684), surfaceTint = Color.Transparent,
)

/** Barlow for Latin, with bundled Vazirmatn glyph fallback for Persian. */
private val AumakuaFont = FontFamily(
    Font(R.font.brand_regular, FontWeight.Normal),
    Font(R.font.brand_medium, FontWeight.Medium),
    Font(R.font.brand_semibold, FontWeight.SemiBold),
    Font(R.font.brand_bold, FontWeight.Bold),
)

private fun brandedTypography(): Typography {
    val base = Typography()
    fun brand(s: TextStyle): TextStyle = s.copy(fontFamily = AumakuaFont)
    return Typography(
        displayLarge = brand(base.displayLarge),
        displayMedium = brand(base.displayMedium),
        displaySmall = brand(base.displaySmall),
        headlineLarge = brand(base.headlineLarge),
        headlineMedium = brand(base.headlineMedium),
        headlineSmall = brand(base.headlineSmall),
        titleLarge = brand(base.titleLarge),
        titleMedium = brand(base.titleMedium),
        titleSmall = brand(base.titleSmall),
        bodyLarge = brand(base.bodyLarge),
        bodyMedium = brand(base.bodyMedium),
        bodySmall = brand(base.bodySmall),
        labelLarge = brand(base.labelLarge),
        labelMedium = brand(base.labelMedium),
        labelSmall = brand(base.labelSmall),
    )
}

/**
 * Material 3 theme with a stable wine-red brand palette.
 * [mode] follows the in-app setting (SYSTEM / LIGHT / DARK).
 */
@Composable
fun AumakuaTheme(
    mode: SettingsRepository.ThemeMode = SettingsRepository.ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        SettingsRepository.ThemeMode.SYSTEM, SettingsRepository.ThemeMode.LIQUID_GLASS -> systemDark
        SettingsRepository.ThemeMode.LIGHT -> false
        SettingsRepository.ThemeMode.DARK -> true
    }
    val view = LocalView.current
    SideEffect {
        val activity = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>().firstOrNull()
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    // Glass is a control material in both appearances, not a separate purple theme.
    val colors = musicColors(dark)
    CompositionLocalProvider(LocalLiquidGlass provides true) {
        MaterialTheme(colorScheme = colors, typography = brandedTypography(),
            shapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
                medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp))) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = colors.background,
                contentColor = colors.onBackground, content = content)
        }
    }
}
