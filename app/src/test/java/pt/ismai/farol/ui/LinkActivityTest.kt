package pt.ismai.farol.ui

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.ismai.farol.AcceptedLink
import pt.ismai.farol.FarolApp
import pt.ismai.farol.LinkActivity
import pt.ismai.farol.MainActivity
import pt.ismai.farol.data.repository.mainBrowserFlow
import pt.ismai.farol.data.repository.setMainBrowser
import pt.ismai.farol.domain.TrustedSite
import pt.ismai.farol.util.browsers
import pt.ismai.farol.util.linkHost

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LinkActivityTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<FarolApp>()

    private fun tap(link: String): ActivityScenario<LinkActivity> =
        ActivityScenario.launch(Intent(Intent.ACTION_VIEW, Uri.parse(link), app, LinkActivity::class.java))

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    @After fun forget() = runBlocking {
        app.container.trustedSites.forgetTrustedSites()
        app.setMainBrowser("")
    }

    private fun trust(site: TrustedSite, main: String? = null) = runBlocking {
        app.container.trustedSites.trust(site)
        main?.let { app.setMainBrowser(it) }
    }

    private fun installBrowser(id: String = "com.other.browser", label: String = "Other") {
        val name = ComponentName(id, "$id.Main")
        shadowOf(app.packageManager).apply {
            addOrUpdateActivity(ActivityInfo().apply {
                packageName = name.packageName
                this.name = name.className
                nonLocalizedLabel = label
                exported = true
            })
            addIntentFilterForActivity(name, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("http")
                addDataScheme("https")
            })
        }
    }

    @Test fun showsTheRealSite_andAnalyzesOnlyAfterTheAnswer() {
        tap("https://google.com@parcel.example/pay?id=1").use {
            waitFor("parcel.example")
            assertNull(app.acceptedLink.value)
            compose.onNodeWithText("Analyze with Farol").performClick()
            compose.waitForIdle()
            assertEquals(AcceptedLink("parcel.example", "https://google.com@parcel.example/pay?id=1"), app.acceptedLink.value)
            assertEquals(MainActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        }
    }

    @Test fun theWholeLinkGoesOnToTheChosenBrowser() {
        installBrowser()
        assertEquals(listOf("com.other.browser"), app.browsers().map { it.packageName })
        tap("https://site.example/a?token=1#b").use {
            waitFor("Open in Other")
            compose.onNodeWithText("Open in Other").performClick()
            compose.waitForIdle()
            val sent = shadowOf(app).nextStartedActivity
            assertEquals("com.other.browser", sent.`package`)
            assertEquals("https://site.example/a?token=1#b", sent.dataString)
            assertNull(app.acceptedLink.value)
        }
    }

    @Test fun aSiteItCannotAnalyze_canStillBeOpened() {
        installBrowser()
        tap("http://localhost:8080/").use {
            waitFor("Farol cannot analyze this address.")
            compose.onNodeWithText("Analyze with Farol").assertDoesNotExist()
            compose.onNodeWithText("Open in Other").assertIsDisplayed()
        }
    }

    @Test fun theRealHostIsReadEvenWhenFarolCannotAnalyzeIt() {
        val trap = linkHost("https://www.paypal.com:login@my_host.evil.example/")
        assertEquals("my_host.evil.example", trap.host)
        assertTrue(trap.hasUserInfo)
        assertEquals("2130706433", linkHost("https://a.com@2130706433/x").host)
        assertEquals("[::1]", linkHost("http://[::1]:8080/").host)
        assertEquals("evil.example", linkHost("https:\\\\evil.example\\@good.example").host)
        assertEquals("xn--pypal-4ve.com", linkHost("https://p\u0430ypal.com/").host)
        assertNull(linkHost("https://a b/").host)
        assertFalse(linkHost("https://site.example/a@b").hasUserInfo)
    }

    @Test fun aTrickLink_showsItsHostAndAWarning() {
        tap("https://www.paypal.com@my_host.evil.example/").use {
            waitFor("my_host.evil.example")
            compose.onNodeWithText("The text before the @ sign is not the site.", substring = true).assertIsDisplayed()
        }
    }

    @Test fun anythingButAWebLink_isIgnored() {
        tap("file:///sdcard/a.html").use { assertEquals(Lifecycle.State.DESTROYED, it.state) }
        assertFalse(app.browsers().any { it.packageName == app.packageName })
    }

    @Test fun aTrustedSite_opensInTheMainBrowserWithoutAQuestion() {
        installBrowser()
        installBrowser("com.second.browser", "Second")
        trust(TrustedSite("site.example"), main = "com.second.browser")
        tap("https://www.site.example/a?token=1#b").use {
            compose.waitUntil(5_000) { shadowOf(app).peekNextStartedActivity() != null }
            it.onActivity { window -> assertTrue(window.isFinishing) }
            val sent = shadowOf(app).nextStartedActivity
            assertEquals("com.second.browser", sent.`package`)
            assertEquals("https://www.site.example/a?token=1#b", sent.dataString)
        }
    }

    @Test fun aTrustedSiteThatPassesTheVisitorOn_isAskedAbout() {
        installBrowser()
        trust(TrustedSite("site.example", withSubdomains = true))
        tap("https://site.example/url?q=https%3A%2F%2Fother.example%2Flogin").use {
            waitFor("You trust this site, but this link can lead to another one: other.example.")
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }

    @Test fun aSubdomainOfASiteTrustedAlone_isAskedAbout() {
        installBrowser()
        trust(TrustedSite("site.example"))
        tap("https://shop.site.example/").use {
            waitFor("Analyze with Farol")
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }

    /** No answer comes from a name that does not exist, so nothing is known about where it leads. */
    @Test fun aSubdomainThatCannotBeConfirmed_isAskedAbout() {
        installBrowser()
        trust(TrustedSite("site.example", withSubdomains = true))
        tap("https://shop.site.example/").use {
            compose.waitUntil(10_000) {
                compose.onAllNodes(hasText("Farol could not confirm", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }

    @Test fun withoutAMainBrowser_theFirstChoiceBecomesIt() {
        installBrowser()
        installBrowser("com.second.browser", "Second")
        trust(TrustedSite("site.example"))
        tap("https://site.example/").use {
            waitFor("Open in Second")
            compose.onNodeWithText("Open in Second").performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals("com.second.browser", shadowOf(app).nextStartedActivity.`package`)
        }
        compose.waitUntil(5_000) { runBlocking { app.mainBrowserFlow().first() } == "com.second.browser" }
    }
}
