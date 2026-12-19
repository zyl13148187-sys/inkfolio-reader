package com.inkfolio.reader.ui.theme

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.inkfolio.reader.data.repository.AppThemeMode

// "Quiet Paper Studio v2" — WCAG AA Calibrated Warm Xuan Paper, Pine Ink & Cinnabar Seal
private val WarmPaperLightScheme = lightColorScheme(
    primary = Color(0xFF1F4D3F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E8E0),
    onPrimaryContainer = Color(0xFF0D2920),
    secondary = Color(0xFF9A431D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF2DDD0),
    onSecondaryContainer = Color(0xFF381605),
    tertiary = Color(0xFF3D524B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDCE6E2),
    onTertiaryContainer = Color(0xFF12231E),
    background = Color(0xFFF6F2EA),
    onBackground = Color(0xFF1A1E1C),
    surface = Color(0xFFFCF9F4),
    onSurface = Color(0xFF1A1E1C),
    surfaceVariant = Color(0xFFECE5D8),
    onSurfaceVariant = Color(0xFF434945),
    outline = Color(0xFF6E685F),
    outlineVariant = Color(0xFFD5CDC0)
)

private val DeepNightDarkScheme = darkColorScheme(
    primary = Color(0xFF89C4B0),
    onPrimary = Color(0xFF083528),
    primaryContainer = Color(0xFF1C4A3C),
    onPrimaryContainer = Color(0xFFC8ECE0),
    secondary = Color(0xFFE69E76),
    onSecondary = Color(0xFF461E08),
    secondaryContainer = Color(0xFF5D3016),
    onSecondaryContainer = Color(0xFFFFDBCA),
    tertiary = Color(0xFFA7C2B9),
    background = Color(0xFF121514),
    onBackground = Color(0xFFE7E4DD),
    surface = Color(0xFF1A1E1D),
    onSurface = Color(0xFFE7E4DD),
    surfaceVariant = Color(0xFF242A28),
    onSurfaceVariant = Color(0xFFB8C0BB),
    outline = Color(0xFF87908B),
    outlineVariant = Color(0xFF323937)
)

private val EInkHighContrastScheme = lightColorScheme(
    primary = Color(0xFF000000),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEAEAEA),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF111111),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E2E2),
    onSecondaryContainer = Color(0xFF000000),
    tertiary = Color(0xFF1A1A1A),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFF1A1A1A),
    outline = Color(0xFF000000),
    outlineVariant = Color(0xFF222222)
)

val InkFolioTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum"
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum"
    ),
    titleMedium = TextStyle(
        fontSize = 15.5.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    ),
    titleSmall = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum"
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.5.sp,
        fontFeatureSettings = "tnum"
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun InkFolioTheme(
    themeMode: AppThemeMode = AppThemeMode.WARM_PAPER,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()

    val colorScheme = when (themeMode) {
        AppThemeMode.WARM_PAPER -> WarmPaperLightScheme
        AppThemeMode.DARK_NIGHT -> DeepNightDarkScheme
        AppThemeMode.E_INK -> EInkHighContrastScheme
        AppThemeMode.DYNAMIC -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (systemDark) DeepNightDarkScheme else WarmPaperLightScheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = InkFolioTypography,
        content = content
    )
}
