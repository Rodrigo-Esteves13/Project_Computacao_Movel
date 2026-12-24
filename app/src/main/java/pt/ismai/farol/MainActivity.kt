package pt.ismai.farol

import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.ismai.farol.domain.SharedText
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.navigation.MainProgram
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.util.OutsideUriHandler
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import pt.ismai.farol.ui.theme.isDark

private const val KEY_SHARED = "shared_target"
private const val KEY_FAVORITES = "open_favorites"

/** Set by the favorites notification: tapping it opens the Favorites screen. */
const val EXTRA_OPEN_FAVORITES = "pt.ismai.farol.OPEN_FAVORITES"

class MainActivity : ComponentActivity() {
    /** The domains or IP received from another app, waiting for the user to pick one or cancel. */
    private var sharedTargets by mutableStateOf<List<String>>(emptyList())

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
            sharedTargets = savedInstanceState.getStringArrayList(KEY_SHARED).orEmpty()
            openFavorites = savedInstanceState.getBoolean(KEY_FAVORITES)
        }
        val app = applicationContext as FarolApp
        val container = app.container
        setContent {
            // Draws nothing until the saved preference arrives: avoids a flash of the wrong theme.
            val accepted by app.acceptedTarget.collectAsStateWithLifecycle()
            val theme by container.settings.theme.collectAsStateWithLifecycle<ThemePref?>(initialValue = null)
            theme?.let { preferred ->
                val dark = preferred.isDark()
                DisposableEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                FarolTheme(preferred) {
                    CompositionLocalProvider(LocalUriHandler provides remember { OutsideUriHandler(this) }) {
                        MainProgram(
                            container,
                            sharedTargets = sharedTargets,
                            onSharedHandled = { sharedTargets = emptyList() },
                            onCheckCopied = ::readCopied,
                            acceptedTarget = accepted,
                            onAcceptedOpened = { app.acceptedTarget.value = null },
                            openFavorites = openFavorites,
                            onFavoritesOpened = { openFavorites = false },
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_SHARED, ArrayList(sharedTargets))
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
        offer(text)
    }

    /**
     * Some messaging apps can copy a message but not share it. The clipboard is read only when the
     * user asks for it, because it may hold something private.
     */
    private fun readCopied() {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        // Not coerceToText: it would open a copied file.
        val text = clip?.let { data ->
            (0 until data.itemCount).mapNotNull { i -> data.getItemAt(i).run { text ?: uri?.toString() } }
        }?.joinToString("\n")
        if (text.isNullOrBlank()) {
            Toast.makeText(this, R.string.share_nothing_copied, Toast.LENGTH_LONG).show()
        } else {
            offer(text)
        }
    }

    private fun offer(text: String?) {
        val targets = SharedText.extractTargets(text)
        if (targets.isEmpty()) {
            Toast.makeText(this, R.string.share_no_target, Toast.LENGTH_LONG).show()
        } else {
            sharedTargets = targets
        }
    }
}
