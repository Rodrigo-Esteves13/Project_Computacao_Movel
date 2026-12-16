package pt.ismai.farol.ui.screens.common

import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pt.ismai.farol.R

/** Asks before a risky action; by default, removing something for good. */
@Composable
fun ConfirmDialog(
    @StringRes title: Int,
    target: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    @StringRes confirmLabel: Int = R.string.confirm_delete,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(title)) },
        text = { Text(target) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(confirmLabel)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.confirm_cancel)) }
        },
    )
}
