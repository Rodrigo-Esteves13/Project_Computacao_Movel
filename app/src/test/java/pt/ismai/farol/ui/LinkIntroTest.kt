package pt.ismai.farol.ui

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.ismai.farol.FarolApp
import pt.ismai.farol.MainActivity
import pt.ismai.farol.ui.screens.link.linksIntroSeenFlow
import pt.ismai.farol.ui.screens.link.setLinksIntroSeen

private const val TITLE = "Check links before they open?"

/** The question of the first use, in the real activity, on a phone where another app opens the links. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LinkIntroTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<FarolApp>()

    @Before fun firstUse() {
        runBlocking { app.setLinksIntroSeen(false) }
        val name = ComponentName("com.other.browser", "com.other.browser.Main")
        shadowOf(app.packageManager).apply {
            addOrUpdateActivity(ActivityInfo().apply {
                packageName = name.packageName
                this.name = name.className
                exported = true
            })
            addIntentFilterForActivity(name, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("https")
            })
            setShouldShowActivityChooser(true)
        }
        shadowOf(app.getSystemService(RoleManager::class.java)).addAvailableRole(RoleManager.ROLE_BROWSER)
    }

    private fun launch(configure: Intent.() -> Unit = {}): ActivityScenario<MainActivity> =
        ActivityScenario.launch(Intent(app, MainActivity::class.java).apply(configure))

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilSaved() = compose.waitUntil(5_000) { runBlocking { app.linksIntroSeenFlow().first() } }

    @Test fun notNow_isRemembered_andAndroidIsNotAsked() {
        launch().use { scenario ->
            waitFor(TITLE)
            compose.onNodeWithText("Not now").performClick()
            waitUntilSaved()
            scenario.onActivity { assertNull(shadowOf(it).nextStartedActivity) }
        }
        launch().use {
            waitFor("Home")
            compose.waitForIdle()
            compose.onNodeWithText(TITLE).assertDoesNotExist()
        }
    }

    @Test fun yes_opensTheSystemQuestion_onlyAfterTheTap() {
        launch().use { scenario ->
            waitFor(TITLE)
            scenario.onActivity { assertNull(shadowOf(it).nextStartedActivity) }
            compose.onNodeWithText("Set Farol as default").performClick()
            waitUntilSaved()
            scenario.onActivity {
                val asked = shadowOf(it).nextStartedActivity
                assertEquals("android.app.role.action.REQUEST_ROLE", asked.action)
                assertEquals(RoleManager.ROLE_BROWSER, asked.getStringExtra("android.intent.extra.ROLE_NAME"))
            }
            compose.onNodeWithText(TITLE).assertDoesNotExist()
        }
    }

    @Test fun aSharedLink_comesFirst() {
        launch {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://shared.example/page")
        }.use {
            waitFor("Analyze this address?")
            compose.onNodeWithText(TITLE).assertDoesNotExist()
            compose.onNodeWithText("Cancel").performClick()
            waitFor(TITLE)
        }
    }
}
