package pt.ismai.farol.ui.screens.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pt.ismai.farol.R
import pt.ismai.farol.domain.model.FarolException
import pt.ismai.farol.domain.model.ErrorType

/** Single error -> message mapping, used by all ViewModels. */
@StringRes
fun Throwable.messageRes(): Int = when ((this as? FarolException)?.type) {
    ErrorType.NO_INTERNET -> R.string.error_no_internet
    ErrorType.DOMAIN_NOT_FOUND -> R.string.error_domain
    ErrorType.RATE_LIMITED -> R.string.error_rate_limit
    ErrorType.INVALID_INPUT -> R.string.error_invalid
    ErrorType.PRIVATE_ADDRESS -> R.string.error_private_address
    ErrorType.DATA_UNAVAILABLE -> R.string.error_data_unavailable
    ErrorType.NO_IPV4 -> R.string.error_no_ipv4
    ErrorType.DNS_FAILED -> R.string.error_dns_failed
    ErrorType.SERVICE_UNREACHABLE -> R.string.error_service_unreachable
    ErrorType.UNKNOWN, null -> R.string.error_generic
}

/** An error that appeared after loading, announced by TalkBack, with a button that tries again. */
@Composable
fun ErrorWithRetry(@StringRes message: Int, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(message),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.error_try_again)) }
    }
}
