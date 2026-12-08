package pt.ismai.farol.ui

import android.content.Intent
import android.text.SpannableString
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.EXTRA_OPEN_FAVORITES
import pt.ismai.farol.FarolApp
import pt.ismai.farol.MainActivity

/**
 * The real activity, started as another app or the notification would. Firebase is not initialised
 * in unit tests, so the app has no accounts and keeps its data in memory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityIntentTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun launch(configure: Intent.() -> Unit): ActivityScenario<MainActivity> {
        val app = ApplicationProvider.getApplicationContext<FarolApp>()
        assertTrue("These tests must never reach Firebase", FirebaseApp.getApps(app).isEmpty())
        return ActivityScenario.launch(Intent(app, MainActivity::class.java).apply(configure))
    }

    /** The saved theme is read from disk before anything is drawn. */
    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun aSharedLink_asksFirst_andStillAsksAfterARotation() {
        val share: Intent.() -> Unit = {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Look at https://shared.example/page")
        }
        launch(share).use { scenario ->
            waitFor("Analyze this address?")
            scenario.recreate()
            waitFor("Analyze this address?")
            compose.onNodeWithText("shared.example", substring = true).assertIsDisplayed()
            compose.onNode(hasText("Cancel") and hasClickAction()).performClick()
            // Answered once: another rotation does not ask again.
            scenario.recreate()
            waitFor("Home")
            compose.onNodeWithText("Analyze this address?").assertDoesNotExist()
        }
    }

    @Test fun textSelectedInAnotherApp_asksBeforeAnalyzing() {
        launch {
            action = Intent.ACTION_PROCESS_TEXT
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, SpannableString("selected.example"))
        }.use {
            waitFor("Analyze this address?")
            compose.onNodeWithText("selected.example", substring = true).assertIsDisplayed()
        }
    }

    @Test fun openedFromTheNotification_showsTheFavoritesScreen() {
        launch { putExtra(EXTRA_OPEN_FAVORITES, true) }.use {
            waitFor("Home")
            compose.waitForIdle()
            compose.onNode(hasText("Favorites") and hasClickAction()).assertIsSelected()
        }
    }
}
