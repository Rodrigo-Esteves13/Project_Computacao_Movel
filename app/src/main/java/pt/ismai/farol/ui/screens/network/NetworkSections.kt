package pt.ismai.farol.ui.screens.network

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import pt.ismai.farol.domain.ScoreWeights
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.components.color
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.heightIn
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.domain.CveNames
import pt.ismai.farol.domain.model.CveDetails

/** A server can have thousands of CVEs: the list has its own height and draws only what is visible. */
private val CVE_LIST_HEIGHT = 320.dp
private const val CVE_PAGE = "https://nvd.nist.gov/vuln/detail/"

/** A titled card of the network screen. */
@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().neonEdge()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun PortsSection(ports: List<Int>) {
    Section(stringResource(R.string.network_ports)) {
        if (ports.isEmpty()) Text(stringResource(R.string.network_no_ports))
        ports.forEach { PortRow(it) }
    }
}

@Composable
internal fun PortRow(port: Int) {
    // Same rule as the score: the usual server ports are fine, any other deserves a look.
    val state = if (port in ScoreWeights.EXPECTED_PORTS) CheckState.OK else CheckState.WARNING
    Row(verticalAlignment = Alignment.CenterVertically) {
        StateIcon(state)
        Column(Modifier.padding(start = 12.dp)) {
            Text(stringResource(R.string.network_port, port), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(portRes(port)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** What usually listens on a port and why it matters when it can be reached. */
@StringRes
internal fun portRes(port: Int): Int = when (port) {
    21 -> R.string.port_ftp
    22 -> R.string.port_ssh
    23 -> R.string.port_telnet
    25, 465, 587 -> R.string.port_smtp
    53 -> R.string.port_dns
    80 -> R.string.port_http
    110, 143, 993, 995 -> R.string.port_mail
    123 -> R.string.port_ntp
    139, 445 -> R.string.port_smb
    443 -> R.string.port_https
    554 -> R.string.port_rtsp
    1433, 3306, 5432, 6379, 27017 -> R.string.port_database
    3389 -> R.string.port_rdp
    5000 -> R.string.port_upnp
    7547 -> R.string.port_tr069
    8080, 8443 -> R.string.port_web_alt
    else -> R.string.port_unknown
}

@Composable
internal fun CveSection(cves: List<String>, onCve: (String) -> Unit) {
    Section(stringResource(R.string.network_cves)) {
        if (cves.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateIcon(CheckState.OK, withDescription = false)
                Text(stringResource(R.string.network_no_cves), Modifier.padding(start = 12.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateIcon(CheckState.FAIL, withDescription = false)
                Text(
                    pluralStringResource(R.plurals.network_cve_count, cves.size, cves.size),
                    Modifier.padding(start = 12.dp),
                    color = CheckState.FAIL.color(),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = CVE_LIST_HEIGHT).testTag("cves")) {
                items(cves) { id -> TextButton(onClick = { onCve(id) }) { Text(id) } }
            }
        }
    }
}

@Composable
internal fun CveDialog(state: CveUiState, onClose: () -> Unit, onRetry: (String) -> Unit) {
    val id = when (state) {
        CveUiState.Hidden -> return
        is CveUiState.Loading -> state.id
        is CveUiState.Loaded -> state.id
        is CveUiState.Error -> state.id
    }
    val browser = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(id) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    is CveUiState.Loaded -> CveText(state.details)
                    is CveUiState.Error -> {
                        Text(stringResource(state.message), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { onRetry(id) }) { Text(stringResource(R.string.network_button_retry)) }
                    }
                    else -> CircularProgressIndicator()
                }
            }
        },
        confirmButton = {
            // Only a well-formed identifier becomes part of the address.
            if (CveNames.isValid(id)) {
                // A device without a browser throws: the dialog then simply stays open.
                TextButton(onClick = { runCatching { browser.openUri(CVE_PAGE + id) } }) {
                    Text(stringResource(R.string.network_cve_open))
                }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.network_close)) } },
    )
}

@Composable
private fun CveText(details: CveDetails?) {
    if (details == null) {
        Text(stringResource(R.string.network_cve_unknown))
        return
    }
    val score = details.score
    val severity = if (score == null) {
        stringResource(R.string.network_cve_no_score)
    } else {
        val band = stringResource(severityRes(CveNames.severity(score, details.cvssVersion)))
        stringResource(R.string.network_cve_score, band, details.cvssVersion.toString(), score.toString())
    }
    Text(severity, style = MaterialTheme.typography.titleSmall)
    Text(details.summary.ifBlank { stringResource(R.string.network_cve_no_summary) })
}

@StringRes
private fun severityRes(severity: CveNames.Severity): Int = when (severity) {
    CveNames.Severity.NONE -> R.string.severity_none
    CveNames.Severity.LOW -> R.string.severity_low
    CveNames.Severity.MEDIUM -> R.string.severity_medium
    CveNames.Severity.HIGH -> R.string.severity_high
    CveNames.Severity.CRITICAL -> R.string.severity_critical
}
