package pt.ismai.farol.ui.screens.link

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import pt.ismai.farol.R
import pt.ismai.farol.domain.KnownHosts
import pt.ismai.farol.domain.Lookalike
import pt.ismai.farol.ui.screens.common.lookalikeReason
import pt.ismai.farol.ui.components.Cue
import pt.ismai.farol.ui.components.rememberFeedback
import pt.ismai.farol.ui.screens.common.ConfirmDialog
import pt.ismai.farol.util.Browser
import pt.ismai.farol.util.linkHost

private const val LINK_LINES = 3
private val ICON_SIZE = 20.dp

/** [target] is the site the link really leads to, or null if Farol cannot analyze it. */
@Composable
internal fun LinkDialog(
    target: String?,
    link: String,
    browsers: List<Browser>,
    onAnalyze: () -> Unit,
    onBrowser: (Browser) -> Unit,
    onCancel: () -> Unit,
    /** Farol analyzed this site before and says not to open it. */
    critical: Boolean = false,
    /** Why a site the user trusts is asked about. */
    note: String? = null,
) {
    val feedback = rememberFeedback()
    val parsed = linkHost(link)
    val site = target ?: parsed.host
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.link_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                if (site != null) {
                    Text(site, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                } else {
                    Text(stringResource(R.string.link_no_host), color = MaterialTheme.colorScheme.error)
                }
                if (parsed.hasUserInfo) {
                    Text(stringResource(R.string.link_userinfo_warning), color = MaterialTheme.colorScheme.error)
                }
                Text(link, maxLines = LINK_LINES, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                if (critical) Text(stringResource(R.string.link_known_critical), color = MaterialTheme.colorScheme.error)
                if (site != null) NameWarning(site)
                if (note != null) Text(note, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(if (target == null) R.string.link_no_target else R.string.link_text))
                if (target != null) {
                    Button(onClick = { feedback.play(Cue.TAP); onAnalyze() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.link_analyze))
                    }
                }
                if (critical) GuardedBrowserButtons(link, browsers, onBrowser) else BrowserButtons(browsers, onBrowser)
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.share_confirm_cancel)) } },
    )
}

/** A subdomain of a trusted site is asked where the link leads: a moment, and it can be stopped. */
@Composable
internal fun CheckingDialog(site: String, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(site) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.trust_checking))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.share_confirm_cancel)) } },
    )
}

/** What the name alone already says, before anything is contacted. */
@Composable
private fun NameWarning(site: String) {
    val lookalike = remember(site) { Lookalike.detect(site) }
    val text = when {
        lookalike != null -> stringResource(R.string.lookalike_title) + ". " + lookalikeReason(lookalike)
        KnownHosts.isShortener(site) -> stringResource(R.string.link_name_shortener)
        KnownHosts.isFreeHost(site) -> stringResource(R.string.link_name_free_host)
        site.all { it.isDigit() || it == '.' } -> stringResource(R.string.link_name_ip)
        else -> return
    }
    Text(text, color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun BrowserButtons(browsers: List<Browser>, onBrowser: (Browser) -> Unit) {
    browsers.forEach { browser ->
        OutlinedButton(onClick = { onBrowser(browser) }, modifier = Modifier.fillMaxWidth()) {
            AppIcon(browser.packageName)
            Text(stringResource(R.string.link_open_in, browser.nameAmong(browsers)))
        }
    }
}

/** Two apps with the same name: the package tells which is which. */
@Composable
internal fun Browser.nameAmong(browsers: List<Browser>): String =
    if (browsers.count { it.name == name } > 1) stringResource(R.string.link_browser_package, name, packageName) else name

/**
 * For a site Farol says not to open: no browser is offered until the user says they are sure.
 * [link] keeps the answer to one link from counting for another.
 */
@Composable
internal fun GuardedBrowserButtons(link: String, browsers: List<Browser>, onBrowser: (Browser) -> Unit) {
    var sure by rememberSaveable(link) { mutableStateOf(false) }
    var asking by rememberSaveable(link) { mutableStateOf(false) }
    if (sure) {
        BrowserButtons(browsers, onBrowser)
    } else {
        TextButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.link_critical_open), color = MaterialTheme.colorScheme.error)
        }
    }
    if (asking) {
        ConfirmDialog(
            title = R.string.link_critical_title,
            target = stringResource(R.string.link_critical_text),
            onConfirm = {
                asking = false
                sure = true
            },
            onCancel = { asking = false },
            confirmLabel = R.string.link_critical_confirm,
        )
    }
}

/** Helps to tell a known browser from another app that only took its name. */
@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    val size = with(LocalDensity.current) { ICON_SIZE.roundToPx() }
    val icon = remember(packageName, size) {
        runCatching { context.packageManager.getApplicationIcon(packageName).toBitmap(size, size).asImageBitmap() }.getOrNull()
    } ?: return
    Image(icon, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(ICON_SIZE))
}
