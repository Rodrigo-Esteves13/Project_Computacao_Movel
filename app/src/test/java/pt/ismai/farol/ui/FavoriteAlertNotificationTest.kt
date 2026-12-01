package pt.ismai.farol.ui

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import pt.ismai.farol.EXTRA_OPEN_FAVORITES
import pt.ismai.farol.domain.model.FavoriteInfo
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

    @Test fun tappingTheAlert_asksForTheFavoritesScreen() {
        val open = shadowOf(alerts(1000).single().contentIntent).savedIntent
        assertTrue(open.getBooleanExtra(EXTRA_OPEN_FAVORITES, false))
    }
}
