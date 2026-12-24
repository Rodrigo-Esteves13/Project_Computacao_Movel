package pt.ismai.farol.ui

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.ismai.farol.EXTRA_OPEN_FAVORITES
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.model.AnalysisProgress
import pt.ismai.farol.domain.model.AnalysisResult
import pt.ismai.farol.domain.model.AnalysisSummary
import pt.ismai.farol.domain.model.CveDetails
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.work.DailyCheckJob
import pt.ismai.farol.work.DailyRound
import pt.ismai.farol.work.favoriteAlertsAllowed
import pt.ismai.farol.work.showFavoriteAlert

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FavoriteAlertNotificationTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    /** Shows one alert per run id and returns what is in the notification shade. */
    private fun alerts(vararg runs: Int): List<Notification> {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        runs.forEach { showFavoriteAlert(app, listOf(FavoriteInfo("a.example", 40, 90, changed = true, date = 1L, lastAnalysisId = 1L)), it) }
        return shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    }

    @Test fun aNewAlertDoesNotReplaceAnUnreadOne() {
        assertEquals(2, alerts(1000, 2000).size)
    }

    @Test fun aChannelTheUserTurnedOff_countsAsBlocked() {
        assertTrue(favoriteAlertsAllowed(app))
        alerts(1000)
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.notificationChannels.single().importance = NotificationManager.IMPORTANCE_NONE
        assertFalse(favoriteAlertsAllowed(app))
    }

    private class Job : DailyCheckJob {
        var enabled = true
        override fun enable() { enabled = true }
        override fun disable() { enabled = false }
    }

    private class Settings(on: Boolean) : SettingsRepository {
        override val theme = flowOf(ThemePref.SYSTEM)
        override val timeoutSeconds = flowOf(10)
        override val dailyCheck = MutableStateFlow(on)
        override suspend fun setTheme(theme: ThemePref) = Unit
        override suspend fun setTimeout(seconds: Int) = Unit
        override suspend fun setDailyCheck(enabled: Boolean) { dailyCheck.value = enabled }
    }

    private class Favorites(var failure: ErrorType? = null) : AnalysisRepository {
        var skipped: Long? = null
        var since: Long? = null
        var rounds = 0
        var changed = listOf(FavoriteInfo("a.example", 40, 90, changed = true, date = 1L, lastAnalysisId = 1L))
        override fun recheckFavorites(skipAnalyzedSince: Long?): Flow<String> = flow {
            rounds++
            skipped = skipAnalyzedSince
            failure?.let { throw FarolException(it) }
        }
        override suspend fun changesSince(sinceMs: Long): List<FavoriteInfo> = changed.also { since = sinceMs }
        override fun analyze(input: String, force: Boolean): Flow<AnalysisProgress> = TODO()
        override suspend fun getAnalysis(id: Long): AnalysisResult? = TODO()
        override fun history(): Flow<List<AnalysisSummary>> = TODO()
        override suspend fun deleteAnalysis(id: Long): Unit = TODO()
        override suspend fun clearHistory(): Unit = TODO()
        override fun favorites(): Flow<List<FavoriteInfo>> = TODO()
        override fun isFavorite(target: String): Flow<Boolean> = TODO()
        override suspend fun setFavorite(target: String, favorite: Boolean): Unit = TODO()
        override suspend fun myNetwork(): NetworkResult = TODO()
        override suspend fun lookUpAddress(input: String): NetworkResult = TODO()
        override suspend fun cveDetails(id: String): CveDetails? = TODO()
    }

    private val job = Job()
    private val repository = Favorites()
    private var saved: Long? = null
    private var alerted = 0
    private var uids = listOf<String?>("A")

    private fun round(attempt: Int = 0, on: Boolean = true, allowed: Boolean = true): Boolean = runBlocking {
        var call = 0
        DailyRound(
            uid = { uids[minOf(call++, uids.lastIndex)] },
            settings = Settings(on),
            job = job,
            repository = repository,
            alertsAllowed = { allowed },
            refresh = {},
            lastRound = { saved },
            saveLastRound = { _, time -> saved = time },
            alert = { _, _ -> alerted++ },
            now = { 100_000_000L },
        ).run(attempt)
    }

    @Test fun aRound_tellsWhatChangedSinceTheLastOne() {
        saved = 5L
        assertFalse(round())
        assertEquals(5L, repository.since)
        assertNull(repository.skipped)
        assertEquals(1, alerted)
        assertEquals(100_000_000L, saved)
    }

    @Test fun nothingRuns_signedOut_turnedOff_orBlocked() {
        assertFalse(round(on = false))
        assertFalse(round(allowed = false))
        assertEquals(0, repository.rounds)
        uids = listOf(null)
        round()
        assertFalse(job.enabled)
        assertEquals(0, repository.rounds)
    }

    @Test fun anotherAccountDuringTheRound_getsNoAlert_andTheInstantStays() {
        saved = 5L
        uids = listOf("A", "B")
        assertFalse(round())
        assertEquals(0, alerted)
        assertEquals(5L, saved)
    }

    @Test fun aRoundWithoutConnectionIsRepeated_aFewTimes_skippingWhatWasDone() {
        repository.failure = ErrorType.NO_INTERNET
        assertTrue(round(attempt = 0))
        assertTrue(round(attempt = 1))
        assertEquals(100_000_000L - 6 * 60 * 60 * 1000L, repository.skipped)
        assertFalse(round(attempt = 2))
    }

    @Test fun tappingTheAlert_asksForTheFavoritesScreen() {
        val open = shadowOf(alerts(1000).single().contentIntent).savedIntent
        assertTrue(open.getBooleanExtra(EXTRA_OPEN_FAVORITES, false))
    }
}
