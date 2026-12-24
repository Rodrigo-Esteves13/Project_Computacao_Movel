package pt.ismai.farol.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.ui.components.ReanalyzeButton
import pt.ismai.farol.ui.theme.FarolTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReanalyzeButtonTest {
    @get:Rule val compose = createComposeRule()

    @Test fun canBePressedOnlyWhenIdleAndOnline() {
        var analyzing by mutableStateOf(false)
        var offline by mutableStateOf(false)
        var clicks = 0
        compose.setContent { FarolTheme { ReanalyzeButton(analyzing, offline, { clicks++ }) } }
        compose.onNodeWithText("Re-analyze").assertIsEnabled().performClick()
        assertEquals(1, clicks)
        offline = true
        compose.onNodeWithText("Re-analyze").assertIsNotEnabled()
        // The arrow turns forever, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { offline = false; analyzing = true }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Analyzing…").assertIsNotEnabled()
    }
}
