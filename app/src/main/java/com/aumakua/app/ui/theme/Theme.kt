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

// Stable white and wine-red brand palette, independent of wallpaper colors.
private val BrandPrimary = Color(0xFF990B22)
private val BrandOnPrimary = Color(0xFFFFFFFF)
private val BrandPrimaryContainer = Color(0xFFFFE9EC)
private val BrandOnPrimaryContainer = Color(0xFF40000C)
private val BrandSecondary = Color(0xFF76565B)
private val BrandTertiary = Color(0xFFA44151)

private val LightColors = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = BrandOnPrimary,
    primaryContainer = BrandPrimaryContainer,
    onPrimaryContainer = BrandOnPrimaryContainer,
    secondary = BrandSecondary,
    tertiary = BrandTertiary,
    background = Color(0xFFFAF9F8),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF251B1D),
    onSurface = Color(0xFF251B1D),
    surfaceVariant = Color(0xFFF4ECEE),
    onSurfaceVariant = Color(0xFF705D62),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFCFC),
    surfaceContainer = Color(0xFFF8F3F3),
    surfaceContainerHigh = Color(0xFFF4EEEE),
    surfaceContainerHighest = Color(0xFFEFE7E8),
    outline = Color(0xFF9B858B),
    outlineVariant = Color(0xFFE4DADC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB3BF),
    onPrimary = Color(0xFF5F0014),
    primaryContainer = Color(0xFF80051E),
    onPrimaryContainer = Color(0xFFFFE9EC),
    secondary = Color(0xFFE6BDC4),
    tertiary = Color(0xFFFFB3BF),
    background = Color(0xFF171315),
    surface = Color(0xFF211A1D),
    surfaceVariant = Color(0xFF3C2E33),
    onSurface = Color(0xFFF8EDEF),
    onBackground = Color(0xFFF8EDEF),
    onSurfaceVariant = Color(0xFFDCC5CB),
    surfaceContainerLowest = Color(0xFF120F11),
    surfaceContainerLow = Color(0xFF211A1D),
    surfaceContainer = Color(0xFF291F23),
    surfaceContainerHigh = Color(0xFF33262B),
    surfaceContainerHighest = Color(0xFF3C2E33),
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
    val glass = mode == SettingsRepository.ThemeMode.LIQUID_GLASS
    val palette = if (dark) DarkColors else LightColors
    val colors = if (glass) palette.copy(
        background = Color.Transparent,
        surface = palette.surface.copy(alpha = 0.82f),
        surfaceVariant = palette.surfaceVariant.copy(alpha = 0.72f),
        surfaceContainerLow = palette.surface.copy(alpha = 0.62f),
        surfaceContainer = palette.surface.copy(alpha = 0.66f),
        surfaceContainerHigh = palette.surface.copy(alpha = 0.70f),
        surfaceContainerHighest = palette.surface.copy(alpha = 0.74f),
    ) else palette
    CompositionLocalProvider(LocalLiquidGlass provides glass) {
        Box(Modifier.fillMaxSize().background(
            Brush.linearGradient(if (glass) {
                if (dark) listOf(Color(0xFF211A20), Color(0xFF452132), Color(0xFF16191F))
                else listOf(Color(0xFFFFFDFC), Color(0xFFF9DFE5), Color(0xFFE9EFF8), Color.White)
            } else listOf(palette.background, palette.background)),
        )) {
            MaterialTheme(colorScheme = colors, typography = brandedTypography(),
                shapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(14.dp),
                    medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(36.dp)),
                content = content)
        }
    }
}
