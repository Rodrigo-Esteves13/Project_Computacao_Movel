package pt.ismai.farol

import android.app.Application
import kotlinx.coroutines.flow.MutableStateFlow

class FarolApp : Application() {
    /**
     * The site the user has just chosen to analyze in [LinkActivity]. Kept in memory and not in an
     * intent: another app could send one and start an analysis without a question.
     */
    val acceptedTarget = MutableStateFlow<String?>(null)

    val container: AppContainer by lazy { AppContainer(this) }
}
