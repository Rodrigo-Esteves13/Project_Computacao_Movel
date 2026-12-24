package pt.ismai.farol.ui.screens.network

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import pt.ismai.farol.ui.screens.common.readableWidth
import pt.ismai.farol.ui.theme.STATE_TINT
import pt.ismai.farol.domain.model.Check
import androidx.compose.material3.CardDefaults
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.components.color
import pt.ismai.farol.ui.screens.common.ErrorWithRetry
import androidx.compose.ui.platform.LocalFocusManager
import pt.ismai.farol.ui.components.SearchField
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.domain.model.NetworkResult
import pt.ismai.farol.ui.components.CheckCard
import pt.ismai.farol.ui.screens.common.BackTopBar
import androidx.annotation.StringRes
import pt.ismai.farol.domain.model.ConnectionType

@Composable
fun NetworkScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: NetworkViewModel = viewModel(factory = NetworkViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val cve by vm.cve.collectAsStateWithLifecycle()
    NetworkContent(
        state, onCheck = { vm.check() }, onBack = onBack, onLookUp = { vm.lookUp(it) },
        onCve = vm::openCve, onRetry = vm::retry,
    )
    CveDialog(cve, onClose = vm::closeCve, onRetry = vm::openCve)
}

@Composable
internal fun NetworkContent(
    state: NetworkUiState,
    onCheck: () -> Unit,
    onBack: () -> Unit,
    onLookUp: (String) -> Unit = {},
    onCve: (String) -> Unit = {},
    onRetry: () -> Unit = {},
) {
    Scaffold(topBar = { BackTopBar(stringResource(R.string.network_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).readableWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.network_description), style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onCheck,
                enabled = state !is NetworkUiState.Loading,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.network_button)) }
            LookUpField(enabled = state !is NetworkUiState.Loading, onLookUp = onLookUp)
            NetworkBody(state, onCve, onRetry)
        }
    }
}

@Composable
private fun NetworkBody(state: NetworkUiState, onCve: (String) -> Unit, onRetry: () -> Unit) {
    when (state) {
        NetworkUiState.Initial -> Unit
        NetworkUiState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.network_checking), Modifier.padding(start = 16.dp))
        }
        is NetworkUiState.Error -> ErrorWithRetry(state.message, onRetry)
        is NetworkUiState.Success -> NetworkData(state.result, onCve)
    }
}

@Composable
private fun LookUpField(enabled: Boolean, onLookUp: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val send = {
        if (enabled && input.isNotBlank()) {
            focus.clearFocus() // closes the keyboard, which would hide the answer
            onLookUp(input)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.network_lookup_text), style = MaterialTheme.typography.bodyMedium)
        SearchField(input, { input = it }, send, Modifier.fillMaxWidth())
        OutlinedButton(onClick = send, enabled = enabled && input.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.network_lookup_button))
        }
    }
}

@Composable
private fun NetworkData(r: NetworkResult, onCve: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val type = r.connectionType
                DataRow(stringResource(if (type != null) R.string.network_ip else R.string.network_address), r.publicIp)
                if (type != null) DataRow(stringResource(R.string.network_connection), stringResource(connectionRes(type)))
                if (r.hostnames.isNotEmpty()) {
                    DataRow(stringResource(R.string.network_hostnames), r.hostnames.joinToString("\n"))
                }
            }
        }
        if (r.hasRecord) {
            VerdictBanner(r.exposure)
            NetworkRecord(r, onCve)
        } else {
            // No record: "no known ports", never a verdict, and the reason why that is not "safe".
            PortsSection(emptyList())
            // Only the device's own address has a connection type.
            val reason = if (r.connectionType != null) R.string.network_no_record else R.string.network_no_record_other
            Text(
                stringResource(reason),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun NetworkRecord(r: NetworkResult, onCve: (String) -> Unit) {
    PortsSection(r.ports)
    if (r.software.isNotEmpty()) {
        Section(stringResource(R.string.network_software)) {
            Text(r.software.joinToString("\n"), style = MaterialTheme.typography.bodyMedium)
        }
    }
    CveSection(r.cves, onCve)
    Text(stringResource(R.string.network_source), style = MaterialTheme.typography.bodySmall)
}

/** The answer in one glance, before the details. */
@Composable
private fun VerdictBanner(check: Check) {
    val state = check.state
    val text = when (state) {
        CheckState.OK -> R.string.network_verdict_ok
        CheckState.WARNING -> R.string.network_verdict_warning
        CheckState.FAIL -> R.string.network_verdict_fail
        CheckState.UNAVAILABLE -> {
            CheckCard(check, onClick = null, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            return
        }
    }
    // Merged and live: TalkBack reads the answer when it arrives.
    Card(
        Modifier.fillMaxWidth().neonEdge(state.color())
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(containerColor = state.color().copy(alpha = STATE_TINT)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            StateIcon(state, Modifier.size(40.dp), withDescription = false)
            Column(Modifier.padding(start = 16.dp)) {
                Text(stringResource(text), color = state.color(), style = MaterialTheme.typography.titleMedium)
                Text(check.summary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@StringRes
internal fun connectionRes(type: ConnectionType): Int = when (type) {
    ConnectionType.WIFI -> R.string.network_type_wifi
    ConnectionType.MOBILE -> R.string.network_type_mobile
    ConnectionType.ETHERNET -> R.string.network_type_ethernet
    ConnectionType.OTHER -> R.string.network_type_other
    ConnectionType.NONE -> R.string.network_type_none
}

@Composable
private fun DataRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
