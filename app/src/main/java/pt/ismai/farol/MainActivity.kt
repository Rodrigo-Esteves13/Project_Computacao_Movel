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
import pt.ismai.farol.domain.ScoreSettings
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.components.LocalVerdictLevels
import pt.ismai.farol.ui.navigation.MainProgram
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.util.OutsideUriHandler
import pt.ismai.farol.data.repository.mainBrowserFlow
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import pt.ismai.farol.ui.theme.isDark

private const val KEY_SHARED = "shared_target"
private const val KEY_SHARED_LINKS = "shared_links"
private const val KEY_FAVORITES = "open_favorites"
private const val KEY_IGNORED = "ignored_links"

/** Set by the favorites notification: tapping it opens the Favorites screen. */
const val EXTRA_OPEN_FAVORITES = "pt.ismai.farol.OPEN_FAVORITES"

class MainActivity : ComponentActivity() {
    /** The domains or IP received from another app, waiting for the user to pick one or cancel. */
    private var sharedTargets by mutableStateOf<List<String>>(emptyList())

    /** The link of each of [sharedTargets], in the same order; empty where there is none. */
    private var sharedLinks: List<String> = emptyList()

    /** Links of that text that are not among [sharedTargets]. */
    private var ignoredLinks by mutableStateOf(0)

    /** The favorites notification was tapped, waiting for the navigation to open the screen. */
    private var openFavorites by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only a fresh launch reads the intent: after a rotation or a restore it would ask or open again.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null) {
            if (!fromHistory) readIntent(intent)
        } else {
            // Still waiting for an answer when the screen was rotated.
            sharedTargets = savedInstanceState.getStringArrayList(KEY_SHARED).orEmpty()
            sharedLinks = savedInstanceState.getStringArrayList(KEY_SHARED_LINKS).orEmpty()
            openFavorites = savedInstanceState.getBoolean(KEY_FAVORITES)
            ignoredLinks = savedInstanceState.getInt(KEY_IGNORED)
        }
        clearIntent()
        val app = applicationContext as FarolApp
        val container = app.container
        setContent {
            // Draws nothing until the saved preference arrives: avoids a flash of the wrong theme.
            val accepted by app.acceptedLink.collectAsStateWithLifecycle()
            val theme by container.settings.theme.collectAsStateWithLifecycle<ThemePref?>(initialValue = null)
            theme?.let { preferred ->
                val dark = preferred.isDark()
                DisposableEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                FarolTheme(preferred) {
                    val score by container.scoreSettings.scoreSettings.collectAsStateWithLifecycle(ScoreSettings.RECOMMENDED)
                    val mainBrowser by remember { mainBrowserFlow() }.collectAsStateWithLifecycle(initialValue = null)
                    CompositionLocalProvider(
                        LocalUriHandler provides remember { OutsideUriHandler(this) { mainBrowser } },
                        LocalVerdictLevels provides score.rules.levels,
                    ) {
                        MainProgram(
                            container,
                            sharedTargets = sharedTargets,
                            linkTo = ::sharedLinkTo,
                            ignoredLinks = ignoredLinks,
                            onSharedHandled = { sharedTargets = emptyList() },
                            onCheckCopied = ::readCopied,
                            acceptedLink = accepted,
                            onAcceptedOpened = { app.acceptedLink.value = null },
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
        outState.putStringArrayList(KEY_SHARED_LINKS, ArrayList(sharedLinks))
        outState.putBoolean(KEY_FAVORITES, openFavorites)
        outState.putInt(KEY_IGNORED, ignoredLinks)
    }

    /** The app is already open and the user shares another link to it, or taps the notification. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
        clearIntent()
    }

    /**
     * Navigation reads the activity's intent by itself and follows its internal extras, which any app
     * can send to open a result and start an analysis. It only ever sees one without extras or data.
     * Action and type stay: the test tools recognise the activity by them.
     */
    private fun clearIntent() {
        setIntent(Intent(this, MainActivity::class.java).setAction(intent.action).setType(intent.type))
    }

    private fun readIntent(intent: Intent) {
        // Before Android 13, an extra of a class Farol does not have makes every read throw.
        runCatching { readExtras(intent) }
    }

    private fun readExtras(intent: Intent) {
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

    private fun sharedLinkTo(target: String): String? =
        sharedLinks.getOrNull(sharedTargets.indexOf(target))?.ifEmpty { null }

    private fun offer(text: String?) {
        val targets = SharedText.extractTargets(text)
        if (targets.isEmpty()) {
            Toast.makeText(this, R.string.share_no_target, Toast.LENGTH_LONG).show()
        } else {
            sharedLinks = targets.map { SharedText.linkTo(text, it).orEmpty() }
            sharedTargets = targets
            ignoredLinks = SharedText.ignoredLinks(text.orEmpty())
        }
    }
}
