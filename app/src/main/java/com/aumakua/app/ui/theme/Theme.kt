package com.aumakua.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import com.aumakua.app.R
import com.aumakua.app.core.SettingsRepository

// Brand fallback palette (used when dynamic color is unavailable).
private val BrandPrimary = Color(0xFF6750A4)
private val BrandOnPrimary = Color(0xFFFFFFFF)
private val BrandPrimaryContainer = Color(0xFFEADDFF)
private val BrandOnPrimaryContainer = Color(0xFF21005D)
private val BrandSecondary = Color(0xFF625B71)
private val BrandTertiary = Color(0xFF7D5260)

private val LightColors = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = BrandOnPrimary,
    primaryContainer = BrandPrimaryContainer,
    onPrimaryContainer = BrandOnPrimaryContainer,
    secondary = BrandSecondary,
    tertiary = BrandTertiary,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B),
    onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCCC2DC),
    tertiary = Color(0xFFEFB8C8),
)

/** Bundled Vazirmatn (SIL OFL) — covers Persian and Latin in one family. */
private val AumakuaFont = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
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
 * Material 3 theme: dynamic color on Android 12+, brand fallback otherwise.
 * [mode] follows the in-app setting (SYSTEM / LIGHT / DARK).
 */
@Composable
fun AumakuaTheme(
    mode: SettingsRepository.ThemeMode = SettingsRepository.ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        SettingsRepository.ThemeMode.SYSTEM -> systemDark
        SettingsRepository.ThemeMode.LIGHT -> false
        SettingsRepository.ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colors,
        typography = brandedTypography(),
        content = content,
    )
}
