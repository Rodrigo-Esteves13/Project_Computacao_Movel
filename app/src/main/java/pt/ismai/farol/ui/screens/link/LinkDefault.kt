package pt.ismai.farol.ui.screens.link

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pt.ismai.farol.R
import pt.ismai.farol.data.repository.farolDataStore
import pt.ismai.farol.util.opensLinksByDefault

private val INTRO_SEEN_KEY = booleanPreferencesKey("links_intro_seen")

/** Whether the question of the first use was already answered on this phone. */
internal fun Context.linksIntroSeenFlow(): Flow<Boolean> =
    farolDataStore.data.catch { }.map { it[INTRO_SEEN_KEY] ?: false }

internal suspend fun Context.setLinksIntroSeen(seen: Boolean) {
    farolDataStore.edit { it[INTRO_SEEN_KEY] = seen }
}

/** [on]: links tapped in other apps come to Farol. [ask]: lets the system ask the user to choose it. */
internal class LinkDefault(val on: Boolean, val ask: () -> Unit)

@Composable
internal fun rememberLinkDefault(): LinkDefault {
    val context = LocalContext.current
    var on by remember { mutableStateOf(context.opensLinksByDefault()) }
    // Android stops asking after some refusals and answers "no" at once: then its settings are opened.
    var refused by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refused = it.resultCode != Activity.RESULT_OK
        on = context.opensLinksByDefault()
    }
    LifecycleResumeEffect(context) {
        on = context.opensLinksByDefault()
        onPauseOrDispose {}
    }
    return LinkDefault(on) {
        val question = if (refused) null else context.browserRoleRequest()
        if (question == null || runCatching { request.launch(question) }.isFailure) context.openDefaultApps()
    }
}

/**
 * On the first use, says what Farol can do with links and why Android will ask about a browser.
 * The system's question only follows a yes. Either answer is final: later it is up to the settings.
 * [visible] is false while something else needs the user.
 */
@Composable
internal fun LinkIntro(visible: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val default = rememberLinkDefault()
    // "Seen" until the saved answer arrives, so the dialog never flashes.
    val seen by remember(context) { context.linksIntroSeenFlow() }.collectAsStateWithLifecycle(initialValue = true)
    var answered by rememberSaveable { mutableStateOf(false) }
    if (!visible || seen || answered || default.on) return
    val answer = {
        answered = true
        scope.launch { context.setLinksIntroSeen(true) }
    }
    AlertDialog(
        onDismissRequest = { answer() },
        icon = { Icon(Icons.Filled.Link, contentDescription = null) },
        title = { Text(stringResource(R.string.link_intro_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.link_settings_text))
                Text(stringResource(R.string.link_browser_note))
                Text(stringResource(R.string.link_intro_later_note), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = { answer(); default.ask() }) { Text(stringResource(R.string.link_settings_enable)) }
        },
        dismissButton = {
            TextButton(onClick = { answer() }) { Text(stringResource(R.string.link_intro_later)) }
        },
    )
}

/** The system's own question, or null where it does not exist. */
private fun Context.browserRoleRequest(): Intent? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    val roles = getSystemService(RoleManager::class.java) ?: return null
    return if (roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
        roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
    } else {
        null
    }
}

internal fun Context.openDefaultApps() {
    runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
}
