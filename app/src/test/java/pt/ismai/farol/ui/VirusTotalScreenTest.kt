package pt.ismai.farol.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.domain.ApiKeyRepository
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.AuthUser
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.looksLikeVirusTotalKey
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.screens.settings.SettingsViewModel
import pt.ismai.farol.ui.screens.settings.TrustedSection
import pt.ismai.farol.ui.screens.settings.VirusTotalScreen
import pt.ismai.farol.ui.screens.settings.VirusTotalSection
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.work.DailyCheckJob

/** The screen of the VirusTotal key, and the cards of Settings that lead to a screen of their own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VirusTotalScreenTest {
    @get:Rule val compose = createComposeRule()

    private val old = "a".repeat(64)
    private val new = "b1".repeat(32)

    private class Keys(key: String?) : ApiKeyRepository {
        val saved = MutableStateFlow(key)
        var broken = false
        override val virusTotalKey: Flow<String?> = saved
        override suspend fun setVirusTotalKey(key: String) {
            check(!broken)
            saved.value = key
        }
    }

    private object Settings : SettingsRepository {
        override val theme: Flow<ThemePref> = flowOf(ThemePref.SYSTEM)
        override val timeoutSeconds: Flow<Int> = flowOf(10)
        override val dailyCheck: Flow<Boolean> = flowOf(false)
        override suspend fun setTheme(theme: ThemePref) = Unit
        override suspend fun setTimeout(seconds: Int) = Unit
        override suspend fun setDailyCheck(enabled: Boolean) = Unit
    }

    private object Job : DailyCheckJob {
        override fun enable() = Unit
        override fun disable() = Unit
    }

    private class Auth(override val session: Flow<AuthSession>) : AuthRepository {
        override suspend fun register(email: String, password: String) = Result.success(Unit)
        override suspend fun signIn(email: String, password: String) = Result.success(Unit)
        override fun signOut() = Unit
        override suspend fun resetPassword(email: String) = Result.success(Unit)
        override suspend fun deleteAccount(password: String) = Result.success(Unit)
    }

    private val failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val opened = mutableListOf<String>()
    private var signIns = 0

    private fun model(keys: Keys, session: AuthSession = AuthSession.SignedIn(AuthUser("A", "a@example.com"))) =
        SettingsViewModel(Settings, Auth(flowOf(session)), Job, keys, saveFailures = failures)

    private fun show(vm: SettingsViewModel) = compose.setContent {
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        CompositionLocalProvider(LocalUriHandler provides browser) {
            FarolTheme { VirusTotalScreen(vm, onBack = {}, onSignIn = { signIns++ }) }
        }
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())
    private fun click(text: String) = button(text).performScrollTo().performClick()
    private fun field() = compose.onNode(hasSetTextAction())
    private fun hasField(yes: Boolean) = compose.onAllNodes(hasSetTextAction()).assertCountEquals(if (yes) 1 else 0)
    private fun says(text: String) = compose.onNodeWithText(text, substring = true).assertExists()
    private fun doesNotSay(text: String) = compose.onNodeWithText(text, substring = true).assertDoesNotExist()

    @Test fun withoutAKey_theScreenExplainsHowToGetOne_andSavesIt() {
        val keys = Keys("")
        show(model(keys))
        says("How to get a key")
        click("Get your free key")
        assertEquals(listOf("https://www.virustotal.com/gui/my-apikey"), opened)
        button("Save key").assertIsNotEnabled()
        field().performTextInput(new)
        doesNotSay("does not look like")
        click("Save key")
        assertEquals(new, keys.saved.value)
        says("The new key is saved")
        says("A key is saved in your account")
        hasField(false)
    }

    @Test fun withAKey_thereIsNoFieldUntilTheUserAsksToChangeIt() {
        show(model(Keys(old)))
        says("A key is saved in your account")
        hasField(false)
        doesNotSay("How to get a key")
        click("Change key")
        says("The new key takes the place of the saved one")
        hasField(true)
        button("Remove key").assertDoesNotExist()
    }

    @Test fun cancellingAChange_keepsTheOldKey_andForgetsWhatWasTyped() {
        val keys = Keys(old)
        show(model(keys))
        click("Change key")
        field().performTextInput(new)
        click("Keep the current key")
        hasField(false)
        assertEquals(old, keys.saved.value)
        click("Change key")
        button("Save key").assertIsNotEnabled()
    }

    @Test fun theOldKeyIsReplacedOnlyWhenTheNewOneIsSaved() {
        val keys = Keys(old)
        show(model(keys))
        click("Change key")
        field().performTextInput(new)
        assertEquals(old, keys.saved.value)
        click("Save key")
        assertEquals(new, keys.saved.value)
        hasField(false)
        says("The new key is saved")
    }

    @Test fun removingAKey_saysWhatHappens_andNeedsAConfirmation() {
        val keys = Keys(old)
        show(model(keys))
        click("Remove key")
        says("will no longer check the reputation")
        says("does not cancel the key at VirusTotal")
        button("Cancel").performClick()
        assertEquals(old, keys.saved.value)
        click("Remove key")
        button("Remove").performClick()
        assertEquals("", keys.saved.value)
        says("The key was removed")
        says("How to get a key")
    }

    @Test fun aKeyWithAnUnusualShape_isWarnedAbout_butCanBeSaved() {
        val keys = Keys("")
        show(model(keys))
        field().performTextInput("abc123")
        says("does not look like a VirusTotal key")
        button("Save key").assertIsEnabled()
        click("Save key")
        assertEquals("abc123", keys.saved.value)
    }

    @Test fun theUsualShapeIs64HexadecimalCharacters_whateverSurroundsThem() {
        assertTrue(looksLikeVirusTotalKey(" ${"0aF9".repeat(16)}\n"))
        assertFalse(looksLikeVirusTotalKey("a".repeat(63)))
        assertFalse(looksLikeVirusTotalKey("a".repeat(65)))
        assertFalse(looksLikeVirusTotalKey("g".repeat(64)))
    }

    @Test fun whileTheKeyIsNotKnown_nothingIsOffered() {
        val keys = Keys(null)
        show(model(keys))
        hasField(false)
        button("Change key").assertDoesNotExist()
        keys.saved.value = old
        compose.waitForIdle()
        button("Change key").assertExists()
    }

    @Test fun withoutAnAccount_theScreenLeadsToOne() {
        show(model(Keys(""), AuthSession.SignedOut))
        hasField(false)
        click("Sign in or create account")
        assertEquals(1, signIns)
    }

    @Test fun aChangeThatCannotBeSaved_isSaidOnTheScreen() {
        val keys = Keys(old).apply { broken = true }
        show(model(keys))
        click("Change key")
        field().performTextInput(new)
        click("Save key")
        says("Could not save the change")
        assertEquals(old, keys.saved.value)
        says("A key is saved in your account")
    }

    @Test fun aChangeTheServerRefusesLater_isSaidToo_butOtherFailuresAreNot() {
        val keys = Keys(old)
        show(model(keys))
        failures.tryEmit(Unit)
        compose.waitForIdle()
        doesNotSay("Could not save the change")
        click("Remove key")
        button("Remove").performClick()
        // Firestore puts back what the server has.
        keys.saved.value = old
        failures.tryEmit(Unit)
        compose.waitForIdle()
        says("Could not save the change")
        doesNotSay("The key was removed")
    }

    @Test fun aTypedKeyIsNeverWrittenToTheSavedState() {
        val vm = model(Keys(""))
        val restoration = StateRestorationTester(compose)
        restoration.setContent { FarolTheme { VirusTotalScreen(vm, onBack = {}, onSignIn = {}) } }
        field().performTextInput(new)
        button("Save key").assertIsEnabled()
        restoration.emulateSavedInstanceStateRestore()
        button("Save key").assertIsNotEnabled()
    }

    private fun showCard(hasKey: Boolean?) {
        compose.setContent { FarolTheme { Column { VirusTotalSection(hasKey) { opened += "key screen" } } } }
        hasField(false)
    }

    @Test fun inSettings_aSavedKeyIsOnlyAStateAndAButton() {
        showCard(true)
        says("A key is saved in your account")
        button("Manage key").performClick()
        assertEquals(listOf("key screen"), opened)
    }

    @Test fun inSettings_withoutAKey_theButtonAddsOne() {
        showCard(false)
        doesNotSay("A key is saved")
        button("Add key").assertExists()
    }

    private fun showTrusted(count: Int?) =
        compose.setContent { FarolTheme { Column { TrustedSection(count) { opened += "trusted sites" } } } }

    @Test fun trustedSites_none() {
        showTrusted(0)
        says("No sites yet")
    }

    @Test fun trustedSites_one() {
        showTrusted(1)
        compose.onNodeWithText("1 site").assertExists()
        button("Manage trusted sites").performClick()
        assertEquals(listOf("trusted sites"), opened)
    }

    @Test fun trustedSites_notReadYet_saysNoNumber() {
        showTrusted(null)
        doesNotSay("No sites yet")
    }

    @Config(qualifiers = "pt-rPT")
    @Test fun trustedSites_severalInPortuguese() {
        showTrusted(3)
        compose.onNodeWithText("3 sites").assertExists()
    }
}
