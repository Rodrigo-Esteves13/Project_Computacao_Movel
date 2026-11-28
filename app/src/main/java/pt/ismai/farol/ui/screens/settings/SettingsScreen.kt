package pt.ismai.farol.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.screens.auth.messageRes
import pt.ismai.farol.ui.screens.common.BackTopBar

private data class AboutSection(@StringRes val title: Int, @StringRes val text: Int)

private val ABOUT_SECTIONS = listOf(
    AboutSection(R.string.settings_about_passive_title, R.string.settings_about_passive_text),
    AboutSection(R.string.settings_about_third_parties_title, R.string.settings_about_third_parties_text),
    AboutSection(R.string.settings_about_data_title, R.string.settings_about_data_text),
    AboutSection(R.string.settings_about_limits_title, R.string.settings_about_limits_text),
)

@StringRes
private fun ThemePref.labelRes(): Int = when (this) {
    ThemePref.SYSTEM -> R.string.settings_theme_system
    ThemePref.DARK -> R.string.settings_theme_dark
    ThemePref.LIGHT -> R.string.settings_theme_light
}

@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state is SettingsUiState.Ready) {
                val ready = state as SettingsUiState.Ready
                ThemeSection(ready.theme, vm::chooseTheme)
                TimeoutSection(ready.timeoutSeconds, vm::chooseTimeout)
                // Favorites only live in an account, so the background check needs one.
                if (ready.session is AuthSession.SignedIn) DailyCheckSection(ready.dailyCheck, vm::chooseDailyCheck)
                (ready.session as? AuthSession.SignedIn)?.let {
                    AccountSection(it.user.email.orEmpty(), vm)
                }
            }
            AboutPrivacy()
        }
    }
}

@Composable
private fun ThemeSection(current: ThemePref, onChoose: (ThemePref) -> Unit) {
    SectionTitle(R.string.settings_theme)
    ThemePref.entries.forEach { theme ->
        RadioOption(stringResource(theme.labelRes()), theme == current) { onChoose(theme) }
    }
}

@Composable
private fun TimeoutSection(current: Int, onChoose: (Int) -> Unit) {
    SectionTitle(R.string.settings_timeout)
    TIMEOUT_OPTIONS_SECONDS.forEach { seconds ->
        RadioOption(stringResource(R.string.settings_timeout_value, seconds), seconds == current) {
            onChoose(seconds)
        }
    }
}

@Composable
private fun DailyCheckSection(enabled: Boolean, onChoose: (Boolean) -> Unit) {
    val context = LocalContext.current
    // Android 13 and later: the user must allow notifications, or the alert would never show.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onChoose(true)
    }
    fun change(on: Boolean) {
        val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else onChoose(on)
    }
    SectionTitle(R.string.settings_daily_title)
    Row(
        Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = ::change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.settings_daily_text),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(end = 16.dp),
        )
        Switch(checked = enabled, onCheckedChange = null)
    }
}

@Composable
private fun AccountSection(email: String, vm: SettingsViewModel) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val error by vm.accountError.collectAsStateWithLifecycle()
    val deleting by vm.deleting.collectAsStateWithLifecycle()
    SectionTitle(R.string.settings_account)
    Text(stringResource(R.string.settings_account_email, email), style = MaterialTheme.typography.bodyMedium)
    error?.let { Text(stringResource(it.messageRes()), color = MaterialTheme.colorScheme.error) }
    OutlinedButton(onClick = vm::signOut, enabled = !deleting, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_sign_out))
    }
    Button(
        onClick = { vm.dismissAccountError(); confirming = true },
        enabled = !deleting,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(if (deleting) R.string.settings_deleting else R.string.settings_delete_account))
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.settings_delete_title)) },
            text = { Text(stringResource(R.string.settings_delete_text)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; vm.deleteAccount() }) {
                    Text(stringResource(R.string.settings_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.settings_delete_cancel)) }
            },
        )
    }
}

@Composable
private fun AboutPrivacy() {
    SectionTitle(R.string.settings_about)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ABOUT_SECTIONS.forEach { section ->
                Column {
                    Text(stringResource(section.title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(section.text), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(@StringRes title: Int) {
    Text(
        stringResource(title),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun RadioOption(label: String, selected: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, onClick = onChoose, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
    }
}
