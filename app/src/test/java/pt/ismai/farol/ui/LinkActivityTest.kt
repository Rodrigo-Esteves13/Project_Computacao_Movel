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
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.ismai.farol.FarolApp
import pt.ismai.farol.LinkActivity
import pt.ismai.farol.MainActivity
import pt.ismai.farol.util.browsers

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

    private fun installBrowser() {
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
                addDataScheme("http")
                addDataScheme("https")
            })
        }
    }

    @Test fun showsTheRealSite_andAnalyzesOnlyAfterTheAnswer() {
        tap("https://google.com@parcel.example/pay?id=1").use {
            waitFor("parcel.example")
            assertNull(app.acceptedTarget.value)
            compose.onNodeWithText("Analyze with Farol").performClick()
            compose.waitForIdle()
            assertEquals("parcel.example", app.acceptedTarget.value)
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
            assertNull(app.acceptedTarget.value)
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

    @Test fun anythingButAWebLink_isIgnored() {
        tap("file:///sdcard/a.html").use { assertEquals(Lifecycle.State.DESTROYED, it.state) }
        assertFalse(app.browsers().any { it.packageName == app.packageName })
    }
}
