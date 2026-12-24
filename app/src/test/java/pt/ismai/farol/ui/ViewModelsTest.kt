package pt.ismai.farol.ui

import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.ScoreSettingsRepository
import pt.ismai.farol.domain.model.CheckId
import pt.ismai.farol.ui.screens.score.ScoreSettingsViewModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import pt.ismai.farol.ui.screens.network.NetworkViewModel
import kotlinx.coroutines.job
import pt.ismai.farol.work.stopDailyCheck
import kotlinx.coroutines.yield
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.AuthError
import pt.ismai.farol.domain.AuthException
import pt.ismai.farol.domain.AuthRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.ApiKeyRepository
import pt.ismai.farol.domain.cleanApiKey
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.domain.model.TargetType
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.screens.auth.AuthViewModel
import pt.ismai.farol.ui.screens.favorites.FavoritesUiState
import pt.ismai.farol.ui.screens.favorites.FavoritesViewModel
import pt.ismai.farol.ui.screens.history.HistoryUiState
import pt.ismai.farol.ui.screens.history.HistoryViewModel
import pt.ismai.farol.ui.screens.home.HomeViewModel
import pt.ismai.farol.ui.screens.result.ResultViewModel
import pt.ismai.farol.ui.screens.settings.DailyCheckView
import pt.ismai.farol.ui.screens.settings.SettingsViewModel
import pt.ismai.farol.ui.screens.settings.dailyCheckView
import pt.ismai.farol.work.DailyCheckJob

