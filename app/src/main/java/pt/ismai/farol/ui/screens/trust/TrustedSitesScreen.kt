package pt.ismai.farol.ui.screens.trust

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.ismai.farol.R
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.Lookalike
import pt.ismai.farol.domain.TargetNormalizer
import pt.ismai.farol.domain.TrustedSite
import pt.ismai.farol.domain.TrustedSites
import pt.ismai.farol.domain.TrustedSitesRepository
import pt.ismai.farol.domain.wasCritical
import pt.ismai.farol.ui.components.EmptyState
import pt.ismai.farol.ui.components.LocalVerdictLevels
import pt.ismai.farol.ui.components.SearchField
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.readableWidth

private const val HISTORY_WAIT_MS = 1_500L

/** The sites whose links open without a question. The user can add, change and remove them. */
@Composable
internal fun TrustedSitesScreen(trusted: TrustedSitesRepository, analyses: AnalysisRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val levels = LocalVerdictLevels.current
    val sites by trusted.trustedSites.collectAsStateWithLifecycle(initialValue = null)
    var input by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var critical by rememberSaveable { mutableStateOf(false) }

    fun add() {
        val target = TargetNormalizer.parse(input)?.value
        error = when {
            target == null -> R.string.favorites_error_invalid
            !TrustedSites.canTrust(target) -> R.string.trust_refused
            else -> null
        }
        if (target == null || error != null) return
        scope.launch {
            critical = analyses.wasCritical(target, levels, HISTORY_WAIT_MS)
            adding = target
        }
    }

    Scaffold(topBar = { BackTopBar(stringResource(R.string.trust_title), onBack) }) { padding ->
        LazyColumn(
            Modifier.padding(padding).readableWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Text(stringResource(R.string.trust_intro), style = MaterialTheme.typography.bodyMedium) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchField(
                        value = input,
                        onChange = { input = it; error = null },
                        onSearch = ::add,
                        modifier = Modifier.weight(1f),
                        error = error?.let { stringResource(it) },
                    )
                    Button(onClick = ::add, modifier = Modifier.padding(top = 12.dp)) {
                        Text(stringResource(R.string.favorites_add))
                    }
                }
            }
            if (sites?.isEmpty() == true) {
                item { EmptyState(Icons.Filled.VerifiedUser, stringResource(R.string.trust_empty)) }
            }
            items(sites.orEmpty(), key = { it.host }) { site ->
                TrustedRow(site) { scope.launch { trusted.stopTrusting(site.host) } }
            }
        }
    }
    adding?.let { target ->
        TrustDialog(
            host = TrustedSites.hostOf(target),
            warning = when {
                critical -> R.string.link_known_critical
                Lookalike.detect(target) != null -> R.string.verdict_imitation
                else -> null
            },
            onTrust = { subdomains ->
                adding = null
                input = ""
                scope.launch { trusted.add(TrustedSite(TrustedSites.hostOf(target), subdomains, critical), context) }
            },
            onCancel = { adding = null },
        )
    }
}

@Composable
private fun TrustedRow(site: TrustedSite, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth().neonEdge()) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                Text(trustedText(site))
                if (site.withSubdomains) {
                    Text(
                        stringResource(R.string.trust_subdomains_risk),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.trust_remove_site, site.host))
            }
        }
    }
}
