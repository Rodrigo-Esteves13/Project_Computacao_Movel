package pt.ismai.farol.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import pt.ismai.farol.R

/**
 * Opens the result of a shared target. A result already open is removed from the back stack, so its
 * ViewModel is cleared and stops analyzing and saving.
 */
internal fun NavController.openShared(target: String, link: String? = null) {
    navigate(Routes.result(target, link = link)) {
        popUpTo(Routes.RESULT) { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Any app can share text with Farol, and an analysis contacts the target's server: nothing starts
 * until the user accepts. With several [targets] the user first picks one. [onHandled] is called
 * after either answer.
 */
@Composable
internal fun SharedTargetPrompt(
    nav: NavController,
    targets: List<String>,
    onHandled: () -> Unit,
    ignoredLinks: Int = 0,
    /** The link of the text that leads to a target, if there is one. */
    linkTo: (String) -> String? = { null },
) {
    var picked by rememberSaveable(targets) { mutableStateOf(targets.singleOrNull()) }
    val several = targets.size > 1
    AlertDialog(
        onDismissRequest = onHandled,
        title = {
            Text(stringResource(if (several) R.string.share_choose_title else R.string.share_confirm_title))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (ignoredLinks > 0) {
                    Text(
                        stringResource(R.string.link_ignored, ignoredLinks),
                        Modifier.padding(bottom = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (several) {
                    TargetChoice(targets, picked) { picked = it }
                } else {
                    Text(stringResource(R.string.share_confirm_text, targets.first()))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked != null,
                onClick = { picked?.let { nav.openShared(it, linkTo(it)) }; onHandled() },
            ) {
                Text(stringResource(R.string.share_confirm_analyze))
            }
        },
        dismissButton = {
            TextButton(onClick = onHandled) { Text(stringResource(R.string.share_confirm_cancel)) }
        },
    )
}

@Composable
private fun TargetChoice(targets: List<String>, picked: String?, onPick: (String) -> Unit) {
    Column {
        Text(stringResource(R.string.share_choose_text))
        Column(
            Modifier.padding(top = 8.dp).heightIn(max = 320.dp).verticalScroll(rememberScrollState()).selectableGroup(),
        ) {
            targets.forEach { target ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(target == picked, role = Role.RadioButton) { onPick(target) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = target == picked, onClick = null)
                    Text(target, Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}
