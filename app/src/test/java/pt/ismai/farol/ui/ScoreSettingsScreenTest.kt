package pt.ismai.farol.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Assert.assertEquals
import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.AppContainer
import pt.ismai.farol.ui.screens.score.ScoreSettingsScreen

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ScoreSettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun saveIsBlockedUntilTheWeightsAddUpTo100() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { ScoreSettingsScreen(container, onBack = {}) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Save")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Save").assertIsNotEnabled()

        compose.onNode(hasContentDescription("Secure connection", substring = true, ignoreCase = true) and
            hasContentDescription("weight", substring = true))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(603f) }
        compose.onNodeWithText("38.7% over 100%.").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()

        compose.onNodeWithText("Adjust the rest automatically").performClick()
        compose.onNodeWithText("100.0%").assertExists()
        compose.onNodeWithText("Save").assertIsEnabled()

        // Typed by hand: a comma is accepted, a second decimal is not.
        val field = compose.onNode(stateContains("value") and stateContains("Secure connection"))
        field.performScrollTo().performTextReplacement("33,3")
        field.performTextReplacement("33,33")
        field.assert(hasText("33,3"))
    }

    @Config(qualifiers = "pt-rPT")
    @Test
    fun portugueseWritesTheWeightsWithAComma() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { ScoreSettingsScreen(container, onBack = {}) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Guardar")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("100,0%").assertExists()
        compose.onNode(stateContains("Ligação segura") and stateContains("21,8")).assert(hasText("21,8"))
    }

    private fun stateContains(part: String) = SemanticsMatcher("state description has $part") {
        it.config.getOrNull(SemanticsProperties.StateDescription)?.contains(part) == true
    }

    @Test
    fun theSelectedPresetIsMarkedForScreenReaders() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { ScoreSettingsScreen(container, onBack = {}) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Save")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Farol recommended").assertIsSelected()
        compose.onNodeWithText("Technical").assertIsNotSelected().performScrollTo().performClick()
        compose.onNodeWithText("Technical").assertIsSelected()
        compose.onNodeWithText("Farol recommended").assertIsNotSelected()
    }

    @Test
    fun theLimitsCanBeSwitchedOffAfterAWarning() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { ScoreSettingsScreen(container, onBack = {}) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Save")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Limits are off", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Limit the score when there is a serious problem").performScrollTo().performClick()
        compose.onNodeWithText("Limits are off", substring = true).assertExists()
        compose.onNodeWithText("Very recent domain").assertDoesNotExist()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Save these settings?").assertExists()
    }

    @Test
    fun aRuleThatContradictsAnotherBlocksSaving() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { ScoreSettingsScreen(container, onBack = {}) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Save")).fetchSemanticsNodes().isNotEmpty() }
        val good = compose.onNode(stateContains("value") and stateContains("\"Good\" from"))
        good.performScrollTo().performTextReplacement("40")
        compose.onAllNodes(hasText("cannot be higher than", substring = true)).assertCountEquals(2)
        compose.onNodeWithText("Save").assertIsNotEnabled()
        good.performTextReplacement("90")
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.onNodeWithText("Farol recommends 80.").assertExists()
        // The rules of a check are out of the way until asked for.
        compose.onNodeWithText("Ports that are normal for a website").assertDoesNotExist()
        compose.onAllNodes(hasText("Adjust the rules of this check"))[4].performScrollTo().performClick()
        compose.onNodeWithText("Ports that are normal for a website").assertExists()
    }

    @Test
    fun leavingWithUnsavedChangesAsksFirst() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        var left = 0
        compose.setContent { ScoreSettingsScreen(container, onBack = { left++ }) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Save")).fetchSemanticsNodes().isNotEmpty() }

        // Nothing changed: back leaves at once.
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, left)

        compose.onNode(hasContentDescription("Secure connection", substring = true, ignoreCase = true) and
            hasContentDescription("weight", substring = true))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(300f) }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Leave without saving?").assertExists()
        assertEquals(1, left)
        compose.onNodeWithText("Discard").performClick()
        assertEquals(2, left)
    }
}
