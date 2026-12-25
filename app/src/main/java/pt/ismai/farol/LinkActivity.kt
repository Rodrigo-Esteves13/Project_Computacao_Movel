package pt.ismai.farol

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import pt.ismai.farol.domain.TargetNormalizer
import pt.ismai.farol.domain.wasCritical
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.screens.link.LinkDialog
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.util.Browser
import pt.ismai.farol.util.browsers
import pt.ismai.farol.util.openIn

/**
 * The user chose Farol to open links and tapped one in another app: asks, over that app, whether to
 * analyze the site or go on to a browser. Nothing is contacted before an answer.
 */
class LinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.data?.takeIf { it.scheme?.lowercase() in WEB_SCHEMES }
        if (link == null) {
            finish()
            return
        }
        val app = applicationContext as FarolApp
        val target = TargetNormalizer.parse(link.toString())?.value
        setContent {
            val theme by app.container.settings.theme.collectAsStateWithLifecycle<ThemePref?>(initialValue = null)
            val browsers = remember { browsers() }
            // null until the history was read: a site known to be bad must not offer a browser meanwhile.
            val critical by produceState<Boolean?>(initialValue = null) {
                val levels = app.container.scoreSettings.scoreSettings.first().rules.levels
                value = target != null && app.container.analysisRepository.wasCritical(target, levels, HISTORY_WAIT_MS)
            }
            theme?.let {
                FarolTheme(it) {
                    LinkDialog(
                        target = target,
                        link = link.toString(),
                        browsers = if (critical == null) emptyList() else browsers,
                        onAnalyze = { target?.let { host -> analyze(app, AcceptedLink(host, link.toString())) } },
                        onBrowser = { browser -> open(browser, link) },
                        onCancel = ::finish,
                        critical = critical == true,
                    )
                }
            }
        }
    }

    /** A question left behind is stale: the next link asks again. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    private fun analyze(app: FarolApp, accepted: AcceptedLink) {
        app.acceptedLink.value = accepted
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun open(browser: Browser, link: Uri) {
        if (openIn(browser, link)) finish() else Toast.makeText(this, R.string.link_not_opened, Toast.LENGTH_LONG).show()
    }

    private companion object {
        /** The history is on the phone; without an answer by then, the browsers are offered as usual. */
        const val HISTORY_WAIT_MS = 1_500L
        val WEB_SCHEMES = setOf("http", "https")
    }
}
