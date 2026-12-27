package pt.ismai.farol.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.cleanApiKey
import pt.ismai.farol.domain.looksLikeVirusTotalKey
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.components.color
import pt.ismai.farol.ui.screens.common.AccountNote
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.ConfirmDialog
import pt.ismai.farol.ui.screens.common.readableWidth

/** VirusTotal shows the signed-in user their key here, after the sign-in page if needed. */
private const val VT_KEY_PAGE = "https://www.virustotal.com/gui/my-apikey"

/** The card in Settings: whether there is a key ([hasKey] is null until known) and the way to its screen. */
@Composable
internal fun VirusTotalSection(hasKey: Boolean?, onOpen: () -> Unit) {
    SectionTitle(R.string.settings_vt_title, Icons.Filled.Key)
    when (hasKey) {
        null -> BodyText(R.string.settings_vt_loading)
        true -> KeySaved(R.string.settings_vt_saved)
        false -> BodyText(R.string.settings_vt_text)
    }
    OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (hasKey == false) R.string.settings_vt_add else R.string.settings_vt_manage))
    }
}

/** Everything about the VirusTotal key. Opened from Settings or from a result that lacks it; back returns there. */
@Composable
fun VirusTotalScreen(container: AppContainer, onBack: () -> Unit, onSignIn: () -> Unit) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    VirusTotalScreen(vm, onBack, onSignIn)
}

@Composable
internal fun VirusTotalScreen(vm: SettingsViewModel, onBack: () -> Unit, onSignIn: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val change by vm.keyChange.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_vt_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).readableWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val ready = state as? SettingsUiState.Ready
            when {
                ready?.session is AuthSession.SignedOut -> AccountNote(R.string.settings_vt_account, onSignIn)
                ready?.hasVirusTotalKey == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                else -> SettingsCard {
                    change?.let { KeyChangeNote(it) }
                    if (ready.hasVirusTotalKey) {
                        SavedKey(onSave = vm::saveVirusTotalKey, onStart = vm::forgetKeyChange)
                    } else {
                        NewKey(vm::saveVirusTotalKey)
                    }
                }
            }
        }
    }
}

@Composable
private fun NewKey(onSave: (String) -> Unit) {
    BodyText(R.string.settings_vt_text)
    BodyText(R.string.settings_vt_steps)
    KeyForm(onSave)
}

/** The saved key is never shown again: the user can only put another in its place or remove it. */
@Composable
private fun SavedKey(onSave: (String) -> Unit, onStart: () -> Unit) {
    var replacing by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    KeySaved(R.string.settings_vt_saved)
    if (replacing) {
        BodyText(R.string.settings_vt_replace_text)
        KeyForm(onSave = { replacing = false; onSave(it) })
        OutlinedButton(onClick = { replacing = false }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_vt_keep))
        }
    } else {
        OutlinedButton(onClick = { onStart(); replacing = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_vt_replace))
        }
        OutlinedButton(onClick = { onStart(); removing = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_vt_remove))
        }
    }
    if (removing) {
        ConfirmDialog(
            title = R.string.settings_vt_remove_title,
            target = stringResource(R.string.settings_vt_remove_text),
            onConfirm = { removing = false; onSave("") },
            onCancel = { removing = false },
            confirmLabel = R.string.settings_vt_remove_confirm,
        )
    }
}

/** The way to the page with the key and the field for it. */
@Composable
private fun KeyForm(onSave: (String) -> Unit) {
    // remember, not rememberSaveable: a secret is never written to the saved state.
    var key by remember { mutableStateOf("") }
    val browser = LocalUriHandler.current
    TextButton(onClick = { runCatching { browser.openUri(VT_KEY_PAGE) } }) {
        Text(stringResource(R.string.settings_vt_open))
    }
    OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        label = { Text(stringResource(R.string.settings_vt_field)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    if (key.isNotEmpty() && !looksLikeVirusTotalKey(key)) {
        Text(
            stringResource(R.string.settings_vt_unusual),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = CheckState.WARNING.color(),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Button(
        onClick = { onSave(key); key = "" },
        enabled = cleanApiKey(key).isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.settings_vt_save))
    }
}

@Composable
private fun KeyChangeNote(change: KeyChange) {
    val text = when (change) {
        KeyChange.SAVED -> R.string.settings_vt_change_saved
        KeyChange.REMOVED -> R.string.settings_vt_change_removed
        KeyChange.FAILED -> R.string.settings_vt_change_failed
    }
    Text(
        stringResource(text),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (change == KeyChange.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** A saved key is shown as done, so it is clear at a glance that there is nothing left to do. */
@Composable
private fun KeySaved(@StringRes text: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StateIcon(CheckState.OK, Modifier.padding(end = 8.dp), withDescription = false)
        BodyText(text)
    }
}

@Composable
private fun BodyText(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
}
