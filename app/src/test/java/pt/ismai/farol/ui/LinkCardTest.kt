package pt.ismai.farol.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.ui.screens.history.HistoryBody
import pt.ismai.farol.ui.screens.history.HistoryUiState
import pt.ismai.farol.ui.screens.link.LinkDialog
import pt.ismai.farol.ui.screens.result.LinkCard
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.util.browsers

private const val LINK = "https://site.example/a?token=1#b"

/** What follows a result: the link the user came from, and what a guest is told. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LinkCardTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var left = 0

    @Before fun installBrowser() {
        val name = ComponentName("com.other.browser", "com.other.browser.Main")
        shadowOf(app.packageManager).apply {
            addOrUpdateActivity(ActivityInfo().apply {
                packageName = name.packageName
                this.name = name.className
                nonLocalizedLabel = "Other"
                exported = true
            })
            addIntentFilterForActivity(name, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
            })
        }
    }

    private fun show(score: Int?, imitation: Boolean = false) =
        compose.setContent { FarolTheme { LinkCard(LINK, score, imitation) { left++ } } }

    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun opened(): Intent? = shadowOf(app).nextStartedActivity

    @Test fun afterAGoodResult_theWholeLinkOpensAtOnce() {
        show(score = 90)
        click("Open in Other")
        compose.waitForIdle()
        val sent = opened()
        assertEquals("com.other.browser", sent?.`package`)
        assertEquals(LINK, sent?.dataString)
    }

    @Test fun afterACriticalResult_noBrowserIsOfferedUntilTheUserIsSure() {
        show(score = 43)
        compose.onNodeWithText("Open in Other").assertDoesNotExist()
        click("I want to open it anyway")
        compose.onNodeWithText("Are you sure?").assertIsDisplayed()
        click("Cancel")
        compose.onNodeWithText("Open in Other").assertDoesNotExist()
        click("I want to open it anyway")
        click("I am sure")
        assertNull(opened())
        click("Open in Other")
        compose.waitForIdle()
        assertEquals(LINK, opened()?.dataString)
    }

    @Test fun afterAWarning_openingAsksAgain_andCancelOpensNothing() {
        show(score = 65)
        click("Open in Other")
        compose.onNodeWithText("Open the link anyway?").assertIsDisplayed()
        click("Cancel")
        compose.waitForIdle()
        assertNull(opened())
        click("Open in Other")
        click("Open")
        compose.waitForIdle()
        assertEquals(LINK, opened()?.dataString)
    }

    @Test fun aLinkToASiteAlreadyFoundCritical_isGuardedBeforeAnyNewAnalysis() {
        compose.setContent {
            FarolTheme {
                LinkDialog("site.example", LINK, app.browsers(), onAnalyze = {}, onBrowser = {}, onCancel = {}, critical = true)
            }
        }
        compose.onNodeWithText("Farol analyzed this site before", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open in Other").assertDoesNotExist()
        click("I want to open it anyway")
        click("I am sure")
        compose.onNodeWithText("Open in Other").assertIsDisplayed()
    }

    @Test fun anImitation_orNoScore_isNeverOpenedAtOnce() {
        show(score = 100, imitation = true)
        click("Open in Other")
        compose.onNodeWithText("Open the link anyway?").assertIsDisplayed()
        assertNull(opened())
    }

    @Test fun withoutAScore_openingAsksAgain() {
        show(score = null)
        click("Open in Other")
        compose.onNodeWithText("Open the link anyway?").assertIsDisplayed()
        assertNull(opened())
    }

    @Test fun goingBack_opensNothing() {
        show(score = 20)
        click("Go back without opening")
        compose.waitForIdle()
        assertEquals(1, left)
        assertNull(opened())
    }

    @Test fun aGuestsHistory_saysThatItWillBeLost_andOffersAnAccount() {
        var signIns = 0
        val items = listOf(AnalysisSummary(1, "a.example", TargetType.DOMAIN, 90, 1L))
        compose.setContent {
            FarolTheme { HistoryBody(HistoryUiState.Ready(items), Modifier, { _, _ -> }, { }, onSignIn = { signIns++ }) }
        }
        compose.onNodeWithText("Without an account, this list is gone", substring = true).assertIsDisplayed()
        compose.onNodeWithText("a.example").assertIsDisplayed()
        click("Sign in or create account")
        assertEquals(1, signIns)
    }

    private fun ask(site: String) = compose.setContent {
        FarolTheme { LinkDialog(site, "https://$site/", emptyList(), {}, {}, {}) }
    }

    private fun says(part: String) = compose.onNodeWithText(part, substring = true)

    @Test fun beforeAnalyzing_anImitatedNameIsAlreadyPointedOut() {
        ask("ctt-entrega.com")
        says("The name looks like ctt").assertExists()
    }

    @Test fun beforeAnalyzing_aShortLinkIsAlreadyPointedOut() {
        ask("bit.ly")
        says("it hides where it leads").assertExists()
    }

    @Test fun beforeAnalyzing_aFreeHostIsAlreadyPointedOut() {
        ask("page.web.app")
        says("Anyone can publish a page").assertExists()
    }

    @Test fun beforeAnalyzing_anIpAddressIsAlreadyPointedOut() {
        ask("203.0.113.7")
        says("an IP address instead of a name").assertExists()
    }

    @Test fun beforeAnalyzing_anOrdinaryNameGetsNoWarning() {
        ask("example.com")
        listOf("may be imitating", "hides where", "Anyone can publish", "IP address instead").forEach { says(it).assertDoesNotExist() }
    }
}
