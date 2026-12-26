package pt.ismai.farol

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pt.ismai.farol.data.remote.Destination
import pt.ismai.farol.data.repository.mainBrowserFlow
import pt.ismai.farol.data.repository.setMainBrowser
import pt.ismai.farol.domain.LinkTrust
import pt.ismai.farol.domain.TargetNormalizer
import pt.ismai.farol.domain.TrustedSite
import pt.ismai.farol.domain.TrustedSites
import pt.ismai.farol.domain.wasCritical
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.screens.link.CheckingDialog
import pt.ismai.farol.ui.screens.link.LinkDialog
import pt.ismai.farol.ui.theme.FarolTheme
import pt.ismai.farol.util.Browser
import pt.ismai.farol.util.browsers
import pt.ismai.farol.util.mainFirst
import pt.ismai.farol.util.openIn

/**
 * The user chose Farol to open links and tapped one in another app: asks, over that app, whether to
 * analyze the site or go on to a browser. Nothing is contacted before an answer. A site the user
 * trusts goes on to their main browser without a question.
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
        val wasCritical = lifecycleScope.async {
            val levels = app.container.scoreSettings.scoreSettings.first().rules.levels
            target != null && app.container.analysisRepository.wasCritical(target, levels, HISTORY_WAIT_MS)
        }
        setContent {
            val theme by app.container.settings.theme.collectAsStateWithLifecycle<ThemePref?>(initialValue = null)
            // null until the history was read: a site known to be bad must not offer a browser meanwhile.
            val critical by produceState<Boolean?>(initialValue = null) { value = wasCritical.await() }
            val opening by produceState<Opening?>(initialValue = null) {
                val main = mainBrowserFlow().first()
                val sites = app.container.trustedSites.trustedSites.first()
                val asked = Opening(browsers().mainFirst(main), main, TrustedSites.check(link.toString(), target, sites))
                val site = (asked.trust as? LinkTrust.Trusted)?.site
                val direct = asked.direct
                // A trusted site opens by itself, unless Farol found serious problems in it since then.
                if (site == null || direct == null || target == null || (wasCritical.await() && !site.evenIfCritical)) {
                    value = asked
                    return@produceState
                }
                // The user looked at the site itself, but maybe never at this subdomain.
                val trust = if (site.host == TrustedSites.hostOf(target)) {
                    asked.trust
                } else {
                    value = asked.copy(checking = true)
                    confirm(app, link, site, sites)
                }
                if (trust is LinkTrust.Trusted && openIn(direct, link)) finish() else value = asked.copy(trust = trust)
            }
            val how = opening ?: return@setContent
            theme?.let {
                FarolTheme(it) {
                    if (how.checking) {
                        CheckingDialog(target.orEmpty(), onCancel = ::finish)
                        return@FarolTheme
                    }
                    LinkDialog(
                        target = target,
                        link = link.toString(),
                        browsers = if (critical == null) emptyList() else how.browsers,
                        onAnalyze = { target?.let { host -> analyze(app, AcceptedLink(host, link.toString())) } },
                        onBrowser = { browser ->
                            if (how.trust is LinkTrust.Trusted && how.direct == null) rememberMain(app, browser)
                            open(browser, link)
                        },
                        onCancel = ::finish,
                        critical = critical == true,
                        note = how.note(),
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

    /** The scope of the app: this window closes at once. */
    private fun rememberMain(app: FarolApp, browser: Browser) {
        app.container.scope.launch { app.setMainBrowser(browser.packageName) }
    }

    /** Asks the subdomain where the link leads before a browser goes there. */
    private suspend fun confirm(app: FarolApp, link: Uri, site: TrustedSite, sites: List<TrustedSite>): LinkTrust =
        when (val end = app.container.redirectProbe.destination(link.toString()) { TrustedSites.find(it, sites) != null }) {
            Destination.Trusted -> LinkTrust.Trusted(site)
            is Destination.Elsewhere -> LinkTrust.LeadsElsewhere(end.host)
            Destination.Unknown -> LinkTrust.Unconfirmed
        }

    /** What the user chose in advance for this link. */
    private data class Opening(
        val browsers: List<Browser>,
        val main: String?,
        val trust: LinkTrust,
        val checking: Boolean = false,
    ) {
        /** The browser that needs no question: the chosen one, or the only one. */
        val direct: Browser? = browsers.firstOrNull { it.packageName == main } ?: browsers.singleOrNull()

        @Composable
        fun note(): String? = when (trust) {
            LinkTrust.None -> null
            is LinkTrust.LeadsElsewhere ->
                trust.host?.let { stringResource(R.string.trust_elsewhere, it) } ?: stringResource(R.string.trust_elsewhere_unknown)
            LinkTrust.Unconfirmed -> stringResource(R.string.trust_unconfirmed)
            is LinkTrust.Trusted -> if (direct == null) stringResource(R.string.trust_choose_browser) else null
        }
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
