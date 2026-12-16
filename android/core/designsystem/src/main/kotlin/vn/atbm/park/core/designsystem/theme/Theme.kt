/* Lucian UX/UI Prompt theme tokens · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/
 * Aligned with Smart Park Official Brand Identity (Smart Cyan #02AED4 & Park Navy #11172D) + ui-ux-pro-max WCAG AA >= 4.5:1.
 */
package vn.atbm.park.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Smart Park official brand palette sampled from official logo (#02AED4 Cyan + #11172D Deep Navy)
private val SmartCyanLogo = Color(0xFF02AED4)
private val SmartCyan700 = Color(0xFF0369A1) // >= 5.9:1 contrast with white text
private val SmartCyan600 = Color(0xFF0284C7)
private val SmartCyan300 = Color(0xFF38BDF8)
private val SmartCyan100 = Color(0xFFE0F2FE)
private val SmartCyan50 = Color(0xFFF4FAFD)
private val ParkNavy = Color(0xFF11172D)
private val ParkNavy800 = Color(0xFF1E293B)

private val Indigo600 = Color(0xFF2563EB)
private val Indigo300 = Color(0xFF93C5FD)
private val Indigo100 = Color(0xFFDBEAFE)
private val Indigo950 = Color(0xFF172554)

// Neutral inks & surfaces
private val Slate700 = Color(0xFF334155)
private val Slate600 = Color(0xFF475569)
private val SurfaceLight = Color(0xFFFFFFFF)
private val SurfaceVariantLight = Color(0xFFEDF5FA)
private val OutlineLight = Color(0xFFCBDCE8)
private val OutlineVariantLight = Color(0xFFDFECF4)

private val NightPage = Color(0xFF090D1A)
private val NightSurface = Color(0xFF11172D)
private val NightSurfaceVariant = Color(0xFF1B2440)
private val NightInk = Color(0xFFF8FAFC)
private val NightInkMuted = Color(0xFFCBD5E1)
private val OutlineDark = Color(0xFF384973)
private val OutlineVariantDark = Color(0xFF233054)

private val Red600 = Color(0xFFD93A55)
private val Red300 = Color(0xFFFF7D8C)

private val LightColors = lightColorScheme(
    primary = SmartCyan700,
    onPrimary = Color.White,
    primaryContainer = SmartCyan100,
    onPrimaryContainer = ParkNavy,
    secondary = ParkNavy,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = ParkNavy,
    tertiary = Indigo600,
    onTertiary = Color.White,
    tertiaryContainer = Indigo100,
    onTertiaryContainer = Indigo950,
    background = SmartCyan50,
    onBackground = ParkNavy,
    surface = SurfaceLight,
    onSurface = ParkNavy,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = Slate600,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = Red600,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val DarkColors = darkColorScheme(
    primary = SmartCyan300,
    onPrimary = NightPage,
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = SmartCyan100,
    secondary = Color(0xFF94A3B8),
    onSecondary = NightPage,
    secondaryContainer = ParkNavy800,
    onSecondaryContainer = NightInk,
    tertiary = Indigo300,
    onTertiary = NightPage,
    tertiaryContainer = Color(0xFF1E3A8A),
    onTertiaryContainer = Indigo100,
    background = NightPage,
    onBackground = NightInk,
    surface = NightSurface,
    onSurface = NightInk,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = NightInkMuted,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = Red300,
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1515),
    onErrorContainer = Color(0xFFFEE2E2),
)

@Immutable
data class SemanticToneColors(
    val content: Color,
    val container: Color,
    val border: Color,
)

@Immutable
data class ParkExtendedColors(
    val brandSmart: Color,
    val brandPark: Color,
    val heroStart: Color,
    val heroMid: Color,
    val heroEnd: Color,
    val onHero: Color,
    val lucianMint: Color,
    val success: SemanticToneColors,
    val warning: SemanticToneColors,
    val danger: SemanticToneColors,
    val info: SemanticToneColors,
    val neutral: SemanticToneColors,
)

private val LightExtendedColors = ParkExtendedColors(
    brandSmart = SmartCyanLogo,
    brandPark = ParkNavy,
    heroStart = ParkNavy,
    heroMid = SmartCyan700,
    heroEnd = SmartCyanLogo,
    onHero = Color.White,
    lucianMint = Color(0xFF119C72),
    success = SemanticToneColors(
        content = Color(0xFF065F46),
        container = Color(0xFFD1FAE5),
        border = Color(0xFF6EE7B7),
    ),
    warning = SemanticToneColors(
        content = Color(0xFF92400E),
        container = Color(0xFFFEF3C7),
        border = Color(0xFFFCD34D),
    ),
    danger = SemanticToneColors(
        content = Color(0xFF991B1B),
        container = Color(0xFFFEE2E2),
        border = Color(0xFFFCA5A5),
    ),
    info = SemanticToneColors(
        content = Color(0xFF075985),
        container = SmartCyan100,
        border = Color(0xFF7DD3FC),
    ),
    neutral = SemanticToneColors(
        content = Slate700,
        container = Color(0xFFE6EEF4),
        border = OutlineLight,
    ),
)

private val DarkExtendedColors = ParkExtendedColors(
    brandSmart = Color(0xFF22D3EE),
    brandPark = NightInk,
    heroStart = Color(0xFF132042),
    heroMid = Color(0xFF075985),
    heroEnd = Color(0xFF0891B2),
    onHero = NightInk,
    lucianMint = Color(0xFF7EE8C0),
    success = SemanticToneColors(
        content = Color(0xFF7EE8C0),
        container = Color(0xFF064E3B),
        border = Color(0xFF10B981),
    ),
    warning = SemanticToneColors(
        content = Color(0xFFFFB26B),
        container = Color(0xFF5C3409),
        border = Color(0xFFD97706),
    ),
    danger = SemanticToneColors(
        content = Color(0xFFFF7D8C),
        container = Color(0xFF5C1515),
        border = Color(0xFFDC2626),
    ),
    info = SemanticToneColors(
        content = SmartCyan300,
        container = Color(0xFF0C4A6E),
        border = SmartCyan600,
    ),
    neutral = SemanticToneColors(
        content = NightInkMuted,
        container = NightSurfaceVariant,
        border = OutlineDark,
    ),
)

@Immutable
data class ThemeController(
    val isDark: Boolean,
    val toggle: () -> Unit,
)

private val LocalParkExtendedColors = staticCompositionLocalOf { LightExtendedColors }
val LocalThemeController = staticCompositionLocalOf { ThemeController(isDark = false, toggle = {}) }

private val ParkTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.8).sp),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 25.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp),
        bodySmall = bodySmall.copy(fontSize = 12.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.15.sp),
        labelMedium = labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.3.sp),
    )
}

private val ParkShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

/** Backwards-compatible static tokens + theme-aware accessor. */
object ParkColors {
    val success = Color(0xFF059669)
    val warning = Color(0xFFD97706)
    val brandAccent = SmartCyanLogo
}

object ParkTheme {
    val colors: ParkExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalParkExtendedColors.current

    val controller: ThemeController
        @Composable
        @ReadOnlyComposable
        get() = LocalThemeController.current
}

@Composable
fun ParkTheme(darkTheme: Boolean? = null, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    var userOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val effectiveDark = darkTheme ?: userOverride ?: systemDark
    val controller = remember(effectiveDark) {
        ThemeController(
            isDark = effectiveDark,
            toggle = { userOverride = !effectiveDark },
        )
    }
    val extended = if (effectiveDark) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(
        LocalParkExtendedColors provides extended,
        LocalThemeController provides controller,
    ) {
        MaterialTheme(
            colorScheme = if (effectiveDark) DarkColors else LightColors,
            typography = ParkTypography,
            shapes = ParkShapes,
            content = content,
        )
    }
}
