package pt.ismai.farol

import android.app.Application
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

private const val ACCEPTED_LIFE_MS = 5 * 60 * 1000L

class FarolApp : Application() {
    /**
     * The site the user has just chosen to analyze in [LinkActivity]. Kept in memory and not in an
     * intent: another app could send one and start an analysis without a question.
     */
    val acceptedTarget = MutableStateFlow<String?>(null)

    private var acceptedAt: Long? = null

    fun accept(target: String) {
        acceptedAt = SystemClock.elapsedRealtime()
        acceptedTarget.value = target
    }

    fun clearAccepted() {
        acceptedAt = null
        acceptedTarget.value = null
    }

    /** The choice waited too long for a sign-in: opening it now would be a surprise. */
    fun acceptedExpired(nowMs: Long = SystemClock.elapsedRealtime()): Boolean =
        acceptedAt?.let { nowMs - it > ACCEPTED_LIFE_MS } ?: false

    val container: AppContainer by lazy { AppContainer(this) }
}
