package pt.ismai.farol.ui

import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.domain.model.Check
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.ui.navigation.Routes
import pt.ismai.farol.ui.navigation.SharedTargetPrompt
import pt.ismai.farol.ui.navigation.openShared
import pt.ismai.farol.ui.navigation.result
import pt.ismai.farol.ui.theme.FarolTheme

/** Found on a device: sharing a second link while a result was open showed the first result. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ResultRouteTest {
    @get:Rule val compose = createComposeRule()

    /** Each analysis names its own target, so the screen shows whose data it holds. */
    private open class NamingRepository : AnalysisRepository {
        val analyzed = mutableListOf<String>()
        override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> {
            analyzed += input
            val check = Check("certificate", "Port exposure", CheckState.OK, "data of $input", "", 15, 15)
            return flowOf(AnalysisProgress(input, TargetType.DOMAIN, listOf(check), emptyList(), 100, true, false, 1L))
        }
        override suspend fun getAnalysis(id: Long): AnalysisResult? = null
        override fun history(): Flow<List<AnalysisSummary>> = flowOf(emptyList())
        override suspend fun deleteAnalysis(id: Long) = Unit
        override suspend fun clearHistory() = Unit
        override fun favorites(): Flow<List<FavoriteInfo>> = flowOf(emptyList())
        override fun isFavorite(target: String): Flow<Boolean> = flowOf(false)
        override suspend fun setFavorite(target: String, favorite: Boolean) = Unit
        override fun recheckFavorites(skipAnalyzedSince: Long?): Flow<String> = flowOf()
        override suspend fun myNetwork(): NetworkResult = error("not used")
        override suspend fun lookUpAddress(input: String): NetworkResult = error("not used")
        override suspend fun cveDetails(id: String): pt.ismai.farol.domain.model.CveDetails? = error("not used")
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private lateinit var nav: NavHostController

    /** What the activity holds: the shared target still waiting for an answer. */
    private var shared by mutableStateOf<String?>(null)

    private fun start(repository: AnalysisRepository) {
        compose.setContent {
            FarolTheme {
                nav = rememberNavController()
                NavHost(nav, startDestination = Routes.HOME) {
                    composable(Routes.HOME) { Text("home") }
                    result(nav, repository)
                }
                shared?.let { SharedTargetPrompt(nav, listOf(it), onHandled = { shared = null }) }
            }
        }
    }

    /** The same call the app makes when the user accepts a shared link. */
    private fun share(target: String) {
        compose.runOnIdle { nav.openShared(target) }
        compose.waitForIdle()
    }

    /** The result is a lazy list: what is below the fold is only composed once scrolled to. */
    private fun shows(text: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true))
        compose.onNodeWithText(text, substring = true).assertIsDisplayed()
    }

    @Test fun aFinishedResult_saysWhatToDo_andItsLimit() {
        start(NamingRepository())
        share("first.example")
        compose.onNodeWithText("No warning signs found", substring = true).assertExists()
        compose.onNodeWithText("A high score does not guarantee", substring = true).assertExists()
    }

    @Test fun aCriticalResult_saysNothingAboutHighScores() {
        start(object : NamingRepository() {
            override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> =
                super.analyze(input, force).map { it.copy(score = 10) }
        })
        share("first.example")
        compose.onNodeWithText("A high score does not guarantee", substring = true).assertDoesNotExist()
        shows("data of first.example")
    }

    @Test fun aNameThatImitatesABrand_neverGetsTheSentenceOfAGoodScore() {
        start(NamingRepository())
        share("paypa1.com")
        compose.onNodeWithText("may not be the real site", substring = true).assertExists()
        compose.onNodeWithText("No warning signs found", substring = true).assertDoesNotExist()
    }

    @Test fun anUnfinishedAnalysis_hasNoConclusionYet() {
        start(object : NamingRepository() {
            override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> =
                flowOf(AnalysisProgress(input, TargetType.DOMAIN, emptyList(), listOf("age"), null, false, false, null))
        })
        share("first.example")
        compose.onNodeWithText("could not check enough", substring = true).assertDoesNotExist()
    }

    @Test fun withoutAVirusTotalAnswer_theResultSaysThreatListsWereNotChecked() {
        start(object : NamingRepository() {
            override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> {
                val check = Check("reputation", "Reputation", CheckState.UNAVAILABLE, "Could not be checked", "", 0, 0)
                return flowOf(AnalysisProgress(input, TargetType.DOMAIN, listOf(check), emptyList(), 100, true, false, null))
            }
        })
        share("first.example")
        shows("not checked against known-threat lists")
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    @Test fun aSecondTargetOpenedOverAResult_showsItsOwnData() {
        start(NamingRepository())
        share("first.example")
        shows("data of first.example")
        share("second.example")
        shows("data of second.example")
    }

    @Test fun aSharedLinkOverAResult_stopsThePreviousAnalysis() {
        var stopped = false
        start(object : NamingRepository() {
            override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> =
                if (input != "slow.example") super.analyze(input, force) else flow {
                    try {
                        awaitCancellation()
                    } finally {
                        stopped = true
                    }
                }
        })
        share("slow.example")
        share("second.example")
        compose.waitUntil(5_000) { stopped }
        // Back goes to what was under the first result, not to it.
        compose.runOnIdle { nav.popBackStack() }
        compose.onNodeWithText("home").assertIsDisplayed()
    }

    @Test fun aSharedTarget_isNotAnalyzedBeforeTheUserAccepts() {
        val repository = NamingRepository()
        start(repository)
        compose.runOnIdle { shared = "first.example" }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), repository.analyzed)
        compose.onNodeWithText("first.example", substring = true).assertIsDisplayed()
        button("Analyze").performClick()
        shows("data of first.example")
        assertEquals(null, shared)
    }

    @Test fun cancellingASharedTarget_analyzesNothing() {
        val repository = NamingRepository()
        start(repository)
        compose.runOnIdle { shared = "first.example" }
        button("Cancel").performClick()
        compose.onNodeWithText("home").assertIsDisplayed()
        assertEquals(emptyList<String>(), repository.analyzed)
        assertEquals(null, shared)
    }

    @Test fun theLinkComesBackUnderTheResult_butNotWhenTheAddressWasTyped() {
        val link = "https://first.example/a b?x=1&y=2#z%20"
        start(NamingRepository())
        compose.runOnIdle { nav.openShared("first.example", link) }
        compose.waitForIdle()
        shows("Go back without opening")
        compose.onNodeWithText(link).assertExists()
        share("second.example")
        compose.onNodeWithText("Go back without opening").assertDoesNotExist()
    }

    @Test fun aGuestWhoTapsTheStar_isOfferedAnAccount() {
        val asked = mutableListOf<Boolean>()
        val repository = object : NamingRepository() {
            override suspend fun setFavorite(target: String, favorite: Boolean) {
                asked += favorite
            }
        }
        compose.setContent {
            FarolTheme {
                nav = rememberNavController()
                NavHost(nav, startDestination = Routes.HOME) {
                    composable(Routes.HOME) { Text("home") }
                    composable(Routes.AUTH) { Text("sign-in screen") }
                    result(nav, repository, signedOut = { true })
                }
            }
        }
        share("first.example")
        compose.onNodeWithContentDescription("Add to favorites").performClick()
        compose.onNodeWithText("Favorites need an account").assertIsDisplayed()
        button("Sign in or create account").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("sign-in screen").assertIsDisplayed()
        assertEquals(emptyList<Boolean>(), asked)
    }

    /** A finished analysis with these checks. */
    private fun finished(type: TargetType, vararg checks: Check) = object : NamingRepository() {
        override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> =
            flowOf(AnalysisProgress(input, type, checks.toList(), emptyList(), 80, true, false, null))
    }

    private fun check(id: String, state: CheckState) = Check(id, "title $id", state, "summary $id", "", 0, 10)

    @Test fun technicalChecks_areFoldedUntilTheUserOpensThem() {
        start(finished(TargetType.DOMAIN, check("certificate", CheckState.OK), check("headers", CheckState.WARNING)))
        share("first.example")
        shows("summary certificate")
        shows("1 needs attention.")
        compose.onNodeWithText("summary headers").assertDoesNotExist()
        compose.onNodeWithText("Technical details").performClick()
        shows("summary headers")
    }

    @Test fun aServerWithKnownFlaws_isNotFoldedAway() {
        start(finished(TargetType.DOMAIN, check("exposure", CheckState.FAIL), check("headers", CheckState.OK)))
        share("first.example")
        shows("summary exposure")
        compose.onNodeWithText("summary headers").assertDoesNotExist()
    }

    @Test fun anIpAddress_showsAllItsChecks() {
        start(finished(TargetType.IP, check("exposure", CheckState.OK), check("ip_owner", CheckState.OK)))
        share("8.8.8.8")
        shows("summary exposure")
        shows("summary ip_owner")
        compose.onNodeWithText("Technical details").assertDoesNotExist()
    }

    @Test fun withoutAKey_theResultLeadsToIt_andAfterwardsSaysToAnalyzeAgain() {
        val hasKey = MutableStateFlow(false)
        val repository = finished(TargetType.DOMAIN, check("reputation", CheckState.UNAVAILABLE))
        compose.setContent {
            FarolTheme {
                nav = rememberNavController()
                NavHost(nav, startDestination = Routes.HOME) {
                    composable(Routes.HOME) { Text("home") }
                    composable(Routes.VIRUSTOTAL) { Text("key screen") }
                    result(nav, repository, hasKey = hasKey)
                }
            }
        }
        share("first.example")
        shows("Add a free VirusTotal key")
        button("Add a free VirusTotal key").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("key screen").assertIsDisplayed()
        hasKey.value = true
        compose.runOnIdle { nav.popBackStack() }
        compose.waitForIdle()
        shows("Key saved.")
        compose.onNodeWithText("Add a free VirusTotal key").assertDoesNotExist()
    }
}
