package pt.ismai.farol.ui.navigation

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import pt.ismai.farol.R

/**
 * Opens the result of a shared target. A result already open is removed from the back stack, so its
 * ViewModel is cleared and stops analyzing and saving.
 */
internal fun NavController.openShared(target: String) {
    navigate(Routes.result(target)) {
        popUpTo(Routes.RESULT) { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Any app can share text with Farol, and an analysis contacts the target's server: nothing starts
 * until the user accepts. [onHandled] is called after either answer.
 */
@Composable
internal fun SharedTargetPrompt(nav: NavController, target: String, onHandled: () -> Unit) {
    AlertDialog(
        onDismissRequest = onHandled,
        title = { Text(stringResource(R.string.share_confirm_title)) },
        text = { Text(stringResource(R.string.share_confirm_text, target)) },
        confirmButton = {
            TextButton(onClick = { nav.openShared(target); onHandled() }) {
                Text(stringResource(R.string.share_confirm_analyze))
            }
        },
        dismissButton = {
            TextButton(onClick = onHandled) { Text(stringResource(R.string.share_confirm_cancel)) }
        },
    )
}
