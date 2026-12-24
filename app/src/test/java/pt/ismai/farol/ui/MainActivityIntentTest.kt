package pt.ismai.farol.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import pt.ismai.farol.EXTRA_OPEN_FAVORITES
import pt.ismai.farol.AcceptedLink
import pt.ismai.farol.FarolApp
import pt.ismai.farol.MainActivity
import pt.ismai.farol.ui.navigation.Routes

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

    @Test fun aMessageWithTwoLinks_asksWhichOne_andKeepsTheChoiceAfterARotation() {
        launch {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Pay at https://one.example/a or https://two.example/b")
        }.use { scenario ->
            waitFor("Which address do you want to analyze?")
            val analyze = hasText("Analyze") and hasClickAction() and hasAnyAncestor(isDialog())
            compose.onNode(analyze).assertIsNotEnabled()
            compose.onNodeWithText("two.example").performClick()
            scenario.recreate()
            waitFor("two.example")
            compose.onNodeWithText("two.example").assertIsSelected()
            compose.onNodeWithText("one.example").assertIsNotSelected()
            compose.onNode(analyze).assertIsEnabled()
        }
    }

    private fun copy(text: String) {
        val app = ApplicationProvider.getApplicationContext<FarolApp>()
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("message", text))
    }

    @Test fun aCopiedMessage_isReadOnlyWhenAsked_andThenConfirmed() {
        copy("DHL: A sua encomenda esta sujeita a taxas alfandegarias; por favor regularize-as atraves de:\nparcel.example")
        launch {}.use {
            waitFor("Check a copied message")
            compose.onNodeWithText("Analyze this address?").assertDoesNotExist()
            compose.onNodeWithText("Check a copied message").performClick()
            waitFor("Analyze this address?")
            compose.onNodeWithText("parcel.example", substring = true).assertIsDisplayed()
        }
    }

    @Test fun aCopiedMessageWithTwoLinks_asksWhichOne() {
        copy("https://one.example/a https://two.example/b")
        launch {}.use {
            waitFor("Check a copied message")
            compose.onNodeWithText("Check a copied message").performClick()
            waitFor("Which address do you want to analyze?")
            compose.onNodeWithText("one.example").assertIsDisplayed()
            compose.onNodeWithText("two.example").assertIsDisplayed()
        }
    }

    /** A private address is refused before anything is sent, so the test stays offline. */
    @Test fun aSiteAcceptedOverAnotherApp_opensWithoutASecondQuestion() {
        val app = ApplicationProvider.getApplicationContext<FarolApp>()
        app.acceptedLink.value = AcceptedLink("192.168.1.1", "http://192.168.1.1/")
        launch {}.use {
            waitFor("192.168.1.1")
            compose.onNodeWithText("Analyze this address?").assertDoesNotExist()
            assertNull(app.acceptedLink.value)
        }
    }

    @Test fun withNothingCopied_saysHowToCopy() {
        launch {}.use {
            waitFor("Check a copied message")
            compose.onNodeWithText("Check a copied message").performClick()
            compose.waitForIdle()
            assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Nothing copied."))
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

    /** Another app can copy the extras Navigation uses for deep links: they must open nothing. */
    @Test fun navigationExtrasFromAnotherApp_openNoResult() {
        launch {
            val ids = intArrayOf(0, "android-app://androidx.navigation/${Routes.RESULT}".hashCode())
            putExtra("android-support-nav:controller:deepLinkIds", ids)
            putExtra(
                "android-support-nav:controller:deepLinkExtras",
                Bundle().apply {
                    putString(Routes.ARG_TARGET, "192.168.1.1")
                    putLong(Routes.ARG_ANALYSIS_ID, Routes.NO_ANALYSIS)
                },
            )
        }.use {
            waitFor("Home")
            compose.waitForIdle()
            compose.onNodeWithText("192.168.1.1", substring = true).assertDoesNotExist()
        }
    }

    @Test fun openedFromTheNotification_showsTheFavoritesScreen() {
        launch { putExtra(EXTRA_OPEN_FAVORITES, true) }.use {
            waitFor("Home")
            compose.waitForIdle()
            compose.onNode(hasText("Favorites") and hasClickAction()).assertIsSelected()
        }
    }

    @Config(qualifiers = "w900dp-h400dp-land")
    @Test fun onAWideScreen_theTabsStillWork() {
        launch {}.use {
            waitFor("Home")
            compose.onNodeWithText("Favorites").performClick()
            waitFor("Re-check all")
        }
    }

    @Config(qualifiers = "pt-rPT")
    @Test fun aPortuguesePhone_getsThePortugueseApp() {
        launch {}.use {
            waitFor("Veja antes de clicar.")
            compose.onNodeWithText("Definições").assertIsDisplayed()
        }
    }
}
