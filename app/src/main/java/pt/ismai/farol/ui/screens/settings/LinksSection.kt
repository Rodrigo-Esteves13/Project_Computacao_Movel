package pt.ismai.farol.ui.screens.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.ismai.farol.R
import pt.ismai.farol.data.repository.mainBrowserFlow
import pt.ismai.farol.data.repository.setMainBrowser
import pt.ismai.farol.domain.model.CheckState
import pt.ismai.farol.ui.components.StateIcon
import pt.ismai.farol.ui.screens.link.nameAmong
import pt.ismai.farol.ui.screens.link.openDefaultApps
import pt.ismai.farol.ui.screens.link.rememberLinkDefault
import pt.ismai.farol.util.browsers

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

/** Farol is the default for Android; this is the browser that comes after it. */
@Composable
internal fun MainBrowserSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val browsers = remember(context) { context.browsers() }
    val chosen by remember(context) { context.mainBrowserFlow() }.collectAsStateWithLifecycle(initialValue = null)
    SectionTitle(R.string.main_browser_title, Icons.Filled.Public)
    Text(stringResource(R.string.main_browser_text), style = MaterialTheme.typography.bodyMedium)
    if (browsers.isEmpty()) Text(stringResource(R.string.main_browser_none), style = MaterialTheme.typography.bodyMedium)
    browsers.forEach { browser ->
        // With a single browser there is nothing to choose: it is the one.
        RadioOption(browser.nameAmong(browsers), browser.packageName == chosen || browsers.size == 1) {
            scope.launch { context.setMainBrowser(browser.packageName) }
        }
    }
}

/** [count]: how many sites there are; null while the list is not read yet. */
@Composable
internal fun TrustedSection(count: Int?, onOpen: () -> Unit) {
    SectionTitle(R.string.trust_title, Icons.Filled.VerifiedUser)
    if (count != null) {
        Text(
            if (count == 0) stringResource(R.string.trust_count_none) else pluralStringResource(R.plurals.trust_count, count, count),
            style = MaterialTheme.typography.titleSmall,
        )
    }
    Text(stringResource(R.string.trust_summary), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.trust_open))
    }
}
