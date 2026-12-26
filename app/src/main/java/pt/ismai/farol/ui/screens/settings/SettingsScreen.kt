package pt.ismai.farol.ui.screens.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.domain.AuthUser
import pt.ismai.farol.domain.cleanApiKey
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.domain.model.ThemePref
import pt.ismai.farol.ui.components.Cue
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.components.color
import pt.ismai.farol.ui.components.neonEdge
import pt.ismai.farol.ui.components.rememberFeedback
import pt.ismai.farol.ui.components.setUiSounds
import pt.ismai.farol.ui.components.setUiVibration
import pt.ismai.farol.ui.components.soundBlockedReason
import pt.ismai.farol.ui.components.touchVibrationOff
import pt.ismai.farol.ui.components.uiSoundsFlow
import pt.ismai.farol.ui.components.uiVibrationFlow
import pt.ismai.farol.ui.screens.auth.messageRes
import pt.ismai.farol.ui.screens.common.AccountNote
import pt.ismai.farol.ui.screens.common.BackTopBar
import pt.ismai.farol.ui.screens.common.readableWidth
import pt.ismai.farol.work.favoriteAlertsAllowed

/** VirusTotal shows the signed-in user their key here, after the sign-in page if needed. */
private const val VT_KEY_PAGE = "https://www.virustotal.com/gui/my-apikey"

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
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onScoreSettings: () -> Unit = {},
    onSignIn: () -> Unit = {},
    onTrusted: () -> Unit = {},
) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).readableWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state is SettingsUiState.Ready) {
                val ready = state as SettingsUiState.Ready
                SettingsCard { LinksSection() }
                SettingsCard { MainBrowserSection() }
                SettingsCard { TrustedSection(onTrusted) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) SettingsCard { LanguageSection() }
                SettingsCard { ThemeSection(ready.theme, vm::chooseTheme) }
                if (ready.session is AuthSession.SignedOut) AccountNote(R.string.settings_account_none, onSignIn)
                // Before the advanced cards: most people who change anything here are after the key.
                if (ready.session is AuthSession.SignedIn) {
                    SettingsCard { VirusTotalSection(ready.hasVirusTotalKey, vm::saveVirusTotalKey) }
                }
                SettingsCard { TimeoutSection(ready.timeoutSeconds, vm::chooseTimeout) }
                SettingsCard { ScoreSection(onScoreSettings) }
                SettingsCard { SoundsSection() }
                // Favorites only live in an account, so the background check needs one.
                if (ready.session is AuthSession.SignedIn) {
                    SettingsCard { DailyCheckSection(ready.dailyCheck, vm::chooseDailyCheck) }
                }
                (ready.session as? AuthSession.SignedIn)?.let {
                    SettingsCard { AccountSection(it.user, vm) }
                }
            } else {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
            SettingsCard { AboutPrivacy() }
        }
    }
}

/** Android 13 and later keep one language for each app; before that, Farol follows the phone. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LanguageSection() {
    val context = LocalContext.current
    SectionTitle(R.string.settings_language, Icons.Filled.Language)
    Text(stringResource(R.string.settings_language_text), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(
        onClick = {
            val page = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
            // A few phones do not have this page.
            runCatching { context.startActivity(page) }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.settings_language_change))
    }
}

@Composable
private fun ThemeSection(current: ThemePref, onChoose: (ThemePref) -> Unit) {
    SectionTitle(R.string.settings_theme, Icons.Filled.Palette)
    ThemePref.entries.forEach { theme ->
        RadioOption(stringResource(theme.labelRes()), theme == current) { onChoose(theme) }
    }
}

@Composable
private fun TimeoutSection(current: Int, onChoose: (Int) -> Unit) {
    SectionTitle(R.string.settings_timeout, Icons.Filled.Timer)
    TIMEOUT_OPTIONS_SECONDS.forEach { seconds ->
        RadioOption(stringResource(R.string.settings_timeout_value, seconds), seconds == current) {
            onChoose(seconds)
        }
    }
}

/** The small sounds and vibrations that answer a touch, and why the sounds may not be heard. */
@Composable
private fun SoundsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sounds by remember(context) { context.uiSoundsFlow() }.collectAsStateWithLifecycle(initialValue = true)
    val vibration by remember(context) { context.uiVibrationFlow() }.collectAsStateWithLifecycle(initialValue = true)
    val feedback = rememberFeedback()
    var blocked by remember { mutableStateOf(context.soundBlockedReason()) }
    var touchOff by remember { mutableStateOf(context.touchVibrationOff()) }
    // The user may leave to change the volume or the vibration and come back.
    LifecycleResumeEffect(context) {
        blocked = context.soundBlockedReason()
        touchOff = context.touchVibrationOff()
        onPauseOrDispose {}
    }
    SectionTitle(R.string.settings_sounds_title, Icons.Filled.GraphicEq)
    SwitchRow(R.string.settings_sounds_text, sounds) { scope.launch { context.setUiSounds(it) } }
    blocked?.takeIf { sounds }?.let { PhoneSettingNote(it) }
    SwitchRow(R.string.settings_vibration_text, vibration) { scope.launch { context.setUiVibration(it) } }
    if (vibration && touchOff) PhoneSettingNote(R.string.settings_vibration_touch_off)
    OutlinedButton(
        onClick = {
            blocked = context.soundBlockedReason()
            feedback.play(Cue.SUCCESS)
        },
        enabled = sounds || vibration,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.settings_feedback_test))
    }
}

