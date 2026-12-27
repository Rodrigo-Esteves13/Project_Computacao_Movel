package pt.ismai.farol

import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck

private const val APP_CHECK_TAG = "Farol"

/**
 * Installs App Check before the first Firebase request: the factory is Play Integrity in release
 * builds and the debug provider in debug builds (see appCheckProviderFactory in src/release and src/debug).
 * Without Firebase (no app/google-services.json) there is nothing to install. A failure here is logged
 * and the app keeps running; only the account features then fail, with the messages on their screens.
 */
internal fun installAppCheck(app: FarolApp) {
    if (FirebaseApp.getApps(app).isEmpty()) return
    try {
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(appCheckProviderFactory())
    } catch (e: Exception) {
        Log.w(APP_CHECK_TAG, "App Check could not be started", e)
    }
}
