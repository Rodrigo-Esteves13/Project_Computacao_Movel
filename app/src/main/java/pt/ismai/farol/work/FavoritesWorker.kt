package pt.ismai.farol.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import pt.ismai.farol.EXTRA_OPEN_FAVORITES
import pt.ismai.farol.FarolApp
import pt.ismai.farol.MainActivity
import pt.ismai.farol.R
import pt.ismai.farol.data.repository.farolDataStore
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.FavoriteAlerts
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.FavoriteInfo
import pt.ismai.farol.util.AndroidTexts

private const val WORK_NAME = "favorites-daily-check"
private const val CHANNEL_ID = "favorite-changes"
private const val TIME_BUDGET_MS = 8 * 60 * 1000L

/** The alert names the favorites of the account that ran the check: never show it to another one. */
internal fun mayNotify(startUid: String?, currentUid: String?): Boolean = startUid != null && startUid == currentUid

private const val MAX_ATTEMPTS = 3

/** A repeated round leaves alone what was analyzed this recently. */
private const val SKIP_RECENT_MS = 6 * 60 * 60 * 1000L

/** False when the alert could not be shown: notifications off, or only the channel of the favorites. */
fun favoriteAlertsAllowed(context: Context): Boolean {
    val manager = NotificationManagerCompat.from(context)
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
}

/** What one run of the daily check decides, apart from Android, so it can be tested. */
internal class DailyRound(
    private val uid: suspend () -> String?,
    private val settings: SettingsRepository,
    private val job: DailyCheckJob,
    private val repository: AnalysisRepository,
    private val alertsAllowed: () -> Boolean,
    private val refresh: suspend () -> Unit,
    /** When the changes of this account were last looked at, or null. */
    private val lastRound: suspend (uid: String) -> Long?,
    private val saveLastRound: suspend (uid: String, time: Long) -> Unit,
    private val alert: (changed: List<FavoriteInfo>, runId: Int) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** [attempt] counts from 0. True to try again later. */
    suspend fun run(attempt: Int): Boolean {
        val account = uid()
        if (account == null) {
            // Favorites live in an account: without one the daily check has nothing to do.
            stopDailyCheck(settings, job)
            return false
        }
        if (!settings.dailyCheck.first() || !alertsAllowed()) return false

        val startedAt = now()
        // Saved at once the first time: a round cut short must not lose what it found.
        val since = lastRound(account) ?: startedAt.also { saveLastRound(account, it) }
        val mayRetry = attempt < MAX_ATTEMPTS - 1
        var tryLater = false
        refresh()
        try {
            // Android stops a job after ten minutes: stop earlier and leave the rest for the next run.
            val skip = if (attempt > 0) startedAt - SKIP_RECENT_MS else null
            withTimeoutOrNull(TIME_BUDGET_MS) { repository.recheckFavorites(skip).collect { } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: FarolException) {
            // No connection, rate limit or unreadable data: try again later with WorkManager's back-off.
            tryLater = e.type == ErrorType.NO_INTERNET || e.type == ErrorType.RATE_LIMITED ||
                e.type == ErrorType.DATA_UNAVAILABLE
        }
        // The account may have changed during the run: its favorites are not this account's alert.
        if (!mayNotify(account, uid())) return false
        // Also after a cut-short run: what was already found is told now.
        val changed = try {
            repository.changesSince(since)
        } catch (e: FarolException) {
            return mayRetry
        }
        if (changed.isNotEmpty()) alert(changed, startedAt.toInt())
        saveLastRound(account, now())
        return tryLater && mayRetry
    }
}

/**
 * Re-checks the favorites of the signed-in account and notifies the user if any changed.
 * It does nothing when the user turned the option off, has no connection, or blocked the
 * notifications (the alert could not be shown). Signed out, it turns itself off.
 */
class FavoritesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as FarolApp).container
        val dataStore = applicationContext.farolDataStore
        fun lastKey(uid: String) = longPreferencesKey("last_round_$uid")
        val round = DailyRound(
            uid = container::currentUid,
            settings = container.settings,
            job = container.dailyCheck,
            repository = container.analysisRepository,
            alertsAllowed = { favoriteAlertsAllowed(applicationContext) },
            refresh = container::refreshFavorites,
            lastRound = { dataStore.data.first()[lastKey(it)] },
            saveLastRound = { uid, time -> dataStore.edit { it[lastKey(uid)] = time } },
            alert = { changed, runId -> showFavoriteAlert(applicationContext, changed, runId) },
        )
        return if (round.run(runAttemptCount)) Result.retry() else Result.success()
    }
}

/** [runId] is the notification id: one per run, so a new alert does not replace an unread one. */
internal fun showFavoriteAlert(context: Context, changed: List<FavoriteInfo>, runId: Int) {
    val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    if (!granted) return
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = context.getString(R.string.notification_channel_description) },
    )
    // The flags deliver the extra to an app that is already open (onNewIntent) instead of only showing it.
    val intent = Intent(context, MainActivity::class.java)
        .putExtra(EXTRA_OPEN_FAVORITES, true)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val open = PendingIntent.getActivity(
        context, 0, intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.notification_title))
        .setContentText(FavoriteAlerts.message(changed, AndroidTexts(context)))
        .setContentIntent(open)
        .setAutoCancel(true)
        // The text names the sites the user follows: keep it off the lock screen.
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .build()
    manager.notify(runId, notification)
}

/** Turns the check off from inside the job: the setting first, because disabling cancels the job. */
internal suspend fun stopDailyCheck(settings: SettingsRepository, job: DailyCheckJob) {
    settings.setDailyCheck(false)
    job.disable()
}

/** Turns the daily background check on and off. An interface, so the Settings ViewModel can be tested. */
interface DailyCheckJob {
    fun enable()
    fun disable()
}

class DailyCheckScheduler(context: Context) : DailyCheckJob {
    private val appContext = context.applicationContext
    private val workManager by lazy { WorkManager.getInstance(appContext) }

    override fun enable() {
        val request = PeriodicWorkRequestBuilder<FavoritesWorker>(1, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .build()
        // UPDATE keeps one job, even if the user toggles the option many times.
        workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    override fun disable() {
        workManager.cancelUniqueWork(WORK_NAME)
        // Alerts name favorite sites: they must not stay after signing out or deleting the account.
        NotificationManagerCompat.from(appContext).cancelAll()
    }
}
