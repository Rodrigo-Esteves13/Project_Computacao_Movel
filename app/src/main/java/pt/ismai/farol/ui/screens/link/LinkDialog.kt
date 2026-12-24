package pt.ismai.farol.ui.screens.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.ui.components.Cue
import pt.ismai.farol.ui.components.rememberFeedback
import pt.ismai.farol.util.Browser
import pt.ismai.farol.util.linkHost

private const val LINK_LINES = 3

/** [target] is the site the link really leads to, or null if Farol cannot analyze it. */
@Composable
internal fun LinkDialog(
    target: String?,
    link: String,
    browsers: List<Browser>,
    onAnalyze: () -> Unit,
    onBrowser: (Browser) -> Unit,
    onCancel: () -> Unit,
) {
    val feedback = rememberFeedback()
    val parsed = linkHost(link)
    val site = target ?: parsed.host
    // Two apps with the same name: the package tells which is which.
    val repeated = browsers.groupBy { it.name }.filterValues { it.size > 1 }.keys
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
                Text(stringResource(if (target == null) R.string.link_no_target else R.string.link_text))
                if (target != null) {
                    Button(onClick = { feedback.play(Cue.TAP); onAnalyze() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.link_analyze))
                    }
                }
                browsers.forEach { browser ->
                    OutlinedButton(onClick = { onBrowser(browser) }, modifier = Modifier.fillMaxWidth()) {
                        val name = if (browser.name in repeated) {
                            stringResource(R.string.link_browser_package, browser.name, browser.packageName)
                        } else {
                            browser.name
                        }
                        Text(stringResource(R.string.link_open_in, name))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.share_confirm_cancel)) } },
    )
}
