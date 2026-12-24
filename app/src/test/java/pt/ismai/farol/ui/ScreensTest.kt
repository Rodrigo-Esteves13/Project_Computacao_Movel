package pt.ismai.farol.ui

import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import pt.ismai.farol.R
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.CheckCard
import pt.ismai.farol.ui.components.ScoreGauge
import pt.ismai.farol.ui.screens.auth.AuthScreen
import pt.ismai.farol.ui.screens.auth.AuthViewModel
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.ui.screens.network.NetworkContent
import pt.ismai.farol.ui.screens.settings.DeleteAccountDialog
import pt.ismai.farol.ui.screens.settings.VirusTotalSection
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import pt.ismai.farol.ui.screens.network.NetworkUiState
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.domain.model.ConnectionType

/** Compose screens drawn on the JVM by Robolectric: no emulator needed, so CI can run them too. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun virusTotalSection_linksToThePageWithTheKey() {
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides browser) {
                FarolTheme { Column { VirusTotalSection(hasKey = false, onSave = {}) } }
            }
        }
        compose.onNodeWithText("How to get a key", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Get your free key").performClick()
        assertEquals(listOf("https://www.virustotal.com/gui/my-apikey"), opened)
    }

    private class FakeAuth : AuthRepository {
        override suspend fun resetPassword(email: String): Result<Unit> = Result.success(Unit)
        var signIns = 0
        var lastEmail = ""
        override val session: Flow<AuthSession> = flowOf(AuthSession.SignedOut)
        override suspend fun register(email: String, password: String): Result<Unit> = Result.success(Unit)
        override suspend fun signIn(email: String, password: String): Result<Unit> {
            signIns++
            lastEmail = email
            return Result.success(Unit)
        }
        override fun signOut() = Unit
        override suspend fun deleteAccount(password: String): Result<Unit> = Result.success(Unit)
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun signInButton() = hasText("Sign in") and hasClickAction()

    @Test fun authScreen_emptyForm_showsBothFieldErrors() {
        val auth = FakeAuth()
        val viewModel = AuthViewModel(auth, SavedStateHandle()) // outside the composable: it must not be rebuilt on recomposition
        compose.setContent { FarolTheme { AuthScreen(viewModel) } }
        compose.onNode(signInButton()).performScrollTo().performClick()
        compose.onNodeWithText("Enter a valid email address.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("The password needs at least 6 characters.").performScrollTo().assertIsDisplayed()
        assertEquals(0, auth.signIns)
    }

    @Test fun authScreen_validForm_signsIn() {
        val auth = FakeAuth()
        val viewModel = AuthViewModel(auth, SavedStateHandle()) // outside the composable: it must not be rebuilt on recomposition
        compose.setContent { FarolTheme { AuthScreen(viewModel) } }
        compose.onNodeWithText("Email").performTextInput("a@b.com")
        compose.onNodeWithText("Password").performTextInput("secret123")
        compose.onNode(signInButton()).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, auth.signIns)
        assertEquals("a@b.com", auth.lastEmail)
    }

    @Test fun authScreen_switchToRegister_changesTheTitle() {
        val viewModel = AuthViewModel(FakeAuth(), SavedStateHandle()) // outside the composable: it must not be rebuilt on recomposition
        compose.setContent { FarolTheme { AuthScreen(viewModel) } }
        compose.onNodeWithText("No account yet? Create one").performScrollTo().performClick()
        compose.onNodeWithText("Already have an account? Sign in").performScrollTo().assertIsDisplayed()
        assertTrue(compose.onAllCreateAccountNodes() >= 2) // title and button
    }

    @Test fun authScreen_privacyCanBeReadBeforeThereIsAnAccount() {
        val viewModel = AuthViewModel(FakeAuth(), SavedStateHandle())
        compose.setContent { FarolTheme { AuthScreen(viewModel) } }
        compose.onNodeWithText("Farol checks a link before you open it.", substring = true).assertExists()
        compose.onNodeWithText("About and privacy").performScrollTo().performClick()
        compose.onNodeWithText("Who receives your searches").assertExists()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Who receives your searches").assertDoesNotExist()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllCreateAccountNodes(): Int =
        onAllNodes(hasText("Create account")).fetchSemanticsNodes().size

    private fun showNetwork(result: NetworkResult, onCve: (String) -> Unit = {}) = compose.setContent {
        FarolTheme { NetworkContent(NetworkUiState.Success(result), onCheck = {}, onBack = {}, onCve = onCve) }
    }

    private fun record(ports: List<Int> = emptyList(), cves: List<String> = emptyList()) = NetworkResult(
        "8.8.8.8", ConnectionType.WIFI, ports, cves,
        Check("exposure", "Port exposure", CheckState.WARNING, "summary", "detail", 12, 15),
    )

    @Test fun myNetworkWithoutARecord_saysNoKnownPorts_andWhy() {
        val exposure = Check("exposure", "Port exposure", CheckState.UNAVAILABLE, "Could not be checked", "no record", 0, 0)
        showNetwork(NetworkResult("203.0.113.5", ConnectionType.WIFI, emptyList(), emptyList(), exposure, hasRecord = false))
        compose.onNodeWithText("does not scan ports", substring = true).assertExists()
        compose.onNodeWithText("No known ports").assertExists()
        compose.onAllNodes(hasText("None")).assertCountEquals(0)
    }

    @Test fun myNetworkWithARecord_explainsEachPort() {
        showNetwork(record(ports = listOf(22)))
        compose.onNodeWithText("Port 22").assertExists()
        compose.onNodeWithText("SSH, remote command line", substring = true).assertExists()
    }

    @Test fun myNetworkCves_areALazyList_thatScrollsToTheLastAndOpensOnTap() {
        var opened: String? = null
        showNetwork(record(cves = (1001..2000).map { "CVE-2021-$it" }), onCve = { opened = it })
        compose.onAllNodes(hasText("CVE-2021-2000")).assertCountEquals(0) // not composed yet
        compose.onNodeWithTag("cves").performScrollTo().performScrollToNode(hasText("CVE-2021-2000"))
        compose.onNodeWithText("CVE-2021-2000").performClick()
        assertEquals("CVE-2021-2000", opened)
    }

    @Test fun aLookedUpAddressWithoutARecord_isNotDescribedAsAHomeConnection() {
        val exposure = Check("exposure", "Port exposure", CheckState.UNAVAILABLE, "Could not be checked", "no record", 0, 0)
        showNetwork(NetworkResult("8.8.4.4", null, emptyList(), emptyList(), exposure, hasRecord = false))
        compose.onNodeWithText("does not scan ports", substring = true).assertExists()
        compose.onAllNodes(hasText("home and mobile", substring = true)).assertCountEquals(0)
    }

    @Test fun portTexts_doNotAssumeTheAddressIsARouter() {
        showNetwork(record(ports = listOf(53, 80)))
        compose.onAllNodes(hasText("router", substring = true)).assertCountEquals(0)
    }

    @Test fun myNetworkAfterAFailure_tryAgainDoesNotCheckTheOwnNetwork() {
        var ownChecks = 0
        compose.setContent {
            FarolTheme {
                NetworkContent(NetworkUiState.Error(R.string.error_domain), onCheck = { ownChecks++ }, onBack = {})
            }
        }
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        assertEquals(0, ownChecks)
        compose.onNodeWithText("Check my network").assertExists()
    }

    @Test fun deleteDialog_needsThePassword_andPassesItOn() {
        var confirmed: String? = null
        compose.setContent { FarolTheme { DeleteAccountDialog(onConfirm = { confirmed = it }, onCancel = {}) } }
        val delete = hasText("Delete") and hasClickAction()
        compose.onNode(delete).assertIsNotEnabled()
        compose.onNodeWithText("Your password").performTextInput("secret123")
        compose.onNode(delete).assertIsEnabled().performClick()
        assertEquals("secret123", confirmed)
    }

    @Test fun authScreen_theModeCannotChangeWhileARequestRuns() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val auth = object : AuthRepository by FakeAuth() {
            override suspend fun signIn(email: String, password: String): Result<Unit> {
                gate.await()
                return Result.success(Unit)
            }
        }
        val viewModel = AuthViewModel(auth, SavedStateHandle())
        compose.setContent { FarolTheme { AuthScreen(viewModel) } }
        compose.onNodeWithText("Email").performTextInput("a@b.com")
        compose.onNodeWithText("Password").performTextInput("secret123")
        compose.onNode(signInButton()).performScrollTo().performClick()
        compose.onNodeWithText("No account yet? Create one").assertIsNotEnabled()
        gate.complete(Unit)
    }

    @Test fun scoreGauge_showsTheScoreAndItsState() {
        compose.setContent { FarolTheme { ScoreGauge(85) } }
        compose.onNodeWithText("85").assertIsDisplayed()
        compose.onNodeWithText("Good").assertIsDisplayed()
    }

    @Test fun scoreGauge_withoutScoreWhileAnalyzing_showsAnalyzing() {
        compose.setContent { FarolTheme { ScoreGauge(null, analyzing = true) } }
        compose.onNodeWithText("Analyzing", substring = true).assertIsDisplayed()
    }

    @Test fun checkCard_showsTitleAndSummary_andReportsTheClick() {
        var clicks = 0
        val check = Check("certificate", "SSL certificate", CheckState.OK, "Valid, expires in 90 days", "", 25, 25)
        compose.setContent { FarolTheme { CheckCard(check, onClick = { clicks++ }) } }
        compose.onNodeWithText("SSL certificate").assertIsDisplayed()
        compose.onNodeWithText("Valid, expires in 90 days").performClick()
        assertEquals(1, clicks)
    }

    @Test fun checkCard_isOneTalkBackStop_withTheTitleAsHeading() {
        val check = Check("certificate", "SSL certificate", CheckState.OK, "Valid, expires in 90 days", "", 25, 25)
        compose.setContent { FarolTheme { CheckCard(check, onClick = null) } }
        // Merged: state icon, title and summary are read as a single node.
        compose.onAllNodes(hasText("Valid, expires in 90 days")).assertCountEquals(1)
        compose.onNode(hasText("SSL certificate") and hasText("Valid, expires in 90 days")).assertIsDisplayed()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading), useUnmergedTree = true)
            .assertTextContains("SSL certificate")
    }
}
