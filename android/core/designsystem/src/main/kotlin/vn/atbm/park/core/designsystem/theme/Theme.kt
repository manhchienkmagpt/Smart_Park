package vn.atbm.park.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Token từ skill ui-ux-pro-max ("Vibrant & Block-based": rose + engagement blue).
// Các cặp màu chữ/nền đều đạt tương phản >= 4.5:1.
private val Rose600 = Color(0xFFE11D48)
private val Rose400 = Color(0xFFFB7185)
private val Rose50 = Color(0xFFFFF1F2)
private val Rose200 = Color(0xFFFECDD3)
private val Rose900 = Color(0xFF881337)
private val Blue600 = Color(0xFF2563EB)
private val Blue300 = Color(0xFF93C5FD)
private val Slate900 = Color(0xFF0F172A)
private val Slate600 = Color(0xFF475569)
private val Muted = Color(0xFFF0ECF2)
private val Red600 = Color(0xFFDC2626)

private val LightColors = lightColorScheme(
    primary = Rose600, onPrimary = Color.White,
    primaryContainer = Rose200, onPrimaryContainer = Rose900,
    secondary = Rose400, onSecondary = Slate900,
    tertiary = Blue600, onTertiary = Color.White,
    background = Rose50, onBackground = Rose900,
    surface = Color.White, onSurface = Rose900,
    surfaceVariant = Muted, onSurfaceVariant = Slate600,
    outline = Rose200, error = Red600, onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Rose400, onPrimary = Slate900,
    primaryContainer = Rose900, onPrimaryContainer = Rose50,
    secondary = Rose200, onSecondary = Slate900,
    tertiary = Blue300, onTertiary = Slate900,
    background = Color(0xFF1A0B12), onBackground = Rose50,
    surface = Color(0xFF26111B), onSurface = Rose50,
    surfaceVariant = Color(0xFF3A1F2B), onSurfaceVariant = Color(0xFFE2C8D0),
    outline = Color(0xFF6B3A4C), error = Color(0xFFF87171), onError = Slate900,
)

private val ParkTypography = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 0.2.sp),
    )
}

private val ParkShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

object ParkColors {
    val success = Color(0xFF15803D)
    val warning = Color(0xFFB45309)
}

@Composable
fun ParkTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ParkTypography,
        shapes = ParkShapes,
        content = content,
    )
}
