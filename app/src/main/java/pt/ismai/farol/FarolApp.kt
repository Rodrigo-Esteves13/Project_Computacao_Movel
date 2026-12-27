package pt.ismai.farol

import android.app.Application
import kotlinx.coroutines.flow.MutableStateFlow

/** A site the user chose to analyze and the [link] it came from, to open afterwards. */
data class AcceptedLink(val target: String, val link: String)

class FarolApp : Application() {
    /**
     * What the user has just chosen to analyze in [LinkActivity]. Kept in memory and not in an
     * intent: another app could send one and start an analysis without a question.
     */
    val acceptedLink = MutableStateFlow<AcceptedLink?>(null)

    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // Before the container exists: its first Firebase use (sign-in state, Firestore) must already carry App Check.
        installAppCheck(this)
    }
}
