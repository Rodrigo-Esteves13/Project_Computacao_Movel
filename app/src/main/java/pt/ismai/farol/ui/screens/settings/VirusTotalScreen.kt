package pt.ismai.farol.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.readableWidth

/** Only the VirusTotal key, opened from a result that lacks it. Back returns to that result. */
@Composable
fun VirusTotalScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_vt_title), onBack) }) { padding ->
        Column(Modifier.padding(padding).readableWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            (state as? SettingsUiState.Ready)?.let {
                SettingsCard { VirusTotalSection(it.hasVirusTotalKey, vm::saveVirusTotalKey) }
            }
        }
    }
}