/** Says which setting of the phone keeps Farol quiet. */
@Composable
private fun PhoneSettingNote(@StringRes text: Int) {
    Text(
        stringResource(text),
        color = CheckState.WARNING.color(),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun SwitchRow(@StringRes text: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(text),
            modifier = Modifier.weight(1f).padding(end = 16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun ScoreSection(onOpen: () -> Unit) {
    SectionTitle(R.string.score_settings_section, Icons.Filled.Tune)
    Text(stringResource(R.string.score_settings_summary), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.score_settings_open))
    }
}

/** The user's own VirusTotal key. The saved value is never shown again. */
@Composable
internal fun VirusTotalSection(hasKey: Boolean, onSave: (String) -> Unit) {
    // remember, not rememberSaveable: a secret is never written to the saved state.
    var key by remember { mutableStateOf("") }
    val browser = LocalUriHandler.current
    SectionTitle(R.string.settings_vt_title, Icons.Filled.Key)
    // A saved key is shown as done, so it is clear at a glance that there is nothing left to do.
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (hasKey) StateIcon(CheckState.OK, Modifier.padding(end = 8.dp), withDescription = false)
        Text(
            stringResource(if (hasKey) R.string.settings_vt_saved else R.string.settings_vt_text),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Text(stringResource(R.string.settings_vt_steps), style = MaterialTheme.typography.bodyMedium)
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
    Button(
        onClick = { onSave(key); key = "" },
        enabled = cleanApiKey(key).isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.settings_vt_save))
    }
    if (hasKey) {
        OutlinedButton(onClick = { onSave("") }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_vt_remove))
        }
    }
}

@Composable
private fun DailyCheckSection(saved: Boolean, onChoose: (Boolean) -> Unit) {
    val context = LocalContext.current
    fun notificationsAllowed() = favoriteAlertsAllowed(context)
    var allowed by remember { mutableStateOf(notificationsAllowed()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    // The user can block the notifications in the system settings at any time: read again on return.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = notificationsAllowed() }
    // Android 13 and later: the user must allow notifications, or the alert would never show.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = notificationsAllowed()
        denied = !granted
        if (granted) onChoose(true)
    }
    fun change(on: Boolean) {
        val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else onChoose(on)
    }
    val view = dailyCheckView(saved, allowed, denied)
    SectionTitle(R.string.settings_daily_title, Icons.Filled.Notifications)
    Row(
        Modifier.fillMaxWidth().toggleable(view.checked, role = Role.Switch, onValueChange = ::change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.settings_daily_text),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(end = 16.dp),
        )
        Switch(checked = view.checked, onCheckedChange = null)
    }
    if (view.blocked) {
        Text(
            stringResource(R.string.notification_blocked),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(onClick = { openNotificationSettings(context) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.notification_open_settings))
        }
    }
}

/** The system screen where the user allows or blocks Farol's notifications. */
private fun openNotificationSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

@Composable
private fun AccountSection(user: AuthUser, vm: SettingsViewModel) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val error by vm.accountError.collectAsStateWithLifecycle()
    val deleting by vm.deleting.collectAsStateWithLifecycle()
    SectionTitle(R.string.settings_account, Icons.Filled.Person)
    Text(stringResource(R.string.settings_account_email, user.email.orEmpty()), style = MaterialTheme.typography.bodyMedium)
    if (!user.emailConfirmed) ConfirmEmail(vm)
    error?.let {
        Text(
            stringResource(it.messageRes()),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
    }
    OutlinedButton(onClick = vm::signOut, enabled = !deleting, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_sign_out))
    }
    Button(
        onClick = { vm.dismissAccountError(); confirming = true },
        enabled = !deleting,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(if (deleting) R.string.settings_deleting else R.string.settings_delete_account))
    }
    if (confirming) {
        DeleteAccountDialog(
            onConfirm = { password -> confirming = false; vm.deleteAccount(password) },
            onCancel = { confirming = false },
        )
    }
}

/** With a typo in the address, a forgotten password could never be recovered. */
@Composable
private fun ConfirmEmail(vm: SettingsViewModel) {
    val sent by vm.confirmationSent.collectAsStateWithLifecycle()
    LifecycleResumeEffect(vm) {
        vm.refreshConfirmation()
        onPauseOrDispose {}
    }
    Text(
        stringResource(if (sent) R.string.settings_email_sent else R.string.settings_email_unconfirmed),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
    )
    OutlinedButton(onClick = vm::sendConfirmation, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_email_send))
    }
}

/** Asks for the password again: Firebase needs a recent sign-in to delete an account. */
@Composable
internal fun DeleteAccountDialog(onConfirm: (password: String) -> Unit, onCancel: () -> Unit) {
    // remember, not rememberSaveable: a password is never written to the saved state.
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.settings_delete_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.settings_delete_text))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.settings_delete_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = password.isNotEmpty()) {
                Text(stringResource(R.string.settings_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.settings_delete_cancel)) }
        },
    )
}

@Composable
private fun AboutPrivacy() {
    SectionTitle(R.string.settings_about, Icons.Filled.Info)
    AboutRows()
}

/** Also shown by the account screen, before there is an account. */
@Composable
internal fun AboutRows() {
    ABOUT_SECTIONS.forEach { AboutRow(it) }
}

@Composable
private fun AboutRow(section: AboutSection) {
    var open by rememberSaveable(section.title) { mutableStateOf(false) }
    Column(Modifier.animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().toggleable(open, role = Role.Button) { open = it }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(section.title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        if (open) Text(stringResource(section.text), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().neonEdge()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun SectionTitle(@StringRes title: Int, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(title),
            Modifier.padding(start = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
internal fun RadioOption(label: String, selected: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, onClick = onChoose, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
    }
}
