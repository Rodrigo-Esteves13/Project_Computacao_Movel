package pt.ismai.farol.ui.screens.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.ui.components.neonEdge

/** Shown to who uses Farol without an account, where one makes a difference. */
@Composable
internal fun AccountNote(@StringRes text: Int, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth().neonEdge()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.account_sign_in))
            }
        }
    }
}
