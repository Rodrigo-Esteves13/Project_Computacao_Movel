package pt.ismai.farol.ui

import androidx.compose.ui.graphics.compositeOver
import pt.ismai.farol.ui.theme.DarkStateColors
import pt.ismai.farol.ui.theme.LightStateColors
import pt.ismai.farol.ui.theme.STATE_TINT
import pt.ismai.farol.ui.theme.StateColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.theme.FarolTheme

/** Cards, dialogs and the bottom bar indicator take these roles: left out, they show in Material's lilac. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeTest {
    @get:Rule val compose = createComposeRule()

    private fun scheme(theme: ThemePref): ColorScheme {
        lateinit var colors: ColorScheme
        compose.setContent { FarolTheme(theme) { colors = MaterialTheme.colorScheme } }
        compose.waitForIdle()
        return colors
    }

    private fun ColorScheme.surfaces() = mapOf(
        "surfaceContainerLowest" to surfaceContainerLowest,
        "surfaceContainerLow" to surfaceContainerLow,
        "surfaceContainer" to surfaceContainer,
        "surfaceContainerHigh" to surfaceContainerHigh,
        "surfaceContainerHighest" to surfaceContainerHighest,
    )

    private fun ColorScheme.containers() = surfaces() +
        mapOf("secondaryContainer" to secondaryContainer, "onSecondaryContainer" to onSecondaryContainer)

    private fun contrast(a: Color, b: Color): Float {
        val (low, high) = listOf(a.luminance(), b.luminance()).sorted()
        return (high + 0.05f) / (low + 0.05f)
    }

    private fun check(theme: ThemePref, defaults: ColorScheme) {
        val colors = scheme(theme)
        // "White" is the app's own choice for the lightest container, and also Material's.
        colors.containers().filterNot { (_, color) -> color == Color.White }.forEach { (role, color) ->
            assertNotEquals("$role keeps the Material default", defaults.containers()[role], color)
        }
        colors.surfaces().forEach { (role, color) ->
            assertTrue("onSurface on $role", contrast(colors.onSurface, color) >= 4.5f)
            assertTrue("onSurfaceVariant on $role", contrast(colors.onSurfaceVariant, color) >= 4.5f)
        }
        assertTrue("onSecondaryContainer", contrast(colors.onSecondaryContainer, colors.secondaryContainer) >= 4.5f)
        // The selected bottom bar icon (primary) sits on the indicator: icons need 3:1.
        assertTrue("primary on the indicator", contrast(colors.primary, colors.secondaryContainer) >= 3f)
    }

    /** State colors are small text: on the background, on cards and on their own tint (CompactScore). */
    private fun checkText(theme: ThemePref, states: StateColors) {
        val colors = scheme(theme)
        val backgrounds = colors.surfaces() + mapOf("background" to colors.background, "surface" to colors.surface)
        val texts = mapOf(
            "good" to states.good, "warning" to states.warning, "critical" to states.critical,
            "neutral" to states.neutral, "primary" to colors.primary, "error" to colors.error,
        )
        backgrounds.forEach { (place, background) ->
            texts.forEach { (name, color) ->
                assertTrue("$name on $place", contrast(color, background) >= 4.5f)
                val tinted = color.copy(alpha = STATE_TINT).compositeOver(background)
                assertTrue("$name on its tint over $place", contrast(color, tinted) >= 4.5f)
            }
        }
        assertTrue("onError on error", contrast(colors.onError, colors.error) >= 4.5f)
        assertTrue("onPrimary on primary", contrast(colors.onPrimary, colors.primary) >= 4.5f)
    }

    @Test fun darkTheme_stateColorsAreReadable() = checkText(ThemePref.DARK, DarkStateColors)

    @Test fun lightTheme_stateColorsAreReadable() = checkText(ThemePref.LIGHT, LightStateColors)

    @Test fun darkTheme_usesItsOwnContainerColors() = check(ThemePref.DARK, darkColorScheme())

    @Test fun lightTheme_usesItsOwnContainerColors() = check(ThemePref.LIGHT, lightColorScheme())
}