/** ViewModels with fake repositories: no Android, no Firebase. */
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelsTest {
    private val unavailable: Flow<Nothing> = flow { throw FarolException(ErrorType.DATA_UNAVAILABLE) }

    private class FakeRepository : AnalysisRepository {
        var history: Flow<List<AnalysisSummary>> = flowOf(emptyList())
        var favorites: Flow<List<FavoriteInfo>> = flowOf(emptyList())
        var favorite: Flow<Boolean> = flowOf(false)
        val analyzed = mutableListOf<Pair<String, Boolean>>()
        val opened = mutableListOf<Long>()
        val favoriteCalls = mutableListOf<Pair<String, Boolean>>()

        override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> {
            analyzed += input to force
            return flowOf(AnalysisProgress(input, TargetType.DOMAIN, emptyList(), emptyList(), 80, true, false, 9L))
        }
        override suspend fun getAnalysis(id: Long): AnalysisResult? {
            opened += id
            return AnalysisResult("old.example", TargetType.DOMAIN, emptyList(), 50, 1L, id)
        }
        override fun history(): Flow<List<AnalysisSummary>> = history
        override suspend fun deleteAnalysis(id: Long) = Unit
        override suspend fun clearHistory() = Unit
        override fun favorites(): Flow<List<FavoriteInfo>> = favorites
        override fun isFavorite(target: String): Flow<Boolean> = favorite
        override suspend fun setFavorite(target: String, favorite: Boolean) {
            favoriteCalls += target to favorite
        }
        override fun recheckFavorites(skipAnalyzedSince: Long?): Flow<String> = flowOf()
        override suspend fun myNetwork(): NetworkResult = error("not used")
        val lookUps = mutableListOf<String>()
        override suspend fun lookUpAddress(input: String): NetworkResult {
            lookUps += input
            throw FarolException(ErrorType.DOMAIN_NOT_FOUND)
        }
        override suspend fun cveDetails(id: String): pt.ismai.farol.domain.model.CveDetails? = error("not used")
    }

    private class FakeSettings : SettingsRepository {
        val daily = MutableStateFlow(true)
        override val theme: Flow<ThemePref> = flowOf(ThemePref.SYSTEM)
        override val timeoutSeconds: Flow<Int> = flowOf(10)
        override val dailyCheck: Flow<Boolean> = daily
        override suspend fun setTheme(theme: ThemePref) = Unit
        override suspend fun setTimeout(seconds: Int) = Unit
        override suspend fun setDailyCheck(enabled: Boolean) {
            daily.value = enabled
        }
    }

    private class FakeApiKeys : ApiKeyRepository {
        val saved = MutableStateFlow<String?>("")
        override val virusTotalKey: Flow<String?> = saved
        override suspend fun setVirusTotalKey(key: String) {
            saved.value = cleanApiKey(key)
        }
    }

    private class FakeJob : DailyCheckJob {
        var enabled = true
        override fun enable() { enabled = true }
        override fun disable() { enabled = false }
    }

    private class FakeAuth(var deletion: Result<Unit> = Result.success(Unit)) : AuthRepository {
        override suspend fun resetPassword(email: String): Result<Unit> = Result.success(Unit)
        var signedOut = false
        var passwordUsed: String? = null
        var gate: CompletableDeferred<Unit>? = null
        var signInGate: CompletableDeferred<Unit>? = null
        override val session: Flow<AuthSession> = flowOf(AuthSession.SignedOut)
        override suspend fun register(email: String, password: String): Result<Unit> = Result.success(Unit)
        override suspend fun signIn(email: String, password: String): Result<Unit> {
            signInGate?.await()
            return Result.success(Unit)
        }
        override fun signOut() {
            signedOut = true
        }
        override suspend fun deleteAccount(password: String): Result<Unit> {
            passwordUsed = password
            gate?.await()
            return deletion
        }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private class FakeScoreSettings : ScoreSettingsRepository {
        override val scoreSettings: Flow<ScoreSettings> = flowOf(ScoreSettings.RECOMMENDED)
        override suspend fun setScoreSettings(settings: ScoreSettings) = Unit
        override suspend fun forgetScoreSettings() = Unit
    }

    @Test fun scoreSettings_theSavedMessageIsNotRepeated() {
        val vm = ScoreSettingsViewModel(FakeScoreSettings())
        vm.applyPreset(ScoreSettings.SIMPLE)
        vm.save()
        assertEquals(1, vm.savedTick.value)
        vm.onSavedShown()
        assertEquals(0, vm.savedTick.value)
    }

    @Test fun scoreSettings_anUnfinishedDraftSurvivesProcessDeath() {
        val saved = SavedStateHandle()
        ScoreSettingsViewModel(FakeScoreSettings(), saved).setWeight(CheckId.CERTIFICATE, 500)
        val restored = ScoreSettingsViewModel(FakeScoreSettings(), saved)
        assertEquals(ScoreSettings.RECOMMENDED.withWeight(CheckId.CERTIFICATE, 500), restored.draft.value)
        assertEquals(ScoreSettings.RECOMMENDED, restored.saved.value)
    }

    @Test fun history_comingBackDoesNotReplaceTheListWithLoading() = runTest {
        val repo = FakeRepository().apply {
            history = flow {
                emit(listOf(AnalysisSummary(1, "a.example", TargetType.DOMAIN, 80, 1L)))
                awaitCancellation()
            }
        }
        val vm = HistoryViewModel(repo)
        val first = launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
        first.cancel()
        advanceTimeBy(6_000)
        runCurrent()
        val seen = mutableListOf<HistoryUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { seen += it } }
        assertTrue(seen.isNotEmpty())
        assertFalse(HistoryUiState.Loading in seen)
    }

    // M8: a listener error is shown with "Try again", never as an empty list or a crash.

    @Test fun history_showsTheErrorAndSubscribesAgainOnRetry() = runTest {
        val repo = FakeRepository().apply { history = unavailable }
        val vm = HistoryViewModel(repo)
        backgroundScope.launch { vm.state.collect { } }
        runCurrent()
        assertTrue(vm.state.value is HistoryUiState.Error)
        repo.history = flowOf(emptyList())
        vm.retry()
        runCurrent()
        assertEquals(HistoryUiState.Ready(emptyList()), vm.state.value)
    }

    @Test fun favorites_showTheErrorAndSubscribeAgainOnRetry() = runTest {
        val repo = FakeRepository().apply { favorites = unavailable }
        val vm = FavoritesViewModel(repo, SavedStateHandle())
        backgroundScope.launch { vm.state.collect { } }
        runCurrent()
        assertTrue(vm.state.value is FavoritesUiState.Error)
        repo.favorites = flowOf(emptyList())
        vm.retry()
        runCurrent()
        assertEquals(FavoritesUiState.Ready(emptyList()), vm.state.value)
    }

    @Test fun home_showsTheErrorOfTheLatestAnalysesAndRetries() = runTest {
        val repo = FakeRepository().apply { history = unavailable }
        val vm = HomeViewModel(repo, SavedStateHandle())
        backgroundScope.launch { vm.latest.collect { } }
        backgroundScope.launch { vm.latestError.collect { } }
        runCurrent()
        assertTrue(vm.latestError.value != null)
        repo.history = flowOf(emptyList())
        vm.retryLatest()
        runCurrent()
        assertNull(vm.latestError.value)
    }

    @Test fun result_aFavoriteStateThatCannotBeReadIsFalse_withoutACrash() = runTest {
        val repo = FakeRepository().apply { favorite = unavailable }
        val vm = ResultViewModel(repo, "a.example", -1L, SavedStateHandle())
        backgroundScope.launch { vm.isFavorite.collect { } }
        runCurrent()
        assertFalse(vm.isFavorite.value)
    }

    @Test fun result_followsTheConnection() = runTest {
        val connection = MutableStateFlow(false)
        val vm = ResultViewModel(FakeRepository(), "a.example", -1L, SavedStateHandle(), connection)
        backgroundScope.launch { vm.offline.collect { } }
        runCurrent()
        assertFalse(vm.offline.value)
        connection.value = true
        runCurrent()
        assertTrue(vm.offline.value)
    }

    // M6: the result screen sets a value, it does not flip one.

    @Test fun result_twoQuickTapsOnTheStarBothAdd() = runTest {
        val repo = FakeRepository()
        val vm = ResultViewModel(repo, "a.example", -1L, SavedStateHandle())
        backgroundScope.launch { vm.isFavorite.collect { } }
        runCurrent()
        vm.toggleFavorite()
        vm.toggleFavorite()
        assertEquals(listOf("a.example" to true, "a.example" to true), repo.favoriteCalls)
    }

    @Test fun favorites_removeAndAddSetTheValue() = runTest {
        val repo = FakeRepository()
        val vm = FavoritesViewModel(repo, SavedStateHandle())
        vm.remove("a.example")
        vm.changeInput("b.example")
        vm.add()
        assertEquals(listOf("a.example" to false, "b.example" to true), repo.favoriteCalls)
    }

    // Process death: typed text comes back, a re-analysis does not turn into the old analysis.

    @Test fun result_afterReanalyzingASavedAnalysis_aRestoredScreenDoesNotReopenTheOldOne() = runTest {
        val repo = FakeRepository()
        val saved = SavedStateHandle()
        ResultViewModel(repo, "old.example", 5L, saved).reanalyze()
        repo.opened.clear()
        repo.analyzed.clear()
        ResultViewModel(repo, "old.example", 5L, saved) // rebuilt after process death
        assertTrue(repo.opened.isEmpty())
        assertEquals(listOf("old.example" to false), repo.analyzed)
    }

    @Test fun home_typedTextSurvivesProcessDeath() {
        val saved = SavedStateHandle()
        HomeViewModel(FakeRepository(), saved).changeText("example.com")
        assertEquals("example.com", HomeViewModel(FakeRepository(), saved).ui.value.text)
    }

    @Test fun favorites_typedTextSurvivesProcessDeath() {
        val saved = SavedStateHandle()
        FavoritesViewModel(FakeRepository(), saved).changeInput("example.com")
        assertEquals("example.com", FavoritesViewModel(FakeRepository(), saved).addField.value.input)
    }

    @Test fun auth_emailSurvivesProcessDeath_butThePasswordIsNeverSaved() {
        val saved = SavedStateHandle()
        val vm = AuthViewModel(FakeAuth(), saved)
        vm.changeEmail("a@b.com")
        vm.changePassword("secret123")
        assertEquals("a@b.com", AuthViewModel(FakeAuth(), saved).ui.value.email)
        assertFalse(saved.keys().any { saved.get<Any>(it) == "secret123" })
    }

    @Test fun auth_switchingModeWhileARequestRuns_isIgnored() {
        val auth = FakeAuth().apply { signInGate = CompletableDeferred() }
        val vm = AuthViewModel(auth, SavedStateHandle())
        vm.changeEmail("a@b.com")
        vm.changePassword("secret123")
        vm.submit()
        vm.toggleMode()
        assertTrue(vm.ui.value.busy)
        assertFalse(vm.ui.value.registering)
        auth.signInGate?.complete(Unit)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun settings_savesAndRemovesTheVirusTotalKey() = runTest {
        val keys = FakeApiKeys()
        val vm = SettingsViewModel(FakeSettings(), FakeAuth(), FakeJob(), keys)
        vm.saveVirusTotalKey(" abc-123\n")
        assertEquals("abc123", keys.saved.value)
        vm.saveVirusTotalKey("")
        assertEquals("", keys.saved.value)
    }

    @Test fun anApiKey_keepsOnlyAsciiLettersAndDigits_upTo128() {
        assertEquals("aB9", cleanApiKey("a B\r\n9é:"))
        assertEquals(128, cleanApiKey("a".repeat(200)).length)
    }

    // A4 and M10: deleting needs the password; leaving the account turns the daily check off.

    @Test fun settings_signOutTurnsTheDailyCheckOff() = runTest {
        val settings = FakeSettings()
        val job = FakeJob()
        val auth = FakeAuth()
        SettingsViewModel(settings, auth, job, FakeApiKeys()).signOut()
        assertTrue(auth.signedOut)
        assertFalse(job.enabled)
        assertFalse(settings.daily.value)
    }

    @Test fun settings_deletingTheAccountUsesThePassword_andTurnsTheDailyCheckOff() = runTest {
        val settings = FakeSettings()
        val job = FakeJob()
        val auth = FakeAuth()
        val vm = SettingsViewModel(settings, auth, job, FakeApiKeys())
        vm.deleteAccount("secret123")
        assertEquals("secret123", auth.passwordUsed)
        assertNull(vm.accountError.value)
        assertFalse(job.enabled)
        assertFalse(settings.daily.value)
    }

    @Test fun settings_aWrongPasswordIsShown_andKeepsTheDailyCheck() = runTest {
        val settings = FakeSettings()
        val job = FakeJob()
        val vm = SettingsViewModel(settings, FakeAuth(Result.failure(AuthException(AuthError.WRONG_PASSWORD))), job, FakeApiKeys())
        vm.deleteAccount("wrong")
        assertEquals(AuthError.WRONG_PASSWORD, vm.accountError.value)
        assertTrue(job.enabled)
        assertTrue(settings.daily.value)
    }

    /** Deleting ends the session, which closes the screen: the job must still be turned off. */
    @Test fun settings_deletionTurnsTheDailyCheckOff_evenIfTheScreenClosesFirst() = runTest {
        val settings = FakeSettings()
        val job = FakeJob()
        val auth = FakeAuth().apply { gate = CompletableDeferred() }
        val store = ViewModelStore()
        val vm = SettingsViewModel(settings, auth, job, FakeApiKeys())
        store.put("settings", vm)
        vm.deleteAccount("secret123")
        store.clear()
        auth.gate!!.complete(Unit)
        runCurrent()
        assertFalse(job.enabled)
        assertFalse(settings.daily.value)
    }

    /** Cancelling the unique work stops the worker that asked for it, so the setting goes first. */
    @Test fun stopDailyCheck_savesTheSetting_evenWhenDisablingCancelsTheCaller() = runTest {
        val saved = FakeSettings()
        // Like DataStore, the write suspends: a cancelled caller never finishes it.
        val settings = object : SettingsRepository by saved {
            override suspend fun setDailyCheck(enabled: Boolean) {
                yield()
                saved.setDailyCheck(enabled)
            }
        }
        launch {
            val caller = coroutineContext.job
            val job = object : DailyCheckJob {
                override fun enable() = Unit
                override fun disable() = caller.cancel()
            }
            stopDailyCheck(settings, job)
        }.join()
        assertFalse(saved.daily.value)
    }

    @Test fun dailyCheckRow_followsTheNotificationPermission() {
        assertEquals(DailyCheckView(checked = true, blocked = false), dailyCheckView(true, true, false))
        // revoked later: still shows the saved choice, so it can be turned off, with the explanation
        assertEquals(DailyCheckView(checked = true, blocked = true), dailyCheckView(true, false, false))
        // the user just denied it
        assertEquals(DailyCheckView(checked = false, blocked = true), dailyCheckView(false, false, true))
        // never asked yet: nothing to explain, the switch asks when touched
        assertEquals(DailyCheckView(checked = false, blocked = false), dailyCheckView(false, false, false))
    }

    @Test fun networkRetry_repeatsTheFailedLookup() = runTest {
        val repo = FakeRepository()
        val viewModel = NetworkViewModel(repo)
        viewModel.lookUp("nothing.example")
        advanceUntilIdle()
        viewModel.retry()
        advanceUntilIdle()
        assertEquals(listOf("nothing.example", "nothing.example"), repo.lookUps)
    }

    @Test fun settings_sendsTheConfirmationEmailAgain_andSaysIfItFailed() = runTest {
        var answer: Result<Unit> = Result.failure(AuthException(AuthError.TOO_MANY_REQUESTS))
        val auth = object : AuthRepository by FakeAuth() {
            override suspend fun sendConfirmation(): Result<Unit> = answer
        }
        val vm = SettingsViewModel(FakeSettings(), auth, FakeJob(), FakeApiKeys())
        vm.sendConfirmation()
        assertFalse(vm.confirmationSent.value)
        assertEquals(AuthError.TOO_MANY_REQUESTS, vm.accountError.value)
        answer = Result.success(Unit)
        vm.sendConfirmation()
        assertTrue(vm.confirmationSent.value)
        assertNull(vm.accountError.value)
    }
}
