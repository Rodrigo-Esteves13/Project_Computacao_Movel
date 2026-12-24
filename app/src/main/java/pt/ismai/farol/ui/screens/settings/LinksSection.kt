package pt.ismai.farol.ui.screens.settings

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.util.opensLinksByDefault

/** Lets the user make Farol the app that receives the links tapped in other apps. */
@Composable
internal fun LinksSection() {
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
    SectionTitle(R.string.link_settings_title, Icons.Filled.Link)
    if (on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateIcon(CheckState.OK, Modifier.padding(end = 8.dp), withDescription = false)
            Text(stringResource(R.string.link_settings_on), style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = { context.openDefaultApps() }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.link_settings_change))
        }
    } else {
        Text(stringResource(R.string.link_settings_text), style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = {
                val ask = if (refused) null else context.browserRoleRequest()
                if (ask == null || runCatching { request.launch(ask) }.isFailure) context.openDefaultApps()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.link_settings_enable))
        }
    }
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

private fun Context.openDefaultApps() {
    runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
}
