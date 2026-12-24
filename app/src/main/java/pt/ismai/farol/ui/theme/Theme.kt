package pt.ismai.farol.ui.theme

import android.app.UiModeManager
import android.os.Build
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import pt.ismai.farol.domain.model.ThemePref

private val DarkColorScheme = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF1A1200),
    secondary = Cyan,
    background = NightBlue,
    onBackground = LightText,
    surface = SlateBlue,
    onSurface = LightText,
    surfaceVariant = SlateBlue,
    onSurfaceVariant = StateNeutral,
    error = StateCritical,
    // Cards, dialogs and the bottom bar indicator: night blue to slate.
    surfaceContainerLowest = NightBlue,
    surfaceContainerLow = Color(0xFF101828),
    surfaceContainer = SlateBlue,
    surfaceContainerHigh = Color(0xFF18233A),
    surfaceContainerHighest = Color(0xFF1C2940),
    secondaryContainer = Color(0xFF2A3A55),
    onSecondaryContainer = LightText,
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF7A5200),
    onPrimary = Color.White,
    secondary = Color(0xFF0369A1),
    background = LightBackground,
    onBackground = DarkTextOnLight,
    surface = Color.White,
    onSurface = DarkTextOnLight,
    surfaceVariant = Color.White,
    onSurfaceVariant = Color(0xFF475569),
    error = Color(0xFFB91C1C),
    // Cards, dialogs and the bottom bar indicator: white to slate grey.
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = LightBackground,
    surfaceContainerHigh = Color(0xFFE9EEF4),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = DarkTextOnLight,
)

/** Large figures (the score, the weights) use a monospace face: it reads like an instrument panel. */
private val FarolTypography = Typography().let {
    it.copy(
        displayLarge = it.displayLarge.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(letterSpacing = 0.4.sp),
        labelLarge = it.labelLarge.copy(letterSpacing = 0.8.sp),
    )
}

private val FarolShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

/** State colors of the current theme (dark or light). */
val LocalStateColors = staticCompositionLocalOf { DarkStateColors }

/** Resolves the preference to dark/light; shared with MainActivity (system bars). */
@Composable
fun ThemePref.isDark(): Boolean = when (this) {
    ThemePref.SYSTEM -> isSystemInDarkTheme()
    ThemePref.DARK -> true
    ThemePref.LIGHT -> false
}

/**
 * Android 12 and later paint the splash and window background before Compose draws: telling the
 * system the app's theme avoids a flash of the other color on the next launch.
 */
@Composable
private fun SystemNightMode(theme: ThemePref) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || LocalInspectionMode.current) return
    val context = LocalContext.current
    LaunchedEffect(theme) {
        val mode = when (theme) {
            ThemePref.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemePref.DARK -> UiModeManager.MODE_NIGHT_YES
            ThemePref.LIGHT -> UiModeManager.MODE_NIGHT_NO
        }
        runCatching { context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(mode) }
    }
}

/** dynamicColor is turned off on purpose: keeps the Farol identity. */
@Composable
fun FarolTheme(theme: ThemePref = ThemePref.SYSTEM, content: @Composable () -> Unit) {
    val dark = theme.isDark()
    SystemNightMode(theme)
    CompositionLocalProvider(LocalStateColors provides if (dark) DarkStateColors else LightStateColors) {
        MaterialTheme(
            colorScheme = if (dark) DarkColorScheme else LightColorScheme,
            typography = FarolTypography,
            shapes = FarolShapes,
            content = content,
        )
    }
}
