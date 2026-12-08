package pt.ismai.farol

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.ismai.farol.domain.SharedText
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.navigation.MainProgram
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.ui.theme.isDark

private const val KEY_SHARED = "shared_target"
private const val KEY_FAVORITES = "open_favorites"

/** Set by the favorites notification: tapping it opens the Favorites screen. */
const val EXTRA_OPEN_FAVORITES = "pt.ismai.farol.OPEN_FAVORITES"

class MainActivity : ComponentActivity() {
    /** A domain or IP received from another app, waiting for the user to accept or cancel it. */
    private var sharedTarget by mutableStateOf<String?>(null)

    /** The favorites notification was tapped, waiting for the navigation to open the screen. */
    private var openFavorites by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only a fresh launch reads the intent: after a rotation or a restore it would ask or open again.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null) {
            if (!fromHistory) readIntent(intent)
        } else {
            // Still waiting, for example for a sign-in, when the screen was rotated.
            sharedTarget = savedInstanceState.getString(KEY_SHARED)
            openFavorites = savedInstanceState.getBoolean(KEY_FAVORITES)
        }
        val container = (applicationContext as FarolApp).container
        setContent {
            // Draws nothing until the saved preference arrives: avoids a flash of the wrong theme.
            val theme by container.settings.theme.collectAsStateWithLifecycle<ThemePref?>(initialValue = null)
            theme?.let { preferred ->
                val dark = preferred.isDark()
                DisposableEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                FarolTheme(preferred) {
                    MainProgram(
                        container,
                        sharedTarget = sharedTarget,
                        onSharedHandled = { sharedTarget = null },
                        openFavorites = openFavorites,
                        onFavoritesOpened = { openFavorites = false },
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SHARED, sharedTarget)
        outState.putBoolean(KEY_FAVORITES, openFavorites)
    }

    /** The app is already open and the user shares another link to it, or taps the notification. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_OPEN_FAVORITES, false)) openFavorites = true
        readShared(intent)
    }

    private fun readShared(intent: Intent) {
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            // Sent by the text selection menu, possibly as styled text.
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> return
        }
        val target = SharedText.extractTarget(text)
        if (target == null) {
            Toast.makeText(this, R.string.share_no_target, Toast.LENGTH_LONG).show()
        } else {
            sharedTarget = target
        }
    }
}
