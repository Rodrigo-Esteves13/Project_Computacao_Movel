package pt.ismai.farol.ui.screens.settings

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.screens.link.openDefaultApps
import pt.ismai.farol.ui.screens.link.rememberLinkDefault

/** The shortcut that makes Farol the app that receives the links tapped in other apps. */
@Composable
internal fun LinksSection() {
    val context = LocalContext.current
    val default = rememberLinkDefault()
    SectionTitle(R.string.link_settings_title, Icons.Filled.Link)
    if (default.on) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateIcon(CheckState.OK, Modifier.padding(end = 8.dp), withDescription = false)
            Text(stringResource(R.string.link_settings_on), style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = { context.openDefaultApps() }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.link_settings_change))
        }
    } else {
        Text(stringResource(R.string.link_settings_text), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.link_browser_note), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = default.ask, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.link_settings_enable))
        }
    }
}
