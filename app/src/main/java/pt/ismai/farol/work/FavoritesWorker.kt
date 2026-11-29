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
import pt.ismai.farol.FarolApp
import pt.ismai.farol.MainActivity
import pt.ismai.farol.R
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.FavoriteAlerts
import pt.ismai.farol.domain.SettingsRepository
import pt.ismai.farol.domain.model.ErrorType
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.FavoriteInfo

private const val WORK_NAME = "favorites-daily-check"
private const val CHANNEL_ID = "favorite-changes"
private const val NOTIFICATION_ID = 1
private const val TIME_BUDGET_MS = 8 * 60 * 1000L

/**
 * Re-checks the favorites of the signed-in account and notifies the user if any changed.
 * It does nothing when the user turned the option off, signed out, or has no connection.
 */
class FavoritesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as FarolApp).container
        val session = container.auth.session.first { it !is AuthSession.Loading }
        if (session !is AuthSession.SignedIn) {
            // Favorites live in an account: without one the daily check has nothing to do.
            stopDailyCheck(container.settings, container.dailyCheck)
            return Result.success()
        }
        if (!container.settings.dailyCheck.first()) return Result.success()
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) return Result.success()

        val startedAt = System.currentTimeMillis()
        val repository = container.analysisRepository
        var tryLater = false
        try {
            // Android stops a job after ten minutes: stop earlier and leave the rest for the next run.
            withTimeoutOrNull(TIME_BUDGET_MS) { repository.recheckFavorites().collect { } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: FarolException) {
            // No connection or rate limit: try again later with WorkManager's back-off.
            tryLater = e.type == ErrorType.NO_INTERNET || e.type == ErrorType.RATE_LIMITED
        }
        // Also after a cut-short run: what was already found would not show as new next time.
        val changed = FavoriteAlerts.changedSince(repository.favorites().first(), startedAt)
        if (changed.isNotEmpty()) notify(applicationContext, changed)
        return if (tryLater) Result.retry() else Result.success()
    }

    private fun notify(context: Context, changed: List<FavoriteInfo>) {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.notification_channel_description) },
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_title))
            .setContentText(FavoriteAlerts.message(changed))
            .setContentIntent(open)
            .setAutoCancel(true)
            // The text names the sites the user follows: keep it off the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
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
    private val workManager by lazy { WorkManager.getInstance(context.applicationContext) }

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
    }
}
