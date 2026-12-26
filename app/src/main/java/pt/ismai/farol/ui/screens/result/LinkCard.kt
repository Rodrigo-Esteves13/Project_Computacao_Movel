package pt.ismai.farol.ui.screens.result

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.ismai.farol.R
import pt.ismai.farol.data.repository.mainBrowserFlow
import pt.ismai.farol.ui.components.LocalVerdictLevels
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.ui.screens.common.ConfirmDialog
import pt.ismai.farol.ui.screens.link.BrowserButtons
import pt.ismai.farol.ui.screens.link.GuardedBrowserButtons
import pt.ismai.farol.util.browsers
import pt.ismai.farol.util.mainFirst
import pt.ismai.farol.util.openIn

private const val LINK_LINES = 3

/**
 * The link the user came from, after its site was analyzed: not opening it is the main answer.
 * Opening it asks again unless the result was good, and after a critical one no browser is offered
 * until the user says they are sure. [reference] is the score with Farol's own settings, if the user
 * changed them: it also counts here. [onLeave] goes back to the other app.
 */
@Composable
internal fun LinkCard(link: String, score: Int?, imitation: Boolean, reference: Int? = null, onLeave: () -> Unit) {
    val levels = LocalVerdictLevels.current
    val context = LocalContext.current
    val main by remember(context) { context.mainBrowserFlow() }.collectAsStateWithLifecycle(initialValue = null)
    val browsers = remember(context, main) { context.browsers().mainFirst(main) }
    // The package name, because it survives a rotation.
    var confirming by rememberSaveable(link) { mutableStateOf<String?>(null) }
    fun open(packageName: String) {
        val browser = browsers.firstOrNull { it.packageName == packageName }
        if (browser == null || !context.openIn(browser, link.toUri())) {
            Toast.makeText(context, R.string.link_not_opened, Toast.LENGTH_LONG).show()
        }
    }
    Card(Modifier.fillMaxWidth().neonEdge()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.result_link_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
            )
            Text(link, maxLines = LINK_LINES, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.result_link_text), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onLeave, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.result_link_leave))
            }
            if (levels.needsConfirmation(score, reference)) {
                GuardedBrowserButtons(link, browsers) { open(it.packageName) }
            } else {
                BrowserButtons(browsers) { browser ->
                    if (levels.isGood(score, imitation, reference)) open(browser.packageName) else confirming = browser.packageName
                }
            }
        }
    }
    confirming?.let { packageName ->
        ConfirmDialog(
            title = R.string.result_link_confirm_title,
            target = stringResource(levels.text(score, imitation, reference)),
            onConfirm = {
                confirming = null
                open(packageName)
            },
            onCancel = { confirming = null },
            confirmLabel = R.string.result_link_confirm,
        )
    }
}
