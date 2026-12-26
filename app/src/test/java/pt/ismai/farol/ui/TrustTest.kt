package pt.ismai.farol.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.FarolApp
import pt.ismai.farol.domain.TrustedSite
import pt.ismai.farol.ui.screens.trust.TrustCard
import pt.ismai.farol.ui.screens.trust.TrustedSitesScreen
import pt.ismai.farol.ui.theme.FarolTheme

/** The list of trusted sites: under a result and on its own screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrustTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val trusted get() = (app as FarolApp).container.trustedSites

    @After fun forget() = runBlocking { trusted.forgetTrustedSites() }

    private fun saved() = runBlocking { trusted.trustedSites.first() }

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForSaved(vararg sites: TrustedSite) = compose.waitUntil(5_000) { saved() == sites.toList() }

    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun card(target: String, score: Int?, reference: Int? = score) =
        compose.setContent { FarolTheme { TrustCard(trusted, target, score, imitation = false, reference) } }

    private fun screen() = compose.setContent {
        FarolTheme { TrustedSitesScreen(trusted, (app as FarolApp).container.analysisRepository, onBack = {}) }
    }

    @Test fun afterAGoodResult_theSiteAndItsSubdomainsCanBeTrusted_andForgotten() {
        card("www.site.example", score = 95)
        waitFor("Trust this site")
        click("Trust this site")
        compose.onNodeWithText("Danger:", substring = true).assertDoesNotExist()
        click("site.example and all its subdomains")
        compose.onNodeWithText("Danger:", substring = true).assertExists()
        compose.onNodeWithText("Trust").assertDoesNotExist()
        click("Trust anyway")
        waitForSaved(TrustedSite("site.example", withSubdomains = true))
        waitFor("You trust this site")
        click("Stop trusting site.example")
        waitForSaved()
    }

    @Test fun afterACriticalResult_itWarnsAndRemembersThatTheUserKnew() {
        card("site.example", score = 30)
        waitFor("Trust this site")
        click("Trust this site")
        compose.onNodeWithText("Trust").assertDoesNotExist()
        click("Trust anyway")
        waitForSaved(TrustedSite("site.example", evenIfCritical = true))
    }

    @Test fun aShortLink_isNotOffered() {
        card("bit.ly", score = null)
        compose.waitForIdle()
        compose.onNodeWithText("Trust this site").assertDoesNotExist()
    }

    @Test fun onTheScreen_sitesAreAddedAndRemoved() {
        runBlocking { trusted.trust(TrustedSite("old.example")) }
        screen()
        waitFor("Only old.example")
        compose.onNode(hasSetTextAction()).performTextInput("https://New.example/page")
        click("Add")
        waitFor("Trust new.example?")
        click("Trust")
        waitForSaved(TrustedSite("new.example"), TrustedSite("old.example"))
        compose.onNode(hasContentDescription("Stop trusting old.example")).performClick()
        waitForSaved(TrustedSite("new.example"))
        assertEquals(1, saved().size)
    }

    @Test fun onTheScreen_anAddressThatHidesItsDestinationIsRefused() {
        screen()
        waitFor("Add")
        compose.onNode(hasSetTextAction()).performTextInput("bit.ly")
        click("Add")
        compose.onNodeWithText("Farol cannot trust this address", substring = true).assertIsDisplayed()
    }
}
