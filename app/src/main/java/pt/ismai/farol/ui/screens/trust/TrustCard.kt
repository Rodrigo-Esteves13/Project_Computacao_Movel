package pt.ismai.farol.ui.screens.trust

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.ismai.farol.R
import pt.ismai.farol.domain.TrustedSite
import pt.ismai.farol.domain.TrustedSites
import pt.ismai.farol.domain.TrustedSitesRepository
import pt.ismai.farol.ui.components.LocalVerdictLevels
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.ui.screens.settings.RadioOption

/**
 * Under a finished result: stop asking about this site, or start again. A critical result does not invite
 * the user to trust the site; one that is already trusted can still be removed.
 */
@Composable
internal fun TrustCard(trusted: TrustedSitesRepository, target: String, score: Int?, imitation: Boolean, reference: Int?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val levels = LocalVerdictLevels.current
    val sites by trusted.trustedSites.collectAsStateWithLifecycle(initialValue = null)
    var asking by rememberSaveable(target) { mutableStateOf(false) }
    val covered = TrustedSites.find(target, sites ?: return)
    if (covered == null && (!TrustedSites.canTrust(target) || levels.needsConfirmation(score, reference))) return
    Card(Modifier.fillMaxWidth().neonEdge()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (covered == null) R.string.trust_card_title else R.string.trust_card_on),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
            )
            if (covered == null) {
                Text(stringResource(R.string.trust_card_text), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { asking = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.trust_add))
                }
            } else {
                Text(trustedText(covered), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { scope.launch { trusted.stopTrusting(covered.host) } }) {
                    Text(stringResource(R.string.trust_remove_site, covered.host))
                }
            }
        }
    }
    if (asking) {
        TrustDialog(
            host = TrustedSites.hostOf(target),
            warning = if (levels.isGood(score, imitation, reference)) null else levels.text(score, imitation, reference),
            onTrust = { subdomains ->
                asking = false
                scope.launch { trusted.add(TrustedSite(TrustedSites.hostOf(target), subdomains), context) }
            },
            onCancel = { asking = false },
        )
    }
}

/** Says so when the list is full. */
internal suspend fun TrustedSitesRepository.add(site: TrustedSite, context: Context) {
    if (!trust(site)) Toast.makeText(context, R.string.trust_full, Toast.LENGTH_LONG).show()
}

@Composable
internal fun trustedText(site: TrustedSite): String =
    stringResource(if (site.withSubdomains) R.string.trust_with_subdomains else R.string.trust_only_site, site.host)

/**
 * Says what trusting changes and asks how far it goes: only the site, unless the user takes the risk of
 * its subdomains. [warning]: what Farol has against the site.
 */
@Composable
internal fun TrustDialog(host: String, warning: Int?, onTrust: (subdomains: Boolean) -> Unit, onCancel: () -> Unit) {
    var subdomains by rememberSaveable(host) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.trust_dialog_title, host)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                if (warning != null) Text(stringResource(warning), color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.trust_dialog_text))
                if (TrustedSites.canIncludeSubdomains(host)) {
                    RadioOption(stringResource(R.string.trust_only_site, host), !subdomains) { subdomains = false }
                    RadioOption(stringResource(R.string.trust_with_subdomains, host), subdomains) { subdomains = true }
                    if (subdomains) {
                        Text(stringResource(R.string.trust_subdomains_danger), color = MaterialTheme.colorScheme.error)
                        Text(stringResource(R.string.trust_subdomains_note), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onTrust(subdomains) }) {
                Text(stringResource(if (warning == null && !subdomains) R.string.trust_confirm else R.string.trust_confirm_anyway))
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}
